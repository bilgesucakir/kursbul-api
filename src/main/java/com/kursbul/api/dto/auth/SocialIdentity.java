package com.kursbul.api.dto.auth;

import com.kursbul.api.entity.account.enums.AuthMethod;
import java.time.Instant;

/**
 * What a verified Google / Apple token tells us. {@code email} can be null (Apple, later sign-ins). Provider emails
 * count as verified. {@code audience} is the client id the token was issued for (needed for the Apple calls).
 */
public record SocialIdentity(
        AuthMethod method,
        String subject,
        String email,
        boolean privateEmail,
        String audience,
        Instant issuedAt,
        String firstName,
        String lastName) {

    @Override
    public String toString() {
        return "SocialIdentity[hidden]";
    }
}
