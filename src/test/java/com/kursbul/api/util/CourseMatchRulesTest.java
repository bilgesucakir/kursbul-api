package com.kursbul.api.util;

import static org.assertj.core.api.Assertions.assertThat;

import com.kursbul.api.entity.account.enums.AccountLanguage;
import com.kursbul.api.entity.common.enums.NotificationType;
import com.kursbul.api.service.notification.support.PushTexts;
import com.kursbul.api.util.notification.CourseMatchRules;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The pure rules of the weekly course match digest (doc 20) and its push title. */
class CourseMatchRulesTest {

    @Test
    void aWeekIsNamedByItsMondayAndCountsTheSevenDaysBefore() {
        LocalDate monday = LocalDate.of(2026, 12, 28);
        assertThat(CourseMatchRules.weekStart(monday)).isEqualTo(monday);
        assertThat(CourseMatchRules.weekStart(LocalDate.of(2027, 1, 3))).as("Sunday").isEqualTo(monday);
        assertThat(CourseMatchRules.weekStart(LocalDate.of(2026, 12, 27))).as("the Sunday before").isEqualTo(LocalDate.of(2026, 12, 21));
        assertThat(CourseMatchRules.windowStart(monday).toString()).isEqualTo("2026-12-21T00:00+03:00");
        assertThat(CourseMatchRules.windowEnd(monday).toString()).isEqualTo("2026-12-28T00:00+03:00");
    }

    @Test
    void theSearchQueryUsesTheSearchParameterNames() {
        assertThat(CourseMatchRules.searchQuery(List.of(7, 3, 7), null, null)).isEqualTo("branchIds=3,7");
        assertThat(CourseMatchRules.searchQuery(List.of(3), 12, 34)).isEqualTo("branchIds=3&districtId=12&cityId=34");
        assertThat(CourseMatchRules.searchQuery(List.of(3), null, 34)).isEqualTo("branchIds=3&cityId=34");
    }

    @Test
    void thePushTitleSaysHowManyCoursesOpened() {
        Map<String, Object> three = Map.of("kind", "WEEKLY_DIGEST", "courseCount", 3);
        Map<String, Object> one = Map.of("kind", "WEEKLY_DIGEST", "courseCount", 1);
        assertThat(PushTexts.title(NotificationType.NEW_COURSE_MATCH, three, false, AccountLanguage.TR))
                .isEqualTo("Bu hafta ilgilendiğiniz branşlarda 3 yeni kurs açıldı");
        assertThat(PushTexts.title(NotificationType.NEW_COURSE_MATCH, one, false, AccountLanguage.EN))
                .isEqualTo("1 new course opened in your interested branches this week");
        assertThat(PushTexts.title(NotificationType.NEW_COURSE_MATCH, three, false, AccountLanguage.EN))
                .isEqualTo("3 new courses opened in your interested branches this week");
        assertThat(PushTexts.channel(NotificationType.NEW_COURSE_MATCH, three)).isEqualTo("courses");
    }
}
