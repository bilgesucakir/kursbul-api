package com.kursbul.api.service.account.impl;

import com.kursbul.api.config.RateLimitProperties;
import com.kursbul.api.dto.account.AccountResponse;
import com.kursbul.api.dto.account.ChangePasswordRequest;
import com.kursbul.api.dto.account.LegalStatus;
import com.kursbul.api.dto.account.UpdateProfileRequest;
import com.kursbul.api.entity.account.AccountEntity;
import com.kursbul.api.entity.account.AuthIdentityEntity;
import com.kursbul.api.entity.account.enums.AuthMethod;
import com.kursbul.api.entity.activitylog.enums.ActorRole;
import com.kursbul.api.entity.reference.CityEntity;
import com.kursbul.api.entity.reference.DistrictEntity;
import com.kursbul.api.entity.reference.NeighborhoodEntity;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.repository.account.AccountRepository;
import com.kursbul.api.repository.account.AuthIdentityRepository;
import com.kursbul.api.repository.reference.CityRepository;
import com.kursbul.api.repository.reference.DistrictRepository;
import com.kursbul.api.repository.reference.NeighborhoodRepository;
import com.kursbul.api.security.Caller;
import com.kursbul.api.security.ratelimit.RateLimiter;
import com.kursbul.api.service.account.AccountService;
import com.kursbul.api.service.account.ConsentService;
import com.kursbul.api.service.activitylog.ActivityLogService;
import com.kursbul.api.service.auth.PasswordService;
import com.kursbul.api.service.auth.SessionService;
import com.kursbul.api.util.activitylog.ActivityActions;
import com.kursbul.api.util.provider.ProviderRules;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reading an account, editing the profile, changing the password, "log out everywhere". Ownership is checked by the
 * controller (@access).
 */
@Service
public class AccountServiceImpl implements AccountService {

    /** A Turkish mobile number in E.164: 5xx xxx xx xx. Landlines are not accepted for an account. */
    private static final Pattern MOBILE = Pattern.compile("^\\+905[0-9]{9}$");

    private final AccountRepository accounts;
    private final AuthIdentityRepository identities;
    private final PasswordService passwords;
    private final SessionService sessions;
    private final RateLimiter rateLimiter;
    private final RateLimitProperties limits;
    private final CityRepository cities;
    private final DistrictRepository districts;
    private final NeighborhoodRepository neighborhoods;
    private final ActivityLogService activity;
    private final ConsentService consents;

    public AccountServiceImpl(AccountRepository accounts, AuthIdentityRepository identities, PasswordService passwords,
                              SessionService sessions, RateLimiter rateLimiter, RateLimitProperties limits,
                              CityRepository cities, DistrictRepository districts, NeighborhoodRepository neighborhoods,
                              ActivityLogService activity, ConsentService consents) {
        this.accounts = accounts;
        this.identities = identities;
        this.passwords = passwords;
        this.sessions = sessions;
        this.rateLimiter = rateLimiter;
        this.limits = limits;
        this.cities = cities;
        this.districts = districts;
        this.neighborhoods = neighborhoods;
        this.activity = activity;
        this.consents = consents;
    }

    @Override
    @Transactional(readOnly = true)
    public AccountResponse get(UUID accountId) {
        return toResponse(load(accountId));
    }

    /**
     * Full replace of the editable profile (self only, checked by the controller). Names are required; a phone or home
     * location left out is cleared. Nothing security-related changes: no token version bump, sessions stay valid.
     */
    @Override
    @Transactional
    public AccountResponse updateProfile(UUID accountId, UpdateProfileRequest req) {
        AccountEntity a = load(accountId);
        String phone = normalizeMobile(req.phone());
        HomeLocation home = checkHome(req);

        List<String> changed = new ArrayList<>();
        changed(changed, "firstName", a.getFirstName(), req.firstName());
        changed(changed, "lastName", a.getLastName(), req.lastName());
        changed(changed, "phone", a.getPhone(), phone);
        changed(changed, "homeLocation",
                Arrays.asList(idOf(a.getHomeCity()), idOf(a.getHomeDistrict()), idOf(a.getHomeNeighborhood())),
                Arrays.asList(idOf(home.city()), idOf(home.district()), idOf(home.neighborhood())));

        if (req.language() != null) {
            changed(changed, "language", a.getLanguage(), req.language());
            a.setLanguage(req.language());
        }
        a.setFirstName(req.firstName());
        a.setLastName(req.lastName());
        a.setPhone(phone);
        a.setHomeCity(home.city());
        a.setHomeDistrict(home.district());
        a.setHomeNeighborhood(home.neighborhood());
        accounts.saveAndFlush(a);

        // Field names only, never the values (doc 11).
        activity.record(Caller.accountId(), Caller.isAdmin() ? ActorRole.ADMIN : ActorRole.USER, null, accountId,
                ActivityActions.ACCOUNT_PROFILE_UPDATED, ActivityActions.TARGET_ACCOUNT, accountId, Map.of("fields", changed));
        return toResponse(a);
    }

    /** Changes the password and ends every session (all refresh tokens revoked, token version bumped). */
    @Override
    @Transactional(noRollbackFor = ApiException.class)
    public void changePassword(UUID accountId, ChangePasswordRequest request, String ip) {
        rateLimiter.check("login-ip", ip, limits.loginPerIp(), limits.loginWindow());
        rateLimiter.check("login-account", accountId.toString(), limits.loginPerAccount(), limits.loginWindow());
        passwords.checkPolicy(request.newPassword());
        AuthIdentityEntity identity = identities.findByAccount_IdAndMethod(accountId, AuthMethod.EMAIL_PASSWORD)
                .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "NO_PASSWORD_IDENTITY", "This account has no password."));
        if (!passwords.verify(request.currentPassword(), identity.getPasswordHash())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "REAUTHENTICATION_FAILED", "The current password is incorrect.");
        }
        identity.setPasswordHash(passwords.hash(request.newPassword()));
        sessions.revokeAll(accountId);
    }

    /** "Log out everywhere". */
    @Override
    public void revokeAllSessions(UUID accountId) {
        sessions.revokeAll(accountId);
    }

    // ---------------------------------------------------------------- helpers

    private AccountEntity load(UUID accountId) {
        return accounts.findById(accountId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Not found."));
    }

    private AccountResponse toResponse(AccountEntity a) {
        CityEntity city = a.getHomeCity();
        DistrictEntity district = a.getHomeDistrict();
        NeighborhoodEntity neighborhood = a.getHomeNeighborhood();
        LegalStatus legalStatus = consents.status(a.getId());
        return new AccountResponse(a.getId(), a.getAccountType(), a.getEmail(), a.getEmailVerifiedAt() != null,
                a.getFirstName(), a.getLastName(), a.getPhone(), a.getBirthDate(), a.getStatus(),
                identities.existsByAccount_IdAndMethod(a.getId(), AuthMethod.EMAIL_PASSWORD),
                idOf(city), city == null ? null : city.getName(),
                idOf(district), district == null ? null : district.getName(),
                idOf(neighborhood), neighborhood == null ? null : neighborhood.getName(),
                a.getLanguage(), a.getCreatedAt(), legalStatus.acceptedTermsVersion(), legalStatus.acceptedPrivacyVersion(),
                legalStatus.legalUpdateRequired());
    }

    /** A Turkish mobile number in any usual notation to {@code +905XXXXXXXXX}; null for blank; 400 INVALID_PHONE otherwise. */
    static String normalizeMobile(String raw) {
        String phone = ProviderRules.normalizePhone(raw);
        if (phone != null && !MOBILE.matcher(phone).matches()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PHONE", "Enter a Turkish mobile number, for example 0532 123 45 67.");
        }
        return phone;
    }

    private record HomeLocation(CityEntity city, DistrictEntity district, NeighborhoodEntity neighborhood) {
    }

    /**
     * City and district go together; the district must be in the city and the neighbourhood in the district.
     * All three null clears the location.
     */
    private HomeLocation checkHome(UpdateProfileRequest req) {
        Integer cityId = req.homeCityId();
        Integer districtId = req.homeDistrictId();
        Integer neighborhoodId = req.homeNeighborhoodId();
        if (cityId == null && districtId == null && neighborhoodId == null) {
            return new HomeLocation(null, null, null);
        }
        if (cityId == null || districtId == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "HOME_LOCATION_INCOMPLETE",
                    "Give the city and the district together (the neighbourhood is optional), or none of them.");
        }
        CityEntity city = cities.findById(cityId)
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "UNKNOWN_CITY", "The city does not exist."));
        DistrictEntity district = districts.findById(districtId)
                .filter(d -> d.getCity().getId().equals(city.getId()))
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "UNKNOWN_DISTRICT", "The district does not exist in this city."));
        NeighborhoodEntity neighborhood = null;
        if (neighborhoodId != null) {
            neighborhood = neighborhoods.findById(neighborhoodId)
                    .filter(n -> n.getDistrict().getId().equals(district.getId()))
                    .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "UNKNOWN_NEIGHBORHOOD",
                            "The neighbourhood does not exist in this district."));
        }
        return new HomeLocation(city, district, neighborhood);
    }

    private static Integer idOf(CityEntity c) {
        return c == null ? null : c.getId();
    }

    private static Integer idOf(DistrictEntity d) {
        return d == null ? null : d.getId();
    }

    private static Integer idOf(NeighborhoodEntity n) {
        return n == null ? null : n.getId();
    }

    private static void changed(List<String> out, String field, Object oldValue, Object newValue) {
        if (!Objects.equals(oldValue, newValue)) {
            out.add(field);
        }
    }
}
