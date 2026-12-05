package com.kursbul.api.util.export;

import com.kursbul.api.dto.stats.StatsPeriod;
import java.util.LinkedHashMap;
import java.util.Map;

/** Static helpers shared by the export services. */
public final class ExportSupport {

    private ExportSupport() {
    }

    public static Map<String, Object> periodDetails(StatsPeriod period) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("from", period.from().toString());
        details.put("to", period.to().toString());
        return details;
    }
}
