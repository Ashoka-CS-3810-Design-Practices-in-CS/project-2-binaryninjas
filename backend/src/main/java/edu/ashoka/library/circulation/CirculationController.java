package edu.ashoka.library.circulation;

import edu.ashoka.library.security.Auth;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class CirculationController {
    private final CirculationService svc;
    public CirculationController(CirculationService svc) { this.svc = svc; }

    public record IssueReq(String barcode, String borrowerId) {}
    public record ReturnReq(String barcode, boolean damaged) {}
    public record StatusReq(String status) {}

    @PreAuthorize("hasRole('LIBRARIAN')")
    @PostMapping("/loans")
    public Map<String, Object> issue(@RequestBody IssueReq r) { return svc.issue(r.barcode(), r.borrowerId(), Auth.id()); }

    @PreAuthorize("hasRole('LIBRARIAN')")
    @PostMapping("/loans/return")
    public Map<String, Object> ret(@RequestBody ReturnReq r) { return svc.returnCopy(r.barcode(), r.damaged(), Auth.id()); }

    @GetMapping("/users/me/loans")
    public List<Map<String, Object>> mine(@RequestParam(defaultValue = "ALL") String status) { return svc.userLoans(Auth.id(), status); }

    @GetMapping("/users/me/fines")
    public List<Map<String, Object>> myFines() { return svc.fines(Auth.id()); }

    @PreAuthorize("hasRole('LIBRARIAN')")
    @GetMapping("/loans/overdue")
    public List<Map<String, Object>> overdue(@RequestParam(required = false) String q) { return svc.activeLoans(q, true); }

    @PreAuthorize("hasRole('LIBRARIAN')")
    @GetMapping("/loans/active")
    public List<Map<String, Object>> active(@RequestParam(required = false) String q) { return svc.activeLoans(q, false); }

    @PreAuthorize("hasRole('LIBRARIAN')")
    @GetMapping("/fines")
    public List<Map<String, Object>> fines() { return svc.fines(null); }

    @PreAuthorize("hasRole('LIBRARIAN')")
    @PostMapping("/fines/{id}/settle")
    public ResponseEntity<Void> settle(@PathVariable long id, @RequestBody StatusReq r) { svc.settleFine(id, r.status(), Auth.id()); return ResponseEntity.noContent().build(); }

    @PreAuthorize("hasRole('LIBRARIAN')")
    @GetMapping("/users")
    public List<Map<String, Object>> users(@RequestParam(required = false) String q) { return svc.searchUsers(q); }

    @PreAuthorize("hasRole('LIBRARIAN')")
    @GetMapping("/users/lookup")
    public Map<String, Object> lookup(@RequestParam String ref) {
        Map<String, Object> u = svc.findBorrower(ref);
        return svc.borrowerSummary(((Number) u.get("id")).longValue());
    }

    @PreAuthorize("hasRole('LIBRARIAN')")
    @PatchMapping("/users/{id}/status")
    public ResponseEntity<Void> status(@PathVariable long id, @RequestBody StatusReq r) { svc.setUserStatus(id, r.status(), Auth.id()); return ResponseEntity.noContent().build(); }

    @GetMapping("/policies")
    public List<CirculationService.Policy> policies() { return svc.policies(); }

    @PreAuthorize("hasRole('LIBRARIAN')")
    @PutMapping("/policies/{role}")
    public ResponseEntity<Void> updatePolicy(@PathVariable String role, @RequestBody CirculationService.Policy p) {
        svc.updatePolicy(new CirculationService.Policy(role, p.loanDays(), p.maxLoans(), p.finePerDay(), p.maxFine()), Auth.id());
        return ResponseEntity.noContent().build();
    }
}
