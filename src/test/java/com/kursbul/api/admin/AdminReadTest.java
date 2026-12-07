package com.kursbul.api.admin;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import com.kursbul.api.support.AdminTestBase;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

/** The admin read views (API step 9b, doc 23): the whole activity log with its filters, the exact-email lookup, account and provider views, and that views are logged. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AdminReadTest extends AdminTestBase {

    private static final String A = "/api/v1/admin";
    private static final String HISTORIC = "from=2020-04-01&to=2020-04-30";

    private Login admin;
    private Login owner;
    private Login staff;
    private Login user;
    private String provider;
    private String otherProvider;
    private UUID applicationTarget;
    private UUID courseTarget;

    @BeforeEach
    void fixture() throws Exception {
        if (admin != null) {
            return;
        }
        admin = admin();
        owner = manager();
        staff = manager();
        user = plainUser();
        rename(owner, "Olcay", "Yilmaz");
        rename(staff, "Sevgi", "Aksoy");
        provider = createProviderNamed(owner, "CLUB", "Club " + newTag());
        addMember(provider, staff.accountId(), "STAFF");
        otherProvider = createProviderNamed(manager(), "CLUB", "Club " + newTag());
        applicationTarget = UUID.randomUUID();
        courseTarget = UUID.randomUUID();
        row(provider, "STAFF", staff.accountId(), user.accountId(), "APPLICATION_STATUS_CHANGED", "APPLICATION", applicationTarget, 10);
        row(provider, "USER", user.accountId(), user.accountId(), "APPLICATION_SUBMITTED", "APPLICATION", applicationTarget, 5);
        row(provider, "OWNER", owner.accountId(), null, "COURSE_UPDATED", "COURSE", courseTarget, 12);
        row(otherProvider, "OWNER", owner.accountId(), null, "PROVIDER_UPDATED", "PROVIDER", UUID.fromString(otherProvider), 20);
        row(null, "SYSTEM", null, null, "SOME_SYSTEM_EVENT", null, null, 25);
        row(provider, "ADMIN", admin.accountId(), null, "ADMIN_PROVIDER_DEACTIVATED", "PROVIDER", UUID.fromString(provider), 28);
    }

    private void row(String providerId, String role, String actor, String subject, String action, String targetType, UUID target, int day) {
        jdbc.update("insert into activity_log (occurred_at, actor_account_id, actor_role, provider_id, subject_account_id, action, target_type, target_id, details) "
                        + "values (?, ?::uuid, ?, ?::uuid, ?::uuid, ?, ?, ?, '{\"k\":\"v\"}'::jsonb)",
                OffsetDateTime.of(2020, 4, day, 9, 0, 0, 0, ZoneOffset.UTC), actor, role, providerId, subject, action, targetType, target);
    }

    private static String lookupBody(String email) {
        return toJson(Map.of("email", email));
    }

    private String activity(String query) throws Exception {
        return ok("GET", admin, A + "/activity?" + HISTORIC + (query == null ? "" : "&" + query), null, 200);
    }

    private List<String> actions(String json) {
        return JsonPath.read(json, "$.items[*].action");
    }

    // ---------------------------------------------------------------- activity

    @Test
    void theWholeLogIsPagedNewestFirstAndFilteredByProviderActorSubjectTargetActionKindAndDate() throws Exception {
        String all = activity(null);
        assertThat(read(all, "$.totalElements")).isEqualTo("6");
        assertThat(actions(all)).containsExactly("ADMIN_PROVIDER_DEACTIVATED", "SOME_SYSTEM_EVENT", "PROVIDER_UPDATED", "COURSE_UPDATED",
                "APPLICATION_STATUS_CHANGED", "APPLICATION_SUBMITTED");
        // Everything is there, ids included (the admin sees everything); no row id is hidden.
        assertThat((Map<String, Object>) JsonPath.read(all, "$.items[2]")).containsKeys("id", "occurredAt", "actorAccountId", "actorRole", "providerId",
                "subjectAccountId", "action", "targetType", "targetId", "details");
        assertThat(read(all, "$.items[2].actorAccountId")).isEqualTo(owner.accountId());
        assertThat(read(all, "$.items[2].details.k")).isEqualTo("v");

        assertThat(read(activity("providerId=" + provider), "$.totalElements")).isEqualTo("4");
        assertThat(actions(activity("providerId=" + otherProvider))).containsExactly("PROVIDER_UPDATED");
        assertThat(actions(activity("actorAccountId=" + owner.accountId()))).containsExactly("PROVIDER_UPDATED", "COURSE_UPDATED");
        assertThat(actions(activity("subjectAccountId=" + user.accountId()))).containsExactly("APPLICATION_STATUS_CHANGED", "APPLICATION_SUBMITTED");
        assertThat(actions(activity("targetType=application"))).containsExactly("APPLICATION_STATUS_CHANGED", "APPLICATION_SUBMITTED");
        assertThat(actions(activity("targetId=" + courseTarget))).containsExactly("COURSE_UPDATED");
        assertThat(actions(activity("targetId=" + applicationTarget + "&actorKind=USER"))).containsExactly("APPLICATION_SUBMITTED");
        assertThat(actions(activity("action=course_updated"))).containsExactly("COURSE_UPDATED");
        assertThat(actions(activity("actorKind=MANAGER"))).containsExactly("PROVIDER_UPDATED", "COURSE_UPDATED", "APPLICATION_STATUS_CHANGED");
        assertThat(actions(activity("actorKind=ADMIN"))).containsExactly("ADMIN_PROVIDER_DEACTIVATED");
        assertThat(actions(activity("actorKind=SYSTEM"))).containsExactly("SOME_SYSTEM_EVENT");
        // Combined filters narrow down; dates are inclusive local days.
        assertThat(actions(activity("providerId=" + provider + "&actorKind=MANAGER"))).containsExactly("COURSE_UPDATED", "APPLICATION_STATUS_CHANGED");
        assertThat(actions(ok("GET", admin, A + "/activity?from=2020-04-10&to=2020-04-12&providerId=" + provider, null, 200)))
                .containsExactly("COURSE_UPDATED", "APPLICATION_STATUS_CHANGED");
        assertThat(actions(ok("GET", admin, A + "/activity?from=2020-04-26&to=2020-04-27", null, 200))).isEmpty();
        // Paging.
        String page = ok("GET", admin, A + "/activity?" + HISTORIC + "&size=2&page=1", null, 200);
        assertThat(actions(page)).containsExactly("PROVIDER_UPDATED", "COURSE_UPDATED");
        assertThat(read(page, "$.totalPages")).isEqualTo("3");
    }

    @Test
    void theActivityFiltersRefuseBadInput() throws Exception {
        assertThat(errorCode("GET", admin, A + "/activity?from=2020-05-01&to=2020-04-01", null, 400)).isEqualTo("INVALID_PERIOD");
        assertThat(errorCode("GET", admin, A + "/activity?actorKind=ROBOT", null, 400)).isEqualTo("INVALID_REQUEST");
        assertThat(errorCode("GET", admin, A + "/activity?providerId=nope", null, 400)).isEqualTo("INVALID_REQUEST");
        assertThat(errorCode("GET", admin, A + "/activity?size=101", null, 400)).isEqualTo("VALIDATION_FAILED");
        assertThat(errorCode("GET", admin, A + "/activity?page=-1", null, 400)).isEqualTo("VALIDATION_FAILED");
    }

    @Test
    void readingTheLogItselfIsNotLogged() throws Exception {
        int before = count("select count(*) from activity_log where actor_account_id = ?::uuid", admin.accountId());
        activity(null);
        activity("providerId=" + provider);
        assertThat(count("select count(*) from activity_log where actor_account_id = ?::uuid", admin.accountId())).isEqualTo(before);
    }

    @Test
    void anAdminLoginIsLoggedAndAUserLoginIsNot() throws Exception {
        Login a = admin();
        int before = count("select count(*) from activity_log where action = 'ADMIN_LOGIN' and actor_account_id = ?::uuid", a.accountId());
        // The admin has two-factor on: the password gives a challenge, and the login is logged when the code is verified.
        String challenge = read(login(a.email(), PASSWORD).getResponse().getContentAsString(), "$.challengeToken");
        assertThat(count("select count(*) from activity_log where action = 'ADMIN_LOGIN' and actor_account_id = ?::uuid", a.accountId())).isEqualTo(before);
        assertThat(ok("POST", null, "/api/v1/auth/2fa/verify", "{\"challengeToken\":\"" + challenge + "\",\"code\":\"" + freshCode(a) + "\"}", 200)).contains("accessToken");
        assertThat(login(a.email(), "wrong-Password-1").getResponse().getStatus()).isEqualTo(401);
        assertThat(count("select count(*) from activity_log where action = 'ADMIN_LOGIN' and actor_account_id = ?::uuid", a.accountId())).isEqualTo(before + 1);
        assertThat(login(user.email(), PASSWORD).getResponse().getStatus()).isEqualTo(200);
        assertThat(count("select count(*) from activity_log where action = 'ADMIN_LOGIN' and actor_account_id = ?::uuid", user.accountId())).isZero();
        String entries = ok("GET", admin, A + "/activity?action=ADMIN_LOGIN&actorAccountId=" + a.accountId(), null, 200);
        assertThat(read(entries, "$.items[0].actorRole")).isEqualTo("ADMIN");
        assertThat(entries).doesNotContain(a.email());
    }

    // ---------------------------------------------------------------- accounts

    @Test
    void anAccountIsFoundByItsExactEmailOnlyAndEveryLookupIsLogged() throws Exception {
        String email = user.email();
        String found = ok("POST", admin, A + "/accounts/lookup", lookupBody(email), 200);
        assertThat(read(found, "$.account.id")).isEqualTo(user.accountId());
        assertThat(read(found, "$.account.email")).isEqualTo(email);
        assertThat(read(found, "$.account.status")).isEqualTo("ACTIVE");
        assertThat(read(found, "$.account.accountType")).isEqualTo("USER");
        assertThat((List<?>) JsonPath.read(found, "$.memberships")).isEmpty();
        // Case does not matter (emails are case-insensitive), but nothing partial matches.
        assertThat(read(ok("POST", admin, A + "/accounts/lookup", lookupBody(email.toUpperCase()), 200), "$.account.id")).isEqualTo(user.accountId());
        assertThat(errorCode("POST", admin, A + "/accounts/lookup", lookupBody(email.substring(0, email.indexOf('@'))), 404)).isEqualTo("ACCOUNT_NOT_FOUND");
        assertThat(errorCode("POST", admin, A + "/accounts/lookup", lookupBody(email.substring(0, 10) + "%"), 404)).isEqualTo("ACCOUNT_NOT_FOUND");
        assertThat(errorCode("POST", admin, A + "/accounts/lookup", lookupBody("%"), 404)).isEqualTo("ACCOUNT_NOT_FOUND");
        assertThat(errorCode("POST", admin, A + "/accounts/lookup", lookupBody(email + "x"), 404)).isEqualTo("ACCOUNT_NOT_FOUND");
        assertThat(errorCode("POST", admin, A + "/accounts/lookup", lookupBody(""), 400)).isEqualTo("VALIDATION_FAILED");
        assertThat(errorCode("POST", admin, A + "/accounts/lookup", "{}", 400)).isEqualTo("VALIDATION_FAILED");
        // There is no way to list accounts.
        assertThat(errorCode("POST", admin, A + "/accounts/lookup", "{\"email\":\"" + email + "\",\"page\":0}", 400)).isEqualTo("INVALID_REQUEST");
        // The old GET variant is gone: an email in the URL is never accepted (the account list of doc 23 section 7 refuses unknown parameters).
        assertThat(errorCode("GET", admin, A + "/accounts?email=" + email, null, 400)).isEqualTo("INVALID_REQUEST");

        // Logged: found or not, never the email itself.
        List<Map<String, Object>> rows = logRows("ADMIN_ACCOUNT_LOOKUP", user.accountId());
        assertThat(rows).hasSize(2); // the exact lookup and the upper-case one
        assertThat(rows.get(0)).containsEntry("actor", admin.accountId()).containsEntry("actor_role", "ADMIN").containsEntry("subject", user.accountId());
        assertThat(rows.get(0).get("details").toString()).contains("true").doesNotContain("@");
        assertThat(count("select count(*) from activity_log where action = 'ADMIN_ACCOUNT_LOOKUP' and target_id is null and actor_account_id = ?::uuid"
                + " and details::text like '%false%'", admin.accountId())).isGreaterThanOrEqualTo(4);
        assertThat(count("select count(*) from activity_log where details::text like ?", "%" + email.substring(0, 12) + "%")).isZero();
    }

    @Test
    void anAccountViewShowsTheStatusAndTheProviderItManagesWithoutSecrets() throws Exception {
        String view = ok("GET", admin, A + "/accounts/" + owner.accountId(), null, 200);
        assertThat(read(view, "$.account.id")).isEqualTo(owner.accountId());
        assertThat(read(view, "$.account.accountType")).isEqualTo("PROVIDER_MANAGER");
        assertThat(read(view, "$.account.firstName")).isEqualTo("Olcay");
        assertThat(read(view, "$.account.emailVerified")).isEqualTo("true");
        assertThat(read(view, "$.memberships.length()")).isEqualTo("1");
        assertThat(read(view, "$.memberships[0].providerId")).isEqualTo(provider);
        assertThat(read(view, "$.memberships[0].role")).isEqualTo("OWNER");
        assertThat(view.toLowerCase()).doesNotContain("passwordhash").doesNotContain("hash").doesNotContain("token");
        assertThat(read(ok("GET", admin, A + "/accounts/" + staff.accountId(), null, 200), "$.memberships[0].role")).isEqualTo("STAFF");

        List<Map<String, Object>> rows = logRows("ADMIN_ACCOUNT_VIEWED", owner.accountId());
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0)).containsEntry("actor", admin.accountId()).containsEntry("actor_role", "ADMIN").containsEntry("subject", owner.accountId());
        assertThat(errorCode("GET", admin, A + "/accounts/" + random(), null, 404)).isEqualTo("ACCOUNT_NOT_FOUND");
        assertThat(errorCode("GET", admin, A + "/accounts/not-a-uuid", null, 400)).isEqualTo("INVALID_REQUEST");
    }

    // ---------------------------------------------------------------- providers

    @Test
    void aProviderViewShowsTheSwitchAndItsManagersWithNamesButNoContactData() throws Exception {
        String view = ok("GET", admin, A + "/providers/" + provider, null, 200);
        assertThat(read(view, "$.id")).isEqualTo(provider);
        assertThat(read(view, "$.active")).isEqualTo("true");
        assertThat(read(view, "$.providerType")).isEqualTo("CLUB");
        assertThat(read(view, "$.planCode")).isNotBlank();
        assertThat(read(view, "$.members.length()")).isEqualTo("2");
        assertThat(read(view, "$.members[?(@.role=='OWNER')].firstName")).contains("Olcay");
        assertThat(read(view, "$.members[?(@.role=='OWNER')].lastName")).contains("Yilmaz");
        assertThat(read(view, "$.members[?(@.role=='STAFF')].accountId")).contains(staff.accountId());
        assertThat(read(view, "$.members[?(@.role=='STAFF')].accountStatus")).contains("ACTIVE");
        assertThat(view).doesNotContain(owner.email()).doesNotContain(staff.email());
        // The switch shows after a manual change.
        jdbc.update("update provider set active = false where id = ?::uuid", otherProvider);
        assertThat(read(ok("GET", admin, A + "/providers/" + otherProvider, null, 200), "$.active")).isEqualTo("false");
        assertThat(read(ok("GET", admin, A + "/providers/" + otherProvider, null, 200), "$.publiclyVisible")).isEqualTo("false");

        // Logged, but not in the provider's own history (the team does not get "an admin looked" noise).
        List<Map<String, Object>> rows = logRows("ADMIN_PROVIDER_VIEWED", provider);
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0)).containsEntry("actor", admin.accountId()).containsEntry("actor_role", "ADMIN");
        assertThat(rows.get(0).get("provider")).isNull();
        assertThat(ok("GET", owner, "/api/v1/providers/" + provider + "/activity?actorKind=ADMIN&" + HISTORIC, null, 200)).doesNotContain("ADMIN_PROVIDER_VIEWED");
        assertThat(errorCode("GET", admin, A + "/providers/" + random(), null, 404)).isEqualTo("PROVIDER_NOT_FOUND");
    }

    @Test
    void theExistingProviderAndAccountRoutesKeepTheirBehaviourForAdmins() throws Exception {
        // Admins still read a provider and an account on the old routes, and are still refused where they were (doc 19, 21, 22).
        ok("GET", admin, "/api/v1/providers/" + provider, null, 200);
        ok("GET", admin, "/api/v1/accounts/" + user.accountId(), null, 200);
        ok("GET", admin, "/api/v1/providers/" + provider + "/activity", null, 403);
        ok("GET", admin, "/api/v1/providers/" + provider + "/conversations", null, 403);
        ok("GET", admin, "/api/v1/accounts/" + user.accountId() + "/conversations", null, 403);
        ok("GET", admin, "/api/v1/providers/" + provider + "/stats/overview", null, 403);
    }
}
