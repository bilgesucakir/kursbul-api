package com.kursbul.api.dto.account;

import com.kursbul.api.entity.account.enums.AccountLanguage;
import com.kursbul.api.util.Text;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Full replace of the editable profile (doc 17): a field left out clears it (phone and home location), the names are
 * required. Email, birth date, account type and status are not here, so sending them is 400 INVALID_REQUEST.
 * {@code language} (TR or EN) is the one exception: it is never empty, so a missing value keeps the current language.
 * The phone is normalised and checked in the service; the home location ids are checked against each other there too.
 */
public record UpdateProfileRequest(
        @NotBlank @Size(max = 100) @Pattern(regexp = Text.PERSON_NAME) String firstName,
        @NotBlank @Size(max = 100) @Pattern(regexp = Text.PERSON_NAME) String lastName,
        @Size(max = 30) String phone,
        Integer homeCityId,
        Integer homeDistrictId,
        Integer homeNeighborhoodId,
        AccountLanguage language) {

    public UpdateProfileRequest {
        firstName = Text.normalizeName(firstName);
        lastName = Text.normalizeName(lastName);
    }

    @Override
    public String toString() {
        return "UpdateProfileRequest[hidden]";
    }
}
