package edu.ashoka.library.analytics;

import edu.ashoka.library.common.Clock;
import edu.ashoka.library.core.TopK;
import edu.ashoka.library.reco.RecommendationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.*;

/**
 * Nightly batch (A5 §5.5, N7): rebuilds co-occurrence (staging table + atomic rename-swap),
 * appends book_stats_daily incrementally and refreshes popular_books (top 50 for 7/30/90 days, min-heap).
 */
@Component
public class SummaryJob {
    private static final Logger log = LoggerFactory.getLogger(SummaryJob.class);
    private final JdbcClient db;
    private final RecommendationService reco;

    public SummaryJob(JdbcClient db, RecommendationService reco) { this.db = db; this.reco = reco; }

    public synchronized Map<String, Object> run() {
        long t0 = System.currentTimeMillis();
        int pairs = rebuildCooccurrence();
        int statRows = appendDailyStats();
        int popular = refreshPopular();
        String detail = "pairs=" + pairs + " statRows=" + statRows + " popular=" + popular + " ms=" + (System.currentTimeMillis() - t0);
        db.sql("INSERT INTO job_runs(job_name, last_run_at, detail) VALUES ('summary', ?, ?) ON DUPLICATE KEY UPDATE last_run_at=VALUES(last_run_at), detail=VALUES(detail)")
                .params(Clock.now(), detail).update();
        reco.evictAll();
        log.info("Summary job finished: {}", detail);
        return Map.of("cooccurrencePairs", pairs, "statRows", statRows, "popularRows", popular, "ranAt", Clock.now().toString());
    }

    int rebuildCooccurrence() {
        db.sql("DROP TABLE IF EXISTS cooccurrence_new").update();
        db.sql("DROP TABLE IF EXISTS cooccurrence_old").update();
        db.sql("CREATE TABLE cooccurrence_new LIKE cooccurrence").update();
        int n = db.sql("""
            INSERT INTO cooccurrence_new (book_a, book_b, cnt)
            WITH ub AS (SELECT DISTINCT l.user_id, e.book_id FROM loans l JOIN book_copies c USING (copy_id) JOIN editions e USING (edition_id)
                        WHERE l.borrowed_at >= NOW() - INTERVAL 12 MONTH),
                 lb AS (SELECT list_id, book_id FROM list_entries WHERE added_at >= NOW() - INTERVAL 12 MONTH)
            SELECT a, b, COUNT(*) FROM (
                SELECT x.book_id AS a, y.book_id AS b FROM ub x JOIN ub y ON x.user_id=y.user_id AND x.book_id<>y.book_id
                UNION ALL
                SELECT x.book_id, y.book_id FROM lb x JOIN lb y ON x.list_id=y.list_id AND x.book_id<>y.book_id
            ) p GROUP BY a, b""").update();
        // atomic swap: readers never see a half-built table
        db.sql("RENAME TABLE cooccurrence TO cooccurrence_old, cooccurrence_new TO cooccurrence").update();
        db.sql("DROP TABLE cooccurrence_old").update();
        return n;
    }

    int appendDailyStats() {
        LocalDate last = db.sql("SELECT MAX(stat_date) FROM book_stats_daily").query(LocalDate.class).optional().orElse(null);
        LocalDate from = last == null ? LocalDate.of(2000, 1, 1) : last.minusDays(1); // re-aggregate the last partial day
        db.sql("DELETE FROM book_stats_daily WHERE stat_date >= ?").param(from).update();
        int a = db.sql("""
            INSERT INTO book_stats_daily (book_id, stat_date, loans, list_adds)
            SELECT e.book_id, DATE(l.borrowed_at), COUNT(*), 0 FROM loans l JOIN book_copies c USING (copy_id) JOIN editions e USING (edition_id)
            WHERE l.borrowed_at >= ? GROUP BY e.book_id, DATE(l.borrowed_at)""").param(from).update();
        int b = db.sql("""
            INSERT INTO book_stats_daily (book_id, stat_date, loans, list_adds)
            SELECT book_id, DATE(added_at), 0, COUNT(*) FROM list_entries WHERE added_at >= ? GROUP BY book_id, DATE(added_at)
            ON DUPLICATE KEY UPDATE list_adds = VALUES(list_adds)""").param(from).update();
        return a + b;
    }

    int refreshPopular() {
        int rows = 0;
        db.sql("DELETE FROM popular_books").update();
        for (int window : new int[]{7, 30, 90}) {
            // hash aggregate (GROUP BY) then top-k with a size-50 min-heap (A4 A4)
            Map<Long, Double> counts = new HashMap<>();
            db.sql("SELECT book_id, SUM(loans) * 2 + SUM(list_adds) FROM book_stats_daily WHERE stat_date >= ? GROUP BY book_id")
                    .param(Clock.today().minusDays(window)).query((rs, i) -> counts.put(rs.getLong(1), rs.getDouble(2))).list();
            int rank = 1;
            for (var e : TopK.select(counts, 50)) {
                if (e.getValue() <= 0) continue;
                db.sql("INSERT INTO popular_books(window_days, rank_no, book_id, score) VALUES (?,?,?,?)").params(window, rank++, e.getKey(), e.getValue().intValue()).update();
                rows++;
            }
        }
        return rows;
    }
}
