package com.kursbul.api.dto.admin;

import com.kursbul.api.entity.account.enums.AccountStatus;
import com.kursbul.api.entity.account.enums.AccountType;
import java.time.Instant;
import java.util.UUID;

/** A row of the admin account list (admin panel A1). Never an email, a phone or a birth date: those are on the logged account view only. */
public record AdminAccountItem(UUID id, AccountType accountType, AccountStatus status, String firstName, String lastName,
                               boolean emailVerified, Instant createdAt) {
}
