package com.kursbul.api.coursejoin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.kursbul.api.util.coursejoin.JoinCodes;
import java.security.SecureRandom;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

/** The join code of a course (doc 31): the alphabet, uniqueness, the kurum endpoints, end date, renew, archived course, permissions. */
class JoinCodeTest extends CourseJoinTestBase {

    // ---------------------------------------------------------------- the code itself

    @Test
    void codesHaveEightCharactersFromTheAlphabetWithoutLookAlikes() {
        SecureRandom random = new SecureRandom();
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 5000; i++) {
            String code = JoinCodes.generate(random);
            assertThat(code).hasSize(8).matches("[A-HJKMNP-Z2-9]{8}").doesNotContain("0", "O", "1", "I", "L");
            seen.add(code);
        }
        assertThat(seen.size()).isGreaterThan(4990); // 31^8 codes: a repeat in 5000 draws is practically impossible
        assertThat(JoinCodes.ALPHABET).hasSize(31).doesNotContain("0", "O", "1", "I", "L");
    }

    @Test
    void whatAPersonTypesIsNormalisedAndImpossibleCodesAreRefused() {
        assertThat(JoinCodes.normalize(" abcd-2345 ")).isEqualTo("ABCD2345");
        assertThat(JoinCodes.normalize("abcd 2345")).isEqualTo("ABCD2345");
        assertThat(JoinCodes.normalize("ABCD234")).isNull(); // 7
        assertThat(JoinCodes.normalize("ABCD23456")).isNull(); // 9
        assertThat(JoinCodes.normalize("ABCD234O")).isNull(); // O is not in the alphabet
        assertThat(JoinCodes.normalize("ABCD2341")).isNull(); // 1 is not
        assertThat(JoinCodes.normalize(null)).isNull();
    }

    @Test
    void everyCourseGetsItsOwnCodeAndTheDatabaseKeepsThemUnique() throws Exception {
        Org org = org();
        Set<String> codes = new HashSet<>();
        for (int i = 0; i < 6; i++) {
            String course = course(org, "SPORTS", null);
            assertThat(codes.add(enableCode(org, course))).isTrue();
        }
        String one = codes.iterator().next();
        String other = course(org, "SPORTS", null);
        String otherCode = enableCode(org, other);
        assertThat(otherCode).isNotEqualTo(one);
        // The unique index is the last guard: the same code on a second course is refused by the database.
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
                "update course_join_code set code = ? where course_id = ?::uuid", one, other));
    }

    // ---------------------------------------------------------------- the kurum endpoints

    @Test
    void createReadChangeAndRenewTheCode() throws Exception {
        Org org = org();
        String course = course(org, "SPORTS", null);
        assertThat(errorCode(call(org.owner(), "GET", codeUrl(org, course), null), 404)).isEqualTo("JOIN_CODE_NOT_FOUND");
        assertThat(errorCode(call(org.owner(), "POST", codeUrl(org, course) + "/renew", null), 404)).isEqualTo("JOIN_CODE_NOT_FOUND");

        String created = ok(call(org.staff(), "PUT", codeUrl(org, course), Map.of("expiresAt", inDays(10))), 200); // STAFF may write
        String code = read(created, "$.code");
        assertThat(code).matches("[A-HJKMNP-Z2-9]{8}");
        assertThat(read(created, "$.enabled")).isEqualTo("true");
        assertThat(read(created, "$.usable")).isEqualTo("true");
        assertThat(read(ok(call(org.owner(), "GET", codeUrl(org, course), null), 200), "$.code")).isEqualTo(code);
        assertThat(jdbc.queryForObject("select created_by::text from course_join_code where code = ?", String.class, code)).isEqualTo(org.staff().accountId());

        // A change of the end date and the switch keeps the code.
        String off = ok(call(org.owner(), "PUT", codeUrl(org, course), Map.of("expiresAt", inDays(20), "enabled", false)), 200);
        assertThat(read(off, "$.code")).isEqualTo(code);
        assertThat(read(off, "$.enabled")).isEqualTo("false");
        assertThat(read(off, "$.usable")).isEqualTo("false");
        String on = ok(call(org.owner(), "PUT", codeUrl(org, course), Map.of("expiresAt", inDays(20))), 200); // enabled left out = unchanged
        assertThat(read(on, "$.enabled")).isEqualTo("false");
        assertThat(read(ok(call(org.owner(), "PUT", codeUrl(org, course), Map.of("expiresAt", inDays(20), "enabled", true)), 200), "$.usable")).isEqualTo("true");

        // Renew: a new code, the old one stops working at once, end date and switch stay.
        Login user = plainUser();
        ok(lookup(user, code), 200);
        String renewed = ok(call(org.owner(), "POST", codeUrl(org, course) + "/renew", null), 200);
        String fresh = read(renewed, "$.code");
        assertThat(fresh).isNotEqualTo(code).matches("[A-HJKMNP-Z2-9]{8}");
        assertThat(errorCode(lookup(user, code), 404)).isEqualTo("JOIN_CODE_NOT_FOUND");
        ok(lookup(user, fresh), 200);
        assertThat(jdbc.queryForObject("select count(*) from course_join_code where course_id = ?::uuid", Integer.class, course)).isEqualTo(1);
    }

    @Test
    void theEndDateIsRequiredInTheFutureAndAtMostSixMonthsAhead() throws Exception {
        Org org = org();
        String course = course(org, "SPORTS", null);
        assertThat(errorCode(call(org.owner(), "PUT", codeUrl(org, course), "{}"), 400)).isEqualTo("VALIDATION_FAILED");
        assertThat(errorCode(call(org.owner(), "PUT", codeUrl(org, course), Map.of("expiresAt", inDays(-1))), 400)).isEqualTo("JOIN_CODE_EXPIRY_INVALID");
        assertThat(errorCode(call(org.owner(), "PUT", codeUrl(org, course), Map.of("expiresAt", inDays(181))), 400)).isEqualTo("JOIN_CODE_EXPIRY_TOO_FAR");
        assertThat(errorCode(call(org.owner(), "PUT", codeUrl(org, course), "{\"expiresAt\":\"" + inDays(5) + "\",\"code\":\"AAAAAAAA\"}"), 400))
                .isEqualTo("INVALID_REQUEST"); // a code cannot be chosen
        ok(call(org.owner(), "PUT", codeUrl(org, course), Map.of("expiresAt", inDays(179))), 200);
    }

    @Test
    void aCodePastItsEndDateStopsWorkingAtOnce() throws Exception {
        Org org = org();
        String course = course(org, "SPORTS", null);
        String code = enableCode(org, course);
        Login user = plainUser();
        ok(lookup(user, code), 200);
        jdbc.update("update course_join_code set expires_at = now() - interval '1 second' where course_id = ?::uuid", course);
        assertThat(errorCode(lookup(user, code), 404)).isEqualTo("JOIN_CODE_NOT_FOUND");
        assertThat(errorCode(joinRaw(user, adultJoin(code, "Late", "Comer")), 404)).isEqualTo("JOIN_CODE_NOT_FOUND");
        assertThat(read(ok(call(org.owner(), "GET", codeUrl(org, course), null), 200), "$.usable")).isEqualTo("false");
    }

    @Test
    void anArchivedCourseHasNoCode() throws Exception {
        Org org = org();
        String course = course(org, "SPORTS", null);
        String code = enableCode(org, course);
        courseAction(org.owner(), org.providerId(), course, "archive", 200);
        Login user = plainUser();
        assertThat(errorCode(call(org.owner(), "GET", codeUrl(org, course), null), 404)).isEqualTo("JOIN_CODE_NOT_FOUND");
        assertThat(errorCode(call(org.owner(), "PUT", codeUrl(org, course), Map.of("expiresAt", inDays(5))), 409)).isEqualTo("COURSE_ARCHIVED");
        assertThat(errorCode(call(org.owner(), "POST", codeUrl(org, course) + "/renew", null), 409)).isEqualTo("COURSE_ARCHIVED");
        assertThat(errorCode(lookup(user, code), 404)).isEqualTo("JOIN_CODE_NOT_FOUND");
    }

    @Test
    void onlyTheManagersOfTheProviderUseTheCodeRoutesAndTheLogNeverHoldsTheCode() throws Exception {
        Org org = org();
        Org other = org();
        String course = course(org, "SPORTS", null);
        String code = enableCode(org, course);
        Login user = plainUser();
        for (Login who : new Login[] {user, other.owner(), admin()}) {
            assertThat(errorCode(call(who, "GET", codeUrl(org, course), null), 403)).isEqualTo("FORBIDDEN");
            assertThat(errorCode(call(who, "PUT", codeUrl(org, course), Map.of("expiresAt", inDays(5))), 403)).isEqualTo("FORBIDDEN");
            assertThat(errorCode(call(who, "POST", codeUrl(org, course) + "/renew", null), 403)).isEqualTo("FORBIDDEN");
        }
        // The other provider's own id with this course: 404.
        assertThat(errorCode(call(other.owner(), "GET", codeUrl(other, course), null), 404)).isEqualTo("COURSE_NOT_FOUND");
        assertThat(actions(org.providerId())).contains("COURSE_JOIN_CODE_CREATED");
        String log = jdbc.queryForObject("select string_agg(coalesce(details::text, ''), '|') from activity_log where provider_id = ?::uuid", String.class,
                org.providerId());
        assertThat(log).doesNotContain(code);
    }
}
