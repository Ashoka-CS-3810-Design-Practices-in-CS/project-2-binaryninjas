package edu.ashoka.library.admin;

import edu.ashoka.library.analytics.SummaryJob;
import edu.ashoka.library.circulation.CirculationService;
import edu.ashoka.library.common.Clock;
import edu.ashoka.library.holds.HoldService;
import edu.ashoka.library.lists.ListService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.*;

/**
 * On first start (empty users table) creates demo accounts and realistic library activity ON TOP OF the real
 * imported catalogue, so every screen has something to show. All circulation goes through the real services,
 * so copy statuses, hold queues and notifications stay consistent. Disable with SEED_DEMO=false.
 * Afterwards it runs the summary job once (if it never ran), expires due holds and sends reminders.
 */
@Component
public class StartupRunner {
    private static final Logger log = LoggerFactory.getLogger(StartupRunner.class);
    public static final String DEMO_PASSWORD = "Ashoka@123";
    private final JdbcClient db;
    private final PasswordEncoder encoder;
    private final CirculationService circ;
    private final HoldService holds;
    private final ListService lists;
    private final SummaryJob summary;
    private final boolean seed;

    public StartupRunner(JdbcClient db, PasswordEncoder encoder, CirculationService circ, HoldService holds, ListService lists,
                         SummaryJob summary, @Value("${app.seed-demo-data}") boolean seed) {
        this.db = db; this.encoder = encoder; this.circ = circ; this.holds = holds; this.lists = lists; this.summary = summary; this.seed = seed;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onReady() {
        try {
            if (seed && db.sql("SELECT COUNT(*) FROM users").query(Integer.class).single() == 0) seedDemo();
            if (db.sql("SELECT COUNT(*) FROM job_runs WHERE job_name='summary'").query(Integer.class).single() == 0) summary.run();
            holds.expireDue();
            circ.sendReminders();
            long books = db.sql("SELECT COUNT(*) FROM books").query(Long.class).single();
            long copies = db.sql("SELECT COUNT(*) FROM book_copies").query(Long.class).single();
            log.info("==> Ashoka Library ready: {} books, {} physical copies. Demo password: {}", books, copies, DEMO_PASSWORD);
        } catch (Exception e) {
            log.error("Startup tasks failed", e);
        }
    }

    // ------------------------------------------------------------------ demo data
    private long user(String email, String name, String role, String code, String dept) {
        db.sql("INSERT INTO users(email, password_hash, full_name, role, member_code, department) VALUES (?,?,?,?,?,?)")
                .params(email, encoder.encode(DEMO_PASSWORD), name, role, code, dept).update();
        return db.sql("SELECT user_id FROM users WHERE email=?").param(email).query(Long.class).single();
    }

    private Long book(String titleLike) {
        return db.sql("SELECT book_id FROM books WHERE title LIKE ? ORDER BY book_id LIMIT 1").param(titleLike).query(Long.class).optional().orElse(null);
    }

    private List<String> availableBarcodes(long bookId) {
        return db.sql("SELECT c.barcode FROM book_copies c JOIN editions e USING (edition_id) WHERE e.book_id=? AND c.status='AVAILABLE' ORDER BY c.barcode")
                .param(bookId).query(String.class).list();
    }

    private void issue(Long bookId, String memberCode, int borrowedDaysAgo, long librarian) {
        if (bookId == null) return;
        List<String> bcs = availableBarcodes(bookId);
        if (bcs.isEmpty()) return;
        Map<String, Object> r = circ.issue(bcs.get(0), memberCode, librarian);
        if (borrowedDaysAgo > 0) { // back-date so the demo has due-soon / overdue loans
            String role = db.sql("SELECT role FROM users WHERE member_code=?").param(memberCode).query(String.class).single();
            int days = circ.policy(role).loanDays();
            LocalDateTime b = Clock.now().minusDays(borrowedDaysAgo);
            db.sql("UPDATE loans SET borrowed_at=?, due_at=? WHERE loan_id=?").params(b, b.toLocalDate().plusDays(days).atTime(23, 59), r.get("loanId")).update();
        }
    }

    /** Edition whose every circulating copy is put on loan, so holds can be placed on it. */
    private Long fullyLend(Long bookId, List<String> borrowers, long librarian) {
        if (bookId == null) return null;
        Long ed = db.sql("SELECT e.edition_id FROM editions e JOIN book_copies c USING (edition_id) WHERE e.book_id=? AND c.status='AVAILABLE' GROUP BY e.edition_id ORDER BY COUNT(*) LIMIT 1")
                .param(bookId).query(Long.class).optional().orElse(null);
        if (ed == null) return null;
        List<String> bcs = db.sql("SELECT barcode FROM book_copies WHERE edition_id=? AND status='AVAILABLE' ORDER BY barcode").param(ed).query(String.class).list();
        for (int i = 0; i < bcs.size(); i++) circ.issue(bcs.get(i), borrowers.get(i % borrowers.size()), librarian);
        return ed;
    }

    private void seedDemo() {
        log.info("Seeding demo users and activity on top of the imported catalogue...");
        long lib = user("librarian@ashoka.edu.in", "Meera Iyer", "LIBRARIAN", "LB-0001", "Library Services");
        long s1 = user("student@ashoka.edu.in", "Aarav Sharma", "STUDENT", "ST-1001", "Computer Science");
        long s2 = user("diya.kapoor@ashoka.edu.in", "Diya Kapoor", "STUDENT", "ST-1002", "Computer Science");
        long s3 = user("kabir.mehta@ashoka.edu.in", "Kabir Mehta", "STUDENT", "ST-1003", "Mathematics");
        long s4 = user("ishaan.gupta@ashoka.edu.in", "Ishaan Gupta", "STUDENT", "ST-1004", "Economics");
        long pf = user("professor@ashoka.edu.in", "Prof. Anita Rao", "PROFESSOR", "PF-2001", "Computer Science");
        long rs = user("researcher@ashoka.edu.in", "Dr. Rohan Das", "RESEARCHER", "RS-3001", "Centre for Data Science");
        long sf = user("staff@ashoka.edu.in", "Neha Verma", "STAFF", "SF-4001", "Academic Affairs");
        long[] members = {s1, s2, s3, s4, pf, rs, sf};

        // courses + enrolment (course lists, A5 §5.1)
        db.sql("INSERT INTO courses(code, name, professor_id) VALUES ('CS-3810','Software Engineering',?), ('CS-2201','Data Structures and Algorithms',?), ('CS-4420','Machine Learning',?)")
                .params(pf, pf, pf).update();
        long se = db.sql("SELECT course_id FROM courses WHERE code='CS-3810'").query(Long.class).single();
        long dsa = db.sql("SELECT course_id FROM courses WHERE code='CS-2201'").query(Long.class).single();
        long ml = db.sql("SELECT course_id FROM courses WHERE code='CS-4420'").query(Long.class).single();
        for (long s : new long[]{s1, s2, s3}) db.sql("INSERT INTO course_enrolments VALUES (?,?)").params(se, s).update();
        for (long s : new long[]{s1, s4}) db.sql("INSERT INTO course_enrolments VALUES (?,?)").params(dsa, s).update();
        for (long s : new long[]{s2, s3}) db.sql("INSERT INTO course_enrolments VALUES (?,?)").params(ml, s).update();

        // interests (subjects derived from DDC)
        interests(s1, "Machine learning", "Artificial intelligence", "Programming languages");
        interests(s2, "Data mining", "Databases and data management", "Machine learning");
        interests(s3, "Programming and algorithms", "Information theory");
        interests(pf, "Software engineering", "Programming and algorithms");
        interests(rs, "Neural networks", "Natural language processing", "Data mining");
        interests(sf, "Spreadsheets and office software", "Application software");

        // ---- historical (returned) loans over the past ~10 months, deterministic ----
        Random rnd = new Random(3810);
        List<Long> pool = db.sql("""
            SELECT b.book_id FROM books b JOIN book_subjects bs USING (book_id) JOIN subjects s USING (subject_id)
            WHERE s.name IN ('Programming and algorithms','Artificial intelligence','Machine learning','Specific programming languages','Data mining',
                             'Software engineering','Computer architecture','Operating systems','Databases and data management','Computer networks','Web programming')
            GROUP BY b.book_id ORDER BY b.book_id""").query(Long.class).list();
        List<Long> favourites = pool.subList(0, Math.min(pool.size(), 25));
        for (long u : members) {
            int nLoans = 8 + rnd.nextInt(10);
            for (int i = 0; i < nLoans; i++) {
                long bookId = rnd.nextInt(3) == 0 ? favourites.get(rnd.nextInt(favourites.size())) : pool.get(rnd.nextInt(pool.size()));
                Long copy = db.sql("SELECT c.copy_id FROM book_copies c JOIN editions e USING (edition_id) WHERE e.book_id=? AND c.status='AVAILABLE' LIMIT 1").param(bookId).query(Long.class).optional().orElse(null);
                if (copy == null) continue;
                int daysAgo = 20 + rnd.nextInt(280);
                LocalDateTime borrowed = Clock.now().minusDays(daysAgo).withHour(10 + rnd.nextInt(7));
                LocalDateTime due = borrowed.toLocalDate().plusDays(14).atTime(23, 59);
                boolean late = rnd.nextInt(6) == 0;
                LocalDateTime returned = late ? due.plusDays(1 + rnd.nextInt(6)) : borrowed.plusDays(3 + rnd.nextInt(10));
                if (returned.isAfter(Clock.now())) returned = Clock.now().minusDays(1);
                db.sql("INSERT INTO loans(user_id, copy_id, borrowed_at, due_at, returned_at, status, issued_by, due_reminder_sent, overdue_notice_sent) VALUES (?,?,?,?,?,'RETURNED',?,1,1)")
                        .params(u, copy, borrowed, due, returned, lib).update();
                if (returned.isAfter(due)) {
                    long loanId = db.sql("SELECT MAX(loan_id) FROM loans").query(Long.class).single();
                    long d = (java.time.Duration.between(due, returned).toMinutes() + 1439) / 1440;
                    db.sql("INSERT INTO fines(loan_id, user_id, days_late, amount, status) VALUES (?,?,?,?,?)")
                            .params(loanId, u, d, 5 * d, rnd.nextBoolean() ? "PAID" : "UNPAID").update();
                }
            }
        }

        // ---- current loans (through the real issue service) ----
        issue(book("Mining of Massive Datasets%"), "ST-1001", 10, lib);
        issue(book("Introduction to Algorithms%"), "ST-1001", 18, lib);   // overdue for a 14-day student loan
        issue(book("Chaos%"), "ST-1002", 12, lib);                         // due soon
        issue(book("Designing Interactions%"), "PF-2001", 5, lib);
        issue(book("The Elements of computing systems%"), "PF-2001", 70, lib); // overdue for a 60-day loan
        issue(book("Cloud computing%"), "RS-3001", 3, lib);
        issue(book("Java Script : the good parts%"), "SF-4001", 25, lib);    // overdue for a 21-day loan
        issue(book("Data Mining%"), "ST-1003", 2, lib);

        // ---- hold queues (A5 §5.7-style scenario) ----
        List<Long> single = db.sql("""
            SELECT e.book_id FROM editions e JOIN book_copies c USING (edition_id) JOIN books b ON b.book_id=e.book_id
            JOIN book_subjects bs ON bs.book_id=b.book_id JOIN subjects s ON s.subject_id=bs.subject_id AND s.name IN ('Artificial intelligence','Programming and algorithms','Machine learning')
            WHERE c.status='AVAILABLE' GROUP BY e.edition_id, e.book_id HAVING COUNT(DISTINCT c.copy_id)=1 ORDER BY e.book_id LIMIT 6""").query(Long.class).list();
        if (single.size() >= 3) {
            // (a) queue of three with a suspended member in the middle: RS holds the copy; S2, S4, S1 wait
            Long edA = fullyLend(single.get(0), List.of("RS-3001"), lib);
            holds.place(s2, edA);
            holds.place(s4, edA);
            holds.place(s1, edA);
            // (b) a READY hold for the main student: SF borrows, S1 holds, librarian checks it in -> promoted
            Long edB = fullyLend(single.get(1), List.of("SF-4001"), lib);
            holds.place(s1, edB);
            String bcB = db.sql("SELECT barcode FROM book_copies WHERE edition_id=? LIMIT 1").param(edB).query(String.class).single();
            circ.returnCopy(bcB, false, lib);
            // (c) S1 waiting behind the professor's student
            Long edC = fullyLend(single.get(2), List.of("ST-1003"), lib);
            holds.place(pf, edC);
            holds.place(s1, edC);
        }
        // suspended member: waiting hold is skipped on promotion but keeps its seq (N2)
        db.sql("UPDATE users SET status='SUSPENDED' WHERE user_id=?").param(s4).update();

        // ---- reading lists ----
        Map<String, Object> l1 = lists.create(new ListService.ListReq("CS-3810 Software Engineering — Core Readings",
                "Required and recommended texts for CS-3810. Read the starred chapters before each lab.", "SHARED", se), pf);
        addAll(((Number) l1.get("id")).longValue(), pf, "Software engineering%", "Introduction to Algorithms%", "The Elements of computing systems%",
                "Designing Interactions%", "%design patterns%", "%Clean%", "%refactoring%", "%testing%");
        Map<String, Object> l2 = lists.create(new ListService.ListReq("Algorithms: a reading path",
                "From first principles to advanced data structures. Public list for anyone at Ashoka.", "PUBLIC", dsa), pf);
        addAll(((Number) l2.get("id")).longValue(), pf, "Introduction to Algorithms%", "How to solve it by computer%", "%data structures%", "%algorithm%");
        Map<String, Object> l3 = lists.create(new ListService.ListReq("Machine Learning starter pack",
                "Books that helped us get started with ML. Suggestions welcome!", "PUBLIC", null), s1);
        long l3id = ((Number) l3.get("id")).longValue();
        addAll(l3id, s1, "Mining of Massive Datasets%", "%machine learning%", "%neural%", "%pattern recognition%", "%deep learning%");
        lists.addMember(l3id, "diya.kapoor@ashoka.edu.in", "EDITOR", s1);
        Map<String, Object> l4 = lists.create(new ListService.ListReq("My semester reading", "Private notes-to-self.", "PRIVATE", null), s1);
        addAll(((Number) l4.get("id")).longValue(), s1, "Chaos%", "The emperor's new mind%");
        Map<String, Object> l5 = lists.create(new ListService.ListReq("Data science research shelf",
                "Background reading for the data science reading group.", "PUBLIC", null), rs);
        long l5id = ((Number) l5.get("id")).longValue();
        addAll(l5id, rs, "Data Mining%", "Mining the Social Web%", "%statistical learning%", "%natural language%", "%information theory%");
        lists.addMember(l5id, "professor@ashoka.edu.in", "VIEWER", rs);
        Map<String, Object> l6 = lists.create(new ListService.ListReq("CS-4420 Machine Learning — Week 1-4", "Course reading list for CS-4420.", "SHARED", ml), pf);
        addAll(((Number) l6.get("id")).longValue(), pf, "%machine learning%", "%artificial intelligence%", "%neural%");
        Map<String, Object> l7 = lists.create(new ListService.ListReq("Office productivity essentials", "Handy references for administrative work.", "PUBLIC", null), sf);
        addAll(((Number) l7.get("id")).longValue(), sf, "Microsoft Office%", "%Excel%", "%spreadsheet%");

        // ---- wishlists ----
        wish(s1, "%deep learning%", "%reinforcement%", "%natural language%", "Designing Interactions%");
        wish(s2, "%database%", "%SQL%");
        wish(rs, "%statistical%", "%information theory%");
        wish(pf, "%software architecture%");

        // ---- reading goal logs: main student has a 5-day streak but has not read today (the dashboard will nag) ----
        for (int d = 1; d <= 5; d++)
            db.sql("INSERT INTO reading_logs(user_id, log_date, pages) VALUES (?,?,?)").params(s1, Clock.today().minusDays(d), 20 + d * 3).update();
        for (int d = 0; d <= 3; d++)
            db.sql("INSERT INTO reading_logs(user_id, log_date, pages) VALUES (?,?,?)").params(s2, Clock.today().minusDays(d), 30).update();
        for (int d = 1; d <= 12; d++)
            db.sql("INSERT INTO reading_logs(user_id, log_date, pages) VALUES (?,?,?)").params(rs, Clock.today().minusDays(d), 45).update();
        db.sql("UPDATE users SET daily_page_goal=40 WHERE user_id=?").param(rs).update();

        // welcome notifications
        for (long u : members)
            db.sql("INSERT INTO notifications(user_id, type, title, message, link) VALUES (?, 'SYSTEM', 'Welcome to Ashoka Library', 'Search the catalogue, place holds and build reading lists. Set a daily reading goal to start a streak!', '/goals')").param(u).update();
        log.info("Demo data ready.");
    }

    private void interests(long user, String... subjects) {
        for (String s : subjects)
            db.sql("INSERT IGNORE INTO user_interests(user_id, subject_id) SELECT ?, subject_id FROM subjects WHERE name=?").params(user, s).update();
    }

    private void addAll(long listId, long user, String... patterns) {
        Set<Long> added = new HashSet<>();
        for (String p : patterns) {
            for (Long b : db.sql("SELECT book_id FROM books WHERE title LIKE ? AND status='ACTIVE' ORDER BY book_id LIMIT 2").param(p).query(Long.class).list()) {
                if (added.add(b)) {
                    try { lists.addEntry(listId, b, null, user); } catch (Exception ignored) { }
                }
            }
        }
    }

    private void wish(long user, String... patterns) {
        for (String p : patterns)
            db.sql("INSERT IGNORE INTO wishlist_entries(user_id, book_id) SELECT ?, book_id FROM books WHERE title LIKE ? ORDER BY book_id LIMIT 1").params(user, p).update();
    }
}
