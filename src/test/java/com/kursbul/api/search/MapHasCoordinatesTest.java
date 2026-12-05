package com.kursbul.api.search;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import com.kursbul.api.support.SearchTestBase;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * The map reads {@code show_exact_address and has_coordinates} (V22, doc 18), not a guess from the distance to the district centre:
 * a venue whose real pin happens to be the district centre IS on the map, an old row that shows its address without a pin is NOT,
 * and a venue with a pin but a hidden address is not.
 */
class MapHasCoordinatesTest extends SearchTestBase {

    private Map<String, Object> venueCourse(String name, String venueId) {
        Map<String, Object> m = courseBody("SPORTS", name);
        m.put("locationMode", "VENUE");
        m.put("locationId", venueId);
        return m;
    }

    @Test
    void thePinFlagDecidesWhoIsOnTheMap() throws Exception {
        String tag = newTag();
        int district = districtId(34, 0);
        double lat = jdbc.queryForObject("select st_y(centroid::geometry) from district where id = ?", Double.class, district);
        double lng = jdbc.queryForObject("select st_x(centroid::geometry) from district where id = ?", Double.class, district);
        Login owner = manager();
        String provider = createProviderNamed(owner, "CLUB", tag + " Kulup");

        // A real pin exactly on the district centre, address shown: on the map.
        String onCentre = venueShown(owner, provider, district, lat, lng, true, true, "ADDR-C-" + tag, "HALL-C-" + tag);
        // A real pin, address hidden: not on the map.
        String hidden = venueShown(owner, provider, district, lat + 0.01, lng, false, "ADDR-H-" + tag, "HALL-H-" + tag);
        // An old row: shows its address, never had a pin (created hidden, then switched in the database, as before V22).
        String legacy = venueShown(owner, provider, district, lat + 0.02, lng, false, "ADDR-L-" + tag, "HALL-L-" + tag);
        jdbc.update("update location set show_exact_address = true, has_coordinates = false where id = ?::uuid", legacy);

        String onCentreCourse = publish(owner, provider, venueCourse(tag + " Merkez", onCentre));
        String hiddenCourse = publish(owner, provider, venueCourse(tag + " Gizli", hidden));
        String legacyCourse = publish(owner, provider, venueCourse(tag + " Eski", legacy));

        String json = publicOk("/api/v1/courses/map?q=" + tag + "&districtId=" + district);
        List<String> ids = JsonPath.read(json, "$.pins[*].courses[*].id");

        assertThat(ids).containsExactly(onCentreCourse);
        assertThat(json).doesNotContain(hiddenCourse).doesNotContain(legacyCourse).doesNotContain("ADDR-");
        // The old row keeps working in the normal list, just not on the map.
        assertThat(JsonPath.<List<String>>read(publicOk("/api/v1/courses/search?q=" + tag + "&size=50&districtId=" + district), "$.items[*].id"))
                .contains(onCentreCourse, hiddenCourse, legacyCourse);
    }
}
