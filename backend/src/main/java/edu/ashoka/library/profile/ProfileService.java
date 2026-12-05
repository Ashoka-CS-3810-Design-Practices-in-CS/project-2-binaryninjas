package edu.ashoka.library.profile;

import edu.ashoka.library.catalogue.CatalogueService;
import edu.ashoka.library.common.ApiException;
import edu.ashoka.library.reco.RecommendationService;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;

/** Reading profile (A4 FR5). Only interests and wishlist are stored; everything else is derived (A5 §5.1). */
@Service
public class ProfileService {
    private final JdbcClient db;
    private final CatalogueService catalogue;
    private final RecommendationService reco;

    public ProfileService(JdbcClient db, CatalogueService catalogue, RecommendationService reco) {
        this.db = db; this.catalogue = catalogue; this.reco = reco;
    }

    public Map<String, Object> profile(long userId) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("user", db.sql("SELECT user_id AS id, email, full_name AS fullName, role, status, member_code AS memberCode, department, daily_page_goal AS dailyPageGoal, created_at AS memberSince FROM users WHERE user_id=?")
                .param(userId).query().listOfRows().stream().findFirst().orElseThrow(() -> ApiException.notFound("User")));
        m.put("interests", interests(userId));
        m.put("stats", stats(userId));
        m.put("policy", db.sql("SELECT p.loan_days AS loanDays, p.max_loans AS maxLoans, p.fine_per_day AS finePerDay FROM loan_policies p JOIN users u ON u.role=p.role WHERE u.user_id=?")
                .param(userId).query().listOfRows().get(0));
        m.put("listsContributed", db.sql("""
            SELECT l.list_id AS id, l.title, m.role, l.visibility FROM list_members m JOIN reading_lists l USING (list_id) WHERE m.user_id=? ORDER BY l.updated_at DESC LIMIT 20""")
                .param(userId).query().listOfRows());
        return m;
    }

    public Map<String, Object> stats(long userId) {
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("activeLoans", count("SELECT COUNT(*) FROM loans WHERE user_id=? AND status='ACTIVE'", userId));
        s.put("overdueLoans", count("SELECT COUNT(*) FROM loans WHERE user_id=? AND status='ACTIVE' AND due_at < NOW()", userId));
        s.put("dueSoon", count("SELECT COUNT(*) FROM loans WHERE user_id=? AND status='ACTIVE' AND due_at >= NOW() AND due_at < NOW() + INTERVAL 3 DAY", userId));
        s.put("booksBorrowed", count("SELECT COUNT(*) FROM loans WHERE user_id=?", userId));
        s.put("activeHolds", count("SELECT COUNT(*) FROM holds WHERE user_id=? AND status IN ('WAITING','READY')", userId));
        s.put("readyHolds", count("SELECT COUNT(*) FROM holds WHERE user_id=? AND status='READY'", userId));
        s.put("wishlist", count("SELECT COUNT(*) FROM wishlist_entries WHERE user_id=?", userId));
        s.put("lists", count("SELECT COUNT(*) FROM list_members WHERE user_id=?", userId));
        s.put("unreadNotifications", count("SELECT COUNT(*) FROM notifications WHERE user_id=? AND is_read=0", userId));
        s.put("unpaidFines", db.sql("SELECT COALESCE(SUM(amount),0) FROM fines WHERE user_id=? AND status='UNPAID'").param(userId).query(BigDecimal.class).single());
        return s;
    }

    private int count(String sql, long userId) { return db.sql(sql).param(userId).query(Integer.class).single(); }

    public List<Map<String, Object>> interests(long userId) {
        return db.sql("SELECT s.subject_id AS id, s.name, s.ddc_code AS ddcCode FROM user_interests ui JOIN subjects s USING (subject_id) WHERE ui.user_id=? ORDER BY s.name")
                .param(userId).query().listOfRows();
    }

    @Transactional
    public void setInterests(long userId, List<Long> subjectIds) {
        if (subjectIds != null && subjectIds.size() > 25) throw ApiException.badRequest("Choose up to 25 interests.", "subjectIds");
        db.sql("DELETE FROM user_interests WHERE user_id=?").param(userId).update();
        if (subjectIds != null) for (Long s : new LinkedHashSet<>(subjectIds))
            db.sql("INSERT IGNORE INTO user_interests(user_id, subject_id) SELECT ?, subject_id FROM subjects WHERE subject_id=?").params(userId, s).update();
        reco.evict(userId);
    }

    public List<Map<String, Object>> wishlist(long userId) {
        List<Map<String, Object>> rows = db.sql("SELECT book_id, added_at FROM wishlist_entries WHERE user_id=? ORDER BY added_at DESC").param(userId).query().listOfRows();
        Map<Long, Map<String, Object>> cards = new HashMap<>();
        for (var c : catalogue.cards(rows.stream().map(r -> ((Number) r.get("book_id")).longValue()).toList())) cards.put(((Number) c.get("id")).longValue(), c);
        List<Map<String, Object>> out = new ArrayList<>();
        for (var r : rows) {
            var c = cards.get(((Number) r.get("book_id")).longValue());
            if (c == null) continue;
            Map<String, Object> m = new LinkedHashMap<>(c);
            m.put("addedAt", r.get("added_at"));
            out.add(m);
        }
        return out;
    }

    @Transactional
    public void addWish(long userId, long bookId) {
        if (db.sql("SELECT COUNT(*) FROM books WHERE book_id=?").param(bookId).query(Integer.class).single() == 0) throw ApiException.notFound("Book");
        db.sql("INSERT IGNORE INTO wishlist_entries(user_id, book_id) VALUES (?,?)").params(userId, bookId).update();
        reco.evict(userId);
    }

    @Transactional
    public void removeWish(long userId, long bookId) {
        db.sql("DELETE FROM wishlist_entries WHERE user_id=? AND book_id=?").params(userId, bookId).update();
        reco.evict(userId);
    }
}
