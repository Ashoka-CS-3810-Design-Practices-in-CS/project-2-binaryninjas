package edu.ashoka.library.holds;

import edu.ashoka.library.common.ApiException;
import edu.ashoka.library.common.Audit;
import edu.ashoka.library.common.Clock;
import edu.ashoka.library.common.TxRunner;
import edu.ashoka.library.core.HoldQueuePolicy;
import edu.ashoka.library.core.HoldQueuePolicy.QueuedHold;
import edu.ashoka.library.notify.NotificationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * FIFO hold queue (A4 A1, A5 §5.3). Every transaction locks in the fixed order edition -> copy -> hold/loan.
 * Unique keys (active hold per user+edition, one READY hold per copy, (edition, seq_no)) are the last defence.
 */
@Service
public class HoldService {
    private static final Logger log = LoggerFactory.getLogger(HoldService.class);
    static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("EEE d MMM, h:mm a");
    private final JdbcClient db;
    private final TxRunner tx;
    private final NotificationService notes;
    private final Audit audit;

    public HoldService(JdbcClient db, TxRunner tx, NotificationService notes, Audit audit) {
        this.db = db; this.tx = tx; this.notes = notes; this.audit = audit;
    }

    // ----------------------------------------------------------------- locks
    public void lockEdition(long editionId) {
        db.sql("SELECT edition_id FROM editions WHERE edition_id=? FOR UPDATE").param(editionId).query(Long.class).optional()
                .orElseThrow(() -> ApiException.notFound("Edition"));
    }

    private String titleOfEdition(long editionId) {
        return db.sql("SELECT b.title FROM editions e JOIN books b USING (book_id) WHERE e.edition_id=?").param(editionId).query(String.class).single();
    }

    private long bookOfEdition(long editionId) {
        return db.sql("SELECT book_id FROM editions WHERE edition_id=?").param(editionId).query(Long.class).single();
    }

    // ----------------------------------------------------------------- preview (UX O2)
    public Map<String, Object> preview(long editionId, long userId) {
        int available = db.sql("SELECT COUNT(*) FROM book_copies WHERE edition_id=? AND status='AVAILABLE'").param(editionId).query(Integer.class).single();
        int queue = db.sql("SELECT COUNT(*) FROM holds WHERE edition_id=? AND status='WAITING'").param(editionId).query(Integer.class).single();
        boolean dupe = hasActiveHoldOrLoan(userId, editionId);
        int active = activeHolds(userId);
        String reason = HoldQueuePolicy.placementRejection(available, dupe, active);
        if (reason == null && "SUSPENDED".equals(userStatus(userId))) reason = "Your account is suspended. Please contact the library.";
        int total = db.sql("SELECT COUNT(*) FROM book_copies WHERE edition_id=? AND status<>'WITHDRAWN'").param(editionId).query(Integer.class).single();
        if (reason == null && total == 0) reason = "This edition has no circulating copies.";
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("available", available); m.put("queueLength", queue); m.put("wouldBePosition", queue + 1);
        m.put("activeHolds", active); m.put("maxHolds", HoldQueuePolicy.MAX_ACTIVE_HOLDS);
        m.put("canPlace", reason == null); m.put("reason", reason);
        return m;
    }

    private boolean hasActiveHoldOrLoan(long userId, long editionId) {
        return db.sql("""
            SELECT (SELECT COUNT(*) FROM holds WHERE user_id=? AND edition_id=? AND status IN ('WAITING','READY')) +
                   (SELECT COUNT(*) FROM loans l JOIN book_copies c USING (copy_id) WHERE l.user_id=? AND c.edition_id=? AND l.status='ACTIVE')""")
                .params(userId, editionId, userId, editionId).query(Integer.class).single() > 0;
    }

    private int activeHolds(long userId) {
        return db.sql("SELECT COUNT(*) FROM holds WHERE user_id=? AND status IN ('WAITING','READY')").param(userId).query(Integer.class).single();
    }

    private String userStatus(long userId) {
        return db.sql("SELECT status FROM users WHERE user_id=?").param(userId).query(String.class).single();
    }

    // ----------------------------------------------------------------- place
    public Map<String, Object> place(long userId, long editionId) {
        return tx.run(() -> {
            lockEdition(editionId); // serialises every hold/issue/return on this edition
            int available = db.sql("SELECT COUNT(*) FROM book_copies WHERE edition_id=? AND status='AVAILABLE'").param(editionId).query(Integer.class).single();
            int circulating = db.sql("SELECT COUNT(*) FROM book_copies WHERE edition_id=? AND status<>'WITHDRAWN'").param(editionId).query(Integer.class).single();
            if (circulating == 0) throw ApiException.conflict("NO_COPIES", "This edition has no circulating copies.");
            // lock the user's active holds before counting (hold rows come last in the lock order)
            db.sql("SELECT hold_id FROM holds WHERE user_id=? AND status IN ('WAITING','READY') FOR UPDATE").param(userId).query(Long.class).list();
            String reason = HoldQueuePolicy.placementRejection(available, hasActiveHoldOrLoan(userId, editionId), activeHolds(userId));
            if (reason != null) throw ApiException.conflict("HOLD_REJECTED", reason);
            if ("SUSPENDED".equals(userStatus(userId))) throw ApiException.conflict("SUSPENDED", "Your account is suspended. Please contact the library.");
            int seq = db.sql("SELECT next_hold_seq FROM editions WHERE edition_id=?").param(editionId).query(Integer.class).single();
            db.sql("UPDATE editions SET next_hold_seq = next_hold_seq + 1 WHERE edition_id=?").param(editionId).update();
            GeneratedKeyHolder kh = new GeneratedKeyHolder();
            db.sql("INSERT INTO holds(user_id, edition_id, seq_no, status, placed_at) VALUES (?,?,?,'WAITING',?)")
                    .params(userId, editionId, seq, Clock.now()).update(kh);
            int position = db.sql("SELECT COUNT(*) FROM holds WHERE edition_id=? AND status='WAITING' AND seq_no < ?").params(editionId, seq).query(Integer.class).single() + 1;
            int queue = db.sql("SELECT COUNT(*) FROM holds WHERE edition_id=? AND status='WAITING'").param(editionId).query(Integer.class).single();
            String title = titleOfEdition(editionId);
            notes.notify(userId, "HOLD_PLACED", "Hold placed", "You are number " + position + " of " + queue + " for “" + title + "”.", "/my-library?tab=holds");
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("holdId", kh.getKey().longValue()); m.put("position", position); m.put("queueLength", queue);
            m.put("message", "You are number " + position + " of " + queue);
            return m;
        });
    }

    // ----------------------------------------------------------------- cancel
    public void cancel(long holdId, long actorId, boolean actorIsLibrarian) {
        Long editionId = db.sql("SELECT edition_id FROM holds WHERE hold_id=?").param(holdId).query(Long.class).optional()
                .orElseThrow(() -> ApiException.notFound("Hold"));
        tx.runVoid(() -> {
            lockEdition(editionId);
            // lock order edition -> copy -> hold: the edition lock guarantees ready_copy_id cannot change meanwhile
            Long readyCopy = db.sql("SELECT ready_copy_id FROM holds WHERE hold_id=?").param(holdId).query(Long.class).optional().orElse(null);
            if (readyCopy != null) db.sql("SELECT copy_id FROM book_copies WHERE copy_id=? FOR UPDATE").param(readyCopy).query(Long.class).single();
            var h = db.sql("SELECT user_id, status, ready_copy_id FROM holds WHERE hold_id=? FOR UPDATE").param(holdId)
                    .query((rs, i) -> new Object[]{rs.getLong(1), rs.getString(2), rs.getObject(3) == null ? null : rs.getLong(3)}).single();
            if ((Long) h[0] != actorId && !actorIsLibrarian) throw ApiException.notFound("Hold");
            String status = (String) h[1];
            if (!status.equals("WAITING") && !status.equals("READY")) throw ApiException.conflict("HOLD_CLOSED", "This hold is already " + status.toLowerCase() + ".");
            db.sql("UPDATE holds SET status='CANCELLED', closed_at=? WHERE hold_id=?").params(Clock.now(), holdId).update();
            if (status.equals("READY") && h[2] != null) {
                promote(editionId, (Long) h[2]);
            }
            audit.log(actorId, "HOLD_CANCEL", "hold " + holdId);
        });
    }

    // ----------------------------------------------------------------- promote (shared by return, cancel, expiry)
    /**
     * Caller must already hold the edition lock and the copy lock. Assigns the copy to the first WAITING hold
     * (smallest seq_no) whose user is ACTIVE; suspended users are skipped but keep their seq (N2).
     * @return the promoted hold's user name, or null if the copy became AVAILABLE
     */
    public Map<String, Object> promote(long editionId, long copyId) {
        List<QueuedHold> waiting = db.sql("""
            SELECT h.hold_id, h.user_id, h.seq_no, h.status, u.status AS ustatus FROM holds h JOIN users u ON u.user_id=h.user_id
            WHERE h.edition_id=? AND h.status='WAITING' ORDER BY h.seq_no FOR UPDATE OF h""").param(editionId)
                .query((rs, i) -> new QueuedHold(rs.getLong(1), rs.getLong(2), rs.getInt(3), rs.getString(4), "SUSPENDED".equals(rs.getString(5)))).list();
        Optional<QueuedHold> next = HoldQueuePolicy.nextEligible(waiting);
        if (next.isEmpty()) {
            db.sql("UPDATE book_copies SET status='AVAILABLE' WHERE copy_id=?").param(copyId).update();
            return null;
        }
        QueuedHold h = next.get();
        LocalDateTime now = Clock.now();
        LocalDateTime expires = now.plusDays(HoldQueuePolicy.PICKUP_DAYS);
        db.sql("UPDATE holds SET status='READY', ready_copy_id=?, ready_at=?, expires_at=? WHERE hold_id=?").params(copyId, now, expires, h.holdId()).update();
        db.sql("UPDATE book_copies SET status='RESERVED' WHERE copy_id=?").param(copyId).update();
        String title = titleOfEdition(editionId);
        notes.notify(h.userId(), "HOLD_READY", "Your hold is ready to collect",
                "“" + title + "” is waiting for you at the circulation desk. Collect it by " + expires.format(FMT) + ".",
                "/books/" + bookOfEdition(editionId));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("holdId", h.holdId()); m.put("userId", h.userId());
        m.put("userName", db.sql("SELECT full_name FROM users WHERE user_id=?").param(h.userId()).query(String.class).single());
        m.put("expiresAt", expires);
        return m;
    }

    // ----------------------------------------------------------------- expiry (every 15 minutes, idempotent)
    public int expireDue() {
        List<Object[]> due = db.sql("SELECT hold_id, edition_id FROM holds WHERE status='READY' AND expires_at <= ?").param(Clock.now())
                .query((rs, i) -> new Object[]{rs.getLong(1), rs.getLong(2)}).list();
        int expired = 0;
        for (Object[] d : due) {
            long holdId = (Long) d[0], editionId = (Long) d[1];
            try {
                Boolean done = tx.run(() -> {
                    lockEdition(editionId);
                    var h = db.sql("SELECT status, ready_copy_id, user_id, expires_at FROM holds WHERE hold_id=?").param(holdId)
                            .query((rs, i) -> new Object[]{rs.getString(1), rs.getLong(2), rs.getLong(3), rs.getObject(4, LocalDateTime.class)}).single();
                    // re-read under the lock: a return/issue/second job run may have changed it already
                    if (!"READY".equals(h[0]) || ((LocalDateTime) h[3]).isAfter(Clock.now())) return false;
                    long copyId = (Long) h[1];
                    db.sql("SELECT copy_id FROM book_copies WHERE copy_id=? FOR UPDATE").param(copyId).query(Long.class).single();
                    db.sql("SELECT hold_id FROM holds WHERE hold_id=? FOR UPDATE").param(holdId).query(Long.class).single();
                    db.sql("UPDATE holds SET status='EXPIRED', closed_at=? WHERE hold_id=?").params(Clock.now(), holdId).update();
                    notes.notify((Long) h[2], "HOLD_EXPIRED", "Hold expired",
                            "Your hold on “" + titleOfEdition(editionId) + "” expired because it was not collected within 3 days.", "/my-library?tab=holds");
                    promote(editionId, copyId);
                    return true;
                });
                if (Boolean.TRUE.equals(done)) expired++;
            } catch (Exception e) {
                log.error("Expiry failed for hold {}", holdId, e);
            }
        }
        return expired;
    }

    // ----------------------------------------------------------------- queries
    public List<Map<String, Object>> mine(long userId, boolean activeOnly) {
        return db.sql("""
            SELECT h.hold_id AS id, h.status, h.seq_no AS seqNo, h.placed_at AS placedAt, h.ready_at AS readyAt, h.expires_at AS expiresAt, h.closed_at AS closedAt,
                   e.edition_id AS editionId, e.isbn13, e.edition_label AS editionLabel, b.book_id AS bookId, b.title,
                   (SELECT GROUP_CONCAT(a.name SEPARATOR '; ') FROM book_authors ba JOIN authors a USING (author_id) WHERE ba.book_id=b.book_id) AS authors,
                   c.barcode AS readyBarcode,
                   IF(h.status='WAITING', (SELECT COUNT(*) FROM holds w WHERE w.edition_id=h.edition_id AND w.status='WAITING' AND w.seq_no < h.seq_no) + 1, NULL) AS position,
                   (SELECT COUNT(*) FROM holds w WHERE w.edition_id=h.edition_id AND w.status='WAITING') AS queueLength
            FROM holds h JOIN editions e USING (edition_id) JOIN books b USING (book_id) LEFT JOIN book_copies c ON c.copy_id=h.ready_copy_id
            WHERE h.user_id=? """ + (activeOnly ? " AND h.status IN ('WAITING','READY') " : "") + " ORDER BY h.status='READY' DESC, h.placed_at DESC LIMIT 200")
                .param(userId).query().listOfRows();
    }

    public List<Map<String, Object>> readyShelf() {
        return db.sql("""
            SELECT h.hold_id AS id, h.expires_at AS expiresAt, h.ready_at AS readyAt, c.barcode, b.title, b.book_id AS bookId,
                   u.full_name AS userName, u.member_code AS memberCode, u.user_id AS userId
            FROM holds h JOIN book_copies c ON c.copy_id=h.ready_copy_id JOIN editions e ON e.edition_id=h.edition_id JOIN books b ON b.book_id=e.book_id
            JOIN users u ON u.user_id=h.user_id WHERE h.status='READY' ORDER BY h.expires_at""").query().listOfRows();
    }

    public List<Map<String, Object>> queue(long editionId) {
        return db.sql("""
            SELECT h.hold_id AS id, h.seq_no AS seqNo, h.status, h.placed_at AS placedAt, u.full_name AS userName, u.status AS userStatus
            FROM holds h JOIN users u USING (user_id) WHERE h.edition_id=? AND h.status IN ('WAITING','READY') ORDER BY h.seq_no""").param(editionId).query().listOfRows();
    }

    public void requireOwnerOrLibrarian(long holdId, long userId) {
        Long owner = db.sql("SELECT user_id FROM holds WHERE hold_id=?").param(holdId).query(Long.class).optional().orElse(null);
        if (owner == null || owner != userId) throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Hold not found");
    }
}
