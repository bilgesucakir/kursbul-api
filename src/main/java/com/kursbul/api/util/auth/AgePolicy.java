package com.kursbul.api.util.auth;

import com.kursbul.api.exception.ApiException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import org.springframework.http.HttpStatus;

/** The 18+ rule for new accounts (email sign-up and social sign-up), checked against today's date in Europe/Istanbul. */
public final class AgePolicy {

    private static final ZoneId ISTANBUL = ZoneId.of("Europe/Istanbul");
    private static final LocalDate EARLIEST_BIRTH_DATE = LocalDate.of(1900, 1, 1);

    private AgePolicy() {
    }

    public static void requireAdult(LocalDate birthDate, Clock clock) {
        LocalDate today = LocalDate.now(clock.withZone(ISTANBUL));
        if (birthDate.isBefore(EARLIEST_BIRTH_DATE) || birthDate.isAfter(today)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "The birth date is not valid.");
        }
        if (birthDate.plusYears(18).isAfter(today)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "UNDERAGE", "You must be at least 18 years old to create an account.");
        }
    }
}
