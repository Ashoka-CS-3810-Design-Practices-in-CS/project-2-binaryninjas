package edu.ashoka.library.core;

import java.util.*;

/**
 * A4 A3: rule-based recommendation ("readers also borrowed" + subject affinity).
 * cand[b2] += w1*cnt for co-occurring neighbours of each seed;
 * cand[b2] += w2*subjectMatch + w3*listFrequency + w4*popularity;
 * excludes already-borrowed/seed books; top-k via min-heap. Each candidate keeps human-readable reasons.
 */
public final class RecoScorer {
    public static final double W_COOCCUR = 3.0, W_SUBJECT = 2.0, W_LIST = 0.5, W_POPULAR = 0.3;

    public record Neighbour(long bookId, int count, long viaSeed) {}
    public record Candidate(long bookId, Set<Long> subjects, int listFrequency, int popularity) {}
    public record Scored(long bookId, double score, List<String> reasons) {}

    private RecoScorer() {}

    public static List<Scored> score(Map<Long, List<Neighbour>> neighboursBySeed,
                                     Map<Long, String> seedTitles,
                                     Map<Long, Candidate> candidateInfo,
                                     Set<Long> interestSubjects,
                                     Map<Long, String> subjectNames,
                                     Set<Long> exclude,
                                     int k) {
        Map<Long, Double> cand = new HashMap<>();
        Map<Long, LinkedHashSet<String>> why = new HashMap<>();
        for (var e : neighboursBySeed.entrySet()) {
            for (Neighbour n : e.getValue()) {
                if (exclude.contains(n.bookId())) continue;
                cand.merge(n.bookId(), W_COOCCUR * n.count(), Double::sum);
                why.computeIfAbsent(n.bookId(), x -> new LinkedHashSet<>())
                   .add("Readers of “" + seedTitles.getOrDefault(n.viaSeed(), "a book you read") + "” also borrowed this");
            }
        }
        // candidates from interests / popularity (cold-start friendly) are passed in candidateInfo too
        for (Long b : candidateInfo.keySet()) if (!exclude.contains(b)) cand.putIfAbsent(b, 0.0);
        for (var e : cand.entrySet()) {
            Candidate c = candidateInfo.get(e.getKey());
            if (c == null) continue;
            double add = 0;
            for (Long s : c.subjects()) {
                if (interestSubjects.contains(s)) {
                    add += W_SUBJECT;
                    why.computeIfAbsent(e.getKey(), x -> new LinkedHashSet<>())
                       .add("Matches your interest in " + subjectNames.getOrDefault(s, "this subject"));
                    break;
                }
            }
            if (c.listFrequency() > 0) {
                add += W_LIST * c.listFrequency();
                why.computeIfAbsent(e.getKey(), x -> new LinkedHashSet<>())
                   .add("Appears on " + c.listFrequency() + " reading list" + (c.listFrequency() == 1 ? "" : "s"));
            }
            if (c.popularity() > 0) {
                add += W_POPULAR * c.popularity();
                if (why.getOrDefault(e.getKey(), new LinkedHashSet<>()).isEmpty())
                    why.computeIfAbsent(e.getKey(), x -> new LinkedHashSet<>()).add("Popular in the library this month");
            }
            e.setValue(e.getValue() + add);
        }
        cand.values().removeIf(v -> v <= 0);
        List<Scored> out = new ArrayList<>();
        for (var e : TopK.select(cand, k)) {
            out.add(new Scored(e.getKey(), Math.round(e.getValue() * 100) / 100.0,
                    new ArrayList<>(why.getOrDefault(e.getKey(), new LinkedHashSet<>()))));
        }
        return out;
    }
}
