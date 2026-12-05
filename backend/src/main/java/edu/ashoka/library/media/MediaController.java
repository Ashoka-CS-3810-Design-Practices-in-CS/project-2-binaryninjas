package edu.ashoka.library.media;

import edu.ashoka.library.security.Auth;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.time.Duration;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class MediaController {
    private final MediaService media;
    public MediaController(MediaService media) { this.media = media; }

    @PreAuthorize("hasRole('LIBRARIAN')")
    @PostMapping(value = "/books/{id}/cover", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> upload(@PathVariable long id, @RequestParam("file") MultipartFile file) {
        return media.uploadCover(id, file, Auth.id());
    }

    @PreAuthorize("hasRole('LIBRARIAN')")
    @DeleteMapping("/books/{id}/cover")
    public ResponseEntity<Void> remove(@PathVariable long id) { media.removeCover(id); return ResponseEntity.noContent().build(); }

    @GetMapping("/assets/{id}/url")
    public Map<String, String> url(@PathVariable long id) { return Map.of("url", media.urlFor(id)); }

    @GetMapping("/assets/{id}/content")
    public ResponseEntity<byte[]> content(@PathVariable long id, @RequestParam long exp, @RequestParam String sig) {
        var c = media.content(id, exp, sig);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(c.contentType()))
                .cacheControl(CacheControl.maxAge(Duration.ofMinutes(10)).cachePrivate()).body(c.data());
    }
}
