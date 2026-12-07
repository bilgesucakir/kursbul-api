package com.kursbul.api.dto.auth;

/**
 * Shown once, when enrolment starts: the {@code otpauth://} address for the QR code and the same secret as Base32 text. Never logged;
 * starting again makes a new secret (an unconfirmed one is replaced).
 */
public record TwoFactorEnrolmentResponse(String otpauthUri, String secret) {

    @Override
    public String toString() {
        return "TwoFactorEnrolmentResponse[hidden]";
    }
}
