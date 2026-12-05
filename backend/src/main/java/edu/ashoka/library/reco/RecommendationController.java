package edu.ashoka.library.reco;

import edu.ashoka.library.security.Auth;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/users/me")
public class RecommendationController {
    private final RecommendationService svc;
    public RecommendationController(RecommendationService svc) { this.svc = svc; }

    @GetMapping("/recommendations")
    public Map<String, Object> mine(@RequestParam(defaultValue = "false") boolean refresh) {
        if (refresh) svc.evict(Auth.id());
        return svc.forUser(Auth.id());
    }
}
