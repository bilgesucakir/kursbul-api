package com.kursbul.api.provider;

import static org.assertj.core.api.Assertions.assertThat;

import com.kursbul.api.support.ProviderTestBase;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.web.servlet.MvcResult;

/**
 * A venue that shows its exact address must have a real pin (V22, doc 15): COORDINATES_REQUIRED, COORDINATES_OUTSIDE_DISTRICT,
 * and the {@code has_coordinates} flag on every save, plus the backfill of the migration.
 */
class LocationPinRulesTest extends ProviderTestBase {

    private int district;
    private int neighborhood;
    private double centreLat;
    private double centreLng;

    @BeforeEach
    void fixture() {
        district = Integer.parseInt(jdbc.queryForObject("select d.id::text from district d join city c on c.id = d.city_id where c.plate_code = 34 "
                + "and d.centroid is not null order by d.id limit 1", String.class));
        neighborhood = anyNeighborhoodIn(district);
        centreLat = jdbc.queryForObject("select st_y(centroid::geometry) from district where id = ?", Double.class, district);
        centreLng = jdbc.queryForObject("select st_x(centroid::geometry) from district where id = ?", Double.class, district);
    }

    /** A body; null coordinates are left out, null version is a create. */
    private String body(boolean showExact, Double lat, Double lng, Integer version) {
        return "{" + (version == null ? "" : "\"version\":" + version + ",") + "\"label\":\"Hall\",\"addressLine\":\"Test Sokak 1\",\"districtId\":" + district
                + ",\"neighborhoodId\":" + neighborhood + (lat == null ? "" : ",\"latitude\":" + lat) + (lng == null ? "" : ",\"longitude\":" + lng)
                + ",\"showExactAddress\":" + showExact + ",\"primary\":false,\"accessibility\":" + ALL_ANSWERS + "}";
    }

    private String url(String providerId) {
        return "/api/v1/providers/" + providerId + "/locations";
    }

    private void assertError(MvcResult r, int status, String code) throws Exception {
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(status);
        assertThat(read(r.getResponse().getContentAsString(), "$.code")).isEqualTo(code);
    }

    private boolean flag(String locationId) {
        return jdbc.queryForObject("select has_coordinates from location where id = ?::uuid", Boolean.class, locationId);
    }

    @Test
    void showingTheExactAddressWithoutAPinIs400OnCreate() throws Exception {
        Login owner = manager();
        String providerId = read(createProvider(owner, "CLUB"), "$.id");
        int before = jdbc.queryForObject("select count(*) from location where provider_id = ?::uuid", Integer.class, providerId);

        assertError(postAs(owner, url(providerId), body(true, null, null, null)), 400, "COORDINATES_REQUIRED");
        assertThat(jdbc.queryForObject("select count(*) from location where provider_id = ?::uuid", Integer.class, providerId)).isEqualTo(before);
        // One coordinate alone is still the old error.
        assertError(postAs(owner, url(providerId), body(true, centreLat, null, null)), 400, "COORDINATES_INCOMPLETE");

        MvcResult ok = postAs(owner, url(providerId), body(true, centreLat + 0.01, centreLng + 0.01, null));
        assertThat(ok.getResponse().getStatus()).as(ok.getResponse().getContentAsString()).isEqualTo(201);
        assertThat(read(ok.getResponse().getContentAsString(), "$.hasCoordinates")).isEqualTo("true");
        assertThat(flag(read(ok.getResponse().getContentAsString(), "$.id"))).isTrue();
    }

    @Test
    void hidingTheAddressNeedsNoPinAndTheFlagFollowsWhatWasSent() throws Exception {
        Login owner = manager();
        String providerId = read(createProvider(owner, "CLUB"), "$.id");

        MvcResult noPin = postAs(owner, url(providerId), body(false, null, null, null));
        assertThat(noPin.getResponse().getStatus()).isEqualTo(201);
        String id = read(noPin.getResponse().getContentAsString(), "$.id");
        assertThat(read(noPin.getResponse().getContentAsString(), "$.hasCoordinates")).isEqualTo("false");
        assertThat(flag(id)).isFalse();

        MvcResult withPin = postAs(owner, url(providerId), body(false, centreLat, centreLng, null));
        assertThat(flag(read(withPin.getResponse().getContentAsString(), "$.id"))).isTrue();
    }

    @Test
    void aPinFarFromTheDistrictIs400AndSixtyKilometresIsTheEdge() throws Exception {
        Login owner = manager();
        String providerId = read(createProvider(owner, "CLUB"), "$.id");

        // Ankara is inside Turkey but 350 km from this Istanbul district.
        assertError(postAs(owner, url(providerId), body(true, 39.93, 32.86, null)), 400, "COORDINATES_OUTSIDE_DISTRICT");
        // Also without showing the address: the pin has to make sense for the chosen district.
        assertError(postAs(owner, url(providerId), body(false, 39.93, 32.86, null)), 400, "COORDINATES_OUTSIDE_DISTRICT");
        // 0.5 degrees of latitude is about 55.6 km: inside. 0.6 degrees is about 66.7 km: outside.
        assertThat(postAs(owner, url(providerId), body(true, centreLat + 0.5, centreLng, null)).getResponse().getStatus()).isEqualTo(201);
        assertError(postAs(owner, url(providerId), body(true, centreLat + 0.6, centreLng, null)), 400, "COORDINATES_OUTSIDE_DISTRICT");
        // Outside Turkey altogether keeps its own error.
        assertError(postAs(owner, url(providerId), body(true, 60.0, 29.0, null)), 400, "LOCATION_OUTSIDE_TURKEY");
    }

    @Test
    void theSameRulesApplyOnUpdateAndTheFlagIsSetOnEverySave() throws Exception {
        Login owner = manager();
        String providerId = read(createProvider(owner, "CLUB"), "$.id");
        String created = postAs(owner, url(providerId), body(false, null, null, null)).getResponse().getContentAsString();
        String id = read(created, "$.id");
        String put = url(providerId) + "/" + id;
        int version = Integer.parseInt(read(created, "$.version"));

        MvcResult noPin = mvc.perform(authed(putJson(put, body(true, null, null, version)), owner.token())).andReturn();
        assertError(noPin, 400, "COORDINATES_REQUIRED");
        MvcResult far = mvc.perform(authed(putJson(put, body(true, 39.93, 32.86, version)), owner.token())).andReturn();
        assertError(far, 400, "COORDINATES_OUTSIDE_DISTRICT");
        assertThat(flag(id)).isFalse();

        MvcResult ok = mvc.perform(authed(putJson(put, body(true, centreLat + 0.01, centreLng, version)), owner.token())).andReturn();
        assertThat(ok.getResponse().getStatus()).as(ok.getResponse().getContentAsString()).isEqualTo(200);
        assertThat(flag(id)).isTrue();
        int next = Integer.parseInt(read(ok.getResponse().getContentAsString(), "$.version"));

        // The update is a full replace: leaving the coordinates out puts the district centre back and clears the flag.
        MvcResult cleared = mvc.perform(authed(putJson(put, body(false, null, null, next)), owner.token())).andReturn();
        assertThat(cleared.getResponse().getStatus()).isEqualTo(200);
        assertThat(read(cleared.getResponse().getContentAsString(), "$.hasCoordinates")).isEqualTo("false");
        assertThat(flag(id)).isFalse();
        assertThat(jdbc.queryForObject("select st_dwithin(l.geo, d.centroid, 1) from location l join district d on d.id = l.district_id where l.id = ?::uuid",
                Boolean.class, id)).isTrue();
    }

    @Test
    void theMigrationBackfillMarksOnlyPointsAwayFromTheDistrictCentre() throws Exception {
        Login owner = manager();
        String providerId = read(createProvider(owner, "CLUB"), "$.id");
        String placed = read(postAs(owner, url(providerId), body(false, centreLat + 0.01, centreLng + 0.01, null)).getResponse().getContentAsString(), "$.id");
        String onCentre = read(postAs(owner, url(providerId), body(false, null, null, null)).getResponse().getContentAsString(), "$.id");
        // Put both rows back into the state before V22, then run the backfill statement of the migration itself.
        jdbc.update("update location set has_coordinates = false where id in (?::uuid, ?::uuid)", placed, onCentre);

        jdbc.update(backfillStatement() + " and l.id in ('" + placed + "'::uuid, '" + onCentre + "'::uuid)");

        assertThat(flag(placed)).isTrue();
        assertThat(flag(onCentre)).isFalse();
    }

    /** The update statement of V22, read from the migration file so the test cannot drift from it. */
    private static String backfillStatement() throws IOException {
        String sql = new String(new ClassPathResource("db/migration/V22__location_has_coordinates.sql").getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        StringBuilder code = new StringBuilder();
        for (String line : sql.split("\\R")) {
            if (!line.strip().startsWith("--")) {
                code.append(line).append('\n');
            }
        }
        String update = null;
        for (String statement : code.toString().split(";")) {
            if (statement.strip().toLowerCase().startsWith("update location")) {
                update = statement.strip();
            }
        }
        assertThat(update).isNotNull();
        return update;
    }
}
