package com.kursbul.api.dto.legal;

/** The current version and the page addresses (Turkish and English) of each legal text (docs/26-api-legal.md). */
public record LegalVersionsResponse(Text terms, Text privacy, Text healthConsent, Text guardian, Text cookies) {

    /** One text: the version the apps must send and where to read it. */
    public record Text(String version, String urlTr, String urlEn) {
    }
}
