package com.kursbul.api.coursejoin;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;

/** The limits of the join code lookup and of creating joins (doc 31): wrong codes count too; the answer is the common 429. */
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS) // its own settings = its own context: close it so the shared database keeps enough connections for the next ones
@TestPropertySource(properties = {
        "kursbul.rate-limit.join-code-per-account=4",
        "kursbul.rate-limit.join-code-per-ip=1000",
        "kursbul.rate-limit.course-joins-per-account-per-day=2"})
class CourseJoinRateLimitTest extends CourseJoinTestBase {

    @Test
    void wrongCodesUseTheAccountBudgetAndAnotherAccountHasItsOwn() throws Exception {
        Org org = org();
        String code = enableCode(org, course(org, "SPORTS", null));
        Login guesser = plainUser();
        for (int i = 0; i < 4; i++) {
            assertThat(lookup(guesser, "ABCDEFG" + (i + 2)).getResponse().getStatus()).isEqualTo(404);
        }
        MvcResult limited = lookup(guesser, "ABCDEFG9");
        assertThat(limited.getResponse().getStatus()).isEqualTo(429);
        assertThat(read(limited.getResponse().getContentAsString(), "$.code")).isEqualTo("TOO_MANY_REQUESTS");
        assertThat(limited.getResponse().getHeader("Retry-After")).isNotNull();
        // Even the right code is refused now, and so is a join with it.
        assertThat(lookup(guesser, code).getResponse().getStatus()).isEqualTo(429);
        assertThat(joinRaw(guesser, childJoin(code, "Ece", "Yilmaz")).getResponse().getStatus()).isEqualTo(429);
        // Another account is not affected.
        assertThat(lookup(plainUser(), code).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void aDailyLimitOfNewJoinsPerAccount() throws Exception {
        Org org = org();
        String code = enableCode(org, course(org, "SPORTS", null));
        Login user = plainUser();
        join(user, childJoin(code, "Aa", "One"));
        join(user, childJoin(code, "Bb", "Two"));
        MvcResult limited = joinRaw(user, childJoin(code, "Cc", "Three"));
        assertThat(limited.getResponse().getStatus()).isEqualTo(429);
        assertThat(read(limited.getResponse().getContentAsString(), "$.code")).isEqualTo("JOIN_LIMIT_REACHED");
        assertThat(limited.getResponse().getHeader("Retry-After")).isNotNull();
    }
}
