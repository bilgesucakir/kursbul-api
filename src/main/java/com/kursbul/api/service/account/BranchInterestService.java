package com.kursbul.api.service.account;

import com.kursbul.api.dto.account.BranchInterestResponse;
import com.kursbul.api.dto.account.BranchInterestsRequest;
import java.util.List;
import java.util.UUID;

/**
 * The branches a user is interested in (doc 03, doc 17). Only USER accounts have interests (they feed "a new volleyball
 * course opened" notifications). Ownership is checked by the controller (@access); the account id of the path is the
 * only account this service ever touches.
 */
public interface BranchInterestService {

    List<BranchInterestResponse> list(UUID accountId);

    /** Sets the complete list. Duplicates are ignored; an unknown or inactive branch is 400 UNKNOWN_BRANCH and changes nothing. */
    List<BranchInterestResponse> replace(UUID accountId, BranchInterestsRequest req);
}
