package com.kursbul.api.service.legal.impl;

import com.kursbul.api.config.LegalProperties;
import com.kursbul.api.dto.legal.LegalVersionsResponse;
import com.kursbul.api.dto.legal.LegalVersionsResponse.Text;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.service.legal.LegalService;
import com.kursbul.api.service.legal.LegalText;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/** Reads the versions and addresses from {@link LegalProperties}. No database. */
@Service
public class LegalServiceImpl implements LegalService {

    private final LegalProperties props;

    public LegalServiceImpl(LegalProperties props) {
        this.props = props;
    }

    @Override
    public LegalVersionsResponse versions() {
        return new LegalVersionsResponse(text(LegalText.TERMS, props.termsPathTr(), props.termsPathEn()),
                text(LegalText.PRIVACY, props.privacyPathTr(), props.privacyPathEn()),
                text(LegalText.HEALTH_CONSENT, props.healthConsentPathTr(), props.healthConsentPathEn()),
                text(LegalText.GUARDIAN, props.guardianPathTr(), props.guardianPathEn()),
                text(LegalText.COOKIES, props.cookiesPathTr(), props.cookiesPathEn()));
    }

    @Override
    public String current(LegalText text) {
        return switch (text) {
            case TERMS -> props.termsVersion();
            case PRIVACY -> props.privacyVersion();
            case HEALTH_CONSENT -> props.healthConsentVersion();
            case GUARDIAN -> props.guardianVersion();
            case COOKIES -> props.cookiesVersion();
        };
    }

    @Override
    public void requireCurrent(LegalText text, String version) {
        if (!current(text).equals(version)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "LEGAL_VERSION_OUTDATED",
                    "The " + text.label() + " you accepted is not the current version. Show the current text (GET /api/v1/legal/versions) and ask again.");
        }
    }

    private Text text(LegalText text, String pathTr, String pathEn) {
        return new Text(current(text), props.baseUrl() + pathTr, props.baseUrl() + pathEn);
    }
}
