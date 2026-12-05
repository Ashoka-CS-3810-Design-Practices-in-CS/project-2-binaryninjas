package edu.ashoka.library.reco;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import edu.ashoka.library.catalogue.CatalogueService;
import edu.ashoka.library.core.RecoScorer;
import edu.ashoka.library.core.RecoScorer.Candidate;
import edu.ashoka.library.core.RecoScorer.Neighbour;
import org.springframework.context.annotation.Lazy;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.*;

/**
 * GET /users/me/recommendations (A5 §5.5): reads the user's seed books (loans, wishlist, list entries)
 * and interests, looks up co-occurrence neighbours from the nightly summary table, scores with RecoScorer
 * (min-heap top-k) and caches the result for 10 minutes in Caffeine. Cold start -> popular books labelled "popular".
 */
@Service
public class RecommendationService {
    private static final int K = 12, NEIGHBOURS = 20;
    private final JdbcClient db;
    private final CatalogueService catalogue;
    private final Cache<Long, Map<String, Object>> cache = Caffeine.newBuilder().expireAfterWrite(Duration.ofMinutes(10)).maximumSize(5000).build();

    public RecommendationService(JdbcClient db, @Lazy CatalogueService catalogue) { this.db = db; this.catalogue = catalogue; }

    public void evict(long userId) { cache.invalidate(userId); }
    public void evictAll() { cache.invalidateAll(); }

    public Map<String, Object> forUser(long userId) {
        Map<String, Object> cached = cache.getIfPresent(userId);
        if (cached != null) { Map<String, Object> c = new LinkedHashMap<>(cached); c.put("cached", true); return c; }
        Map<String, Object> fresh = compute(userId);
        cache.put(userId, fresh);
        return fresh;
    }

    private Map<String, Object> compute(long userId) {
        Set<Long> borrowed = new HashSet<>(db.sql("SELECT DISTINCT e.book_id FROM loans l JOIN book_copies c USING (copy_id) JOIN editions e USING (edition_id) WHERE l.user_id=?").param(userId).query(Long.class).list());
        Set<Long> wish = new HashSet<>(db.sql("SELECT book_id FROM wishlist_entries WHERE user_id=?").param(userId).query(Long.class).list());
        Set<Long> listed = new HashSet<>(db.sql("SELECT DISTINCT e.book_id FROM list_entries e JOIN list_members m ON m.list_id=e.list_id AND m.user_id=?").param(userId).query(Long.class).list());
        Set<Long> interests = new HashSet<>(db.sql("SELECT subject_id FROM user_interests WHERE user_id=?").param(userId).query(Long.class).list());
        Set<Long> seeds = new LinkedHashSet<>();
        seeds.addAll(borrowed); seeds.addAll(wish); seeds.addAll(listed);

        Map<Long, String> subjectNames = new HashMap<>();
        db.sql("SELECT subject_id, name FROM subjects").query((rs, i) -> subjectNames.put(rs.getLong(1), rs.getString(2))).list();

        Map<Long, List<Neighbour>> neighbours = new HashMap<>();
        Map<Long, String> seedTitles = new HashMap<>();
        for (Long s : seeds) {
            neighbours.put(s, db.sql("SELECT book_b, cnt FROM cooccurrence WHERE book_a=? ORDER BY cnt DESC LIMIT ?").params(s, NEIGHBOURS)
                    .query((rs, i) -> new Neighbour(rs.getLong(1), rs.getInt(2), s)).list());
        }
        if (!seeds.isEmpty())
            db.sql("SELECT book_id, title FROM books WHERE book_id IN (:ids)").param("ids", seeds).query((rs, i) -> seedTitles.put(rs.getLong(1), rs.getString(2))).list();

        // candidate pool: co-occurrence neighbours + books in interest subjects + popular books (cold-start)
        Set<Long> pool = new HashSet<>();
        neighbours.values().forEach(l -> l.forEach(n -> pool.add(n.bookId())));
        if (!interests.isEmpty())
            pool.addAll(db.sql("SELECT DISTINCT bs.book_id FROM book_subjects bs JOIN books b ON b.book_id=bs.book_id AND b.status='ACTIVE' WHERE bs.subject_id IN (:s) LIMIT 400")
                    .param("s", interests).query(Long.class).list());
        Map<Long, Integer> popularity = new HashMap<>();
        db.sql("SELECT book_id, score FROM popular_books WHERE window_days=30").query((rs, i) -> popularity.put(rs.getLong(1), rs.getInt(2))).list();
        pool.addAll(popularity.keySet());

        Map<Long, Candidate> info = new HashMap<>();
        if (!pool.isEmpty()) {
            Map<Long, Set<Long>> subj = new HashMap<>();
            db.sql("SELECT book_id, subject_id FROM book_subjects WHERE book_id IN (:p)").param("p", pool)
                    .query((rs, i) -> subj.computeIfAbsent(rs.getLong(1), x -> new HashSet<>()).add(rs.getLong(2))).list();
            Map<Long, Integer> listFreq = new HashMap<>();
            db.sql("SELECT e.book_id, COUNT(*) FROM list_entries e JOIN reading_lists l USING (list_id) WHERE l.visibility<>'PRIVATE' AND e.book_id IN (:p) GROUP BY e.book_id")
                    .param("p", pool).query((rs, i) -> listFreq.put(rs.getLong(1), rs.getInt(2))).list();
            Set<Long> active = new HashSet<>(db.sql("SELECT book_id FROM books WHERE status='ACTIVE' AND book_id IN (:p)").param("p", pool).query(Long.class).list());
            for (Long b : pool) if (active.contains(b))
                info.put(b, new Candidate(b, subj.getOrDefault(b, Set.of()), listFreq.getOrDefault(b, 0), popularity.getOrDefault(b, 0)));
        }
        Set<Long> exclude = new HashSet<>(seeds);
        neighbours.values().forEach(l -> l.removeIf(n -> !info.containsKey(n.bookId())));
        List<RecoScorer.Scored> scored = RecoScorer.score(neighbours, seedTitles, info, interests, subjectNames, exclude, K);

        boolean coldStart = seeds.isEmpty() && interests.isEmpty();
        List<Map<String, Object>> items = new ArrayList<>();
        Map<Long, Map<String, Object>> cards = new HashMap<>();
        for (var c : catalogue.cards(scored.stream().map(RecoScorer.Scored::bookId).toList())) cards.put(((Number) c.get("id")).longValue(), c);
        for (var s : scored) {
            Map<String, Object> card = cards.get(s.bookId());
            if (card == null) continue;
            Map<String, Object> m = new LinkedHashMap<>(card);
            m.put("score", s.score());
            m.put("reasons", s.reasons());
            m.put("label", coldStart || s.reasons().stream().allMatch(r -> r.startsWith("Popular")) ? "popular" : "for you");
            items.add(m);
        }
        if (items.isEmpty()) { // nothing scored yet (e.g. analytics never ran): fall back to most-copied titles
            List<Long> ids = db.sql("""
                SELECT e.book_id FROM book_copies c JOIN editions e USING (edition_id) JOIN books b ON b.book_id=e.book_id AND b.status='ACTIVE'
                GROUP BY e.book_id ORDER BY COUNT(*) DESC, e.book_id LIMIT ?""").param(K).query(Long.class).list();
            for (var c : catalogue.cards(ids)) {
                if (exclude.contains(((Number) c.get("id")).longValue())) continue;
                Map<String, Object> m = new LinkedHashMap<>(c);
                m.put("score", 0); m.put("reasons", List.of("Widely held in the library collection")); m.put("label", "popular");
                items.add(m);
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("items", items);
        out.put("coldStart", coldStart);
        out.put("seedCount", seeds.size());
        out.put("generatedAt", new Date());
        out.put("cached", false);
        out.put("method", "Rule-based: co-occurrence x" + RecoScorer.W_COOCCUR + " + interest match x" + RecoScorer.W_SUBJECT
                + " + list frequency x" + RecoScorer.W_LIST + " + 30-day popularity x" + RecoScorer.W_POPULAR + "; top-" + K + " via min-heap");
        return out;
    }
}
