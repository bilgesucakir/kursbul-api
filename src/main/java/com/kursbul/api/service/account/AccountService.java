package com.kursbul.api.service.account;

import com.kursbul.api.dto.account.AccountResponse;
import com.kursbul.api.dto.account.ChangePasswordRequest;
import com.kursbul.api.dto.account.UpdateProfileRequest;
import java.util.UUID;

/**
 * Reading an account, editing the profile, changing the password, "log out everywhere". Ownership is checked by the
 * controller (@access).
 */
public interface AccountService {

    AccountResponse get(UUID accountId);

    /**
     * Full replace of the editable profile (self only, checked by the controller). Names are required; a phone or home
     * location left out is cleared. Nothing security-related changes: no token version bump, sessions stay valid.
     */
    AccountResponse updateProfile(UUID accountId, UpdateProfileRequest req);

    /** Changes the password and ends every session (all refresh tokens revoked, token version bumped). */
    void changePassword(UUID accountId, ChangePasswordRequest request, String ip);

    /** "Log out everywhere". */
    void revokeAllSessions(UUID accountId);
}
