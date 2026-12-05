package com.kursbul.api.service.account.impl;

import com.kursbul.api.dto.account.BranchInterestResponse;
import com.kursbul.api.dto.account.BranchInterestsRequest;
import com.kursbul.api.entity.account.AccountBranchInterestEntity;
import com.kursbul.api.entity.account.AccountBranchInterestId;
import com.kursbul.api.entity.account.AccountEntity;
import com.kursbul.api.entity.account.enums.AccountType;
import com.kursbul.api.entity.activitylog.enums.ActorRole;
import com.kursbul.api.entity.reference.BranchEntity;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.repository.account.AccountBranchInterestRepository;
import com.kursbul.api.repository.account.AccountRepository;
import com.kursbul.api.repository.reference.BranchRepository;
import com.kursbul.api.security.Caller;
import com.kursbul.api.service.account.BranchInterestService;
import com.kursbul.api.service.activitylog.ActivityLogService;
import com.kursbul.api.util.activitylog.ActivityActions;
import jakarta.persistence.EntityManager;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The branches a user is interested in (doc 03, doc 17). Only USER accounts have interests (they feed "a new volleyball
 * course opened" notifications). Ownership is checked by the controller (@access); the account id of the path is the
 * only account this service ever touches.
 */
@Service
public class BranchInterestServiceImpl implements BranchInterestService {

    private final AccountRepository accounts;
    private final AccountBranchInterestRepository interests;
    private final BranchRepository branches;
    private final ActivityLogService activity;
    private final EntityManager em;

    public BranchInterestServiceImpl(AccountRepository accounts, AccountBranchInterestRepository interests, BranchRepository branches,
                                     ActivityLogService activity, EntityManager em) {
        this.accounts = accounts;
        this.interests = interests;
        this.branches = branches;
        this.activity = activity;
        this.em = em;
    }

    @Override
    @Transactional(readOnly = true)
    public List<BranchInterestResponse> list(UUID accountId) {
        requireUserAccount(accountId);
        return of(accountId);
    }

    /** Sets the complete list. Duplicates are ignored; an unknown or inactive branch is 400 UNKNOWN_BRANCH and changes nothing. */
    @Override
    @Transactional
    public List<BranchInterestResponse> replace(UUID accountId, BranchInterestsRequest req) {
        AccountEntity account = requireUserAccount(accountId);
        Set<Integer> wanted = new LinkedHashSet<>(req.branchIds());
        List<BranchEntity> found = branches.findAllById(wanted).stream().filter(b -> Boolean.TRUE.equals(b.getActive())).toList();
        if (found.size() != wanted.size()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "UNKNOWN_BRANCH", "One or more branches do not exist.");
        }
        Set<Integer> have = new LinkedHashSet<>();
        boolean changed = false;
        for (AccountBranchInterestEntity existing : interests.findOfAccount(accountId)) {
            int branchId = existing.getId().getBranchId();
            if (wanted.contains(branchId)) {
                have.add(branchId);
            } else {
                interests.delete(existing);
                changed = true;
            }
        }
        for (BranchEntity b : found) {
            if (!have.contains(b.getId())) {
                AccountBranchInterestEntity row = new AccountBranchInterestEntity();
                row.setId(new AccountBranchInterestId(accountId, b.getId()));
                row.setAccount(account);
                row.setBranch(b);
                em.persist(row);
                changed = true;
            }
        }
        em.flush();
        if (changed) {
            activity.record(Caller.accountId(), Caller.isAdmin() ? ActorRole.ADMIN : ActorRole.USER, null, accountId,
                    ActivityActions.ACCOUNT_INTERESTS_UPDATED, ActivityActions.TARGET_ACCOUNT, accountId, Map.of("count", wanted.size()));
        }
        return of(accountId);
    }

    private AccountEntity requireUserAccount(UUID accountId) {
        AccountEntity a = accounts.findById(accountId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Not found."));
        if (a.getAccountType() != AccountType.USER) {
            throw new ApiException(HttpStatus.FORBIDDEN, "INTERESTS_FOR_USERS_ONLY", "Only user accounts have branch interests.");
        }
        return a;
    }

    private List<BranchInterestResponse> of(UUID accountId) {
        return interests.findOfAccount(accountId).stream().map(i -> {
            BranchEntity b = i.getBranch();
            return new BranchInterestResponse(b.getId(), b.getSlug(), b.getNameTr(), b.getNameEn(), b.getCategory().getType());
        }).toList();
    }
}
