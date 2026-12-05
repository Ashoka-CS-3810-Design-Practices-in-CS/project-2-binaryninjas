package edu.ashoka.library.lists;

import edu.ashoka.library.security.Auth;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class ListController {
    private final ListService svc;
    public ListController(ListService svc) { this.svc = svc; }

    public record EntryReq(String note) {}
    public record MemberReq(String who, String role) {}
    public record RoleReq(String role) {}

    @GetMapping("/lists")
    public List<Map<String, Object>> mine() { return svc.mine(Auth.id()); }

    @GetMapping("/lists/discover")
    public List<Map<String, Object>> discover(@RequestParam(required = false) String q, @RequestParam(defaultValue = "recent") String sort) { return svc.discover(q, sort); }

    @GetMapping("/lists/editable")
    public List<Map<String, Object>> editable(@RequestParam(required = false) Long bookId) { return svc.editable(Auth.id(), bookId); }

    @PostMapping("/lists")
    public Map<String, Object> create(@RequestBody ListService.ListReq r) { return svc.create(r, Auth.id()); }

    @GetMapping("/lists/{id}")
    public Map<String, Object> get(@PathVariable long id) { return svc.get(id, Auth.id()); }

    @PutMapping("/lists/{id}")
    public ResponseEntity<Void> update(@PathVariable long id, @RequestBody ListService.ListReq r) { svc.update(id, r, Auth.id()); return ResponseEntity.noContent().build(); }

    @DeleteMapping("/lists/{id}")
    public ResponseEntity<Void> delete(@PathVariable long id) { svc.delete(id, Auth.id()); return ResponseEntity.noContent().build(); }

    @PutMapping("/lists/{id}/entries/{bookId}")
    public ResponseEntity<Void> addEntry(@PathVariable long id, @PathVariable long bookId, @RequestBody(required = false) EntryReq r) {
        svc.addEntry(id, bookId, r == null ? null : r.note(), Auth.id());
        return ResponseEntity.noContent().build();
    }

    @PatchMapping("/lists/{id}/entries/{bookId}")
    public ResponseEntity<Void> noteEntry(@PathVariable long id, @PathVariable long bookId, @RequestBody EntryReq r) {
        svc.updateEntryNote(id, bookId, r.note(), Auth.id());
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/lists/{id}/entries/{bookId}")
    public ResponseEntity<Void> removeEntry(@PathVariable long id, @PathVariable long bookId) { svc.removeEntry(id, bookId, Auth.id()); return ResponseEntity.noContent().build(); }

    @PostMapping("/lists/{id}/members")
    public Map<String, Object> addMember(@PathVariable long id, @RequestBody MemberReq r) { return svc.addMember(id, r.who(), r.role(), Auth.id()); }

    @PutMapping("/lists/{id}/members/{userId}")
    public ResponseEntity<Void> changeMember(@PathVariable long id, @PathVariable long userId, @RequestBody RoleReq r) {
        svc.changeMember(id, userId, r.role(), Auth.id());
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/lists/{id}/members/{userId}")
    public ResponseEntity<Void> removeMember(@PathVariable long id, @PathVariable long userId) { svc.removeMember(id, userId, Auth.id()); return ResponseEntity.noContent().build(); }

    @GetMapping("/courses/mine")
    public List<Map<String, Object>> courses() { return svc.myCourses(Auth.id()); }

    @GetMapping("/people")
    public List<Map<String, Object>> people(@RequestParam String q) { return svc.peopleSearch(q, Auth.id()); }
}
