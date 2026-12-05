package edu.ashoka.library.analytics;

import edu.ashoka.library.catalogue.CatalogueService;
import edu.ashoka.library.common.Clock;
import edu.ashoka.library.core.TopK;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.temporal.WeekFields;
import java.util.*;

@Service
public class AnalyticsService {
    private final JdbcClient db;
    private final CatalogueService catalogue;

    public AnalyticsService(JdbcClient db, CatalogueService catalogue) { this.db = db; this.catalogue = catalogue; }

    private long n(String sql) { return db.sql(sql).query(Long.class).single(); }

    public Map<String, Object> summary() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("books", n("SELECT COUNT(*) FROM books WHERE status='ACTIVE'"));
        m.put("editions", n("SELECT COUNT(*) FROM editions"));
        m.put("copies", n("SELECT COUNT(*) FROM book_copies"));
        Map<String, Long> byStatus = new LinkedHashMap<>();
        for (String s : List.of("AVAILABLE", "ON_LOAN", "RESERVED", "WITHDRAWN")) byStatus.put(s, 0L);
        db.sql("SELECT status, COUNT(*) FROM book_copies GROUP BY status").query((rs, i) -> byStatus.put(rs.getString(1), rs.getLong(2))).list();
        m.put("copiesByStatus", byStatus);
        m.put("authors", n("SELECT COUNT(*) FROM authors"));
        m.put("subjects", n("SELECT COUNT(*) FROM subjects"));
        m.put("activeLoans", n("SELECT COUNT(*) FROM loans WHERE status='ACTIVE'"));
        m.put("overdueLoans", n("SELECT COUNT(*) FROM loans WHERE status='ACTIVE' AND due_at < NOW()"));
        m.put("dueToday", n("SELECT COUNT(*) FROM loans WHERE status='ACTIVE' AND DATE(due_at)=CURDATE()"));
        m.put("activeHolds", n("SELECT COUNT(*) FROM holds WHERE status IN ('WAITING','READY')"));
        m.put("readyHolds", n("SELECT COUNT(*) FROM holds WHERE status='READY'"));
        m.put("waitingHolds", n("SELECT COUNT(*) FROM holds WHERE status='WAITING'"));
        m.put("loansToday", n("SELECT COUNT(*) FROM loans WHERE DATE(borrowed_at)=CURDATE()"));
        m.put("returnsToday", n("SELECT COUNT(*) FROM loans WHERE DATE(returned_at)=CURDATE()"));
        m.put("members", n("SELECT COUNT(*) FROM users WHERE role<>'LIBRARIAN'"));
        m.put("unpaidFines", db.sql("SELECT COALESCE(SUM(amount),0) FROM fines WHERE status='UNPAID'").query(Double.class).single());
        m.put("publicLists", n("SELECT COUNT(*) FROM reading_lists WHERE visibility='PUBLIC'"));
        m.put("importedCopies", n("SELECT COUNT(*) FROM book_copies WHERE source='IMPORT'"));
        m.put("lastRefresh", db.sql("SELECT last_run_at FROM job_runs WHERE job_name='summary'").query().listOfRows().stream().findFirst().map(r -> r.get("last_run_at")).orElse(null));
        return m;
    }

    public List<Map<String, Object>> popular(int window, int limit) {
        List<Map<String, Object>> rows = db.sql("SELECT book_id, score, rank_no FROM popular_books WHERE window_days=? ORDER BY rank_no LIMIT ?").params(window, limit).query().listOfRows();
        return withCards(rows, "score");
    }

    /** "Frequently curated": books most added to reading lists in the window, top-k via min-heap. */
    public List<Map<String, Object>> curated(int window, int limit) {
        Map<Long, Double> counts = new HashMap<>();
        db.sql("SELECT book_id, SUM(list_adds) FROM book_stats_daily WHERE stat_date >= ? GROUP BY book_id HAVING SUM(list_adds) > 0")
                .param(Clock.today().minusDays(window)).query((rs, i) -> counts.put(rs.getLong(1), rs.getDouble(2))).list();
        List<Map<String, Object>> rows = new ArrayList<>();
        for (var e : TopK.select(counts, limit)) rows.add(Map.of("book_id", e.getKey(), "score", e.getValue().intValue()));
        return withCards(rows, "score");
    }

    private List<Map<String, Object>> withCards(List<Map<String, Object>> rows, String scoreKey) {
        Map<Long, Map<String, Object>> cards = new HashMap<>();
        for (var c : catalogue.cards(rows.stream().map(r -> ((Number) r.get("book_id")).longValue()).toList())) cards.put(((Number) c.get("id")).longValue(), c);
        List<Map<String, Object>> out = new ArrayList<>();
        for (var r : rows) {
            var c = cards.get(((Number) r.get("book_id")).longValue());
            if (c == null) continue;
            Map<String, Object> m = new LinkedHashMap<>(c);
            m.put("score", r.get(scoreKey));
            out.add(m);
        }
        return out;
    }

    /** Weekly borrowing / curation trend from book_stats_daily (A4 A4) plus live breakdowns. */
    public Map<String, Object> trends(int weeks) {
        LocalDate start = Clock.today().minusWeeks(weeks - 1).with(WeekFields.ISO.dayOfWeek(), 1);
        Map<LocalDate, long[]> buckets = new TreeMap<>();
        for (LocalDate d = start; !d.isAfter(Clock.today()); d = d.plusWeeks(1)) buckets.put(d, new long[2]);
        db.sql("SELECT stat_date, SUM(loans), SUM(list_adds) FROM book_stats_daily WHERE stat_date >= ? GROUP BY stat_date").param(start)
                .query((rs, i) -> {
                    LocalDate d = rs.getObject(1, LocalDate.class).with(WeekFields.ISO.dayOfWeek(), 1);
                    long[] b = buckets.get(d);
                    if (b != null) { b[0] += rs.getLong(2); b[1] += rs.getLong(3); }
                    return null;
                }).list();
        List<Map<String, Object>> series = new ArrayList<>();
        buckets.forEach((d, v) -> series.add(Map.of("week", d.toString(), "loans", v[0], "listAdds", v[1])));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("weekly", series);
        m.put("bySubject", db.sql("""
            SELECT s.name, SUM(st.loans) AS loans FROM book_stats_daily st JOIN book_subjects bs ON bs.book_id=st.book_id
            JOIN subjects s ON s.subject_id=bs.subject_id AND LENGTH(s.ddc_code) > 3
            WHERE st.stat_date >= ? GROUP BY s.name HAVING loans > 0 ORDER BY loans DESC LIMIT 8""").param(Clock.today().minusDays(90)).query().listOfRows());
        m.put("byRole", db.sql("""
            SELECT u.role, COUNT(*) AS loans FROM loans l JOIN users u USING (user_id) WHERE l.borrowed_at >= NOW() - INTERVAL 90 DAY GROUP BY u.role ORDER BY loans DESC""").query().listOfRows());
        m.put("accessionsByYear", db.sql("SELECT YEAR(accession_date) AS year, COUNT(*) AS copies FROM book_copies WHERE accession_date IS NOT NULL GROUP BY YEAR(accession_date) ORDER BY year").query().listOfRows());
        m.put("collectionBySubject", db.sql("""
            SELECT s.name, s.ddc_code AS ddcCode, COUNT(*) AS books FROM book_subjects bs JOIN subjects s USING (subject_id) WHERE LENGTH(s.ddc_code)=3 GROUP BY s.subject_id, s.name, s.ddc_code ORDER BY s.ddc_code""").query().listOfRows());
        return m;
    }
}
