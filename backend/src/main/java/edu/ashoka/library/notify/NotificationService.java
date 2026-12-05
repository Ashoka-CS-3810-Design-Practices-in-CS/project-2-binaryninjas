package edu.ashoka.library.notify;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/** In-app notifications. Inserted inside the caller's transaction (A5 §2.2), read by 60 s polling (N4). */
@Service
public class NotificationService {
    private final JdbcClient db;
    public NotificationService(JdbcClient db) { this.db = db; }

    public void notify(long userId, String type, String title, String message, String link) {
        db.sql("INSERT INTO notifications(user_id, type, title, message, link) VALUES (?,?,?,?,?)")
                .params(userId, type, title, message, link).update();
    }

    public List<Map<String, Object>> list(long userId, boolean unreadOnly, int limit) {
        return db.sql("SELECT notification_id AS id, type, title, message, link, is_read AS isRead, created_at AS createdAt " +
                        "FROM notifications WHERE user_id=? " + (unreadOnly ? "AND is_read=0 " : "") +
                        "ORDER BY created_at DESC, notification_id DESC LIMIT ?")
                .params(userId, limit).query().listOfRows();
    }

    public int unread(long userId) {
        return db.sql("SELECT COUNT(*) FROM notifications WHERE user_id=? AND is_read=0").param(userId).query(Integer.class).single();
    }

    public boolean markRead(long userId, long id) {
        return db.sql("UPDATE notifications SET is_read=1 WHERE notification_id=? AND user_id=?").params(id, userId).update() > 0;
    }

    public void markAllRead(long userId) {
        db.sql("UPDATE notifications SET is_read=1 WHERE user_id=? AND is_read=0").param(userId).update();
    }
}
