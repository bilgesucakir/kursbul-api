package com.kursbul.api.listener.account;

import java.util.UUID;

/**
 * Extension point for account deletion. Every bean implementing this is called, in {@code @Order}, inside the
 * deletion transaction BEFORE the account row is deleted, so it can still read the account's data. Part 2 uses it to
 * revoke Apple tokens. If a listener throws, the deletion is rolled back and nothing is deleted.
 */
public interface AccountDeletionListener {

    void beforeAccountDeleted(UUID accountId);
}
