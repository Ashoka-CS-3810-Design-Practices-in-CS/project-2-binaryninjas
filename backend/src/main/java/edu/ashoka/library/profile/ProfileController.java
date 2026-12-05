package edu.ashoka.library.profile;

import edu.ashoka.library.security.Auth;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/users/me")
public class ProfileController {
    private final ProfileService svc;
    public ProfileController(ProfileService svc) { this.svc = svc; }

    public record InterestsReq(List<Long> subjectIds) {}

    @GetMapping("/profile")
    public Map<String, Object> profile() { return svc.profile(Auth.id()); }

    @GetMapping("/stats")
    public Map<String, Object> stats() { return svc.stats(Auth.id()); }

    @PutMapping("/interests")
    public ResponseEntity<Void> interests(@RequestBody InterestsReq r) { svc.setInterests(Auth.id(), r.subjectIds()); return ResponseEntity.noContent().build(); }

    @GetMapping("/wishlist")
    public List<Map<String, Object>> wishlist() { return svc.wishlist(Auth.id()); }

    @PutMapping("/wishlist/{bookId}")
    public ResponseEntity<Void> add(@PathVariable long bookId) { svc.addWish(Auth.id(), bookId); return ResponseEntity.noContent().build(); }

    @DeleteMapping("/wishlist/{bookId}")
    public ResponseEntity<Void> remove(@PathVariable long bookId) { svc.removeWish(Auth.id(), bookId); return ResponseEntity.noContent().build(); }
}
