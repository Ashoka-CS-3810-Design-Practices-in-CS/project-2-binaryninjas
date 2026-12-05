package edu.ashoka.library.goals;

import edu.ashoka.library.common.ApiException;
import edu.ashoka.library.common.Clock;
import edu.ashoka.library.core.ReadingStreak;
import edu.ashoka.library.notify.NotificationService;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.*;

/**
 * Daily reading goal (extra feature): each member picks a daily page target, logs pages read,
 * and keeps a streak alive. The dashboard keeps nagging (banner + modal) until today's target is met.
 */
@Service
public class GoalService {
    private final JdbcClient db;
    private final NotificationService notes;

    public GoalService(JdbcClient db, NotificationService notes) { this.db = db; this.notes = notes; }

    private Map<LocalDate, Integer> pagesByDay(long userId, int days) {
        Map<LocalDate, Integer> m = new HashMap<>();
        db.sql("SELECT log_date, SUM(pages) FROM reading_logs WHERE user_id=? AND log_date >= ? GROUP BY log_date")
                .params(userId, Clock.today().minusDays(days)).query((rs, i) -> m.put(rs.getObject(1, LocalDate.class), rs.getInt(2))).list();
        return m;
    }

    public Map<String, Object> status(long userId) {
        int goal = db.sql("SELECT daily_page_goal FROM users WHERE user_id=?").param(userId).query(Integer.class).single();
        LocalDate today = Clock.today();
        Map<LocalDate, Integer> days = pagesByDay(userId, 400);
        int todayPages = days.getOrDefault(today, 0);
        int streak = ReadingStreak.current(days, goal, today);
        int best = 0, run = 0;
        for (LocalDate d = today.minusDays(400); !d.isAfter(today); d = d.plusDays(1)) {
            run = days.getOrDefault(d, 0) >= goal ? run + 1 : 0;
            best = Math.max(best, run);
        }
        List<Map<String, Object>> week = new ArrayList<>();
        for (int i = 6; i >= 0; i--) {
            LocalDate d = today.minusDays(i);
            week.add(Map.of("date", d.toString(), "day", d.getDayOfWeek().toString().substring(0, 3), "pages", days.getOrDefault(d, 0), "met", days.getOrDefault(d, 0) >= goal));
        }
        int totalPages = db.sql("SELECT COALESCE(SUM(pages),0) FROM reading_logs WHERE user_id=?").param(userId).query(Integer.class).single();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("goal", goal); m.put("todayPages", todayPages); m.put("completedToday", todayPages >= goal);
        m.put("remaining", Math.max(0, goal - todayPages)); m.put("streak", streak); m.put("bestStreak", best);
        m.put("xp", totalPages * 10); m.put("level", 1 + totalPages / 250); m.put("totalPages", totalPages);
        m.put("week", week);
        m.put("recent", db.sql("""
            SELECT r.log_id AS id, r.log_date AS date, r.pages, b.title, b.book_id AS bookId FROM reading_logs r LEFT JOIN books b USING (book_id)
            WHERE r.user_id=? ORDER BY r.created_at DESC LIMIT 8""").param(userId).query().listOfRows());
        m.put("currentlyReading", db.sql("""
            SELECT DISTINCT b.book_id AS id, b.title FROM loans l JOIN book_copies c USING (copy_id) JOIN editions e USING (edition_id) JOIN books b USING (book_id)
            WHERE l.user_id=? AND l.status='ACTIVE'""").param(userId).query().listOfRows());
        return m;
    }

    @Transactional
    public void setGoal(long userId, int pages) {
        if (pages < 1 || pages > 500) throw ApiException.badRequest("Choose a daily goal between 1 and 500 pages.", "pages");
        db.sql("UPDATE users SET daily_page_goal=? WHERE user_id=?").params(pages, userId).update();
    }

    @Transactional
    public Map<String, Object> log(long userId, int pages, Long bookId) {
        if (pages < 1 || pages > 1000) throw ApiException.badRequest("Log between 1 and 1000 pages at a time.", "pages");
        Map<String, Object> before = status(userId);
        db.sql("INSERT INTO reading_logs(user_id, log_date, pages, book_id) VALUES (?,?,?,?)").params(userId, Clock.today(), pages, bookId).update();
        Map<String, Object> after = status(userId);
        if (!(Boolean) before.get("completedToday") && (Boolean) after.get("completedToday"))
            notes.notify(userId, "GOAL", "Daily goal complete!", "You read " + after.get("todayPages") + " pages today. Streak: " + after.get("streak") + " day(s).", "/goals");
        after.put("justCompleted", !(Boolean) before.get("completedToday") && (Boolean) after.get("completedToday"));
        return after;
    }

    @Transactional
    public void deleteLog(long userId, long logId) {
        if (db.sql("DELETE FROM reading_logs WHERE log_id=? AND user_id=? AND log_date=?").params(logId, userId, Clock.today()).update() == 0)
            throw ApiException.notFound("Reading log from today");
    }

    public List<Map<String, Object>> leaderboard() {
        return db.sql("""
            SELECT u.full_name AS name, u.role, SUM(r.pages) AS pages FROM reading_logs r JOIN users u USING (user_id)
            WHERE r.log_date >= ? GROUP BY u.user_id, u.full_name, u.role ORDER BY pages DESC LIMIT 10""").param(Clock.today().minusDays(6)).query().listOfRows();
    }
}
