package edu.ashoka.library.catalogue;

import edu.ashoka.library.common.ApiException;
import edu.ashoka.library.common.Audit;
import edu.ashoka.library.common.Clock;
import edu.ashoka.library.core.CopyStateMachine;
import edu.ashoka.library.core.CopyStatus;
import edu.ashoka.library.core.IsbnValidator;
import edu.ashoka.library.media.MediaService;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class CatalogueService {
    public static final int PAGE_SIZE = 20;          // N5
    private static final int RELEVANCE_CAP = 200;    // A5 §5.2
    private static final Set<String> STOPWORDS = Set.of("a", "about", "an", "are", "as", "at", "be", "by", "com", "de", "en", "for",
            "from", "how", "i", "in", "is", "it", "la", "of", "on", "or", "that", "the", "this", "to", "was", "what", "when", "where",
            "who", "will", "with", "und", "www", "and");

    private final JdbcClient db;
    private final NamedParameterJdbcTemplate named;
    private final MediaService media;
    private final Audit audit;

    public CatalogueService(JdbcClient db, NamedParameterJdbcTemplate named, MediaService media, Audit audit) {
        this.db = db; this.named = named; this.media = media; this.audit = audit;
    }

    // ------------------------------------------------------------------ search
    public record SearchQuery(String q, Long subjectId, Long authorId, Integer yearFrom, Integer yearTo, boolean availableOnly,
                              String sort, String cursor, int page) {}

    public Map<String, Object> search(SearchQuery sq) {
        if (sq.yearFrom() != null && sq.yearTo() != null && sq.yearFrom() > sq.yearTo())
            throw ApiException.badRequest("'Year from' must not be after 'Year to'.", "yearFrom");
        String q = sq.q() == null ? "" : sq.q().trim();
        MapSqlParameterSource p = new MapSqlParameterSource();
        StringBuilder where = new StringBuilder(" WHERE b.status='ACTIVE' ");
        String scoreJoin = "";
        boolean hasText = !q.isEmpty();
        if (hasText) {
            String bool = booleanQuery(q);
            List<String> parts = new ArrayList<>();
            if (bool != null) {
                p.addValue("ft", bool);
                parts.add("SELECT book_id, MATCH(title) AGAINST (:ft IN BOOLEAN MODE) * 3 AS s FROM books WHERE MATCH(title) AGAINST (:ft IN BOOLEAN MODE)");
                parts.add("SELECT ba.book_id, MATCH(a.name) AGAINST (:ft IN BOOLEAN MODE) * 2 FROM book_authors ba JOIN authors a USING (author_id) WHERE MATCH(a.name) AGAINST (:ft IN BOOLEAN MODE)");
                parts.add("SELECT bs.book_id, MATCH(s.name) AGAINST (:ft IN BOOLEAN MODE) FROM book_subjects bs JOIN subjects s USING (subject_id) WHERE MATCH(s.name) AGAINST (:ft IN BOOLEAN MODE)");
            }
            // R2 fallback: LIKE prefix on title for short tokens / stop-words
            p.addValue("likePrefix", q.replace("%", "") + "%");
            parts.add("SELECT book_id, 5 FROM books WHERE title LIKE :likePrefix");
            // ISBN and barcode lookups
            String digits = q.replaceAll("[^0-9Xx]", "");
            if (digits.length() >= 6 && digits.length() >= q.replaceAll("\\s|-", "").length() - 1) {
                String i13 = IsbnValidator.normalize(digits);
                p.addValue("isbn", i13 == null ? digits : i13);
                p.addValue("isbnLike", "%" + digits + "%");
                parts.add("SELECT book_id, 10 FROM editions WHERE isbn13 = :isbn OR REPLACE(isbn_raw,' ','') LIKE :isbnLike");
            }
            p.addValue("barcode", q);
            parts.add("SELECT e.book_id, 10 FROM book_copies c JOIN editions e USING (edition_id) WHERE c.barcode = :barcode");
            scoreJoin = " JOIN (SELECT book_id, SUM(s) AS rel FROM (" + String.join(" UNION ALL ", parts) + ") u GROUP BY book_id) m ON m.book_id = b.book_id ";
        }
        if (sq.subjectId() != null) {
            p.addValue("subject", sq.subjectId());
            where.append(" AND EXISTS (SELECT 1 FROM book_subjects x WHERE x.book_id=b.book_id AND x.subject_id=:subject) ");
        }
        if (sq.authorId() != null) {
            p.addValue("author", sq.authorId());
            where.append(" AND EXISTS (SELECT 1 FROM book_authors x WHERE x.book_id=b.book_id AND x.author_id=:author) ");
        }
        if (sq.yearFrom() != null || sq.yearTo() != null) {
            p.addValue("yFrom", sq.yearFrom() == null ? 0 : sq.yearFrom());
            p.addValue("yTo", sq.yearTo() == null ? 9999 : sq.yearTo());
            where.append(" AND EXISTS (SELECT 1 FROM editions e WHERE e.book_id=b.book_id AND e.publication_year BETWEEN :yFrom AND :yTo) ");
        }
        if (sq.availableOnly()) {
            where.append(" AND EXISTS (SELECT 1 FROM book_copies c JOIN editions e USING (edition_id) WHERE e.book_id=b.book_id AND c.status='AVAILABLE') ");
        }
        String base = " FROM books b " + scoreJoin + where;
        long total = Optional.ofNullable(named.queryForObject("SELECT COUNT(*)" + base, p, Long.class)).orElse(0L);

        boolean relevance = "relevance".equalsIgnoreCase(sq.sort()) && hasText;
        List<Long> ids;
        String nextCursor = null;
        Integer nextPage = null;
        if (relevance) {
            int page = Math.max(1, sq.page());
            int offset = (page - 1) * PAGE_SIZE;
            if (offset >= RELEVANCE_CAP) offset = RELEVANCE_CAP - PAGE_SIZE;
            p.addValue("off", offset);
            ids = named.queryForList("SELECT b.book_id" + base + " ORDER BY m.rel DESC, b.title, b.book_id LIMIT 21 OFFSET :off", p, Long.class);
            if (ids.size() > PAGE_SIZE && offset + PAGE_SIZE < RELEVANCE_CAP) nextPage = page + 1;
        } else {
            String keyset = "";
            boolean desc = "title_desc".equalsIgnoreCase(sq.sort());
            if (sq.cursor() != null && !sq.cursor().isBlank()) {
                String[] c = decodeCursor(sq.cursor());
                p.addValue("lastTitle", c[0]);
                p.addValue("lastId", Long.parseLong(c[1]));
                keyset = desc ? " AND (b.title < :lastTitle OR (b.title = :lastTitle AND b.book_id < :lastId)) "
                              : " AND (b.title > :lastTitle OR (b.title = :lastTitle AND b.book_id > :lastId)) ";
            }
            String order = desc ? " ORDER BY b.title DESC, b.book_id DESC" : " ORDER BY b.title, b.book_id";
            List<Map<String, Object>> rows = named.queryForList("SELECT b.book_id, b.title" + base + keyset + order + " LIMIT 21", p);
            ids = rows.stream().map(r -> ((Number) r.get("book_id")).longValue()).collect(Collectors.toList());
            if (rows.size() > PAGE_SIZE) {
                Map<String, Object> last = rows.get(PAGE_SIZE - 1);
                nextCursor = encodeCursor((String) last.get("title"), ((Number) last.get("book_id")).longValue());
            }
        }
        if (ids.size() > PAGE_SIZE) ids = ids.subList(0, PAGE_SIZE);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("items", cards(ids));
        out.put("total", total);
        out.put("pageSize", PAGE_SIZE);
        out.put("nextCursor", nextCursor);
        out.put("nextPage", nextPage);
        out.put("sort", relevance ? "relevance" : (sq.sort() == null ? "title" : sq.sort()));
        return out;
    }

    static String booleanQuery(String q) {
        List<String> terms = new ArrayList<>();
        for (String w : q.toLowerCase().split("[^\\p{L}\\p{N}]+")) {
            if (w.length() < 3 || STOPWORDS.contains(w)) continue;
            terms.add("+" + w + "*");
        }
        return terms.isEmpty() ? null : String.join(" ", terms);
    }

    private static String encodeCursor(String title, long id) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString((title + "\u0000" + id).getBytes(StandardCharsets.UTF_8));
    }

    private static String[] decodeCursor(String c) {
        try {
            String s = new String(Base64.getUrlDecoder().decode(c), StandardCharsets.UTF_8);
            int i = s.lastIndexOf('\u0000');
            return new String[]{s.substring(0, i), s.substring(i + 1)};
        } catch (Exception e) { throw ApiException.badRequest("Invalid page cursor", "cursor"); }
    }

    /** Book cards (title, authors, subjects, availability, cover) for a list of ids, preserving order. */
    public List<Map<String, Object>> cards(Collection<Long> ids) {
        if (ids.isEmpty()) return List.of();
        MapSqlParameterSource p = new MapSqlParameterSource("ids", ids);
        String sql = """
            SELECT b.book_id AS id, b.title, b.status, b.cover_asset_id AS coverAssetId,
              (SELECT GROUP_CONCAT(a.name ORDER BY ba.position SEPARATOR '; ') FROM book_authors ba JOIN authors a USING (author_id) WHERE ba.book_id=b.book_id) AS authors,
              (SELECT GROUP_CONCAT(s.name ORDER BY s.ddc_code SEPARATOR '; ') FROM book_subjects bs JOIN subjects s USING (subject_id) WHERE bs.book_id=b.book_id) AS subjects,
              (SELECT COUNT(*) FROM editions e WHERE e.book_id=b.book_id) AS editions,
              (SELECT COUNT(*) FROM book_copies c JOIN editions e USING (edition_id) WHERE e.book_id=b.book_id AND c.status<>'WITHDRAWN') AS totalCopies,
              (SELECT COUNT(*) FROM book_copies c JOIN editions e USING (edition_id) WHERE e.book_id=b.book_id AND c.status='AVAILABLE') AS availableCopies,
              (SELECT MIN(e.publication_year) FROM editions e WHERE e.book_id=b.book_id) AS yearMin,
              (SELECT MAX(e.publication_year) FROM editions e WHERE e.book_id=b.book_id) AS yearMax,
              (SELECT MIN(c.call_number) FROM book_copies c JOIN editions e USING (edition_id) WHERE e.book_id=b.book_id) AS callNumber
            FROM books b WHERE b.book_id IN (:ids)""";
        Map<Long, Map<String, Object>> byId = new HashMap<>();
        for (Map<String, Object> r : named.queryForList(sql, p)) {
            Map<String, Object> m = new LinkedHashMap<>(r);
            m.put("authors", split((String) r.get("authors")));
            m.put("subjects", split((String) r.get("subjects")));
            m.put("coverUrl", media.urlFor((Number) r.get("coverAssetId")));
            m.remove("coverAssetId");
            byId.put(((Number) r.get("id")).longValue(), m);
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (Long id : ids) if (byId.containsKey(id)) out.add(byId.get(id));
        return out;
    }

    private static List<String> split(String s) { return s == null ? List.of() : Arrays.asList(s.split("; ")); }

    // ------------------------------------------------------------------ details
    public Map<String, Object> details(long bookId, Long userId) {
        Map<String, Object> book = db.sql("SELECT book_id AS id, title, description, status, cover_asset_id, created_at AS createdAt FROM books WHERE book_id=?")
                .param(bookId).query().listOfRows().stream().findFirst().orElseThrow(() -> ApiException.notFound("Book"));
        Map<String, Object> out = new LinkedHashMap<>(book);
        out.put("coverUrl", media.urlFor((Number) book.get("cover_asset_id")));
        out.remove("cover_asset_id");
        out.put("authors", db.sql("SELECT a.author_id AS id, a.name FROM book_authors ba JOIN authors a USING (author_id) WHERE ba.book_id=? ORDER BY ba.position").param(bookId).query().listOfRows());
        out.put("subjects", db.sql("SELECT s.subject_id AS id, s.name, s.ddc_code AS ddcCode FROM book_subjects bs JOIN subjects s USING (subject_id) WHERE bs.book_id=? ORDER BY s.ddc_code").param(bookId).query().listOfRows());
        List<Map<String, Object>> editions = new ArrayList<>();
        for (Map<String, Object> e : db.sql("""
                SELECT edition_id AS id, isbn13, isbn_raw AS isbnRaw, edition_label AS editionLabel, publisher, publication_year AS publicationYear,
                  (SELECT COUNT(*) FROM holds h WHERE h.edition_id=e.edition_id AND h.status='WAITING') AS queueLength
                FROM editions e WHERE book_id=? ORDER BY publication_year DESC, edition_id""").param(bookId).query().listOfRows()) {
            Map<String, Object> em = new LinkedHashMap<>(e);
            long edId = ((Number) e.get("id")).longValue();
            List<Map<String, Object>> copies = db.sql("""
                SELECT c.copy_id AS id, c.barcode, c.call_number AS callNumber, c.accession_date AS accessionDate, c.shelf_location AS shelfLocation,
                       c.status, c.source, (SELECT l.due_at FROM loans l WHERE l.active_copy_id=c.copy_id) AS dueAt
                FROM book_copies c WHERE c.edition_id=? ORDER BY c.barcode""").param(edId).query().listOfRows();
            em.put("copies", copies);
            Map<String, Long> counts = new LinkedHashMap<>();
            for (String s : List.of("AVAILABLE", "ON_LOAN", "RESERVED", "WITHDRAWN"))
                counts.put(s, copies.stream().filter(c -> s.equals(c.get("status"))).count());
            em.put("counts", counts);
            if (userId != null) {
                em.put("myHold", db.sql("""
                    SELECT h.hold_id AS id, h.status, h.seq_no AS seqNo, h.expires_at AS expiresAt,
                      (SELECT COUNT(*) FROM holds w WHERE w.edition_id=h.edition_id AND w.status='WAITING' AND w.seq_no < h.seq_no) + 1 AS position
                    FROM holds h WHERE h.edition_id=? AND h.user_id=? AND h.status IN ('WAITING','READY')""").params(edId, userId).query().listOfRows().stream().findFirst().orElse(null));
                em.put("myLoan", db.sql("SELECT l.loan_id AS id, l.due_at AS dueAt FROM loans l JOIN book_copies c USING (copy_id) WHERE c.edition_id=? AND l.user_id=? AND l.status='ACTIVE' LIMIT 1")
                        .params(edId, userId).query().listOfRows().stream().findFirst().orElse(null));
            }
            editions.add(em);
        }
        out.put("editions", editions);
        if (userId != null) {
            out.put("inWishlist", db.sql("SELECT COUNT(*) FROM wishlist_entries WHERE user_id=? AND book_id=?").params(userId, bookId).query(Integer.class).single() > 0);
        }
        out.put("publicLists", db.sql("""
            SELECT l.list_id AS id, l.title, u.full_name AS ownerName FROM list_entries le JOIN reading_lists l USING (list_id)
            JOIN users u ON u.user_id=l.owner_id WHERE le.book_id=? AND l.visibility='PUBLIC' ORDER BY l.updated_at DESC LIMIT 5""").param(bookId).query().listOfRows());
        List<Long> related = db.sql("""
            SELECT DISTINCT b2.book_id FROM book_authors ba JOIN book_authors ba2 ON ba2.author_id=ba.author_id AND ba2.book_id<>ba.book_id
            JOIN books b2 ON b2.book_id=ba2.book_id AND b2.status='ACTIVE' WHERE ba.book_id=? LIMIT 6""").param(bookId).query(Long.class).list();
        out.put("moreByAuthor", cards(related));
        List<Long> similar = db.sql("""
            SELECT bs2.book_id FROM book_subjects bs JOIN subjects s ON s.subject_id=bs.subject_id AND LENGTH(s.ddc_code) > 3
            JOIN book_subjects bs2 ON bs2.subject_id=bs.subject_id AND bs2.book_id<>bs.book_id
            JOIN books b2 ON b2.book_id=bs2.book_id AND b2.status='ACTIVE'
            WHERE bs.book_id=? GROUP BY bs2.book_id ORDER BY COUNT(*) DESC, bs2.book_id LIMIT 6""").param(bookId).query(Long.class).list();
        out.put("similar", cards(similar));
        return out;
    }

    public Map<String, Object> author(long authorId) {
        Map<String, Object> a = db.sql("SELECT author_id AS id, name FROM authors WHERE author_id=?").param(authorId).query().listOfRows()
                .stream().findFirst().orElseThrow(() -> ApiException.notFound("Author"));
        List<Long> ids = db.sql("SELECT ba.book_id FROM book_authors ba JOIN books b USING (book_id) WHERE ba.author_id=? ORDER BY b.title").param(authorId).query(Long.class).list();
        Map<String, Object> out = new LinkedHashMap<>(a);
        out.put("books", cards(ids));
        out.put("subjects", db.sql("""
            SELECT s.subject_id AS id, s.name, COUNT(*) AS books FROM book_authors ba JOIN book_subjects bs USING (book_id) JOIN subjects s USING (subject_id)
            WHERE ba.author_id=? GROUP BY s.subject_id, s.name ORDER BY books DESC""").param(authorId).query().listOfRows());
        out.put("totalCopies", db.sql("SELECT COUNT(*) FROM book_authors ba JOIN editions e USING (book_id) JOIN book_copies c USING (edition_id) WHERE ba.author_id=?").param(authorId).query(Long.class).single());
        return out;
    }

    public List<Map<String, Object>> subjects() {
        return db.sql("""
            SELECT s.subject_id AS id, s.name, s.ddc_code AS ddcCode, COUNT(bs.book_id) AS books
            FROM subjects s LEFT JOIN book_subjects bs USING (subject_id) GROUP BY s.subject_id, s.name, s.ddc_code ORDER BY s.ddc_code""").query().listOfRows();
    }

    public Map<String, Object> subject(long id) {
        Map<String, Object> s = db.sql("SELECT subject_id AS id, name, ddc_code AS ddcCode FROM subjects WHERE subject_id=?").param(id).query().listOfRows()
                .stream().findFirst().orElseThrow(() -> ApiException.notFound("Subject"));
        Map<String, Object> out = new LinkedHashMap<>(s);
        out.put("books", db.sql("SELECT COUNT(*) FROM book_subjects WHERE subject_id=?").param(id).query(Long.class).single());
        out.put("topAuthors", db.sql("""
            SELECT a.author_id AS id, a.name, COUNT(*) AS books FROM book_subjects bs JOIN book_authors ba USING (book_id) JOIN authors a USING (author_id)
            WHERE bs.subject_id=? GROUP BY a.author_id, a.name ORDER BY books DESC, a.name LIMIT 8""").param(id).query().listOfRows());
        return out;
    }

    // ------------------------------------------------------------------ librarian: duplicate check (A4 A5, ER2)
    public Map<String, Object> duplicateCheck(String isbn, String title, String author) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (isbn != null && !isbn.isBlank()) {
            String n = IsbnValidator.normalize(isbn);
            out.put("isbnValid", n != null);
            out.put("isbn13", n);
            if (n != null) {
                out.put("isbnMatch", db.sql("SELECT e.book_id AS bookId, b.title, e.edition_id AS editionId FROM editions e JOIN books b USING (book_id) WHERE e.isbn13=?")
                        .param(n).query().listOfRows().stream().findFirst().orElse(null));
            }
        }
        if (title != null && !title.isBlank()) {
            String key = IsbnValidator.normalizedKey(title, author);
            String titleOnly = key.substring(0, key.indexOf('|'));
            out.put("similar", db.sql("""
                SELECT b.book_id AS bookId, b.title, (SELECT GROUP_CONCAT(a.name SEPARATOR '; ') FROM book_authors ba JOIN authors a USING (author_id) WHERE ba.book_id=b.book_id) AS authors
                FROM books b WHERE b.normalized_key = ? OR b.normalized_key LIKE ? LIMIT 5""").params(key, titleOnly + "|%").query().listOfRows());
        }
        return out;
    }

    // ------------------------------------------------------------------ librarian: create / update
    public record EditionReq(String isbn, String editionLabel, String publisher, Integer publicationYear) {}
    public record CopyReq(String barcode, String callNumber, String shelfLocation, LocalDate accessionDate) {}
    public record BookReq(String title, String description, List<String> authors, List<Long> subjectIds, EditionReq edition, List<CopyReq> copies, boolean force) {}

    @Transactional
    public Map<String, Object> create(BookReq r, long librarianId) {
        if (r.title() == null || r.title().isBlank()) throw ApiException.badRequest("Title is required.", "title");
        List<String> authors = r.authors() == null ? List.of() : r.authors().stream().map(String::trim).filter(s -> !s.isEmpty()).toList();
        if (authors.isEmpty()) throw ApiException.badRequest("At least one author is required.", "authors");
        if (r.edition() == null) throw ApiException.badRequest("Edition details are required.", "isbn");
        String isbn13 = validateIsbn(r.edition().isbn(), true);
        validateYear(r.edition().publicationYear(), true);
        if (db.sql("SELECT COUNT(*) FROM editions WHERE isbn13=?").param(isbn13).query(Integer.class).single() > 0) {
            Long existing = db.sql("SELECT book_id FROM editions WHERE isbn13=?").param(isbn13).query(Long.class).single();
            throw new ApiException(HttpStatus.CONFLICT, "DUPLICATE_ISBN:" + existing, "A book with ISBN " + isbn13 + " already exists.", "isbn");
        }
        String key = IsbnValidator.normalizedKey(r.title(), authors.get(0));
        if (!r.force()) {
            var dup = db.sql("SELECT book_id FROM books WHERE normalized_key=? LIMIT 1").param(key).query(Long.class).optional();
            if (dup.isPresent())
                throw new ApiException(HttpStatus.CONFLICT, "POSSIBLE_DUPLICATE:" + dup.get(),
                        "A book with the same title and author already exists. Add this as a new edition of that book, or save anyway.", "title");
        }
        GeneratedKeyHolder kh = new GeneratedKeyHolder();
        db.sql("INSERT INTO books(title, normalized_key, description) VALUES (?,?,?)").params(r.title().trim(), key, r.description()).update(kh);
        long bookId = kh.getKey().longValue();
        setAuthors(bookId, authors);
        setSubjects(bookId, r.subjectIds());
        long editionId = insertEdition(bookId, isbn13, r.edition());
        if (r.copies() != null) for (CopyReq c : r.copies()) addCopy(editionId, c);
        audit.log(librarianId, "BOOK_CREATE", "book " + bookId + " " + r.title());
        return Map.of("bookId", bookId, "editionId", editionId);
    }

    @Transactional
    public void update(long bookId, BookReq r, long librarianId) {
        if (r.title() == null || r.title().isBlank()) throw ApiException.badRequest("Title is required.", "title");
        List<String> authors = r.authors() == null ? List.of() : r.authors().stream().map(String::trim).filter(s -> !s.isEmpty()).toList();
        int n = db.sql("UPDATE books SET title=?, description=?, normalized_key=? WHERE book_id=?")
                .params(r.title().trim(), r.description(), IsbnValidator.normalizedKey(r.title(), authors.isEmpty() ? null : authors.get(0)), bookId).update();
        if (n == 0) throw ApiException.notFound("Book");
        if (r.authors() != null) {
            db.sql("DELETE FROM book_authors WHERE book_id=?").param(bookId).update();
            setAuthors(bookId, authors);
        }
        if (r.subjectIds() != null) {
            db.sql("DELETE FROM book_subjects WHERE book_id=?").param(bookId).update();
            setSubjects(bookId, r.subjectIds());
        }
        audit.log(librarianId, "BOOK_UPDATE", "book " + bookId);
    }

    @Transactional
    public Map<String, Object> addEdition(long bookId, EditionReq e, long librarianId) {
        if (db.sql("SELECT COUNT(*) FROM books WHERE book_id=?").param(bookId).query(Integer.class).single() == 0) throw ApiException.notFound("Book");
        String isbn13 = validateIsbn(e.isbn(), true);
        validateYear(e.publicationYear(), true);
        var existing = db.sql("SELECT book_id FROM editions WHERE isbn13=?").param(isbn13).query(Long.class).optional();
        if (existing.isPresent())
            throw new ApiException(HttpStatus.CONFLICT, "DUPLICATE_ISBN:" + existing.get(), "ISBN " + isbn13 + " is already catalogued.", "isbn");
        long id = insertEdition(bookId, isbn13, e);
        audit.log(librarianId, "EDITION_CREATE", "edition " + id + " of book " + bookId);
        return Map.of("editionId", id);
    }

    @Transactional
    public void updateEdition(long editionId, EditionReq e) {
        String isbn13 = e.isbn() == null || e.isbn().isBlank() ? null : validateIsbn(e.isbn(), false);
        validateYear(e.publicationYear(), false);
        if (isbn13 != null) {
            var other = db.sql("SELECT edition_id FROM editions WHERE isbn13=? AND edition_id<>?").params(isbn13, editionId).query(Long.class).optional();
            if (other.isPresent()) throw new ApiException(HttpStatus.CONFLICT, "DUPLICATE_ISBN", "ISBN " + isbn13 + " belongs to another edition.", "isbn");
        }
        int n = db.sql("UPDATE editions SET isbn13=COALESCE(?, isbn13), edition_label=?, publisher=?, publication_year=? WHERE edition_id=?")
                .params(isbn13, e.editionLabel(), e.publisher(), e.publicationYear(), editionId).update();
        if (n == 0) throw ApiException.notFound("Edition");
    }

    @Transactional
    public Map<String, Object> addCopy(long editionId, CopyReq c) {
        if (db.sql("SELECT COUNT(*) FROM editions WHERE edition_id=?").param(editionId).query(Integer.class).single() == 0) throw ApiException.notFound("Edition");
        if (c.barcode() == null || !c.barcode().trim().matches("[A-Za-z0-9-]{3,40}"))
            throw ApiException.badRequest("Barcode must be 3-40 letters, digits or hyphens.", "barcode");
        String bc = c.barcode().trim();
        if (db.sql("SELECT COUNT(*) FROM book_copies WHERE barcode=?").param(bc).query(Integer.class).single() > 0)
            throw new ApiException(HttpStatus.CONFLICT, "DUPLICATE_BARCODE", "Barcode " + bc + " is already used by another copy.", "barcode");
        GeneratedKeyHolder kh = new GeneratedKeyHolder();
        db.sql("INSERT INTO book_copies(edition_id, barcode, call_number, accession_date, shelf_location, status, source) VALUES (?,?,?,?,?, 'AVAILABLE','MANUAL')")
                .params(editionId, bc, c.callNumber(), c.accessionDate() == null ? Clock.today() : c.accessionDate(), c.shelfLocation()).update(kh);
        return Map.of("copyId", kh.getKey().longValue());
    }

    /** Soft-withdraw a copy (FR6). Copies on loan or reserved for a hold must be returned / released first. */
    @Transactional
    public void withdrawCopy(long copyId, long librarianId, String reason) {
        var row = db.sql("SELECT c.edition_id, c.status FROM book_copies c WHERE c.copy_id=?").param(copyId)
                .query((rs, i) -> new Object[]{rs.getLong(1), rs.getString(2)}).optional().orElseThrow(() -> ApiException.notFound("Copy"));
        db.sql("SELECT edition_id FROM editions WHERE edition_id=? FOR UPDATE").param(row[0]).query(Long.class).single(); // lock order: edition -> copy
        String status = db.sql("SELECT status FROM book_copies WHERE copy_id=? FOR UPDATE").param(copyId).query(String.class).single();
        CopyStatus from = CopyStatus.valueOf(status);
        if (from == CopyStatus.ON_LOAN) throw ApiException.conflict("COPY_ON_LOAN", "This copy is on loan. Return it before withdrawing.");
        if (from == CopyStatus.RESERVED) throw ApiException.conflict("COPY_RESERVED", "This copy is reserved for a hold pickup. Issue it or let the hold expire first.");
        if (from == CopyStatus.WITHDRAWN) return;
        CopyStateMachine.require(from, CopyStatus.WITHDRAWN);
        db.sql("UPDATE book_copies SET status='WITHDRAWN' WHERE copy_id=?").param(copyId).update();
        audit.log(librarianId, "COPY_WITHDRAW", "copy " + copyId + (reason == null ? "" : " reason: " + reason));
    }

    /** Soft-withdraw a whole book: records with loan history are never deleted (FR6). */
    @Transactional
    public void withdrawBook(long bookId, long librarianId) {
        int onLoan = db.sql("SELECT COUNT(*) FROM book_copies c JOIN editions e USING (edition_id) WHERE e.book_id=? AND c.status IN ('ON_LOAN','RESERVED')").param(bookId).query(Integer.class).single();
        if (onLoan > 0) throw ApiException.conflict("COPIES_IN_CIRCULATION", onLoan + " copy/copies are on loan or reserved. Withdraw them after they come back.");
        if (db.sql("UPDATE books SET status='WITHDRAWN' WHERE book_id=?").param(bookId).update() == 0) throw ApiException.notFound("Book");
        db.sql("UPDATE book_copies c JOIN editions e USING (edition_id) SET c.status='WITHDRAWN' WHERE e.book_id=? AND c.status='AVAILABLE'").param(bookId).update();
        audit.log(librarianId, "BOOK_WITHDRAW", "book " + bookId);
    }

    @Transactional
    public void restoreBook(long bookId) {
        if (db.sql("UPDATE books SET status='ACTIVE' WHERE book_id=?").param(bookId).update() == 0) throw ApiException.notFound("Book");
    }

    @Transactional
    public Map<String, Object> createSubject(String name) {
        if (name == null || name.isBlank()) throw ApiException.badRequest("Subject name is required.", "name");
        var existing = db.sql("SELECT subject_id FROM subjects WHERE name=?").param(name.trim()).query(Long.class).optional();
        if (existing.isPresent()) return Map.of("id", existing.get());
        GeneratedKeyHolder kh = new GeneratedKeyHolder();
        db.sql("INSERT INTO subjects(name) VALUES (?)").param(name.trim()).update(kh);
        return Map.of("id", kh.getKey().longValue());
    }

    public List<Map<String, Object>> recentAdditions(int limit) {
        List<Long> ids = db.sql("""
            SELECT e.book_id FROM book_copies c JOIN editions e USING (edition_id) JOIN books b ON b.book_id=e.book_id AND b.status='ACTIVE'
            GROUP BY e.book_id ORDER BY MAX(c.accession_date) DESC, e.book_id DESC LIMIT ?""").param(limit).query(Long.class).list();
        return cards(ids);
    }

    // ------------------------------------------------------------------ helpers
    private String validateIsbn(String raw, boolean required) {
        if (raw == null || raw.isBlank()) {
            if (required) throw ApiException.badRequest("ISBN is required.", "isbn");
            return null;
        }
        String d = raw.replaceAll("[\\s-]", "");
        if (!d.matches("\\d{9}[\\dXx]|\\d{13}"))
            throw ApiException.badRequest("ISBN must have 10 or 13 digits (found " + d.length() + ").", "isbn");
        String n = IsbnValidator.normalize(d);
        if (n == null) throw ApiException.badRequest("ISBN check digit is wrong. Please re-check the number.", "isbn");
        return n;
    }

    private void validateYear(Integer y, boolean required) {
        if (y == null) { if (required) throw ApiException.badRequest("Publication year is required.", "publicationYear"); return; }
        if (y < 1450 || y > Clock.today().getYear() + 1) throw ApiException.badRequest("Publication year looks wrong.", "publicationYear");
    }

    private long insertEdition(long bookId, String isbn13, EditionReq e) {
        GeneratedKeyHolder kh = new GeneratedKeyHolder();
        db.sql("INSERT INTO editions(book_id, isbn13, isbn_raw, edition_label, publisher, publication_year) VALUES (?,?,?,?,?,?)")
                .params(bookId, isbn13, e.isbn(), e.editionLabel(), e.publisher(), e.publicationYear()).update(kh);
        return kh.getKey().longValue();
    }

    private void setAuthors(long bookId, List<String> names) {
        int pos = 1;
        for (String n : names) {
            db.sql("INSERT IGNORE INTO authors(name) VALUES (?)").param(n).update();
            long aid = db.sql("SELECT author_id FROM authors WHERE name=?").param(n).query(Long.class).single();
            db.sql("INSERT IGNORE INTO book_authors(book_id, author_id, position) VALUES (?,?,?)").params(bookId, aid, pos++).update();
        }
    }

    private void setSubjects(long bookId, List<Long> ids) {
        if (ids == null) return;
        for (Long s : ids) db.sql("INSERT IGNORE INTO book_subjects(book_id, subject_id) VALUES (?,?)").params(bookId, s).update();
    }
}
