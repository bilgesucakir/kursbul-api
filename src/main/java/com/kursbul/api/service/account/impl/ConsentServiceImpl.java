package com.kursbul.api.service.account.impl;

import com.kursbul.api.dto.account.AcceptLegalRequest;
import com.kursbul.api.dto.account.LegalStatus;
import com.kursbul.api.entity.account.AccountEntity;
import com.kursbul.api.entity.account.ConsentRecordEntity;
import com.kursbul.api.entity.account.enums.ConsentType;
import com.kursbul.api.entity.activitylog.enums.ActorRole;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.repository.account.AccountRepository;
import com.kursbul.api.repository.account.ConsentRecordRepository;
import com.kursbul.api.service.account.ConsentService;
import com.kursbul.api.service.activitylog.ActivityLogService;
import com.kursbul.api.service.legal.LegalService;
import com.kursbul.api.service.legal.LegalText;
import com.kursbul.api.util.activitylog.ActivityActions;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** See {@link ConsentService}. */
@Service
public class ConsentServiceImpl implements ConsentService {

    private final ConsentRecordRepository consents;
    private final AccountRepository accounts;
    private final LegalService legal;
    private final ActivityLogService activity;
    private final Clock clock;

    public ConsentServiceImpl(ConsentRecordRepository consents, AccountRepository accounts, LegalService legal,
                              ActivityLogService activity, Clock clock) {
        this.consents = consents;
        this.accounts = accounts;
        this.legal = legal;
        this.activity = activity;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public LegalStatus status(UUID accountId) {
        String terms = newest(accountId, ConsentType.TERMS);
        String privacy = newest(accountId, ConsentType.PRIVACY_NOTICE);
        boolean update = !legal.current(LegalText.TERMS).equals(terms) || !legal.current(LegalText.PRIVACY).equals(privacy);
        return new LegalStatus(terms, privacy, update);
    }

    @Override
    @Transactional
    public void accept(UUID accountId, AcceptLegalRequest request) {
        legal.requireCurrent(LegalText.TERMS, request.termsVersion());
        legal.requireCurrent(LegalText.PRIVACY, request.privacyVersion());
        AccountEntity account = accounts.findById(accountId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Not found."));
        Instant now = clock.instant();
        consents.save(row(account, ConsentType.TERMS, request.termsVersion(), now));
        consents.save(row(account, ConsentType.PRIVACY_NOTICE, request.privacyVersion(), now));
        // The versions only (doc 11).
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("termsVersion", request.termsVersion());
        details.put("privacyVersion", request.privacyVersion());
        activity.record(accountId, ActorRole.USER, null, accountId, ActivityActions.ACCOUNT_LEGAL_ACCEPTED,
                ActivityActions.TARGET_ACCOUNT, accountId, details);
    }

    private String newest(UUID accountId, ConsentType type) {
        return consents.findFirstByAccount_IdAndApplicationIsNullAndConsentTypeOrderByGivenAtDesc(accountId, type)
                .map(ConsentRecordEntity::getTextVersion).orElse(null);
    }

    private static ConsentRecordEntity row(AccountEntity account, ConsentType type, String version, Instant now) {
        ConsentRecordEntity c = new ConsentRecordEntity();
        c.setAccount(account);
        c.setConsentType(type);
        c.setTextVersion(version);
        c.setGivenAt(now);
        return c;
    }
}
