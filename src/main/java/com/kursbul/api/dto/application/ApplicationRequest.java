package com.kursbul.api.dto.application;

import com.kursbul.api.entity.application.enums.ApplicantRelationship;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/**
 * Submit an application (doc 19). The account is the one in the path, the status and every provider-side field are not
 * here (sending them is 400 INVALID_REQUEST).
 */
public record ApplicationRequest(
        @NotNull UUID courseId,
        @NotNull @Valid ApplicantRequest applicant,
        @NotNull ApplicantRelationship relationship,
        @Valid GuardianRequest guardian,
        @Size(max = 2000) String notes,
        @Valid HealthRequest health,
        Boolean healthWarningsAcknowledged,
        @NotNull @Valid ConsentsRequest consents) {

    @Override
    public String toString() {
        return "ApplicationRequest[hidden]";
    }
}
