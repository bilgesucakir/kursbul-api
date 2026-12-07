package com.kursbul.api.provider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.kursbul.api.support.ProviderTestBase;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

class LocationAndServiceAreaTest extends ProviderTestBase {

    private int istanbul() {
        return districtId(34, 0);
    }

    private MvcResult createLoc(Login who, String providerId, String body) throws Exception {
        return postAs(who, "/api/v1/providers/" + providerId + "/locations", body);
    }

    private static String plusField(String json, String fields) {
        return json.substring(0, json.length() - 1) + "," + fields + "}";
    }

    private List<String> primaryIds(String providerId) {
        return jdbc.queryForList("select id::text from location where provider_id = ?::uuid and is_primary", String.class, providerId);
    }

    @Test
    void createLocationReturnsDistrictCityAnswersAndCoordinates() throws Exception {
        Login owner = manager();
        String providerId = read(createProvider(owner, "CLUB"), "$.id");
        String body = plusField(locationBody(istanbul(), 40.9923, 29.0286, true, ALL_ANSWERS, null), "\"otherAccessibilityText\":\"hearing loop\"");
        mvc.perform(authed(postJson("/api/v1/providers/" + providerId + "/locations", body), owner.token()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.primary").value(true))
                .andExpect(jsonPath("$.version").value(0))
                .andExpect(jsonPath("$.cityName").value("İstanbul"))
                .andExpect(jsonPath("$.districtName").isNotEmpty())
                .andExpect(jsonPath("$.latitude").value(40.9923))
                .andExpect(jsonPath("$.longitude").value(29.0286))
                .andExpect(jsonPath("$.accessibility.STEP_FREE_ACCESS").value(true))
                .andExpect(jsonPath("$.accessibility.LIFT_OR_SINGLE_FLOOR").value(false))
                .andExpect(jsonPath("$.otherAccessibilityText").value("hearing loop"))
                .andExpect(jsonPath("$.transitStops.length()").value(0));
        assertThat(jdbc.queryForObject("select count(*) from location_accessibility a join location l on l.id = a.location_id where l.provider_id = ?::uuid",
                Integer.class, providerId)).isEqualTo(5);
        // The stored point is a real geography point (longitude first).
        assertThat(jdbc.queryForObject("select round(st_x(geo::geometry)::numeric, 4)::float8 from location where provider_id = ?::uuid", Double.class, providerId))
                .isEqualTo(29.0286);
    }

    @Test
    void locationValidation() throws Exception {
        Login owner = manager();
        String providerId = read(createProvider(owner, "CLUB"), "$.id");
        int d = istanbul();

        // Incomplete accessibility: missing, null and absent answers are all listed.
        MvcResult none = createLoc(owner, providerId, locationBody(d, 41, 29, false, null, null));
        assertThat(none.getResponse().getStatus()).isEqualTo(400);
        assertThat(none.getResponse().getContentAsString()).contains("ACCESSIBILITY_INCOMPLETE", "STEP_FREE_ACCESS", "ACCESSIBLE_PARKING");
        MvcResult partial = createLoc(owner, providerId, locationBody(d, 41, 29, false,
                "{\"STEP_FREE_ACCESS\":true,\"ACCESSIBLE_TOILET\":null}", null));
        assertThat(partial.getResponse().getContentAsString()).contains("ACCESSIBILITY_INCOMPLETE", "ACCESSIBLE_TOILET", "LIFT_OR_SINGLE_FLOOR")
                .doesNotContain("STEP_FREE_ACCESS");
        assertThat(createLoc(owner, providerId, locationBody(d, 41, 29, false, "{\"NOT_A_FEATURE\":true}", null)).getResponse().getContentAsString())
                .contains("INVALID_REQUEST");

        // Outside Turkey.
        for (double[] p : new double[][]{{51.5, -0.12}, {0, 0}, {48.85, 2.35}, {41, 60}, {30, 35}}) {
            MvcResult r = createLoc(owner, providerId, locationBody(d, p[0], p[1], false, ALL_ANSWERS, null));
            assertThat(r.getResponse().getStatus()).as(p[0] + "," + p[1]).isEqualTo(400);
            assertThat(r.getResponse().getContentAsString()).contains("LOCATION_OUTSIDE_TURKEY");
        }
        // Other bad input.
        assertThat(createLoc(owner, providerId, locationBody(999_999, 41, 29, false, ALL_ANSWERS, null)).getResponse().getContentAsString())
                .contains("UNKNOWN_DISTRICT");
        assertThat(createLoc(owner, providerId, plusField(locationBody(d, 41, 29, false, ALL_ANSWERS, null), "\"neighborhoodId\":999999999"))
                .getResponse().getContentAsString()).contains("UNKNOWN_NEIGHBORHOOD");
        int otherDistrictNeighborhood = jdbc.queryForObject("select n.id from neighborhood n where n.district_id <> ? limit 1", Integer.class, d);
        assertThat(createLoc(owner, providerId, plusField(locationBody(d, 41, 29, false, ALL_ANSWERS, null), "\"neighborhoodId\":" + otherDistrictNeighborhood))
                .getResponse().getContentAsString()).contains("UNKNOWN_NEIGHBORHOOD");
        int ownNeighborhood = jdbc.queryForObject("select n.id from neighborhood n where n.district_id = ? limit 1", Integer.class, d);
        assertThat(createLoc(owner, providerId, plusField(locationBody(d, 41, 29, false, ALL_ANSWERS, null), "\"neighborhoodId\":" + ownNeighborhood))
                .getResponse().getStatus()).isEqualTo(201);
        assertThat(createLoc(owner, providerId, "{\"addressLine\":\" \",\"districtId\":" + d + ",\"latitude\":41,\"longitude\":29,\"accessibility\":" + ALL_ANSWERS + "}")
                .getResponse().getContentAsString()).contains("VALIDATION_FAILED");
        assertThat(createLoc(owner, providerId, plusField(locationBody(d, 41, 29, false, ALL_ANSWERS, null), "\"providerId\":\"" + providerId + "\""))
                .getResponse().getContentAsString()).contains("INVALID_REQUEST");
        // Only the one valid location above exists.
        assertThat(jdbc.queryForObject("select count(*) from location where provider_id = ?::uuid", Integer.class, providerId)).isEqualTo(1);
    }

    @Test
    void settingAPrimaryLocationUnsetsTheOtherOne() throws Exception {
        Login owner = manager();
        String providerId = read(createProvider(owner, "CLUB"), "$.id");
        String base = "/api/v1/providers/" + providerId + "/locations";
        String a = read(createLocation(owner, providerId, true), "$.id");
        String b = read(createLocation(owner, providerId, true), "$.id");
        assertThat(primaryIds(providerId)).containsExactly(b);

        // A lost its primary flag when B became primary, which bumped its version (0 to 1). Update A to primary: B loses it in the same call.
        MvcResult upd = mvc.perform(authed(putJson(base + "/" + a, locationBody(istanbul(), 41, 29.1, true, ALL_ANSWERS, 1)), owner.token()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.primary").value(true)).andExpect(jsonPath("$.version").value(2)).andReturn();
        assertThat(upd.getResponse().getContentAsString()).contains("29.1");
        assertThat(primaryIds(providerId)).containsExactly(a);
        mvc.perform(authed(get(base), owner.token())).andExpect(jsonPath("$.length()").value(2));
        mvc.perform(authed(get(base + "/" + b), owner.token())).andExpect(jsonPath("$.primary").value(false));

        // A saved with primary=false: no primary at all, and the provider is incomplete again.
        mvc.perform(authed(putJson(base + "/" + a, locationBody(istanbul(), 41, 29.1, false, ALL_ANSWERS, 2)), owner.token()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.primary").value(false));
        assertThat(primaryIds(providerId)).isEmpty();
        mvc.perform(authed(get("/api/v1/providers/" + providerId), owner.token())).andExpect(jsonPath("$.completeness.complete").value(false));
    }

    @Test
    void locationUpdateUsesOptimisticLocking() throws Exception {
        Login owner = manager();
        String providerId = read(createProvider(owner, "CLUB"), "$.id");
        String id = read(createLocation(owner, providerId, false), "$.id");
        String url = "/api/v1/providers/" + providerId + "/locations/" + id;

        mvc.perform(authed(putJson(url, locationBody(istanbul(), 41, 29, false, ALL_ANSWERS, 0)), owner.token()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1));
        mvc.perform(authed(putJson(url, locationBody(istanbul(), 41, 29, false, ALL_ANSWERS, 0)), owner.token()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STALE_VERSION"));
        mvc.perform(authed(putJson(url, locationBody(istanbul(), 41, 29, false, ALL_ANSWERS, null)), owner.token()))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VERSION_REQUIRED"));
        // Changing only an accessibility answer is a change too, and incomplete answers are refused on update as well.
        String flipped = "{\"STEP_FREE_ACCESS\":false,\"LIFT_OR_SINGLE_FLOOR\":false,\"ACCESSIBLE_TOILET\":true,"
                + "\"ACCESSIBLE_CHANGING_ROOM\":false,\"ACCESSIBLE_PARKING\":true}";
        mvc.perform(authed(putJson(url, locationBody(istanbul(), 41, 29, false, flipped, 1)), owner.token()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.accessibility.STEP_FREE_ACCESS").value(false)).andExpect(jsonPath("$.version").value(2));
        mvc.perform(authed(putJson(url, locationBody(istanbul(), 41, 29, false, "{\"STEP_FREE_ACCESS\":true}", 2)), owner.token()))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ACCESSIBILITY_INCOMPLETE"));
        mvc.perform(authed(putJson(url, locationBody(istanbul(), 60, 29, false, ALL_ANSWERS, 2)), owner.token()))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("LOCATION_OUTSIDE_TURKEY"));
        assertThat(jdbc.queryForList("select details::text from activity_log where provider_id = ?::uuid and action = 'LOCATION_UPDATED' order by id",
                String.class, providerId).get(1)).contains("accessibility");
    }

    @Test
    void staffCanEdit_andOtherProvidersCannotReachALocation() throws Exception {
        Login owner = manager();
        String providerId = read(createProvider(owner, "CLUB"), "$.id");
        String locationId = read(createLocation(owner, providerId, true), "$.id");
        String base = "/api/v1/providers/" + providerId + "/locations";
        Login staff = manager();
        addMember(providerId, staff.accountId(), "STAFF");
        Login other = manager();
        String otherProviderId = read(createProvider(other, "CLUB"), "$.id");
        createLocation(other, otherProviderId, true);
        String stop = "{\"stopName\":\"M4 Kadikoy\",\"mode\":\"METRO\"}";

        mvc.perform(authed(get(base), staff.token())).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
        mvc.perform(authed(get(base + "/" + locationId), staff.token())).andExpect(status().isOk());
        mvc.perform(authed(get(base + "/" + locationId + "/transit-stops"), staff.token())).andExpect(status().isOk());
        // Staff may edit locations and transit stops (owner decision 2026-12-06).
        MvcResult staffCreated = createLoc(staff, providerId, locationBody(istanbul(), 41, 29, false, ALL_ANSWERS, null));
        assertThat(staffCreated.getResponse().getStatus()).isEqualTo(201);
        String staffLocationId = read(staffCreated.getResponse().getContentAsString(), "$.id");
        mvc.perform(authed(putJson(base + "/" + locationId, locationBody(istanbul(), 41, 29, true, ALL_ANSWERS, 0)), staff.token()))
                .andExpect(status().isOk());
        assertThat(postAs(staff, base + "/" + locationId + "/transit-stops", stop).getResponse().getStatus()).isEqualTo(201);
        mvc.perform(authed(delete(base + "/" + staffLocationId), staff.token())).andExpect(status().is2xxSuccessful());

        // Someone else's manager: 403 on this provider; through his own provider id the location does not exist (404).
        mvc.perform(authed(get(base), other.token())).andExpect(status().isForbidden());
        mvc.perform(authed(get(base + "/" + locationId), other.token())).andExpect(status().isForbidden());
        String viaOwn = "/api/v1/providers/" + otherProviderId + "/locations/" + locationId;
        mvc.perform(authed(get(viaOwn), other.token())).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("LOCATION_NOT_FOUND"));
        mvc.perform(authed(putJson(viaOwn, locationBody(istanbul(), 41, 29, false, ALL_ANSWERS, 0)), other.token())).andExpect(status().isNotFound());
        mvc.perform(authed(delete(viaOwn), other.token())).andExpect(status().isNotFound());
        assertThat(postAs(other, viaOwn + "/transit-stops", stop).getResponse().getStatus()).isEqualTo(404);
        mvc.perform(authed(get(viaOwn + "/transit-stops"), other.token())).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("select count(*) from location where id = ?::uuid", Integer.class, locationId)).isEqualTo(1);
    }

    @Test
    void transitStopsAreManualByDefaultAndBelongToTheirLocation() throws Exception {
        Login owner = manager();
        String providerId = read(createProvider(owner, "CLUB"), "$.id");
        String locA = read(createLocation(owner, providerId, true), "$.id");
        String locB = read(createLocation(owner, providerId, false), "$.id");
        String urlA = "/api/v1/providers/" + providerId + "/locations/" + locA + "/transit-stops";
        String urlB = "/api/v1/providers/" + providerId + "/locations/" + locB + "/transit-stops";

        MvcResult created = postAs(owner, urlA, "{\"stopName\":\"M4 Kozyatagi\",\"mode\":\"METRO\",\"lineRefs\":[\"M4\",\" 500T \"],\"distanceM\":350,\"wheelchair\":\"YES\"}");
        assertThat(created.getResponse().getStatus()).isEqualTo(201);
        String body = created.getResponse().getContentAsString();
        assertThat(read(body, "$.source")).isEqualTo("MANUAL");
        assertThat(read(body, "$.confirmedByProvider")).isEqualTo("true");
        assertThat(read(body, "$.lineRefs[1]")).isEqualTo("500T");
        String stopId = read(body, "$.id");
        assertThat(read(postAs(owner, urlA, "{\"stopName\":\"Pier\",\"mode\":\"FERRY\"}").getResponse().getContentAsString(), "$.wheelchair")).isEqualTo("UNKNOWN");

        mvc.perform(authed(get(urlA), owner.token())).andExpect(jsonPath("$.length()").value(2));
        mvc.perform(authed(get(urlB), owner.token())).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(authed(get("/api/v1/providers/" + providerId + "/locations/" + locA), owner.token()))
                .andExpect(jsonPath("$.transitStops.length()").value(2));
        // Validation: GTFS cannot be sent by the client (OSM and MANUAL can, see GeocodingTest / TransitSuggestionsTest).
        assertThat(postAs(owner, urlA, "{\"stopName\":\"x\",\"mode\":\"ROCKET\"}").getResponse().getStatus()).isEqualTo(400);
        assertThat(postAs(owner, urlA, "{\"stopName\":\"x\",\"mode\":\"BUS\",\"distanceM\":-5}").getResponse().getStatus()).isEqualTo(400);
        assertThat(postAs(owner, urlA, "{\"stopName\":\"x\",\"mode\":\"BUS\",\"source\":\"GTFS\"}").getResponse().getStatus()).isEqualTo(400);

        // A stop is deleted only through its own location.
        mvc.perform(authed(delete(urlB + "/" + stopId), owner.token()))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("TRANSIT_STOP_NOT_FOUND"));
        mvc.perform(authed(delete(urlA + "/" + stopId), owner.token())).andExpect(status().isNoContent());
        mvc.perform(authed(get(urlA), owner.token())).andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void deletingALocationRemovesItsAnswersAndStops() throws Exception {
        Login owner = manager();
        String providerId = read(createProvider(owner, "CLUB"), "$.id");
        String id = read(createLocation(owner, providerId, true), "$.id");
        postAs(owner, "/api/v1/providers/" + providerId + "/locations/" + id + "/transit-stops", "{\"stopName\":\"Bus\",\"mode\":\"BUS\"}");
        mvc.perform(authed(delete("/api/v1/providers/" + providerId + "/locations/" + id), owner.token())).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("select count(*) from location_accessibility where location_id = ?::uuid", Integer.class, id)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from location_transit_stop where location_id = ?::uuid", Integer.class, id)).isZero();
        mvc.perform(authed(get("/api/v1/providers/" + providerId + "/locations/" + id), owner.token())).andExpect(status().isNotFound());
        mvc.perform(authed(delete("/api/v1/providers/" + providerId + "/locations/" + id), owner.token())).andExpect(status().isNotFound());
    }

    @Test
    void serviceAreasAreReplacedAsAWhole() throws Exception {
        Login owner = manager();
        String providerId = read(createProvider(owner, "INDIVIDUAL"), "$.id");
        String url = "/api/v1/providers/" + providerId + "/service-areas";
        int d1 = districtId(34, 0);
        int d2 = districtId(34, 1);
        int d3 = districtId(6, 0);

        mvc.perform(authed(getReq(url), owner.token())).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(authed(putJson(url, "{\"districtIds\":[" + d1 + "," + d2 + "," + d1 + "]}"), owner.token()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].cityName").isNotEmpty()).andExpect(jsonPath("$[0].districtName").isNotEmpty());
        mvc.perform(authed(putJson(url, "{\"districtIds\":[" + d2 + "," + d3 + "]}"), owner.token()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
        assertThat(jdbc.queryForList("select district_id from provider_service_area where provider_id = ?::uuid order by 1", Integer.class, providerId))
                .containsExactlyInAnyOrder(d2, d3);

        // An unknown district fails the whole request: nothing changes.
        mvc.perform(authed(putJson(url, "{\"districtIds\":[" + d1 + ",999999]}"), owner.token()))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("UNKNOWN_DISTRICT"));
        assertThat(jdbc.queryForList("select district_id from provider_service_area where provider_id = ?::uuid", Integer.class, providerId))
                .containsExactlyInAnyOrder(d2, d3);
        // Limits and shape.
        StringBuilder many = new StringBuilder("{\"districtIds\":[");
        for (int i = 1; i <= 51; i++) {
            many.append(i == 1 ? "" : ",").append(i);
        }
        mvc.perform(authed(putJson(url, many + "]}"), owner.token())).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mvc.perform(authed(putJson(url, "{}"), owner.token())).andExpect(status().isBadRequest());
        mvc.perform(authed(putJson(url, "{\"districtIds\":[1],\"providerId\":\"x\"}"), owner.token())).andExpect(status().isBadRequest());

        // Staff reads and writes (2026-12-06). Outsiders get nothing.
        Login staff = manager();
        addMember(providerId, staff.accountId(), "STAFF");
        mvc.perform(authed(getReq(url), staff.token())).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
        mvc.perform(authed(putJson(url, "{\"districtIds\":[" + d2 + "]}"), staff.token()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1)); // staff may edit service areas too
        mvc.perform(authed(putJson(url, "{\"districtIds\":[" + d2 + "," + d3 + "]}"), owner.token())).andExpect(status().isOk());
        Login other = manager();
        createProvider(other, "CLUB");
        mvc.perform(authed(getReq(url), other.token())).andExpect(status().isForbidden());
        mvc.perform(authed(putJson(url, "{\"districtIds\":[]}"), other.token())).andExpect(status().isForbidden());

        mvc.perform(authed(putJson(url, "{\"districtIds\":[]}"), owner.token())).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }
}
