package com.kursbul.api.admin;

import static org.assertj.core.api.Assertions.assertThat;

import com.kursbul.api.support.AdminTestBase;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * Every route under /api/v1/admin (API step 9b, doc 23): no token is 401, a user and a provider manager (also the owner of the very
 * provider in the path) are 403 and change nothing, an admin gets 404 for ids that do not exist. The list of routes is compared with
 * the routes the application really registers, so a new admin route cannot be added without being added here.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AdminAccessMatrixTest extends AdminTestBase {

    private record Route(String method, String template, String body, boolean byId, int okStatus) {
        Route(String method, String template, String body, boolean byId) {
            this(method, template, body, byId, 200);
        }

        String key() {
            return method + " " + template.replaceAll("\\{[^}]*}", "{}");
        }
    }

    private static final String PROMOTION_BODY = "{\"sponsorName\":\"Matrix Sponsor\",\"titleTr\":\"Matrix\",\"titleEn\":\"Matrix\",\"startsAt\":\"2030-01-01T10:00:00Z\",\"endsAt\":\"2030-01-02T10:00:00Z\"}";

    private static final List<Route> ROUTES = List.of(
            new Route("GET", "/api/v1/admin/reports", null, false),
            new Route("GET", "/api/v1/admin/reports/{r}", null, true),
            new Route("POST", "/api/v1/admin/reports/{r}/resolve", "{}", true),
            new Route("POST", "/api/v1/admin/reports/{r}/dismiss", "{}", true),
            new Route("POST", "/api/v1/admin/providers/{p}/deactivate", "{}", true),
            new Route("POST", "/api/v1/admin/providers/{p}/activate", "{}", true),
            new Route("GET", "/api/v1/admin/providers/{p}", null, true),
            new Route("POST", "/api/v1/admin/accounts/{a}/suspend", "{}", true),
            new Route("POST", "/api/v1/admin/accounts/{a}/reactivate", "{}", true),
            new Route("GET", "/api/v1/admin/accounts/{a}", null, true),
            new Route("POST", "/api/v1/admin/accounts/lookup", "{\"email\":\"somebody@example.test\"}", false),
            new Route("POST", "/api/v1/admin/courses/{c}/release-hold", "{}", true),
            new Route("POST", "/api/v1/admin/courses/{c}/unpublish", "{}", true),
            new Route("POST", "/api/v1/admin/messages/{m}/remove", "{}", true),
            new Route("DELETE", "/api/v1/admin/images/{i}", "{}", true),
            new Route("GET", "/api/v1/admin/activity", null, false),
            // Admin panel step (doc 23 sections 6 and 7).
            new Route("GET", "/api/v1/admin/overview", null, false),
            new Route("GET", "/api/v1/admin/accounts", null, false),
            new Route("GET", "/api/v1/admin/applications", null, false),
            new Route("GET", "/api/v1/admin/applications/{x}", null, true),
            new Route("GET", "/api/v1/admin/branches", null, false),
            new Route("GET", "/api/v1/admin/custom-branches", null, false),
            // Add a Diğer name to the fixed list (404 for an unknown category) and the admin transit stops (doc 23 section 11).
            new Route("POST", "/api/v1/admin/custom-branches/promote", "{\"type\":\"MUSIC\",\"name\":\"Matrix\",\"categoryId\":999999,\"nameTr\":\"Matrix\",\"nameEn\":\"Matrix\"}", false, 404),
            new Route("PUT", "/api/v1/admin/providers/{p}/locations/{l}/transit-stops", "{\"note\":\"Matrix\",\"stops\":[]}", true),
            // Lists and the course view (doc 23 section 8).
            new Route("GET", "/api/v1/admin/providers", null, false),
            new Route("GET", "/api/v1/admin/courses", null, false),
            new Route("GET", "/api/v1/admin/courses/{c}", null, true),
            new Route("GET", "/api/v1/admin/images", null, false),
            new Route("GET", "/api/v1/admin/memberships", null, false),
            new Route("PATCH", "/api/v1/admin/accounts/{a}", "{\"note\":\"Matrix\",\"changes\":{\"firstName\":\"Matrixed\"}}", true),
            new Route("PATCH", "/api/v1/admin/providers/{p}", "{\"note\":\"Matrix\",\"version\":0,\"changes\":{\"name\":\"Matrixed\"}}", true),
            new Route("PATCH", "/api/v1/admin/providers/{p}/locations/{l}", "{\"note\":\"Matrix\",\"version\":0,\"changes\":{\"label\":\"Matrixed\"}}", true),
            new Route("PATCH", "/api/v1/admin/courses/{c}", "{\"note\":\"Matrix\",\"version\":0,\"changes\":{\"name\":\"Matrixed\"}}", true),
            new Route("POST", "/api/v1/admin/providers/{p}/membership/plan", "{\"plan\":\"PRO\",\"note\":\"Matrix\"}", true),
            new Route("DELETE", "/api/v1/admin/accounts/{a}", "{}", true),
            new Route("DELETE", "/api/v1/admin/providers/{p}", "{}", true),
            new Route("DELETE", "/api/v1/admin/courses/{c}", "{}", true),
            // Sponsor promotions (doc 28). Creating answers 201.
            new Route("GET", "/api/v1/admin/promotions", null, false),
            new Route("POST", "/api/v1/admin/promotions", PROMOTION_BODY, false, 201),
            new Route("GET", "/api/v1/admin/promotions/{k}", null, true),
            new Route("PUT", "/api/v1/admin/promotions/{k}", PROMOTION_BODY.replace("}", ",\"version\":0}"), true),
            new Route("POST", "/api/v1/admin/promotions/{k}/end", null, true),
            new Route("DELETE", "/api/v1/admin/promotions/{k}", null, true));

    private Login admin;
    private Login user;
    private Org org;
    private Login victim;
    private String courseId;
    private String reportId;
    private String messageId;
    private String imageId;
    private String applicationId;
    private String locationId;
    private String promotionId;

    @BeforeEach
    void fixture() throws Exception {
        if (admin != null) {
            return;
        }
        admin = admin();
        user = plainUser();
        org = org();
        courseId = course(org, "ART", null);
        victim = plainUser();
        String[] thread = startThread(victim, org, "Matrix message");
        messageId = thread[1];
        reportId = reportBy(victim, "PROVIDER", org.providerId(), "Matrix report");
        imageId = java.util.UUID.randomUUID().toString();
        jdbc.update("insert into image (id, kind, provider_id, width, height, base_key, content_type) values (?::uuid, 'PROVIDER_LOGO', ?::uuid, 10, 10, ?, 'image/jpeg')",
                imageId, org.providerId(), "img/" + java.util.UUID.randomUUID());
        applicationId = applicationId(submit(user, childBody(courseId, "Matrix", "Applicant")));
        locationId = jdbc.queryForObject("select id::text from location where provider_id = ?::uuid limit 1", String.class, org.providerId());
        promotionId = java.util.UUID.randomUUID().toString();
        jdbc.update("insert into promotion (id, sponsor_name, title_tr, title_en, starts_at, ends_at) values (?::uuid, 'Matrix Sponsor', 'Matrix TR', 'Matrix EN', now() + interval '1 day', now() + interval '2 days')", promotionId);
    }

    private String url(Route r, String report, String provider, String account, String course, String message, String image, String application, String location, String promotion) {
        return r.template().replace("{k}", promotion).replace("{x}", application).replace("{l}", location).replace("{i}", image).replace("{r}", report).replace("{p}", provider).replace("{a}", account).replace("{c}", course).replace("{m}", message);
    }

    private String realUrl(Route r) {
        return url(r, reportId, org.providerId(), victim.accountId(), courseId, messageId, imageId, applicationId, locationId, promotionId);
    }

    private String randomUrl(Route r) {
        return url(r, random(), random(), random(), random(), random(), random(), random(), random(), random());
    }

    @Test
    void theRouteListHasEveryAdminRouteTheApplicationRegisters() {
        Set<String> registered = new TreeSet<>();
        for (RequestMappingHandlerMapping mapping : context.getBeansOfType(RequestMappingHandlerMapping.class).values()) {
            for (RequestMappingInfo info : mapping.getHandlerMethods().keySet()) {
                if (info.getPathPatternsCondition() == null) {
                    continue;
                }
                for (String pattern : info.getPathPatternsCondition().getPatternValues()) {
                    if (pattern.startsWith("/api/v1/admin")) {
                        for (RequestMethod m : info.getMethodsCondition().getMethods()) {
                            registered.add(m.name() + " " + pattern.replaceAll("\\{[^}]*}", "{}"));
                        }
                    }
                }
            }
        }
        Set<String> tested = new TreeSet<>();
        ROUTES.forEach(r -> tested.add(r.method() + " " + r.template().replaceAll("\\?.*", "").replaceAll("\\{[^}]*}", "{}")));
        assertThat(registered).as("admin routes registered in the application").isNotEmpty();
        assertThat(tested).isEqualTo(registered);
    }

    @Test
    void withoutATokenEveryAdminRouteIs401() throws Exception {
        for (Route r : ROUTES) {
            assertThat(call(r.method(), null, realUrl(r), r.body()).getResponse().getStatus()).as("no token: " + r.key()).isEqualTo(401);
        }
        // A garbage token as well.
        assertThat(mvc.perform(getReq("/api/v1/admin/reports").header("Authorization", "Bearer not-a-token")).andReturn().getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    void aUserAndAProviderManagerGet403OnEveryAdminRouteAndNothingChanges() throws Exception {
        List<Login> callers = new ArrayList<>(List.of(user, victim, org.owner(), org.staff()));
        for (Login who : callers) {
            for (Route r : ROUTES) {
                for (String url : List.of(realUrl(r), randomUrl(r))) {
                    var result = call(r.method(), who, url, r.body());
                    assertThat(result.getResponse().getStatus()).as(r.key() + " by " + who.email() + " on " + url).isEqualTo(403);
                    assertThat(read(result.getResponse().getContentAsString(), "$.code")).isEqualTo("FORBIDDEN");
                }
            }
        }
        // Nothing moved: the report is open, the provider and account active, the course published, the message intact.
        assertThat(jdbc.queryForObject("select status from report where id = ?::uuid", String.class, reportId)).isEqualTo("OPEN");
        assertThat(jdbc.queryForObject("select active from provider where id = ?::uuid", Boolean.class, org.providerId())).isTrue();
        assertThat(jdbc.queryForObject("select status from account where id = ?::uuid", String.class, victim.accountId())).isEqualTo("ACTIVE");
        assertThat(jdbc.queryForObject("select status from course where id = ?::uuid", String.class, courseId)).isEqualTo("PUBLISHED");
        assertThat(jdbc.queryForObject("select body from message where id = ?::uuid", String.class, messageId)).isEqualTo("Matrix message");
        assertThat(count("select count(*) from image where id = ?::uuid", imageId)).isEqualTo(1);
        // Nothing edited or deleted by the new routes either.
        assertThat(jdbc.queryForObject("select first_name from account where id = ?::uuid", String.class, victim.accountId())).isNotEqualTo("Matrixed");
        assertThat(jdbc.queryForObject("select name from provider where id = ?::uuid", String.class, org.providerId())).isNotEqualTo("Matrixed");
        assertThat(jdbc.queryForObject("select name from course where id = ?::uuid", String.class, courseId)).isNotEqualTo("Matrixed");
        assertThat(jdbc.queryForObject("select coalesce(label, '') from location where id = ?::uuid", String.class, locationId)).isNotEqualTo("Matrixed");
        assertThat(count("select count(*) from provider_membership where provider_id = ?::uuid", org.providerId())).isZero();
        assertThat(count("select count(*) from application where id = ?::uuid", applicationId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select sponsor_name || status || version from promotion where id = ?::uuid", String.class, promotionId)).isEqualTo("Matrix SponsorDRAFT0");
        assertThat(count("select count(*) from activity_log where actor_role = 'ADMIN' and target_id in (?::uuid, ?::uuid, ?::uuid, ?::uuid, ?::uuid, ?::uuid, ?::uuid, ?::uuid)",
                reportId, messageId, courseId, victim.accountId(), org.providerId(), applicationId, locationId, promotionId)).isZero();
    }

    @Test
    void anAdminGets404ForIdsThatDoNotExistAndTheListsWork() throws Exception {
        for (Route r : ROUTES) {
            var result = call(r.method(), admin, randomUrl(r), r.body());
            if (r.byId()) {
                assertThat(result.getResponse().getStatus()).as("admin on random id: " + r.key()).isEqualTo(404);
            } else if (r.template().contains("lookup")) {
                assertThat(result.getResponse().getStatus()).as(r.key()).isEqualTo(404); // no such email
            } else {
                assertThat(result.getResponse().getStatus()).as(r.key()).isEqualTo(r.okStatus());
            }
        }
    }
}
