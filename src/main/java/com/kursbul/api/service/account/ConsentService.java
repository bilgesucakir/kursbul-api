package com.kursbul.api.service.account;

import com.kursbul.api.dto.account.AcceptLegalRequest;
import com.kursbul.api.dto.account.LegalStatus;
import java.util.UUID;

/**
 * The account-level consents (terms of use and privacy notice, {@code application_id} null): what the account accepted
 * last, and accepting a newer version after launch (docs/26-api-legal.md). Ownership is checked by the controller (@access).
 */
public interface ConsentService {

    /** The newest accepted TERMS and PRIVACY_NOTICE versions, and whether either differs from the current one (or is missing). */
    LegalStatus status(UUID accountId);

    /** Stores a new TERMS row and a new PRIVACY_NOTICE row (given now) and writes the activity log entry. Old rows are kept. */
    void accept(UUID accountId, AcceptLegalRequest request);
}
