package edu.ashoka.library.media;

import edu.ashoka.library.common.ApiException;
import edu.ashoka.library.common.Audit;
import edu.ashoka.library.common.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;

/**
 * Cover upload flow (A5 §5.6): validate (<= 2 MB, JPEG/PNG/WebP by magic bytes) -> asset row PENDING ->
 * store object -> one transaction marks ACTIVE and links the book (old cover becomes ORPHANED) ->
 * a clean-up job deletes orphaned / stale pending objects. Readers get 15-minute HMAC-signed URLs.
 */
@Service
public class MediaService {
    private static final Logger log = LoggerFactory.getLogger(MediaService.class);
    public static final long MAX_BYTES = 2L * 1024 * 1024; // N3
    private final JdbcClient db;
    private final ObjectStorage storage;
    private final TransactionTemplate tx;
    private final Audit audit;
    private final byte[] secret;
    private final long ttlSeconds;

    public MediaService(JdbcClient db, ObjectStorage storage, TransactionTemplate tx, Audit audit,
                        @Value("${app.jwt.secret}") String secret, @Value("${app.storage.signed-url-minutes}") long minutes) {
        this.db = db; this.storage = storage; this.tx = tx; this.audit = audit;
        this.secret = (secret + ":assets").getBytes(StandardCharsets.UTF_8);
        this.ttlSeconds = minutes * 60;
    }

    public Map<String, Object> uploadCover(long bookId, MultipartFile file, long librarianId) {
        if (db.sql("SELECT COUNT(*) FROM books WHERE book_id=?").param(bookId).query(Integer.class).single() == 0) throw ApiException.notFound("Book");
        if (file == null || file.isEmpty()) throw ApiException.badRequest("Choose an image to upload.", "file");
        if (file.getSize() > MAX_BYTES) throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "FILE_TOO_LARGE", "Cover images must be 2 MB or smaller.", "file");
        byte[] data;
        try { data = file.getBytes(); } catch (Exception e) { throw ApiException.badRequest("Could not read the uploaded file.", "file"); }
        String type = sniff(data);
        if (type == null) throw new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_TYPE", "Only JPEG, PNG and WebP images are accepted.", "file");
        String ext = switch (type) { case "image/png" -> "png"; case "image/webp" -> "webp"; default -> "jpg"; };
        String key = "covers/" + bookId + "/" + UUID.randomUUID() + "." + ext;

        GeneratedKeyHolder kh = new GeneratedKeyHolder();
        db.sql("INSERT INTO upload_assets(storage_key, content_type, size_bytes, purpose, status, created_by) VALUES (?,?,?,'BOOK_COVER','PENDING',?)")
                .params(key, type, data.length, librarianId).update(kh);
        long assetId = kh.getKey().longValue();
        try {
            storage.put(key, data, type);
        } catch (Exception e) {
            db.sql("UPDATE upload_assets SET status='ORPHANED' WHERE asset_id=?").param(assetId).update();
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "STORAGE_ERROR", "The image could not be stored. Please try again.");
        }
        tx.executeWithoutResult(s -> {
            Long old = db.sql("SELECT cover_asset_id FROM books WHERE book_id=? FOR UPDATE").param(bookId).query(Long.class).optional().orElse(null);
            db.sql("UPDATE upload_assets SET status='ACTIVE' WHERE asset_id=?").param(assetId).update();
            db.sql("UPDATE books SET cover_asset_id=? WHERE book_id=?").params(assetId, bookId).update();
            if (old != null) db.sql("UPDATE upload_assets SET status='ORPHANED' WHERE asset_id=?").param(old).update();
        });
        audit.log(librarianId, "COVER_UPLOAD", "book " + bookId + " asset " + assetId);
        return Map.of("assetId", assetId, "status", "ACTIVE", "url", urlFor(assetId));
    }

    @org.springframework.transaction.annotation.Transactional
    public void removeCover(long bookId) {
        Long old = db.sql("SELECT cover_asset_id FROM books WHERE book_id=? FOR UPDATE").param(bookId).query(Long.class).optional().orElse(null);
        db.sql("UPDATE books SET cover_asset_id=NULL WHERE book_id=?").param(bookId).update();
        if (old != null) db.sql("UPDATE upload_assets SET status='ORPHANED' WHERE asset_id=?").param(old).update();
    }

    /** JPEG FF D8 FF, PNG 89 50 4E 47, WebP "RIFF....WEBP". */
    static String sniff(byte[] d) {
        if (d.length > 3 && (d[0] & 0xFF) == 0xFF && (d[1] & 0xFF) == 0xD8 && (d[2] & 0xFF) == 0xFF) return "image/jpeg";
        if (d.length > 8 && (d[0] & 0xFF) == 0x89 && d[1] == 'P' && d[2] == 'N' && d[3] == 'G') return "image/png";
        if (d.length > 12 && d[0] == 'R' && d[1] == 'I' && d[2] == 'F' && d[3] == 'F' && d[8] == 'W' && d[9] == 'E' && d[10] == 'B' && d[11] == 'P') return "image/webp";
        return null;
    }

    /** Signed URL valid for at least 15 minutes; expiry is rounded to a window so URLs are cache-friendly. */
    public String urlFor(Number assetId) {
        if (assetId == null) return null;
        long now = Instant.now().getEpochSecond();
        long exp = (now / ttlSeconds + 2) * ttlSeconds;
        return "/api/assets/" + assetId.longValue() + "/content?exp=" + exp + "&sig=" + sign(assetId.longValue(), exp);
    }

    private String sign(long id, long exp) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(mac.doFinal((id + ":" + exp).getBytes(StandardCharsets.UTF_8))).substring(0, 22);
        } catch (Exception e) { throw new IllegalStateException(e); }
    }

    public record Content(byte[] data, String contentType) {}

    public Content content(long assetId, long exp, String sig) {
        if (exp < Instant.now().getEpochSecond() || sig == null || !sign(assetId, exp).equals(sig))
            throw new ApiException(HttpStatus.FORBIDDEN, "LINK_EXPIRED", "This image link has expired.");
        var row = db.sql("SELECT storage_key, content_type FROM upload_assets WHERE asset_id=? AND status='ACTIVE'").param(assetId)
                .query((rs, i) -> new String[]{rs.getString(1), rs.getString(2)}).optional().orElseThrow(() -> ApiException.notFound("Image"));
        try { return new Content(storage.get(row[0]), row[1]); }
        catch (Exception e) { throw ApiException.notFound("Image"); }
    }

    /** Orphan clean-up: removes objects of ORPHANED assets and PENDING ones older than an hour (A5 R5). */
    public int cleanup() {
        List<Map<String, Object>> rows = db.sql("SELECT asset_id, storage_key FROM upload_assets WHERE status='ORPHANED' OR (status='PENDING' AND created_at < ?)")
                .param(Clock.now().minusHours(1)).query().listOfRows();
        int n = 0;
        for (Map<String, Object> r : rows) {
            try { storage.delete((String) r.get("storage_key")); } catch (Exception e) { log.warn("Could not delete {}", r.get("storage_key")); continue; }
            db.sql("UPDATE upload_assets SET status='ORPHANED' WHERE asset_id=?").param(r.get("asset_id")).update();
            n++;
        }
        return n;
    }
}
