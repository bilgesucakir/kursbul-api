package com.kursbul.api.mapper.admin;

import com.kursbul.api.dto.account.AccountResponse;
import com.kursbul.api.dto.admin.AdminAccountResponse;
import com.kursbul.api.dto.admin.AdminPerson;
import com.kursbul.api.dto.admin.AdminProviderResponse;
import com.kursbul.api.entity.account.AccountEntity;
import com.kursbul.api.entity.provider.ProviderEntity;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.repository.account.AccountRepository;
import com.kursbul.api.repository.provider.ProviderMemberRepository;
import com.kursbul.api.repository.provider.ProviderRepository;
import com.kursbul.api.service.account.AccountService;
import com.kursbul.api.service.search.support.PublicVisibilityChecker;
import com.kursbul.api.service.membership.MembershipService;
import com.kursbul.api.service.membership.MembershipSnapshot;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/** Builds the admin views of an account and of a provider (shared by the read and the moderation services). Call inside a transaction. */
@Component
public class AdminViews {

    private final AccountRepository accounts;
    private final ProviderRepository providers;
    private final ProviderMemberRepository members;
    private final AccountService accountService;
    private final PublicVisibilityChecker visibility;
    private final MembershipService memberships;
    private final JdbcTemplate jdbc;

    public AdminViews(AccountRepository accounts, ProviderRepository providers, ProviderMemberRepository members, AccountService accountService,
                      PublicVisibilityChecker visibility, MembershipService memberships, JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        this.memberships = memberships;
        this.accounts = accounts;
        this.providers = providers;
        this.members = members;
        this.accountService = accountService;
        this.visibility = visibility;
    }

    public AccountEntity loadAccount(UUID id) {
        return accounts.findById(id).orElseThrow(AdminViews::accountNotFound);
    }

    public ProviderEntity loadProvider(UUID id) {
        return providers.findById(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "PROVIDER_NOT_FOUND", "Provider not found."));
    }

    public static ApiException accountNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "ACCOUNT_NOT_FOUND", "Account not found.");
    }

    public static AdminPerson person(AccountEntity a) {
        return a == null ? null : new AdminPerson(a.getId(), a.getFirstName() + " " + a.getLastName());
    }

    public AdminAccountResponse account(UUID accountId) {
        AccountResponse account = accountService.get(accountId);
        List<AdminAccountResponse.Membership> memberships = members.findByAccountId(accountId)
                .map(m -> new AdminAccountResponse.Membership(m.getId().getProviderId(), m.getProvider().getName(), m.getRole(), m.getCreatedAt()))
                .stream().toList();
        return new AdminAccountResponse(account, memberships, counts(accountId));
    }

    /** Plain counts, no contents: applications, saved courses, conversations (as the user) and reports made. */
    private AdminAccountResponse.Counts counts(UUID accountId) {
        return jdbc.queryForObject("select (select count(*) from application where account_id = ?), (select count(*) from saved_course where account_id = ?), "
                + "(select count(*) from conversation where user_account_id = ?), (select count(*) from report where reporter_account_id = ?)",
                (rs, i) -> new AdminAccountResponse.Counts(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getLong(4)), accountId, accountId, accountId, accountId);
    }

    private AdminProviderResponse.Membership membership(UUID providerId) {
        MembershipSnapshot s = memberships.snapshot(providerId);
        return new AdminProviderResponse.Membership(s.state(), s.planCode(), s.freePeriodEndsAt(), s.expiresAt(), s.source(), s.autoRenew());
    }

    public AdminProviderResponse provider(ProviderEntity p) {
        List<AdminProviderResponse.Member> list = members.findAllWithAccount(p.getId()).stream()
                .map(m -> new AdminProviderResponse.Member(m.getAccount().getId(), m.getAccount().getFirstName(), m.getAccount().getLastName(),
                        m.getRole(), m.getAccount().getStatus(), m.getCreatedAt()))
                .toList();
        return new AdminProviderResponse(p.getId(), p.getName(), p.getProviderType(), !Boolean.FALSE.equals(p.getActive()),
                visibility.providerIsPublic(p.getId()), p.getPlan().getCode(), list, membership(p.getId()), p.getCreatedAt(), p.getUpdatedAt());
    }
}
