package com.kursbul.api.util.search;

import com.kursbul.api.dto.search.PublicTransitStopResponse;
import com.kursbul.api.entity.location.enums.TransitMode;
import com.kursbul.api.entity.location.enums.WheelchairAccess;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;

/**
 * Saved transit stops for the public pages (doc 18). Only stops of a venue with {@code show_exact_address} are ever selected
 * (stops would reveal the place of a hidden venue), and only confirmed ones (all saved rows are).
 */
public final class PublicTransitStops {

    /** Columns read by {@link #read}; the caller adds the join to {@code location l} and its own conditions. */
    public static final String COLUMNS = "s.location_id, s.stop_name, s.mode, s.line_refs, s.distance_m, s.wheelchair";
    public static final String VISIBLE = "l.show_exact_address and s.confirmed_by_provider";
    public static final String ORDER = "s.distance_m nulls last, s.stop_name, s.id";

    private PublicTransitStops() {
    }

    public static PublicTransitStopResponse read(ResultSet rs) throws SQLException {
        java.sql.Array array = rs.getArray("line_refs");
        List<String> refs = array == null ? List.of() : List.of((String[]) array.getArray());
        int distance = rs.getInt("distance_m");
        Integer distanceM = rs.wasNull() ? null : distance;
        String wheelchair = rs.getString("wheelchair");
        return new PublicTransitStopResponse(rs.getString("stop_name"), TransitMode.valueOf(rs.getString("mode")), refs, distanceM,
                wheelchair == null ? WheelchairAccess.UNKNOWN : WheelchairAccess.valueOf(wheelchair));
    }
}
