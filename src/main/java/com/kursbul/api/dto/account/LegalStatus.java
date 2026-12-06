package com.kursbul.api.dto.account;

/**
 * Which terms and privacy notice versions an account accepted last (null when it has no such row) and whether they
 * differ from the current ones. Used inside {@link AccountResponse}; it is not an answer of its own.
 */
public record LegalStatus(String acceptedTermsVersion, String acceptedPrivacyVersion, boolean legalUpdateRequired) {
}
