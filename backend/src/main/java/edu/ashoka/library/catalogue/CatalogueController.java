package edu.ashoka.library.catalogue;

import edu.ashoka.library.security.Auth;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class CatalogueController {
    private final CatalogueService svc;
    public CatalogueController(CatalogueService svc) { this.svc = svc; }

    @GetMapping("/books")
    public Map<String, Object> search(@RequestParam(required = false) String q,
                                      @RequestParam(required = false) Long subject,
                                      @RequestParam(required = false) Long author,
                                      @RequestParam(required = false) Integer yearFrom,
                                      @RequestParam(required = false) Integer yearTo,
                                      @RequestParam(defaultValue = "false") boolean available,
                                      @RequestParam(defaultValue = "title") String sort,
                                      @RequestParam(required = false) String cursor,
                                      @RequestParam(defaultValue = "1") int page) {
        return svc.search(new CatalogueService.SearchQuery(q, subject, author, yearFrom, yearTo, available, sort, cursor, page));
    }

    @GetMapping("/books/{id}")
    public Map<String, Object> details(@PathVariable long id) { return svc.details(id, Auth.id()); }

    @GetMapping("/books/recent")
    public List<Map<String, Object>> recent(@RequestParam(defaultValue = "8") int limit) { return svc.recentAdditions(Math.min(limit, 40)); }

    @GetMapping("/authors/{id}")
    public Map<String, Object> author(@PathVariable long id) { return svc.author(id); }

    @GetMapping("/subjects")
    public List<Map<String, Object>> subjects() { return svc.subjects(); }

    @GetMapping("/subjects/{id}")
    public Map<String, Object> subject(@PathVariable long id) { return svc.subject(id); }

    // ---------------- librarian only ----------------
    @PreAuthorize("hasRole('LIBRARIAN')")
    @GetMapping("/books/check-duplicate")
    public Map<String, Object> dup(@RequestParam(required = false) String isbn, @RequestParam(required = false) String title, @RequestParam(required = false) String author) {
        return svc.duplicateCheck(isbn, title, author);
    }

    @PreAuthorize("hasRole('LIBRARIAN')")
    @PostMapping("/books")
    public Map<String, Object> create(@RequestBody CatalogueService.BookReq r) { return svc.create(r, Auth.id()); }

    @PreAuthorize("hasRole('LIBRARIAN')")
    @PutMapping("/books/{id}")
    public ResponseEntity<Void> update(@PathVariable long id, @RequestBody CatalogueService.BookReq r) { svc.update(id, r, Auth.id()); return ResponseEntity.noContent().build(); }

    @PreAuthorize("hasRole('LIBRARIAN')")
    @PostMapping("/books/{id}/withdraw")
    public ResponseEntity<Void> withdrawBook(@PathVariable long id) { svc.withdrawBook(id, Auth.id()); return ResponseEntity.noContent().build(); }

    @PreAuthorize("hasRole('LIBRARIAN')")
    @PostMapping("/books/{id}/restore")
    public ResponseEntity<Void> restoreBook(@PathVariable long id) { svc.restoreBook(id); return ResponseEntity.noContent().build(); }

    @PreAuthorize("hasRole('LIBRARIAN')")
    @PostMapping("/books/{id}/editions")
    public Map<String, Object> addEdition(@PathVariable long id, @RequestBody CatalogueService.EditionReq r) { return svc.addEdition(id, r, Auth.id()); }

    @PreAuthorize("hasRole('LIBRARIAN')")
    @PutMapping("/editions/{id}")
    public ResponseEntity<Void> updateEdition(@PathVariable long id, @RequestBody CatalogueService.EditionReq r) { svc.updateEdition(id, r); return ResponseEntity.noContent().build(); }

    @PreAuthorize("hasRole('LIBRARIAN')")
    @PostMapping("/editions/{id}/copies")
    public Map<String, Object> addCopy(@PathVariable long id, @RequestBody CatalogueService.CopyReq r) { return svc.addCopy(id, r); }

    public record WithdrawReq(String reason) {}

    @PreAuthorize("hasRole('LIBRARIAN')")
    @PatchMapping("/copies/{id}/withdraw")
    public ResponseEntity<Void> withdraw(@PathVariable long id, @RequestBody(required = false) WithdrawReq r) {
        svc.withdrawCopy(id, Auth.id(), r == null ? null : r.reason());
        return ResponseEntity.noContent().build();
    }

    public record SubjectReq(String name) {}

    @PreAuthorize("hasRole('LIBRARIAN')")
    @PostMapping("/subjects")
    public Map<String, Object> createSubject(@RequestBody SubjectReq r) { return svc.createSubject(r.name()); }
}
