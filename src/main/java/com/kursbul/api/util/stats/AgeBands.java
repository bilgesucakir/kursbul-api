package com.kursbul.api.util.stats;

import com.kursbul.api.entity.stats.enums.AgeBand;
import com.kursbul.api.util.stats.StatsPrivacy.Band;
import java.util.ArrayList;
import java.util.List;

/**
 * The age bands of the stats, the same cut-offs as the nightly demand aggregation (UNDER_6, 6-9, 10-12, 13-15, 16-17,
 * 18 and older). {@code ANY} (a search without an age) is not an age and is not part of the ordered list.
 */
public final class AgeBands {

    private static final AgeBand[] ORDER = {AgeBand.UNDER_6, AgeBand.AGE_6_9, AgeBand.AGE_10_12, AgeBand.AGE_13_15, AgeBand.AGE_16_17,
            AgeBand.AGE_18_PLUS};
    private static final int[] FROM = {0, 6, 10, 13, 16, 18};
    private static final int[] TO = {5, 9, 12, 15, 17, -1};

    private AgeBands() {
    }

    public static AgeBand of(int age) {
        for (int i = ORDER.length - 1; i >= 0; i--) {
            if (age >= FROM[i]) {
                return ORDER[i];
            }
        }
        return ORDER[0];
    }

    public static int index(AgeBand band) {
        return band.ordinal(); // UNDER_6 ... AGE_18_PLUS are the first six constants
    }

    /** The six bands in order with the given counts (an array of 6, indexed like {@link #index}). */
    public static List<Band> ordered(long[] counts) {
        List<Band> out = new ArrayList<>();
        for (int i = 0; i < ORDER.length; i++) {
            out.add(new Band(FROM[i], TO[i] < 0 ? null : TO[i], counts[i]));
        }
        return out;
    }

    static AgeBand[] bands() {
        return ORDER.clone();
    }
}
