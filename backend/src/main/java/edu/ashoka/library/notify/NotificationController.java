package edu.ashoka.library.notify;

import edu.ashoka.library.common.ApiException;
import edu.ashoka.library.security.Auth;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api")
public class NotificationController {
    private final NotificationService svc;
    public NotificationController(NotificationService svc) { this.svc = svc; }

    @GetMapping("/users/me/notifications")
    public Map<String, Object> mine(@RequestParam(defaultValue = "false") boolean unreadOnly, @RequestParam(defaultValue = "50") int limit) {
        long u = Auth.id();
        return Map.of("items", svc.list(u, unreadOnly, Math.min(limit, 200)), "unread", svc.unread(u));
    }

    @PostMapping("/notifications/{id}/read")
    public ResponseEntity<Void> read(@PathVariable long id) {
        if (!svc.markRead(Auth.id(), id)) throw ApiException.notFound("Notification");
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/notifications/read-all")
    public ResponseEntity<Void> readAll() { svc.markAllRead(Auth.id()); return ResponseEntity.noContent().build(); }
}
