package edu.ashoka.library.holds;

import edu.ashoka.library.security.Auth;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class HoldController {
    private final HoldService holds;
    public HoldController(HoldService holds) { this.holds = holds; }

    @GetMapping("/editions/{id}/hold-preview")
    public Map<String, Object> preview(@PathVariable long id) { return holds.preview(id, Auth.id()); }

    @PostMapping("/editions/{id}/holds")
    public Map<String, Object> place(@PathVariable long id) { return holds.place(Auth.id(), id); }

    @DeleteMapping("/holds/{id}")
    public ResponseEntity<Void> cancel(@PathVariable long id) {
        holds.cancel(id, Auth.id(), Auth.user().isLibrarian());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/users/me/holds")
    public List<Map<String, Object>> mine(@RequestParam(defaultValue = "true") boolean activeOnly) { return holds.mine(Auth.id(), activeOnly); }

    @PreAuthorize("hasRole('LIBRARIAN')")
    @GetMapping("/holds/ready")
    public List<Map<String, Object>> ready() { return holds.readyShelf(); }

    @PreAuthorize("hasRole('LIBRARIAN')")
    @GetMapping("/editions/{id}/queue")
    public List<Map<String, Object>> queue(@PathVariable long id) { return holds.queue(id); }

    @PreAuthorize("hasRole('LIBRARIAN')")
    @PostMapping("/holds/expire-now")
    public Map<String, Object> expireNow() { return Map.of("expired", holds.expireDue()); }
}
