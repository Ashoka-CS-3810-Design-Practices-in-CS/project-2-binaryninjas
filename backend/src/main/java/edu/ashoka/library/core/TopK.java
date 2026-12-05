package edu.ashoka.library.core;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

/** Top-k selection with a size-k min-heap: O(C log k) time, O(k) extra space (A4 A3/A4). */
public final class TopK {
    private TopK() {}

    public static <K extends Comparable<K>> List<Map.Entry<K, Double>> select(Map<K, Double> scores, int k) {
        Comparator<Map.Entry<K, Double>> cmp = Map.Entry.<K, Double>comparingByValue()
                .thenComparing(Map.Entry.<K, Double>comparingByKey().reversed()); // deterministic tie-break
        PriorityQueue<Map.Entry<K, Double>> heap = new PriorityQueue<>(cmp);
        for (Map.Entry<K, Double> e : scores.entrySet()) {
            if (heap.size() < k) heap.add(e);
            else if (cmp.compare(e, heap.peek()) > 0) { heap.poll(); heap.add(e); }
        }
        List<Map.Entry<K, Double>> out = new ArrayList<>(heap);
        out.sort(cmp.reversed());
        return out;
    }
}
