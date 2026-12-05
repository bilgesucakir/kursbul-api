package com.kursbul.api.service.auth;

import com.kursbul.api.dto.auth.RegisterRequest;
import com.kursbul.api.dto.auth.SignUpAccountType;
import com.kursbul.api.entity.account.enums.AuthMethod;
import java.time.LocalDate;
import java.util.UUID;

/** Creates the account, its password identity and the two consent records in one transaction. */
public interface AccountRegistrar {

    /** Social sign-up data (the email comes from the verified provider token, so it counts as verified). */
    record SocialRegistration(AuthMethod method, String subject, String email, String refreshTokenEnc,
                                     String firstName, String lastName, LocalDate birthDate, SignUpAccountType accountType,
                                     String termsVersion, String privacyVersion) {
        @Override
        public String toString() {
            return "SocialRegistration[hidden]";
        }
    }

    /** @return the new account id. A duplicate email fails with a DataIntegrityViolationException. */
    UUID create(RegisterRequest request, String passwordHash);

    /** @return the new account id. A duplicate email or identity fails with a DataIntegrityViolationException. */
    UUID createSocial(SocialRegistration r);
}
