package com.kursbul.api.dto.account;

import com.kursbul.api.entity.account.enums.AccountLanguage;
import com.kursbul.api.entity.account.enums.AccountStatus;
import com.kursbul.api.entity.account.enums.AccountType;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** What an account looks like to its owner or an admin. No hashes, tokens or codes. Phone (E.164) and home location are null when unset. {@code language} (TR or EN) is the language of the emails the account gets. */
public record AccountResponse(
        UUID id,
        AccountType accountType,
        String email,
        boolean emailVerified,
        String firstName,
        String lastName,
        String phone,
        LocalDate birthDate,
        AccountStatus status,
        boolean hasPassword,
        Integer homeCityId,
        String homeCityName,
        Integer homeDistrictId,
        String homeDistrictName,
        Integer homeNeighborhoodId,
        String homeNeighborhoodName,
        AccountLanguage language,
        Instant createdAt) {
}
