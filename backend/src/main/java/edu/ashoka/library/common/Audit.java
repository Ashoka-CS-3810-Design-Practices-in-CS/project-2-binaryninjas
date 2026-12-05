package edu.ashoka.library.common;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
public class Audit {
    private final JdbcClient db;
    public Audit(JdbcClient db) { this.db = db; }
    public void log(Long userId, String action, String detail) {
        db.sql("INSERT INTO audit_log(user_id, action, detail) VALUES (?,?,?)").params(userId, action,
                detail == null ? null : detail.substring(0, Math.min(detail.length(), 1000))).update();
    }
}
