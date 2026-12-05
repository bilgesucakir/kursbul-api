package com.kursbul.api.reference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.kursbul.api.support.AuthTestBase;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ReferenceDataApiTest extends AuthTestBase {

    private String token;

    @BeforeEach
    void login() throws Exception {
        token = read(registerVerifyAndLogin(uniqueEmail()), "$.accessToken");
    }

    private String get(String url) throws Exception {
        return mvc.perform(authed(getReq(url), token)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private <T> T path(String body, String p) {
        return JsonPath.read(body, p);
    }

    @Test
    void publicWithoutToken_andForUnverifiedAccounts() throws Exception {
        // The public search needs these lists for its filters before anyone logs in (doc 14).
        mvc.perform(getReq("/api/v1/reference/cities"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "max-age=3600, public"))
                .andExpect(jsonPath("$.length()").value(81));
        mvc.perform(getReq("/api/v1/reference/branches")).andExpect(status().isOk());
        String unverified = read(registerAndLogin(uniqueEmail()), "$.accessToken");
        mvc.perform(authed(getReq("/api/v1/reference/cities"), unverified)).andExpect(status().isOk());
    }

    @Test
    void cities_81_sortedByPlateCode_withCacheControl() throws Exception {
        mvc.perform(authed(getReq("/api/v1/reference/cities"), token))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "max-age=3600, public"))
                .andExpect(jsonPath("$.length()").value(81))
                .andExpect(jsonPath("$[0].plateCode").value(1))
                .andExpect(jsonPath("$[0].name").value("Adana"))
                .andExpect(jsonPath("$[0].slug").value("adana"))
                .andExpect(jsonPath("$[80].plateCode").value(81));
    }

    @Test
    void districtsOfIstanbul_39_turkishSorted_kadikoyHasCentroid() throws Exception {
        Integer istanbul = jdbc.queryForObject("select id from city where slug = 'istanbul'", Integer.class);
        String body = get("/api/v1/reference/cities/" + istanbul + "/districts");
        assertThat(path(body, "$.length()").toString()).isEqualTo("39");
        List<String> names = path(body, "$[*].name");
        assertThat(names.indexOf("Çatalca")).isGreaterThan(names.indexOf("Büyükçekmece"));
        assertThat(names.indexOf("Çatalca")).isLessThan(names.indexOf("Esenler"));
        List<Object> kadikoy = path(body, "$[?(@.slug=='kadikoy')]");
        assertThat(kadikoy).hasSize(1);
        List<Double> lats = path(body, "$[?(@.slug=='kadikoy')].centroid.lat");
        double lat = lats.get(0);
        List<Double> lons = path(body, "$[?(@.slug=='kadikoy')].centroid.lon");
        double lon = lons.get(0);
        assertThat(lat).isBetween(40.9, 41.1);
        assertThat(lon).isBetween(28.9, 29.2);
    }

    @Test
    void neighborhoods_nonEmpty_turkishSorted_andUnknownIds404() throws Exception {
        // A district that has both a "C..." and a "Ç..." neighborhood.
        Integer districtId = jdbc.queryForObject("""
                select district_id from neighborhood group by district_id
                having bool_or(name like 'C%') and bool_or(name like 'Ç%') and bool_or(name like 'D%')
                order by district_id limit 1""", Integer.class);
        String body = get("/api/v1/reference/districts/" + districtId + "/neighborhoods");
        List<String> names = path(body, "$[*].name");
        assertThat(names).isNotEmpty();
        int lastC = -1, firstCc = -1, lastCc = -1, firstD = -1;
        for (int i = 0; i < names.size(); i++) {
            String n = names.get(i);
            if (n.startsWith("C")) lastC = i;
            if (n.startsWith("Ç")) { if (firstCc < 0) firstCc = i; lastCc = i; }
            if (n.startsWith("D") && firstD < 0) firstD = i;
        }
        assertThat(firstCc).isGreaterThan(lastC);
        assertThat(lastCc).isLessThan(firstD);

        mvc.perform(authed(getReq("/api/v1/reference/cities/999999/districts"), token))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CITY_NOT_FOUND"));
        mvc.perform(authed(getReq("/api/v1/reference/districts/99999999/neighborhoods"), token))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("DISTRICT_NOT_FOUND"));
    }

    @Test
    void courseTypes_fiveInEnumOrder_andOtherEnumLists() throws Exception {
        mvc.perform(authed(getReq("/api/v1/reference/course-types"), token))
                .andExpect(status().isOk())
                .andExpect(header().exists("Cache-Control"))
                .andExpect(jsonPath("$.length()").value(5))
                .andExpect(jsonPath("$[0].type").value("SPORTS"))
                .andExpect(jsonPath("$[0].nameTr").value("Spor"))
                .andExpect(jsonPath("$[0].nameEn").value("Sports"))
                .andExpect(jsonPath("$[1].type").value("ART"))
                .andExpect(jsonPath("$[2].type").value("MUSIC"))
                .andExpect(jsonPath("$[3].nameTr").value("El İşi & Hobi"))
                .andExpect(jsonPath("$[4].nameTr").value("Eğitim"));
        mvc.perform(authed(getReq("/api/v1/reference/disability-types"), token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(6))
                .andExpect(jsonPath("$[0].type").value("PHYSICAL"))
                .andExpect(jsonPath("$[5].type").value("OTHER"));
        mvc.perform(authed(getReq("/api/v1/reference/lesson-formats"), token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].format").value("ONE_TO_ONE"))
                .andExpect(jsonPath("$[0].nameTr").value("Birebir"))
                .andExpect(jsonPath("$[1].nameTr").value("Grup"));
    }

    @Test
    void branchCategories_filterAndOrder() throws Exception {
        mvc.perform(authed(getReq("/api/v1/reference/branch-categories?type=MUSIC"), token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(4));
        String all = get("/api/v1/reference/branch-categories");
        assertThat(path(all, "$.length()").toString()).isEqualTo("22");
        List<String> types = path(all, "$[*].type");
        assertThat(types.get(0)).isEqualTo("SPORTS");
        assertThat(types.get(types.size() - 1)).isEqualTo("EDUCATION");
        mvc.perform(authed(getReq("/api/v1/reference/branch-categories?type=NOPE"), token))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_COURSE_TYPE"));
    }

    @Test
    void branches_filters_subBranches_detailAliases() throws Exception {
        String edu = get("/api/v1/reference/branches?type=EDUCATION");
        List<String> slugs = path(edu, "$[*].slug");
        assertThat(slugs).contains("yks", "lgs");
        List<String> subs = path(edu, "$[?(@.slug=='yks')].subBranches[*].slug");
        assertThat(subs).containsExactlyInAnyOrder("tyt", "ayt");

        String featured = get("/api/v1/reference/branches?featured=true");
        Integer expected = jdbc.queryForObject("select count(*) from branch where featured and active", Integer.class);
        assertThat(path(featured, "$.length()").toString()).isEqualTo(String.valueOf(expected));

        Integer categoryId = jdbc.queryForObject("select id from branch_category where slug = 'sinav-hazirlik'", Integer.class);
        String byCat = get("/api/v1/reference/branches?categoryId=" + categoryId);
        assertThat(path(byCat, "$[*].categoryId").toString()).doesNotContain("[]");
        assertThat((List<Integer>) path(byCat, "$[*].categoryId")).containsOnly(categoryId);

        Integer lgs = jdbc.queryForObject("select id from branch where slug = 'lgs'", Integer.class);
        mvc.perform(authed(getReq("/api/v1/reference/branches/" + lgs), token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.slug").value("lgs"))
                .andExpect(jsonPath("$.type").value("EDUCATION"))
                .andExpect(jsonPath("$.aliases[0]").value("teog"));

        mvc.perform(authed(getReq("/api/v1/reference/branches/99999999"), token))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("BRANCH_NOT_FOUND"));
        mvc.perform(authed(getReq("/api/v1/reference/branches?type=NOPE"), token))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_COURSE_TYPE"));
    }
}
