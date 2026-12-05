package com.kursbul.api.provider;

import static org.assertj.core.api.Assertions.assertThat;

import com.kursbul.api.support.ProviderTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

/** Venue rules of Q61 (V12): mandatory place down to the neighbourhood, optional address and coordinates, the show switch. */
class VenueAddressTest extends ProviderTestBase {

    private String districtWithCentroid() {
        return jdbc.queryForObject("select d.id::text from district d join city c on c.id = d.city_id where c.plate_code = 34 "
                + "and d.centroid is not null order by d.id limit 1", String.class);
    }

    private MvcResult post(Login owner, String providerId, String body) throws Exception {
        return postAs(owner, "/api/v1/providers/" + providerId + "/locations", body);
    }

    /** A location body without address, coordinates and show switch. */
    private String minimal(int district) {
        return "{\"districtId\":" + district + ",\"neighborhoodId\":" + anyNeighborhoodIn(district) + ",\"primary\":true,\"accessibility\":" + ALL_ANSWERS + "}";
    }

    @Test
    void addressAndCoordinatesAreOptionalAndCoordinatesFallBackToTheDistrictCentre() throws Exception {
        Login owner = manager();
        String providerId = read(createProvider(owner, "CLUB"), "$.id");
        int district = Integer.parseInt(districtWithCentroid());
        MvcResult r = post(owner, providerId, minimal(district));
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(201);
        String body = r.getResponse().getContentAsString();
        assertThat((Object) com.jayway.jsonpath.JsonPath.read(body, "$.addressLine")).isNull();
        assertThat(com.jayway.jsonpath.JsonPath.<Boolean>read(body, "$.showExactAddress")).isFalse();
        double lat = com.jayway.jsonpath.JsonPath.<Number>read(body, "$.latitude").doubleValue();
        double lon = com.jayway.jsonpath.JsonPath.<Number>read(body, "$.longitude").doubleValue();
        Double centreLat = jdbc.queryForObject("select st_y(centroid::geometry) from district where id = ?", Double.class, district);
        Double centreLon = jdbc.queryForObject("select st_x(centroid::geometry) from district where id = ?", Double.class, district);
        assertThat(lat).isEqualTo(centreLat);
        assertThat(lon).isEqualTo(centreLon);
    }

    @Test
    void neighbourhoodIsRequiredAndMustBelongToTheDistrict() throws Exception {
        Login owner = manager();
        String providerId = read(createProvider(owner, "CLUB"), "$.id");
        int district = districtId(34, 0);
        String without = "{\"districtId\":" + district + ",\"accessibility\":" + ALL_ANSWERS + "}";
        MvcResult r = post(owner, providerId, without);
        assertThat(r.getResponse().getStatus()).isEqualTo(400);
        assertThat(r.getResponse().getContentAsString()).contains("VALIDATION_FAILED");
        int other = jdbc.queryForObject("select n.id from neighborhood n where n.district_id <> ? limit 1", Integer.class, district);
        String mismatch = "{\"districtId\":" + district + ",\"neighborhoodId\":" + other + ",\"accessibility\":" + ALL_ANSWERS + "}";
        MvcResult m = post(owner, providerId, mismatch);
        assertThat(m.getResponse().getStatus()).isEqualTo(400);
        assertThat(m.getResponse().getContentAsString()).contains("UNKNOWN_NEIGHBORHOOD");
    }

    @Test
    void showingTheExactAddressNeedsAnAddress() throws Exception {
        Login owner = manager();
        String providerId = read(createProvider(owner, "CLUB"), "$.id");
        int district = districtId(34, 0);
        String base = minimal(district);
        MvcResult noAddress = post(owner, providerId, "{\"showExactAddress\":true," + base.substring(1));
        assertThat(noAddress.getResponse().getStatus()).isEqualTo(400);
        assertThat(noAddress.getResponse().getContentAsString()).contains("ADDRESS_REQUIRED");
        MvcResult blank = post(owner, providerId, "{\"showExactAddress\":true,\"addressLine\":\"  \"," + base.substring(1));
        assertThat(blank.getResponse().getStatus()).isEqualTo(400);
        MvcResult ok = post(owner, providerId, "{\"showExactAddress\":true,\"addressLine\":\"Test Sokak 5\",\"latitude\":40.99,\"longitude\":29.03," + base.substring(1));
        assertThat(ok.getResponse().getStatus()).as(ok.getResponse().getContentAsString()).isEqualTo(201);
        assertThat(com.jayway.jsonpath.JsonPath.<Boolean>read(ok.getResponse().getContentAsString(), "$.showExactAddress")).isTrue();
        assertThat(com.jayway.jsonpath.JsonPath.<String>read(ok.getResponse().getContentAsString(), "$.addressLine")).isEqualTo("Test Sokak 5");
    }

    @Test
    void oneCoordinateAloneIsRefusedAndGivenCoordinatesStayInsideTurkey() throws Exception {
        Login owner = manager();
        String providerId = read(createProvider(owner, "CLUB"), "$.id");
        int district = districtId(34, 0);
        String base = minimal(district);
        MvcResult one = post(owner, providerId, "{\"latitude\":41.0," + base.substring(1));
        assertThat(one.getResponse().getStatus()).isEqualTo(400);
        assertThat(one.getResponse().getContentAsString()).contains("COORDINATES_INCOMPLETE");
        MvcResult outside = post(owner, providerId, "{\"latitude\":60.0,\"longitude\":29.0," + base.substring(1));
        assertThat(outside.getResponse().getStatus()).isEqualTo(400);
        assertThat(outside.getResponse().getContentAsString()).contains("LOCATION_OUTSIDE_TURKEY");
    }
}
