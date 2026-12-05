package edu.ashoka.library.lists;

import edu.ashoka.library.catalogue.CatalogueService;
import edu.ashoka.library.common.ApiException;
import edu.ashoka.library.common.Audit;
import edu.ashoka.library.core.ListAccessPolicy;
import edu.ashoka.library.core.ListAccessPolicy.Action;
import edu.ashoka.library.core.ListAccessPolicy.Decision;
import edu.ashoka.library.core.ListAccessPolicy.MemberRole;
import edu.ashoka.library.core.ListAccessPolicy.Visibility;
import edu.ashoka.library.notify.NotificationService;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * Reading lists (A4 FR4, A5 §5.4). Every read and write calls decide() first.
 * Course lists: students enrolled in the list's course are implicit VIEWERs unless the list is PRIVATE.
 */
@Service
public class ListService {
    private final JdbcClient db;
    private final CatalogueService catalogue;
    private final NotificationService notes;
    private final Audit audit;

    public ListService(JdbcClient db, CatalogueService catalogue, NotificationService notes, Audit audit) {
        this.db = db; this.catalogue = catalogue; this.notes = notes; this.audit = audit;
    }

    record ListRow(long id, long ownerId, Visibility visibility, Long courseId) {}

    private ListRow row(long listId) {
        return db.sql("SELECT list_id, owner_id, visibility, course_id FROM reading_lists WHERE list_id=?").param(listId)
                .query((rs, i) -> new ListRow(rs.getLong(1), rs.getLong(2), Visibility.valueOf(rs.getString(3)), (Long) rs.getObject(4)))
                .optional().orElseThrow(() -> ApiException.notFound("Reading list"));
    }

    /** Effective membership role: explicit membership, else enrolled student of a non-private course list => VIEWER. */
    MemberRole effectiveRole(ListRow l, long userId) {
        var r = db.sql("SELECT role FROM list_members WHERE list_id=? AND user_id=?").params(l.id(), userId).query(String.class).optional();
        if (r.isPresent()) return MemberRole.valueOf(r.get());
        if (l.courseId() != null && l.visibility() != Visibility.PRIVATE &&
                db.sql("SELECT COUNT(*) FROM course_enrolments WHERE course_id=? AND user_id=?").params(l.courseId(), userId).query(Integer.class).single() > 0)
            return MemberRole.VIEWER;
        return null;
    }

    private MemberRole require(ListRow l, long userId, Action action) {
        MemberRole role = effectiveRole(l, userId);
        Decision d = ListAccessPolicy.decide(l.visibility(), role, action);
        if (d == Decision.NOT_FOUND) throw ApiException.notFound("Reading list");
        if (d == Decision.FORBIDDEN) {
            audit.log(userId, "LIST_FORBIDDEN", "list " + l.id() + " action " + action);
            throw ApiException.forbidden(switch (action) {
                case EDIT_ENTRIES -> "Only the owner and editors can change the books on this list.";
                default -> "Only the list owner can do this.";
            });
        }
        return role;
    }

    private static final String SUMMARY = """
        SELECT l.list_id AS id, l.title, l.description, l.visibility, l.course_id AS courseId, co.code AS courseCode, co.name AS courseName,
               l.owner_id AS ownerId, u.full_name AS ownerName, u.role AS ownerRole, l.updated_at AS updatedAt, l.created_at AS createdAt,
               (SELECT COUNT(*) FROM list_entries e WHERE e.list_id=l.list_id) AS bookCount,
               (SELECT COUNT(*) FROM list_members m WHERE m.list_id=l.list_id) AS memberCount
        FROM reading_lists l JOIN users u ON u.user_id=l.owner_id LEFT JOIN courses co ON co.course_id=l.course_id
        """;

    /** Lists the user owns, is a member of, or can see through course enrolment (never other people's PRIVATE lists). */
    public List<Map<String, Object>> mine(long userId) {
        List<Map<String, Object>> rows = db.sql(SUMMARY + """
            LEFT JOIN list_members me ON me.list_id=l.list_id AND me.user_id=:u
            WHERE me.user_id IS NOT NULL
               OR (l.course_id IS NOT NULL AND l.visibility<>'PRIVATE' AND EXISTS (SELECT 1 FROM course_enrolments ce WHERE ce.course_id=l.course_id AND ce.user_id=:u))
            ORDER BY l.updated_at DESC""").param("u", userId).query().listOfRows();
        List<Map<String, Object>> out = new ArrayList<>();
        for (var r : rows) {
            Map<String, Object> m = new LinkedHashMap<>(r);
            ListRow l = new ListRow(((Number) r.get("id")).longValue(), ((Number) r.get("ownerId")).longValue(), Visibility.valueOf((String) r.get("visibility")), r.get("courseId") == null ? null : ((Number) r.get("courseId")).longValue());
            MemberRole role = effectiveRole(l, userId);
            m.put("myRole", role == null ? null : role.name());
            m.put("previewCovers", previews(l.id()));
            out.add(m);
        }
        return out;
    }

    /** Discover: PUBLIC lists only (same rule as decide() for non-members). */
    public List<Map<String, Object>> discover(String q, String sort) {
        String like = "%" + (q == null ? "" : q.trim()) + "%";
        String order = "popular".equals(sort) ? " ORDER BY bookCount DESC, l.updated_at DESC" : " ORDER BY l.updated_at DESC";
        List<Map<String, Object>> rows = db.sql(SUMMARY + " WHERE l.visibility='PUBLIC' AND (l.title LIKE ? OR l.description LIKE ? OR u.full_name LIKE ? OR co.code LIKE ?)" + order + " LIMIT 60")
                .params(like, like, like, like).query().listOfRows();
        List<Map<String, Object>> out = new ArrayList<>();
        for (var r : rows) {
            Map<String, Object> m = new LinkedHashMap<>(r);
            m.put("previewCovers", previews(((Number) r.get("id")).longValue()));
            out.add(m);
        }
        return out;
    }

    private List<Map<String, Object>> previews(long listId) {
        List<Long> ids = db.sql("SELECT book_id FROM list_entries WHERE list_id=? ORDER BY added_at LIMIT 4").param(listId).query(Long.class).list();
        return catalogue.cards(ids).stream().map(c -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", c.get("id")); m.put("title", c.get("title")); m.put("coverUrl", c.get("coverUrl"));
            return m;
        }).toList();
    }

    public Map<String, Object> get(long listId, long userId) {
        ListRow l = row(listId);
        MemberRole role = require(l, userId, Action.VIEW);
        Map<String, Object> out = new LinkedHashMap<>(db.sql(SUMMARY + " WHERE l.list_id=?").param(listId).query().listOfRows().get(0));
        out.put("myRole", role == null ? null : role.name());
        Map<String, Boolean> can = new LinkedHashMap<>();
        for (Action a : Action.values()) can.put(a.name(), ListAccessPolicy.decide(l.visibility(), role, a) == Decision.ALLOW);
        out.put("can", can);
        List<Map<String, Object>> entries = db.sql("""
            SELECT e.book_id AS bookId, e.note, e.added_at AS addedAt, u.full_name AS addedBy FROM list_entries e JOIN users u ON u.user_id=e.added_by
            WHERE e.list_id=? ORDER BY e.added_at""").param(listId).query().listOfRows();
        Map<Long, Map<String, Object>> cards = new HashMap<>();
        for (var c : catalogue.cards(entries.stream().map(e -> ((Number) e.get("bookId")).longValue()).toList()))
            cards.put(((Number) c.get("id")).longValue(), c);
        List<Map<String, Object>> items = new ArrayList<>();
        for (var e : entries) {
            Map<String, Object> m = new LinkedHashMap<>(e);
            m.put("book", cards.get(((Number) e.get("bookId")).longValue()));
            items.add(m);
        }
        out.put("entries", items);
        // member list is visible to members only (privacy: outsiders of a public list do not see who collaborates)
        out.put("members", role == null ? List.of() : db.sql("""
            SELECT m.user_id AS userId, u.full_name AS fullName, u.email, u.role AS globalRole, m.role FROM list_members m JOIN users u USING (user_id)
            WHERE m.list_id=? ORDER BY FIELD(m.role,'OWNER','EDITOR','VIEWER'), u.full_name""").param(listId).query().listOfRows());
        if (l.courseId() != null && role != null)
            out.put("enrolledCount", db.sql("SELECT COUNT(*) FROM course_enrolments WHERE course_id=?").param(l.courseId()).query(Integer.class).single());
        return out;
    }

    public record ListReq(String title, String description, String visibility, Long courseId) {}

    @Transactional
    public Map<String, Object> create(ListReq r, long userId) {
        if (r.title() == null || r.title().isBlank()) throw ApiException.badRequest("Give the list a title.", "title");
        Visibility v = r.visibility() == null ? Visibility.PRIVATE : Visibility.valueOf(r.visibility()); // FR4: private by default
        checkCourse(r.courseId(), userId);
        GeneratedKeyHolder kh = new GeneratedKeyHolder();
        db.sql("INSERT INTO reading_lists(owner_id, title, description, visibility, course_id) VALUES (?,?,?,?,?)")
                .params(userId, r.title().trim(), r.description(), v.name(), r.courseId()).update(kh);
        long id = kh.getKey().longValue();
        db.sql("INSERT INTO list_members(list_id, user_id, role) VALUES (?,?,'OWNER')").params(id, userId).update();
        if (r.courseId() != null && v != Visibility.PRIVATE) notifyCourse(id, r.courseId(), r.title());
        return Map.of("id", id);
    }

    private void checkCourse(Long courseId, long userId) {
        if (courseId == null) return;
        Long prof = db.sql("SELECT professor_id FROM courses WHERE course_id=?").param(courseId).query(Long.class).optional()
                .orElseThrow(() -> ApiException.badRequest("Unknown course.", "courseId"));
        if (prof != userId) throw ApiException.forbidden("Only the professor teaching this course can attach a reading list to it.");
    }

    private void notifyCourse(long listId, long courseId, String title) {
        String code = db.sql("SELECT code FROM courses WHERE course_id=?").param(courseId).query(String.class).single();
        for (Long s : db.sql("SELECT user_id FROM course_enrolments WHERE course_id=?").param(courseId).query(Long.class).list())
            notes.notify(s, "LIST_INVITE", "New course reading list", "“" + title + "” was shared with " + code + ".", "/lists/" + listId);
    }

    @Transactional
    public void update(long listId, ListReq r, long userId) {
        ListRow l = row(listId);
        require(l, userId, Action.EDIT_ENTRIES);
        if (r.title() == null || r.title().isBlank()) throw ApiException.badRequest("Give the list a title.", "title");
        Visibility newV = r.visibility() == null ? l.visibility() : Visibility.valueOf(r.visibility());
        boolean courseChanged = !Objects.equals(r.courseId(), l.courseId());
        if (newV != l.visibility() || courseChanged) require(l, userId, Action.CHANGE_VISIBILITY);
        if (courseChanged) checkCourse(r.courseId(), userId);
        db.sql("UPDATE reading_lists SET title=?, description=?, visibility=?, course_id=? WHERE list_id=?")
                .params(r.title().trim(), r.description(), newV.name(), r.courseId(), listId).update();
        if (r.courseId() != null && newV != Visibility.PRIVATE && (courseChanged || l.visibility() == Visibility.PRIVATE)) notifyCourse(listId, r.courseId(), r.title());
    }

    @Transactional
    public void delete(long listId, long userId) {
        ListRow l = row(listId);
        require(l, userId, Action.DELETE);
        db.sql("DELETE FROM reading_lists WHERE list_id=?").param(listId).update();
    }

    @Transactional
    public void addEntry(long listId, long bookId, String note, long userId) {
        ListRow l = row(listId);
        require(l, userId, Action.EDIT_ENTRIES);
        if (db.sql("SELECT COUNT(*) FROM books WHERE book_id=?").param(bookId).query(Integer.class).single() == 0) throw ApiException.notFound("Book");
        if (db.sql("SELECT COUNT(*) FROM list_entries WHERE list_id=? AND book_id=?").params(listId, bookId).query(Integer.class).single() > 0)
            throw ApiException.conflict("DUPLICATE_ENTRY", "This book is already on the list.");
        db.sql("INSERT INTO list_entries(list_id, book_id, added_by, note) VALUES (?,?,?,?)").params(listId, bookId, userId, note).update();
        db.sql("UPDATE reading_lists SET updated_at=NOW() WHERE list_id=?").param(listId).update();
    }

    @Transactional
    public void updateEntryNote(long listId, long bookId, String note, long userId) {
        ListRow l = row(listId);
        require(l, userId, Action.EDIT_ENTRIES);
        if (db.sql("UPDATE list_entries SET note=? WHERE list_id=? AND book_id=?").params(note, listId, bookId).update() == 0)
            throw ApiException.notFound("List entry");
    }

    @Transactional
    public void removeEntry(long listId, long bookId, long userId) {
        ListRow l = row(listId);
        require(l, userId, Action.EDIT_ENTRIES);
        if (db.sql("DELETE FROM list_entries WHERE list_id=? AND book_id=?").params(listId, bookId).update() == 0)
            throw ApiException.notFound("List entry");
        db.sql("UPDATE reading_lists SET updated_at=NOW() WHERE list_id=?").param(listId).update();
    }

    @Transactional
    public Map<String, Object> addMember(long listId, String who, String role, long userId) {
        ListRow l = row(listId);
        require(l, userId, Action.MANAGE_MEMBERS);
        MemberRole mr = parseRole(role);
        String ref = who == null ? "" : who.trim();
        var target = db.sql("SELECT user_id, full_name FROM users WHERE email=? OR member_code=?").params(ref.toLowerCase(), ref)
                .query((rs, i) -> new Object[]{rs.getLong(1), rs.getString(2)}).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "UNKNOWN_USER", "No member found with that email or ID.", "who"));
        long tid = (Long) target[0];
        if (tid == l.ownerId()) throw ApiException.conflict("ALREADY_OWNER", "That person owns this list.");
        boolean existed = db.sql("SELECT COUNT(*) FROM list_members WHERE list_id=? AND user_id=?").params(listId, tid).query(Integer.class).single() > 0;
        if (existed) throw ApiException.conflict("ALREADY_MEMBER", target[1] + " is already a member. Change their role instead.");
        db.sql("INSERT INTO list_members(list_id, user_id, role) VALUES (?,?,?)").params(listId, tid, mr.name()).update();
        boolean madeShared = false;
        if (l.visibility() == Visibility.PRIVATE) { // inviting someone shares the list with selected users
            db.sql("UPDATE reading_lists SET visibility='SHARED' WHERE list_id=?").param(listId).update();
            madeShared = true;
        }
        String title = db.sql("SELECT title FROM reading_lists WHERE list_id=?").param(listId).query(String.class).single();
        String inviter = db.sql("SELECT full_name FROM users WHERE user_id=?").param(userId).query(String.class).single();
        notes.notify(tid, "LIST_INVITE", "You were added to a reading list",
                inviter + " added you to “" + title + "” as " + (mr == MemberRole.EDITOR ? "an editor" : "a viewer") + ".", "/lists/" + listId);
        return Map.of("userId", tid, "madeShared", madeShared);
    }

    @Transactional
    public void changeMember(long listId, long memberId, String role, long userId) {
        ListRow l = row(listId);
        require(l, userId, Action.MANAGE_MEMBERS);
        if (memberId == l.ownerId()) throw ApiException.conflict("OWNER_ROLE", "The owner's role cannot be changed.");
        if (db.sql("UPDATE list_members SET role=? WHERE list_id=? AND user_id=?").params(parseRole(role).name(), listId, memberId).update() == 0)
            throw ApiException.notFound("Member");
    }

    @Transactional
    public void removeMember(long listId, long memberId, long userId) {
        ListRow l = row(listId);
        if (memberId != userId) require(l, userId, Action.MANAGE_MEMBERS); // anyone may leave a list
        else require(l, userId, Action.VIEW);
        if (memberId == l.ownerId()) throw ApiException.conflict("OWNER_ROLE", "The owner cannot leave. Delete the list instead.");
        if (db.sql("DELETE FROM list_members WHERE list_id=? AND user_id=?").params(listId, memberId).update() == 0) throw ApiException.notFound("Member");
    }

    private MemberRole parseRole(String role) {
        try {
            MemberRole r = MemberRole.valueOf(role == null ? "VIEWER" : role.toUpperCase());
            if (r == MemberRole.OWNER) throw ApiException.badRequest("Invite people as EDITOR or VIEWER.", "role");
            return r;
        } catch (IllegalArgumentException e) { throw ApiException.badRequest("Role must be EDITOR or VIEWER.", "role"); }
    }

    /** Lists the user may add a given book to (owner/editor) — for the "Add to list" menu. */
    public List<Map<String, Object>> editable(long userId, Long bookId) {
        return db.sql("""
            SELECT l.list_id AS id, l.title, l.visibility, (SELECT COUNT(*) FROM list_entries e WHERE e.list_id=l.list_id AND e.book_id=?) > 0 AS containsBook
            FROM reading_lists l JOIN list_members m ON m.list_id=l.list_id AND m.user_id=? AND m.role IN ('OWNER','EDITOR') ORDER BY l.updated_at DESC""")
                .params(bookId == null ? -1 : bookId, userId).query().listOfRows();
    }

    public List<Map<String, Object>> myCourses(long userId) {
        return db.sql("""
            SELECT c.course_id AS id, c.code, c.name, u.full_name AS professorName, (c.professor_id=?) AS teaching,
                   (SELECT COUNT(*) FROM course_enrolments e WHERE e.course_id=c.course_id) AS enrolled,
                   (SELECT COUNT(*) FROM reading_lists l WHERE l.course_id=c.course_id AND l.visibility<>'PRIVATE') AS lists
            FROM courses c JOIN users u ON u.user_id=c.professor_id
            WHERE c.professor_id=? OR EXISTS (SELECT 1 FROM course_enrolments e WHERE e.course_id=c.course_id AND e.user_id=?) ORDER BY c.code""")
                .params(userId, userId, userId).query().listOfRows();
    }

    public List<Map<String, Object>> peopleSearch(String q, long userId) {
        if (q == null || q.trim().length() < 2) return List.of();
        String like = "%" + q.trim() + "%";
        return db.sql("SELECT user_id AS id, full_name AS fullName, email, role FROM users WHERE user_id<>? AND (full_name LIKE ? OR email LIKE ?) ORDER BY full_name LIMIT 8")
                .params(userId, like, like).query().listOfRows();
    }
}
