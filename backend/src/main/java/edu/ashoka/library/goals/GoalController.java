package edu.ashoka.library.goals;

import edu.ashoka.library.security.Auth;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/users/me/reading-goal")
public class GoalController {
    private final GoalService svc;
    public GoalController(GoalService svc) { this.svc = svc; }

    public record GoalReq(int pages) {}
    public record LogReq(int pages, Long bookId) {}

    @GetMapping
    public Map<String, Object> status() { return svc.status(Auth.id()); }

    @PutMapping
    public ResponseEntity<Void> set(@RequestBody GoalReq r) { svc.setGoal(Auth.id(), r.pages()); return ResponseEntity.noContent().build(); }

    @PostMapping("/logs")
    public Map<String, Object> log(@RequestBody LogReq r) { return svc.log(Auth.id(), r.pages(), r.bookId()); }

    @DeleteMapping("/logs/{id}")
    public ResponseEntity<Void> delete(@PathVariable long id) { svc.deleteLog(Auth.id(), id); return ResponseEntity.noContent().build(); }

    @GetMapping("/leaderboard")
    public List<Map<String, Object>> leaderboard() { return svc.leaderboard(); }
}
