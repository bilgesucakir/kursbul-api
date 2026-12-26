package com.kursbul.api.util;

import static org.assertj.core.api.Assertions.assertThat;

import com.kursbul.api.entity.account.enums.AccountLanguage;
import com.kursbul.api.entity.common.enums.NotificationType;
import com.kursbul.api.service.notification.support.PushTexts;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The aidat reminder pushes (owner's wording, 2026-12-26). */
class PushTextsTest {

    private static String dues(String kind, String periodStart, int start, int end, AccountLanguage lang) {
        Map<String, Object> p = new HashMap<>(Map.of("kind", kind, "courseName", "Yüzme Kursu", "startDay", start, "endDay", end, "dueDay", end));
        p.put("periodStart", periodStart);
        return PushTexts.title(NotificationType.DUES_REMINDER, p, false, lang);
    }

    @Test
    void theFirstReminderNamesTheDates() {
        assertThat(dues("FIRST", "2026-12-01", 1, 5, AccountLanguage.TR)).isEqualTo("Yüzme Kursu aidat ödeme tarihi: 1-5 Aralık");
        assertThat(dues("FIRST", "2026-12-01", 1, 5, AccountLanguage.EN)).isEqualTo("Yüzme Kursu fee payment dates: 1-5 December");
        assertThat(dues("FIRST", "2026-12-01", 5, 5, AccountLanguage.TR)).endsWith(": 5 Aralık");
    }

    @Test
    void theDaysAreClampedToTheMonth() {
        assertThat(dues("FIRST", "2027-02-01", 25, 31, AccountLanguage.TR)).endsWith(": 25-28 Şubat");
        assertThat(dues("FIRST", "2027-02-01", 30, 31, AccountLanguage.TR)).endsWith(": 28 Şubat");
        assertThat(dues("FIRST", null, 1, 5, AccountLanguage.TR)).endsWith(": 1-5");
    }

    @Test
    void theLastReminderSaysTodayWithoutTheDay() {
        assertThat(dues("LAST", "2026-12-01", 1, 5, AccountLanguage.TR)).isEqualTo("Yüzme Kursu için bu ayın aidatının son ödeme günü bugün.");
        assertThat(dues("LAST", "2026-12-01", 1, 5, AccountLanguage.EN)).isEqualTo("Today is the last day to pay this month's fee for Yüzme Kursu.");
    }
}
