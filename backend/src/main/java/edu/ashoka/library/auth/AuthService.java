package edu.ashoka.library.auth;

import edu.ashoka.library.common.ApiException;
import edu.ashoka.library.common.Audit;
import edu.ashoka.library.common.Clock;
import edu.ashoka.library.security.JwtService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class AuthService {
    private final JdbcClient db;
    private final PasswordEncoder encoder;
    private final JwtService jwt;
    private final Audit audit;
    private final long refreshDays;
    private final SecureRandom random = new SecureRandom();
    /** Simple login rate limit (NFR3): max 10 failed attempts per email per 15 minutes. */
    private final Map<String, Deque<Long>> failures = new ConcurrentHashMap<>();

    public AuthService(JdbcClient db, PasswordEncoder encoder, JwtService jwt, Audit audit, @Value("${app.jwt.refresh-days}") long refreshDays) {
        this.db = db; this.encoder = encoder; this.jwt = jwt; this.audit = audit; this.refreshDays = refreshDays;
    }

    public record UserView(long id, String email, String fullName, String role, String status, String memberCode, String department, int dailyPageGoal) {}

    public UserView loadUser(long id) {
        return db.sql("SELECT user_id, email, full_name, role, status, member_code, department, daily_page_goal FROM users WHERE user_id=?")
                .param(id).query((rs, i) -> new UserView(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getString(5), rs.getString(6), rs.getString(7), rs.getInt(8))).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Please sign in again."));
    }

    @Transactional
    public Map<String, Object> login(String email, String password) {
        String key = email == null ? "" : email.trim().toLowerCase();
        Deque<Long> f = failures.computeIfAbsent(key, k -> new ArrayDeque<>());
        long now = System.currentTimeMillis();
        synchronized (f) {
            while (!f.isEmpty() && now - f.peekFirst() > 15 * 60_000) f.pollFirst();
            if (f.size() >= 10) throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED", "Too many attempts. Please wait a few minutes and try again.");
        }
        var row = db.sql("SELECT user_id, password_hash FROM users WHERE email=?").param(key)
                .query((rs, i) -> new Object[]{rs.getLong(1), rs.getString(2)}).optional();
        if (row.isEmpty() || !encoder.matches(password == null ? "" : password, (String) row.get()[1])) {
            synchronized (f) { f.addLast(now); }
            // ER6: never reveal whether the email or the password was wrong
            throw new ApiException(HttpStatus.UNAUTHORIZED, "BAD_CREDENTIALS", "Wrong email or password.");
        }
        failures.remove(key);
        long userId = (Long) row.get()[0];
        audit.log(userId, "LOGIN", null);
        return tokens(loadUser(userId));
    }

    @Transactional
    public Map<String, Object> refresh(String refreshToken) {
        if (refreshToken == null) throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_REFRESH", "Session expired. Please sign in again.");
        String hash = sha256(refreshToken);
        var row = db.sql("SELECT token_id, user_id FROM refresh_tokens WHERE token_hash=? AND revoked=0 AND expires_at > ? FOR UPDATE")
                .params(hash, Clock.now()).query((rs, i) -> new long[]{rs.getLong(1), rs.getLong(2)}).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_REFRESH", "Session expired. Please sign in again."));
        db.sql("UPDATE refresh_tokens SET revoked=1 WHERE token_id=?").param(row[0]).update(); // rotation
        return tokens(loadUser(row[1]));
    }

    @Transactional
    public void logout(String refreshToken) {
        if (refreshToken != null) db.sql("UPDATE refresh_tokens SET revoked=1 WHERE token_hash=?").param(sha256(refreshToken)).update();
    }

    private Map<String, Object> tokens(UserView u) {
        byte[] b = new byte[32];
        random.nextBytes(b);
        String refresh = Base64.getUrlEncoder().withoutPadding().encodeToString(b);
        db.sql("INSERT INTO refresh_tokens(user_id, token_hash, expires_at) VALUES (?,?,?)")
                .params(u.id(), sha256(refresh), Clock.now().plusDays(refreshDays)).update();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("accessToken", jwt.issueAccess(u.id(), u.email(), u.role()));
        m.put("refreshToken", refresh);
        m.put("expiresIn", jwt.accessSeconds());
        m.put("user", u);
        return m;
    }

    static String sha256(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(d);
        } catch (Exception e) { throw new IllegalStateException(e); }
    }
}
