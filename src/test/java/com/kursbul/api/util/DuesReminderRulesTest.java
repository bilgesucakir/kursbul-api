package com.kursbul.api.util;

import static org.assertj.core.api.Assertions.assertThat;

import com.kursbul.api.entity.dues.enums.DuesReminderKind;
import com.kursbul.api.entity.student.StudentEntity;
import com.kursbul.api.util.dues.DuesReminderRules;
import java.time.LocalDate;
import java.time.YearMonth;
import org.junit.jupiter.api.Test;

/** The pure rules of the dues reminders (doc 33 section 17): clamping, which reminder falls on a day, minors and the address choice. */
class DuesReminderRulesTest {

    @Test
    void aDayPastTheEndOfTheMonthIsTheLastDay() {
        assertThat(DuesReminderRules.clamp(31, YearMonth.of(2027, 2))).isEqualTo(28);
        assertThat(DuesReminderRules.clamp(30, YearMonth.of(2028, 2))).isEqualTo(29);
        assertThat(DuesReminderRules.clamp(31, YearMonth.of(2027, 4))).isEqualTo(30);
        assertThat(DuesReminderRules.clamp(31, YearMonth.of(2027, 1))).isEqualTo(31);
        assertThat(DuesReminderRules.clamp(5, YearMonth.of(2027, 2))).isEqualTo(5);
    }

    @Test
    void firstOnTheStartDayLastOnTheEndDayAndOnlyLastWhenTheyAreTheSame() {
        assertThat(DuesReminderRules.kindOn(LocalDate.of(2027, 1, 1), 1, 5)).isEqualTo(DuesReminderKind.FIRST);
        assertThat(DuesReminderRules.kindOn(LocalDate.of(2027, 1, 5), 1, 5)).isEqualTo(DuesReminderKind.LAST);
        assertThat(DuesReminderRules.kindOn(LocalDate.of(2027, 1, 3), 1, 5)).isNull();
        assertThat(DuesReminderRules.kindOn(LocalDate.of(2027, 1, 6), 1, 5)).isNull();
        assertThat(DuesReminderRules.kindOn(LocalDate.of(2027, 1, 5), 5, 5)).isEqualTo(DuesReminderKind.LAST);
        assertThat(DuesReminderRules.kindOn(LocalDate.of(2027, 2, 28), 30, 31)).isEqualTo(DuesReminderKind.LAST);
        assertThat(DuesReminderRules.kindOn(LocalDate.of(2027, 2, 27), 30, 31)).isNull();
        assertThat(DuesReminderRules.kindOn(LocalDate.of(2027, 2, 28), 28, 31)).isEqualTo(DuesReminderKind.LAST);
        assertThat(DuesReminderRules.kindOn(LocalDate.of(2027, 3, 30), 30, 31)).isEqualTo(DuesReminderKind.FIRST);
    }

    @Test
    void minorsAreUnder18AndAnUnknownBirthDateIsAnAdult() {
        LocalDate today = LocalDate.of(2027, 1, 1);
        assertThat(DuesReminderRules.isMinor(LocalDate.of(2009, 1, 2), today)).isTrue(); // turns 18 tomorrow
        assertThat(DuesReminderRules.isMinor(LocalDate.of(2009, 1, 1), today)).isFalse(); // 18 today
        assertThat(DuesReminderRules.isMinor(null, today)).isFalse();
    }

    private static StudentEntity student(LocalDate birth, String own, String guardian) {
        StudentEntity s = new StudentEntity();
        s.setBirthDate(birth);
        s.setStudentEmail(own);
        s.setGuardianEmail(guardian);
        return s;
    }

    @Test
    void theAddressIsTheGuardiansForAMinorAndTheirOwnForAnAdultWithAFallbackToTheOther() {
        LocalDate today = LocalDate.of(2027, 1, 1);
        LocalDate minor = LocalDate.of(2015, 5, 5);
        LocalDate adult = LocalDate.of(1990, 5, 5);
        assertThat(DuesReminderRules.addressOf(student(minor, "own@example.test", "guardian@example.test"), today)).isEqualTo("guardian@example.test");
        assertThat(DuesReminderRules.addressOf(student(minor, "own@example.test", null), today)).isEqualTo("own@example.test");
        assertThat(DuesReminderRules.addressOf(student(minor, "own@example.test", "  "), today)).isEqualTo("own@example.test");
        assertThat(DuesReminderRules.addressOf(student(adult, "own@example.test", "guardian@example.test"), today)).isEqualTo("own@example.test");
        assertThat(DuesReminderRules.addressOf(student(adult, null, "guardian@example.test"), today)).isEqualTo("guardian@example.test");
        assertThat(DuesReminderRules.addressOf(student(null, "own@example.test", "guardian@example.test"), today)).isEqualTo("own@example.test");
        assertThat(DuesReminderRules.addressOf(student(adult, null, null), today)).isNull();
        assertThat(DuesReminderRules.addressOf(student(minor, "", ""), today)).isNull();
    }
}
