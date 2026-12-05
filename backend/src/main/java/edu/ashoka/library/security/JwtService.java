package edu.ashoka.library.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;

@Service
public class JwtService {
    private final SecretKey key;
    private final long accessMinutes;

    public JwtService(@Value("${app.jwt.secret}") String secret, @Value("${app.jwt.access-minutes}") long accessMinutes) {
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.accessMinutes = accessMinutes;
    }

    public String issueAccess(long userId, String email, String role) {
        long now = System.currentTimeMillis();
        return Jwts.builder().subject(Long.toString(userId)).claim("email", email).claim("role", role)
                .issuedAt(new Date(now)).expiration(new Date(now + accessMinutes * 60_000)).signWith(key).compact();
    }

    public long accessSeconds() { return accessMinutes * 60; }

    public CurrentUser parse(String token) {
        Claims c = Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
        return new CurrentUser(Long.parseLong(c.getSubject()), c.get("email", String.class), c.get("role", String.class));
    }
}
