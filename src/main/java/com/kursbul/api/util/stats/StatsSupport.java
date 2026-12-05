package com.kursbul.api.util.stats;

import com.kursbul.api.entity.application.enums.RejectionReason;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.Map;

/** Static helpers shared by the stats services. */
public final class StatsSupport {

    private StatsSupport() {
    }

    /** part / whole as a fraction with 4 decimals; null without a whole. */
    public static BigDecimal rate(long part, long whole) {
        if (whole <= 0) {
            return null;
        }
        return BigDecimal.valueOf(part).divide(BigDecimal.valueOf(whole), 4, RoundingMode.HALF_UP);
    }

    public static Map<String, Long> reasons() {
        Map<String, Long> m = new LinkedHashMap<>();
        for (RejectionReason r : RejectionReason.values()) {
            m.put(r.name(), 0L);
        }
        m.put("NONE", 0L);
        return m;
    }
}
