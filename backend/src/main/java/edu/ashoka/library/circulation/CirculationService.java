package edu.ashoka.library.circulation;

import edu.ashoka.library.common.ApiException;
import edu.ashoka.library.common.Audit;
import edu.ashoka.library.common.Clock;
import edu.ashoka.library.common.TxRunner;
import edu.ashoka.library.core.CopyStateMachine;
import edu.ashoka.library.core.CopyStatus;
import edu.ashoka.library.core.FineCalculator;
import edu.ashoka.library.holds.HoldService;
import edu.ashoka.library.notify.NotificationService;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** Issue and return (A4 FR2, A5 §5.3). Lock order edition -> copy -> hold/loan; deadlocks retried by TxRunner. */
@Service
public class CirculationService {
    private static final DateTimeFormatter DUE = DateTimeFormatter.ofPattern("EEE d MMM yyyy");
    private final JdbcClient db;
    private final TxRunner tx;
    private final HoldService holds;
    private final NotificationService notes;
    private final Audit audit;

    public CirculationService(JdbcClient db, TxRunner tx, HoldService holds, NotificationService notes, Audit audit) {
        this.db = db; this.tx = tx; this.holds = holds; this.notes = notes; this.audit = audit;
    }

    public record Policy(String role, int loanDays, int maxLoans, BigDecimal finePerDay, BigDecimal maxFine) {}

    public Policy policy(String role) {
        return db.sql("SELECT role, loan_days, max_loans, fine_per_day, max_fine FROM loan_policies WHERE role=?").param(role)
                .query((rs, i) -> new Policy(rs.getString(1), rs.getInt(2), rs.getInt(3), rs.getBigDecimal(4), rs.getBigDecimal(5))).single();
    }

    public List<Policy> policies() {
        return db.sql("SELECT role, loan_days, max_loans, fine_per_day, max_fine FROM loan_policies ORDER BY FIELD(role,'STUDENT','PROFESSOR','RESEARCHER','STAFF','LIBRARIAN')")
                .query((rs, i) -> new Policy(rs.getString(1), rs.getInt(2), rs.getInt(3), rs.getBigDecimal(4), rs.getBigDecimal(5))).list();
    }

    public void updatePolicy(Policy p, long librarianId) {
        if (p.loanDays() < 1 || p.loanDays() > 365) throw ApiException.badRequest("Loan period must be 1-365 days.", "loanDays");
        if (p.maxLoans() < 1 || p.maxLoans() > 100) throw ApiException.badRequest("Maximum loans must be 1-100.", "maxLoans");
        if (p.finePerDay().signum() < 0 || p.maxFine().signum() < 0) throw ApiException.badRequest("Fines cannot be negative.", "finePerDay");
        int n = db.sql("UPDATE loan_policies SET loan_days=?, max_loans=?, fine_per_day=?, max_fine=? WHERE role=?")
                .params(p.loanDays(), p.maxLoans(), p.finePerDay(), p.maxFine(), p.role()).update();
        if (n == 0) throw ApiException.notFound("Policy");
        audit.log(librarianId, "POLICY_UPDATE", p.toString());
    }

    /** Resolve a borrower by member code (e.g. ST-1001), email or numeric user id. */
    public Map<String, Object> findBorrower(String ref) {
        if (ref == null || ref.isBlank()) throw ApiException.badRequest("Enter the borrower ID.", "borrower");
        String r = ref.trim();
        return db.sql("SELECT user_id AS id, full_name AS fullName, email, role, status, member_code AS memberCode FROM users WHERE member_code=? OR email=? OR CAST(user_id AS CHAR)=?")
                .params(r, r.toLowerCase(), r).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "UNKNOWN_BORROWER", "No member found with ID “" + r + "”.", "borrower"));
    }

    // ----------------------------------------------------------------- issue
    public Map<String, Object> issue(String barcode, String borrowerRef, long librarianId) {
        if (barcode == null || barcode.isBlank()) throw ApiException.badRequest("Scan or enter the copy barcode.", "barcode");
        String bc = barcode.trim();
        // read copy by barcode without a lock, to learn the edition (ER3)
        Object[] copy = db.sql("SELECT copy_id, edition_id FROM book_copies WHERE barcode=?").param(bc)
                .query((rs, i) -> new Object[]{rs.getLong(1), rs.getLong(2)}).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "UNKNOWN_BARCODE", "No copy found with barcode “" + bc + "”.", "barcode"));
        Map<String, Object> user = findBorrower(borrowerRef);
        long userId = ((Number) user.get("id")).longValue();
        if ("SUSPENDED".equals(user.get("status"))) throw new ApiException(HttpStatus.CONFLICT, "SUSPENDED", user.get("fullName") + "'s account is suspended.", "borrower");
        long copyId = (Long) copy[0], editionId = (Long) copy[1];
        Policy policy = policy((String) user.get("role"));

        return tx.run(() -> {
            holds.lockEdition(editionId);
            String status = db.sql("SELECT status FROM book_copies WHERE copy_id=? FOR UPDATE").param(copyId).query(String.class).single();
            CopyStatus st = CopyStatus.valueOf(status);
            if (st == CopyStatus.ON_LOAN) throw new ApiException(HttpStatus.CONFLICT, "COPY_ON_LOAN", "This copy is already on loan (copy no longer available).", "barcode");
            if (st == CopyStatus.WITHDRAWN) throw new ApiException(HttpStatus.CONFLICT, "COPY_WITHDRAWN", "This copy has been withdrawn from circulation.", "barcode");
            Long fulfilledHold = null;
            if (st == CopyStatus.RESERVED) {
                var h = db.sql("SELECT hold_id, user_id FROM holds WHERE ready_copy_key=? FOR UPDATE").param(copyId)
                        .query((rs, i) -> new long[]{rs.getLong(1), rs.getLong(2)}).optional();
                if (h.isPresent() && h.get()[1] != userId) {
                    String other = db.sql("SELECT full_name FROM users WHERE user_id=?").param(h.get()[1]).query(String.class).single();
                    throw new ApiException(HttpStatus.CONFLICT, "RESERVED_FOR_OTHER", "This copy is reserved for " + other + "'s hold.", "barcode");
                }
                if (h.isPresent()) fulfilledHold = h.get()[0];
            }
            int active = db.sql("SELECT COUNT(*) FROM loans WHERE user_id=? AND status='ACTIVE' FOR UPDATE").param(userId).query(Integer.class).single();
            if (active >= policy.maxLoans())
                throw new ApiException(HttpStatus.CONFLICT, "LOAN_LIMIT", user.get("fullName") + " already has " + active + " loans (limit " + policy.maxLoans() + ").", "borrower");
            CopyStateMachine.require(st, CopyStatus.ON_LOAN);
            LocalDateTime now = Clock.now();
            if (fulfilledHold != null) {
                db.sql("UPDATE holds SET status='FULFILLED', closed_at=? WHERE hold_id=?").params(now, fulfilledHold).update();
            } else {
                // the borrower's own waiting hold on this edition is satisfied by this loan
                db.sql("UPDATE holds SET status='FULFILLED', closed_at=? WHERE user_id=? AND edition_id=? AND status IN ('WAITING','READY')")
                        .params(now, userId, editionId).update();
            }
            LocalDateTime due = now.toLocalDate().plusDays(policy.loanDays()).atTime(23, 59);
            GeneratedKeyHolder kh = new GeneratedKeyHolder();
            db.sql("INSERT INTO loans(user_id, copy_id, borrowed_at, due_at, status, issued_by) VALUES (?,?,?,?, 'ACTIVE', ?)")
                    .params(userId, copyId, now, due, librarianId).update(kh); // UNIQUE(active_copy_id) is the last defence
            db.sql("UPDATE book_copies SET status='ON_LOAN' WHERE copy_id=?").param(copyId).update();
            String title = titleOfCopy(copyId);
            notes.notify(userId, "BORROWED", "Book borrowed", "You borrowed “" + title + "”. It is due on " + due.format(DUE) + ".", "/my-library?tab=loans");
            audit.log(librarianId, "ISSUE", "copy " + bc + " to user " + userId);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("loanId", kh.getKey().longValue()); m.put("title", title); m.put("barcode", bc);
            m.put("borrower", user); m.put("dueAt", due); m.put("loanDays", policy.loanDays());
            m.put("fulfilledHoldId", fulfilledHold);
            return m;
        });
    }

    // ----------------------------------------------------------------- return
    public Map<String, Object> returnCopy(String barcode, boolean damaged, long librarianId) {
        if (barcode == null || barcode.isBlank()) throw ApiException.badRequest("Scan or enter the copy barcode.", "barcode");
        String bc = barcode.trim();
        Object[] copy = db.sql("SELECT copy_id, edition_id FROM book_copies WHERE barcode=?").param(bc)
                .query((rs, i) -> new Object[]{rs.getLong(1), rs.getLong(2)}).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "UNKNOWN_BARCODE", "No copy found with barcode “" + bc + "”.", "barcode"));
        long copyId = (Long) copy[0], editionId = (Long) copy[1];
        return tx.run(() -> {
            holds.lockEdition(editionId);
            String status = db.sql("SELECT status FROM book_copies WHERE copy_id=? FOR UPDATE").param(copyId).query(String.class).single();
            var loan = db.sql("SELECT l.loan_id, l.user_id, l.due_at, u.role, u.full_name FROM loans l JOIN users u USING (user_id) WHERE l.active_copy_id=? FOR UPDATE OF l")
                    .param(copyId).query((rs, i) -> new Object[]{rs.getLong(1), rs.getLong(2), rs.getObject(3, LocalDateTime.class), rs.getString(4), rs.getString(5)})
                    .optional().orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "NOT_ON_LOAN", "This copy is not on loan (status: " + status + ").", "barcode"));
            long loanId = (Long) loan[0], userId = (Long) loan[1];
            LocalDateTime now = Clock.now();
            db.sql("UPDATE loans SET status='RETURNED', returned_at=? WHERE loan_id=?").params(now, loanId).update();
            Policy p = policy((String) loan[3]);
            FineCalculator.Result fine = FineCalculator.calculate((LocalDateTime) loan[2], now, p.finePerDay(), p.maxFine());
            if (fine.amount().signum() > 0)
                db.sql("INSERT INTO fines(loan_id, user_id, days_late, amount) VALUES (?,?,?,?)").params(loanId, userId, fine.daysLate(), fine.amount()).update();
            String title = titleOfCopy(copyId);
            Map<String, Object> promoted = null;
            String newStatus;
            if (damaged) {
                CopyStateMachine.require(CopyStatus.ON_LOAN, CopyStatus.WITHDRAWN);
                db.sql("UPDATE book_copies SET status='WITHDRAWN' WHERE copy_id=?").param(copyId).update(); // A4 UC3 alt flow (b)
                newStatus = "WITHDRAWN";
            } else {
                promoted = holds.promote(editionId, copyId);
                newStatus = promoted == null ? "AVAILABLE" : "RESERVED";
            }
            notes.notify(userId, "RETURNED", "Book returned", "Thanks for returning “" + title + "”." +
                    (fine.amount().signum() > 0 ? " It was " + fine.daysLate() + " day(s) late: a fine of ₹" + fine.amount() + " has been recorded." : ""), "/my-library?tab=history");
            audit.log(librarianId, "RETURN", "copy " + bc + " loan " + loanId);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("loanId", loanId); m.put("title", title); m.put("barcode", bc);
            m.put("borrowerName", loan[4]); m.put("dueAt", loan[2]); m.put("returnedAt", now);
            m.put("daysLate", fine.daysLate()); m.put("fine", fine.amount());
            m.put("copyStatus", newStatus); m.put("promotedHold", promoted);
            return m;
        });
    }

    private String titleOfCopy(long copyId) {
        return db.sql("SELECT b.title FROM book_copies c JOIN editions e USING (edition_id) JOIN books b USING (book_id) WHERE c.copy_id=?").param(copyId).query(String.class).single();
    }

    // ----------------------------------------------------------------- queries
    private static final String LOAN_COLS = """
        l.loan_id AS id, l.status, l.borrowed_at AS borrowedAt, l.due_at AS dueAt, l.returned_at AS returnedAt,
        c.barcode, c.call_number AS callNumber, b.book_id AS bookId, b.title, b.cover_asset_id AS coverAssetId,
        (SELECT GROUP_CONCAT(a.name SEPARATOR '; ') FROM book_authors ba JOIN authors a USING (author_id) WHERE ba.book_id=b.book_id) AS authors,
        (l.status='ACTIVE' AND l.due_at < NOW()) AS overdue,
        IF(l.status='ACTIVE' AND l.due_at < NOW(), CEIL(TIMESTAMPDIFF(MINUTE, l.due_at, NOW())/1440), 0) AS daysOverdue,
        f.amount AS fine, f.status AS fineStatus
        """;
    private static final String LOAN_FROM = " FROM loans l JOIN book_copies c USING (copy_id) JOIN editions e USING (edition_id) JOIN books b USING (book_id) LEFT JOIN fines f ON f.loan_id=l.loan_id ";

    public List<Map<String, Object>> userLoans(long userId, String status) {
        String filter = switch (status == null ? "ALL" : status.toUpperCase()) {
            case "ACTIVE" -> " AND l.status='ACTIVE' ";
            case "RETURNED" -> " AND l.status='RETURNED' ";
            default -> "";
        };
        List<Map<String, Object>> rows = db.sql("SELECT " + LOAN_COLS + LOAN_FROM + " WHERE l.user_id=? " + filter + " ORDER BY l.status='ACTIVE' DESC, l.due_at, l.borrowed_at DESC LIMIT 500")
                .param(userId).query().listOfRows();
        String role = db.sql("SELECT role FROM users WHERE user_id=?").param(userId).query(String.class).single();
        Policy p = policy(role);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> r : rows) {
            Map<String, Object> m = new LinkedHashMap<>(r);
            if ("ACTIVE".equals(r.get("status"))) {
                var f = FineCalculator.calculate((LocalDateTime) toLdt(r.get("dueAt")), Clock.now(), p.finePerDay(), p.maxFine());
                m.put("accruingFine", f.amount());
            }
            out.add(m);
        }
        return out;
    }

    private static Object toLdt(Object o) {
        if (o instanceof java.sql.Timestamp t) return t.toLocalDateTime();
        return o;
    }

    public List<Map<String, Object>> activeLoans(String q, boolean overdueOnly) {
        String where = " WHERE l.status='ACTIVE' " + (overdueOnly ? " AND l.due_at < NOW() " : "");
        List<Object> params = new ArrayList<>();
        if (q != null && !q.isBlank()) {
            where += " AND (u.full_name LIKE ? OR u.member_code LIKE ? OR c.barcode LIKE ? OR b.title LIKE ?) ";
            String like = "%" + q.trim() + "%";
            params.addAll(List.of(like, like, like, like));
        }
        return db.sql("SELECT " + LOAN_COLS + ", u.full_name AS userName, u.member_code AS memberCode, u.user_id AS userId, u.role AS userRole " + LOAN_FROM +
                        " JOIN users u ON u.user_id=l.user_id " + where + " ORDER BY l.due_at LIMIT 300")
                .params(params).query().listOfRows();
    }

    public List<Map<String, Object>> fines(Long userId) {
        return db.sql("""
            SELECT f.fine_id AS id, f.amount, f.days_late AS daysLate, f.status, f.created_at AS createdAt, b.title, u.full_name AS userName, u.member_code AS memberCode
            FROM fines f JOIN loans l USING (loan_id) JOIN users u ON u.user_id=f.user_id JOIN book_copies c ON c.copy_id=l.copy_id
            JOIN editions e ON e.edition_id=c.edition_id JOIN books b ON b.book_id=e.book_id
            WHERE (? IS NULL OR f.user_id=?) ORDER BY f.status='UNPAID' DESC, f.created_at DESC LIMIT 300""").params(userId, userId).query().listOfRows();
    }

    public void settleFine(long fineId, String status, long librarianId) {
        if (!Set.of("PAID", "WAIVED").contains(status)) throw ApiException.badRequest("Status must be PAID or WAIVED.", "status");
        if (db.sql("UPDATE fines SET status=? WHERE fine_id=? AND status='UNPAID'").params(status, fineId).update() == 0)
            throw ApiException.conflict("FINE_SETTLED", "This fine is already settled.");
        audit.log(librarianId, "FINE_" + status, "fine " + fineId);
    }

    public Map<String, Object> borrowerSummary(long userId) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("user", db.sql("SELECT user_id AS id, full_name AS fullName, email, role, status, member_code AS memberCode, department FROM users WHERE user_id=?")
                .param(userId).query().listOfRows().stream().findFirst().orElseThrow(() -> ApiException.notFound("User")));
        m.put("loans", userLoans(userId, "ACTIVE"));
        m.put("holds", holds.mine(userId, true));
        m.put("unpaidFines", db.sql("SELECT COALESCE(SUM(amount),0) FROM fines WHERE user_id=? AND status='UNPAID'").param(userId).query(BigDecimal.class).single());
        String role = (String) ((Map<?, ?>) m.get("user")).get("role");
        m.put("policy", policy(role));
        return m;
    }

    public List<Map<String, Object>> searchUsers(String q) {
        String like = "%" + (q == null ? "" : q.trim()) + "%";
        return db.sql("""
            SELECT u.user_id AS id, u.full_name AS fullName, u.email, u.role, u.status, u.member_code AS memberCode, u.department,
              (SELECT COUNT(*) FROM loans l WHERE l.user_id=u.user_id AND l.status='ACTIVE') AS activeLoans,
              (SELECT COUNT(*) FROM loans l WHERE l.user_id=u.user_id AND l.status='ACTIVE' AND l.due_at < NOW()) AS overdueLoans,
              (SELECT COUNT(*) FROM holds h WHERE h.user_id=u.user_id AND h.status IN ('WAITING','READY')) AS activeHolds
            FROM users u WHERE u.full_name LIKE ? OR u.email LIKE ? OR u.member_code LIKE ? ORDER BY u.full_name LIMIT 50""")
                .params(like, like, like).query().listOfRows();
    }

    public void setUserStatus(long userId, String status, long librarianId) {
        if (!Set.of("ACTIVE", "SUSPENDED").contains(status)) throw ApiException.badRequest("Status must be ACTIVE or SUSPENDED.", "status");
        if (db.sql("UPDATE users SET status=? WHERE user_id=? AND role<>'LIBRARIAN'").params(status, userId).update() == 0)
            throw ApiException.notFound("Member");
        notes.notify(userId, "SYSTEM", status.equals("SUSPENDED") ? "Account suspended" : "Account reactivated",
                status.equals("SUSPENDED") ? "Your borrowing privileges are suspended. Waiting holds keep their place in the queue." : "Your borrowing privileges are active again.", "/profile");
        audit.log(librarianId, "USER_" + status, "user " + userId);
    }

    /** Nightly: due-soon (≤2 days) and overdue reminders, each sent once per loan. */
    public int sendReminders() {
        int n = 0;
        for (Map<String, Object> r : db.sql("""
                SELECT l.loan_id, l.user_id, l.due_at, b.title FROM loans l JOIN book_copies c USING (copy_id) JOIN editions e USING (edition_id) JOIN books b USING (book_id)
                WHERE l.status='ACTIVE' AND l.due_reminder_sent=0 AND l.due_at >= NOW() AND l.due_at < NOW() + INTERVAL 2 DAY""").query().listOfRows()) {
            LocalDateTime due = (LocalDateTime) toLdt(r.get("due_at"));
            notes.notify(((Number) r.get("user_id")).longValue(), "DUE_SOON", "Due soon", "“" + r.get("title") + "” is due on " + due.format(DUE) + ".", "/my-library?tab=loans");
            db.sql("UPDATE loans SET due_reminder_sent=1 WHERE loan_id=?").param(r.get("loan_id")).update();
            n++;
        }
        for (Map<String, Object> r : db.sql("""
                SELECT l.loan_id, l.user_id, l.due_at, b.title FROM loans l JOIN book_copies c USING (copy_id) JOIN editions e USING (edition_id) JOIN books b USING (book_id)
                WHERE l.status='ACTIVE' AND l.overdue_notice_sent=0 AND l.due_at < NOW()""").query().listOfRows()) {
            notes.notify(((Number) r.get("user_id")).longValue(), "OVERDUE", "Overdue book", "“" + r.get("title") + "” is overdue. Please return it to stop the fine growing.", "/my-library?tab=loans");
            db.sql("UPDATE loans SET overdue_notice_sent=1 WHERE loan_id=?").param(r.get("loan_id")).update();
            n++;
        }
        return n;
    }
}
