package com.kursbul.api.service.legal;

/** The legal texts that have a version. The label is used in error messages. */
public enum LegalText {
    TERMS("terms of use"),
    PRIVACY("privacy notice"),
    HEALTH_CONSENT("health data consent"),
    GUARDIAN("guardian declaration"),
    COOKIES("cookie policy");

    private final String label;

    LegalText(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
