package com.kursbul.api.dto.account;

import com.kursbul.api.util.Text;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record VerifyCodeRequest(@NotBlank @Pattern(regexp = "^[0-9]{6}$") String code) {

    public VerifyCodeRequest {
        code = Text.trim(code);
    }

    @Override
    public String toString() {
        return "VerifyCodeRequest[hidden]";
    }
}
