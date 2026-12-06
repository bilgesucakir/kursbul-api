package com.kursbul.api.service.legal;

import com.kursbul.api.dto.legal.LegalVersionsResponse;

/** The current versions of the legal texts, and the rule that only the current version is accepted (docs/26-api-legal.md). */
public interface LegalService {

    LegalVersionsResponse versions();

    /** The version in force for the text. */
    String current(LegalText text);

    /** 400 LEGAL_VERSION_OUTDATED (the message names the text) unless {@code version} is the current one of the text. */
    void requireCurrent(LegalText text, String version);
}
