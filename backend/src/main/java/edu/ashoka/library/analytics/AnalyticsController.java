package edu.ashoka.library.analytics;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/analytics")
public class AnalyticsController {
    private final AnalyticsService svc;
    private final SummaryJob job;
    public AnalyticsController(AnalyticsService svc, SummaryJob job) { this.svc = svc; this.job = job; }

    private static int days(String window) {
        String w = window.toLowerCase().replace("d", "");
        int d = Integer.parseInt(w);
        return d <= 7 ? 7 : d <= 30 ? 30 : 90;
    }

    /** Popular books are visible to every signed-in member (used for cold-start discovery). */
    @GetMapping("/popular")
    public List<Map<String, Object>> popular(@RequestParam(defaultValue = "30d") String window, @RequestParam(defaultValue = "10") int limit) {
        return svc.popular(days(window), Math.min(limit, 50));
    }

    @PreAuthorize("hasRole('LIBRARIAN')")
    @GetMapping("/summary")
    public Map<String, Object> summary() { return svc.summary(); }

    @PreAuthorize("hasRole('LIBRARIAN')")
    @GetMapping("/curated")
    public List<Map<String, Object>> curated(@RequestParam(defaultValue = "90d") String window, @RequestParam(defaultValue = "10") int limit) {
        return svc.curated(days(window), Math.min(limit, 50));
    }

    @PreAuthorize("hasRole('LIBRARIAN')")
    @GetMapping("/trends")
    public Map<String, Object> trends(@RequestParam(defaultValue = "12") int weeks) { return svc.trends(Math.max(4, Math.min(weeks, 52))); }

    @PreAuthorize("hasRole('LIBRARIAN')")
    @PostMapping("/refresh")
    public Map<String, Object> refresh() { return job.run(); }
}
