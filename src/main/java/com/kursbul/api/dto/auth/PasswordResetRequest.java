package com.kursbul.api.dto.auth;

import com.kursbul.api.util.Text;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record PasswordResetRequest(@NotBlank @Email @Pattern(regexp = Text.EMAIL) @Size(max = 254) String email) {

    public PasswordResetRequest {
        email = Text.normalizeEmail(email);
    }

    @Override
    public String toString() {
        return "PasswordResetRequest[hidden]";
    }
}
