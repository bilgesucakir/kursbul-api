package com.kursbul.api.admin;

import static org.assertj.core.api.Assertions.assertThat;

import com.kursbul.api.support.AdminTestBase;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

/** The admin's transit stop replacement (doc 23 section 11): the owner's rules per stop, the whole list replaced, logged for the team. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AdminTransitStopsTest extends AdminTestBase {

    private Login admin;

    @BeforeEach
    void fixture() throws Exception {
        if (admin == null) {
            admin = admin();
        }
    }

    private String locationOf(Org o) {
        return jdbc.queryForObject("select id::text from location where provider_id = ?::uuid limit 1", String.class, o.providerId());
    }

    private static Map<String, Object> stop(String name, String mode) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("stopName", name);
        m.put("mode", mode);
        m.put("lineRefs", List.of("M2"));
        m.put("distanceM", 250);
        return m;
    }

    private static String body(String note, List<Map<String, Object>> stops) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("note", note);
        m.put("stops", stops);
        return toJson(m);
    }

    private static String url(Org o, String locationId) {
        return "/api/v1/admin/providers/" + o.providerId() + "/locations/" + locationId + "/transit-stops";
    }

    @Test
    void theListIsReplacedAndTheTeamSeesTheNoteButNoStopNames() throws Exception {
        Org o = org();
        String loc = locationOf(o);
        postAs(o.owner(), "/api/v1/providers/" + o.providerId() + "/locations/" + loc + "/transit-stops", toJson(stop("Eski Durak", "BUS")));
        assertThat(count("select count(*) from location_transit_stop where location_id = ?::uuid", loc)).isEqualTo(1);

        String json = ok("PUT", admin, url(o, loc), body("Duraklar güncellendi", List.of(stop("Yeni Durak A", "METRO"), stop("Yeni Durak B", "BUS"))), 200);
        assertThat(read(json, "$.length()").toString()).isEqualTo("2");
        assertThat(count("select count(*) from location_transit_stop where location_id = ?::uuid", loc)).isEqualTo(2);
        assertThat(count("select count(*) from location_transit_stop where location_id = ?::uuid and stop_name = 'Eski Durak'", loc)).isZero();

        List<Map<String, Object>> rows = logRows("ADMIN_EDITED", loc);
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0)).containsEntry("actor_role", "ADMIN").containsEntry("provider", o.providerId()).containsEntry("target_type", "LOCATION");
        assertThat((String) rows.get(0).get("details")).contains("transitStops", "Duraklar güncellendi").doesNotContain("Yeni Durak");
        assertThat(ok("GET", o.owner(), "/api/v1/providers/" + o.providerId() + "/activity?actorKind=ADMIN", null, 200)).contains("Duraklar güncellendi");

        // An empty list clears them.
        ok("PUT", admin, url(o, loc), body("Temizlendi", List.of()), 200);
        assertThat(count("select count(*) from location_transit_stop where location_id = ?::uuid", loc)).isZero();
    }

    @Test
    void theOwnersRulesApplyPerStopAndTheListIsCapped() throws Exception {
        Org o = org();
        String loc = locationOf(o);
        ok("PUT", admin, url(o, loc), body("Ilk", List.of(stop("Kalır Durak", "BUS"))), 200);
        Map<String, Object> gtfs = stop("GTFS Durak", "BUS");
        gtfs.put("source", "GTFS");
        assertThat(errorCode("PUT", admin, url(o, loc), body("Kural", List.of(gtfs)), 400)).isEqualTo("INVALID_TRANSIT_SOURCE");
        assertThat(errorCode("PUT", admin, url(o, loc), body("Kural", List.of(stop(" ", "BUS"))), 400)).isEqualTo("VALIDATION_FAILED");
        List<Map<String, Object>> many = new ArrayList<>();
        for (int i = 0; i < 31; i++) {
            many.add(stop("Durak " + i, "BUS"));
        }
        assertThat(errorCode("PUT", admin, url(o, loc), body("Çok", many), 409)).isEqualTo("TRANSIT_STOP_LIMIT_REACHED");
        // A failed replacement changes nothing.
        assertThat(count("select count(*) from location_transit_stop where location_id = ?::uuid and stop_name = 'Kalır Durak'", loc)).isEqualTo(1);
        assertThat(errorCode("PUT", admin, url(o, loc), "{\"stops\":[]}", 400)).isEqualTo("VALIDATION_FAILED");
    }

    @Test
    void anotherProvidersLocationIs404AndNonAdminsAre403() throws Exception {
        Org o = org();
        Org other = org();
        String foreign = locationOf(other);
        assertThat(errorCode("PUT", admin, url(o, foreign), body("Yanlış", List.of(stop("Durak", "BUS"))), 404)).isEqualTo("LOCATION_NOT_FOUND");
        assertThat(count("select count(*) from location_transit_stop where location_id = ?::uuid", foreign)).isZero();
        assertThat(errorCode("PUT", o.owner(), url(o, locationOf(o)), body("Sahip", List.of(stop("Durak", "BUS"))), 403)).isEqualTo("FORBIDDEN");
    }
}
