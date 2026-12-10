package com.kursbul.api.service.admin;

import com.kursbul.api.dto.admin.AdminAccountResponse;
import com.kursbul.api.dto.admin.AdminEditRequest;
import com.kursbul.api.dto.admin.AdminPlanRequest;
import com.kursbul.api.dto.admin.AdminProviderResponse;
import com.kursbul.api.dto.admin.AdminTransitStopsRequest;
import com.kursbul.api.dto.location.TransitStopResponse;
import com.kursbul.api.dto.course.CourseResponse;
import com.kursbul.api.dto.location.LocationResponse;
import com.kursbul.api.dto.provider.ProviderResponse;
import java.util.List;
import java.util.UUID;

/**
 * Admin edits (admin panel A7) and the hand plan switch (A3), doc 23 section 6. Every edit goes through the owner's own service, so
 * the same rules apply, and writes {@code ADMIN_EDITED} (field names and the note, never values) in the same transaction.
 */
public interface AdminEditService {

    /** Name, phone, home place and language: what the person edits themself. Never the email. 409 ADMIN_ACCOUNT_PROTECTED for admins. */
    AdminAccountResponse editAccount(UUID accountId, AdminEditRequest request);

    ProviderResponse editProvider(UUID providerId, AdminEditRequest request);

    LocationResponse editLocation(UUID providerId, UUID locationId, AdminEditRequest request);

    CourseResponse editCourse(UUID courseId, AdminEditRequest request);

    /** Replaces all transit stops of a location of the provider with the owner's rules per stop. 404 PROVIDER_NOT_FOUND, LOCATION_NOT_FOUND. */
    List<TransitStopResponse> replaceTransitStops(UUID providerId, UUID locationId, AdminTransitStopsRequest request);

    /** Switches the running membership between STARTER and PRO. 409 NO_RUNNING_MEMBERSHIP, 409 PLAN_ALREADY_SET. */
    AdminProviderResponse switchPlan(UUID providerId, AdminPlanRequest request);
}
