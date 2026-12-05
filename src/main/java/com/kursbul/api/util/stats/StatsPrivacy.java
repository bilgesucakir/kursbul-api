package com.kursbul.api.util.stats;

import com.kursbul.api.dto.stats.PrivateBucket;
import com.kursbul.api.dto.stats.PrivateCount;
import java.util.ArrayList;
import java.util.List;

/**
 * The minimum group size rule of the provider stats (doc 10 section 3, doc 22 section "Privacy"): a group of fewer than
 * {@link #MIN_GROUP} people is never shown as a number. Pure functions, no database.
 * <p>Two methods, chosen by what the buckets are:
 * <ul>
 *   <li><b>Ordered ranges</b> (age bands, grades): {@link #mergeSmall} joins a small bucket with its neighbour until the
 *       group has at least 5. Every bucket shown is then 5 or more and the buckets add up to the total, so nothing is
 *       hidden and nothing can be worked out by subtracting. Only when the whole total is below 5 is it returned as one
 *       suppressed bucket ({@code count: null, suppressed: true}).</li>
 *   <li><b>Separate categories</b> (gender, yes / no): {@link #suppressCategories} returns a bucket of 1 to 4 as
 *       {@code count: null, suppressed: true}. When exactly one bucket is hidden, the smallest other non-empty bucket is
 *       hidden as well (complementary suppression), because the total is known elsewhere and the one hidden value would
 *       otherwise be total minus the visible ones.</li>
 * </ul>
 * A count of 0 is shown as 0: it describes nobody.
 */
public final class StatsPrivacy {

    public static final int MIN_GROUP = 5;

    private StatsPrivacy() {
    }

    /** One ordered range with its raw count; {@code to} null = open ended (for example 18 and older). */
    public record Band(int from, Integer to, long count) {
    }

    /** A single number: shown when 0 or at least 5, else suppressed. */
    public static PrivateCount single(long n) {
        return n > 0 && n < MIN_GROUP ? PrivateCount.hidden() : PrivateCount.of(n);
    }

    /** Merges small ranges as described above. The bands must be in order. Empty list when there is nobody. */
    public static List<PrivateBucket> mergeSmall(List<Band> ordered) {
        long total = ordered.stream().mapToLong(Band::count).sum();
        if (total == 0) {
            return List.of();
        }
        if (total < MIN_GROUP) {
            Band first = ordered.stream().filter(b -> b.count() > 0).findFirst().orElseThrow();
            Band last = ordered.stream().filter(b -> b.count() > 0).reduce((a, b) -> b).orElseThrow();
            return List.of(new PrivateBucket(first.from(), last.to(), null, true));
        }
        List<long[]> counts = new ArrayList<>();      // {count}
        List<int[]> from = new ArrayList<>();         // {from}
        List<Integer> to = new ArrayList<>();         // to, null = open
        Integer accFrom = null;
        Integer accTo = null;
        long acc = 0;
        for (Band b : ordered) {
            if (accFrom == null) {
                if (b.count() == 0) {
                    continue; // leading empty ranges are left out
                }
                accFrom = b.from();
            }
            acc += b.count();
            accTo = b.to();
            if (acc >= MIN_GROUP) {
                counts.add(new long[] {acc});
                from.add(new int[] {accFrom});
                to.add(accTo);
                accFrom = null;
                acc = 0;
            }
        }
        if (accFrom != null && acc > 0) {
            // A small rest at the end joins the last group.
            int last = counts.size() - 1;
            counts.get(last)[0] += acc;
            to.set(last, accTo);
        }
        List<PrivateBucket> out = new ArrayList<>();
        for (int i = 0; i < counts.size(); i++) {
            out.add(new PrivateBucket(from.get(i)[0], to.get(i), counts.get(i)[0], false));
        }
        return out;
    }

    /** Separate categories, see the class comment. The result has the same order and size as the input. */
    public static List<PrivateCount> suppressCategories(long... counts) {
        boolean[] hide = new boolean[counts.length];
        int hidden = 0;
        for (int i = 0; i < counts.length; i++) {
            if (counts[i] > 0 && counts[i] < MIN_GROUP) {
                hide[i] = true;
                hidden++;
            }
        }
        if (hidden == 1) {
            int smallest = -1;
            for (int i = 0; i < counts.length; i++) {
                if (!hide[i] && counts[i] > 0 && (smallest < 0 || counts[i] < counts[smallest])) {
                    smallest = i;
                }
            }
            if (smallest >= 0) {
                hide[smallest] = true;
            }
        }
        List<PrivateCount> out = new ArrayList<>();
        for (int i = 0; i < counts.length; i++) {
            out.add(hide[i] ? PrivateCount.hidden() : PrivateCount.of(counts[i]));
        }
        return out;
    }
}
