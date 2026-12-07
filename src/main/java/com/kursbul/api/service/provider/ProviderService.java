package com.kursbul.api.service.provider;

import com.kursbul.api.dto.provider.ProviderRequest;
import com.kursbul.api.dto.provider.ProviderResponse;
import com.kursbul.api.service.provider.support.ProviderAccess;
import java.util.UUID;

/**
 * Provider pages (doc 02, doc 15): create, read, full update, and the computed completeness.
 * The caller's right to be here is checked by the controller ({@code @PreAuthorize}) and {@link ProviderAccess}.
 */
public interface ProviderService {

    ProviderResponse create(ProviderRequest req);

    ProviderResponse get(UUID providerId);

    /** The provider an account manages. 404 NO_PROVIDER when it manages none. The controller checks self-or-admin. */
    ProviderResponse getForAccount(UUID accountId);

    /** The PUT of owners and staff: a full replace, except that {@code workingHours} null or left out keeps the stored hours (like monthlySummaryEmail). */
    ProviderResponse update(UUID providerId, ProviderRequest req);

    /** Same as {@code update}, but {@code workingHours} null clears the hours. Only for the admin edit (doc 23), which sends the full merged request. */
    ProviderResponse updateReplacingWorkingHours(UUID providerId, ProviderRequest req);

    /**
     * Can this provider publish courses? CLUB, SCHOOL and MUNICIPALITY need a primary location; an INDIVIDUAL needs a
     * primary location or a service area. Step 3 refuses to publish a course while {@code complete} is false.
     */
    ProviderResponse.Completeness completeness(UUID providerId);
}
