package com.kursbul.api.provider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.kursbul.api.support.FakeTransitLookupClient;
import com.kursbul.api.support.ProviderTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;

/** The app-wide Overpass throttle: with an interval of an hour a second lookup (another pin) gets no slot: 503 TRANSIT_LOOKUP_BUSY. */
@TestPropertySource(properties = "kursbul.osm.overpass-min-interval=1h")
class TransitSuggestionsBusyTest extends ProviderTestBase {

    @Autowired
    private FakeTransitLookupClient overpass;

    @Test
    void aSecondLookupForAnotherPinIsBusy() throws Exception {
        overpass.reset();
        Login owner = manager();
        String providerId = read(createProvider(owner, "CLUB"), "$.id");
        String first = read(createLocation(owner, providerId, true), "$.id");
        int district = districtId(34, 0);
        MvcResult second = postAs(owner, "/api/v1/providers/" + providerId + "/locations",
                locationBody(district, 40.985, 29.025, false, ALL_ANSWERS, null));
        String secondId = read(second.getResponse().getContentAsString(), "$.id");
        String base = "/api/v1/providers/" + providerId + "/locations/";

        assertThat(mvc.perform(authed(get(base + first + "/transit-stops/suggestions"), owner.token())).andReturn().getResponse().getStatus()).isEqualTo(200);
        MvcResult busy = mvc.perform(authed(get(base + secondId + "/transit-stops/suggestions"), owner.token())).andReturn();

        assertThat(busy.getResponse().getStatus()).isEqualTo(503);
        assertThat(read(busy.getResponse().getContentAsString(), "$.code")).isEqualTo("TRANSIT_LOOKUP_BUSY");
        assertThat(overpass.calls).hasSize(1);
    }
}
