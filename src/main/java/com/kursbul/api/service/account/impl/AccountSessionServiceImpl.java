package com.kursbul.api.service.account.impl;

import com.kursbul.api.dto.account.SessionResponse;
import com.kursbul.api.entity.activitylog.enums.ActorRole;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.repository.account.RefreshTokenRepository;
import com.kursbul.api.security.Caller;
import com.kursbul.api.service.account.AccountSessionService;
import com.kursbul.api.service.activitylog.ActivityLogService;
import com.kursbul.api.util.activitylog.ActivityActions;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The signed-in devices of an account (doc 13, "Active sessions"). A session is a refresh token family: it is active while its
 * newest token is neither used, revoked nor expired. Ownership is checked by the controller (@access); a session id of another
 * account answers the same 404 as a missing or already ended one.
 */
@Service
public class AccountSessionServiceImpl implements AccountSessionService {

    private final JdbcTemplate jdbc;
    private final RefreshTokenRepository refreshTokens;
    private final ActivityLogService activity;
    private final Clock clock;

    public AccountSessionServiceImpl(JdbcTemplate jdbc, RefreshTokenRepository refreshTokens, ActivityLogService activity, Clock clock) {
        this.jdbc = jdbc;
        this.refreshTokens = refreshTokens;
        this.activity = activity;
        this.clock = clock;
    }

    /** Active sessions, the most recently used first. {@code currentSessionId} (from the access token) may be null. */
    @Override
    @Transactional(readOnly = true)
    public List<SessionResponse> list(UUID accountId, UUID currentSessionId) {
        Timestamp now = Timestamp.from(clock.instant());
        return jdbc.query("""
                select family_id, min(created_at) as created_at, max(created_at) as last_used_at,
                       (array_agg(device_label order by created_at desc))[1] as device_label
                from refresh_token
                where account_id = ?
                group by family_id
                having bool_or(used_at is null and revoked_at is null and expires_at > ?)
                order by max(created_at) desc, family_id
                """, (rs, i) -> {
            UUID id = rs.getObject("family_id", UUID.class);
            return new SessionResponse(id, rs.getTimestamp("created_at").toInstant(), rs.getTimestamp("last_used_at").toInstant(),
                    rs.getString("device_label"), id.equals(currentSessionId));
        }, accountId, now);
    }

    /** Ends one session: its refresh tokens are revoked (its access token stops working at most 15 minutes later). */
    @Override
    @Transactional
    public void revoke(UUID accountId, UUID sessionId) {
        Instant now = clock.instant();
        if (refreshTokens.countActiveInFamily(accountId, sessionId, now) == 0) {
            throw new ApiException(HttpStatus.NOT_FOUND, "SESSION_NOT_FOUND", "Session not found.");
        }
        refreshTokens.revokeFamilyOfAccount(accountId, sessionId, now);
        activity.record(accountId, Caller.isAdmin() ? ActorRole.ADMIN : ActorRole.USER, null, accountId,
                ActivityActions.ACCOUNT_SESSION_REVOKED, ActivityActions.TARGET_SESSION, sessionId, Map.of());
    }
}
