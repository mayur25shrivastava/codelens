package com.codelens.eval;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class Stats {

    private Stats() {}

    public static double mean(List<Double> xs) {
        return xs.isEmpty() ? Double.NaN : xs.stream().mapToDouble(Double::doubleValue).sum() / xs.size();
    }

    /** Nearest-rank percentile (p in 1..100); NaN for an empty list. */
    public static double percentile(List<Long> xs, int p) {
        if (xs.isEmpty()) {
            return Double.NaN;
        }
        List<Long> s = new ArrayList<>(xs);
        Collections.sort(s);
        int rank = (int) Math.ceil(p / 100.0 * s.size());
        return s.get(Math.max(1, Math.min(rank, s.size())) - 1);
    }

    public record Spread(double mean, double min, double max, int runs) {
        public static Spread of(List<Double> xs) {
            return new Spread(Stats.mean(xs), Collections.min(xs), Collections.max(xs), xs.size());
        }
    }
}
