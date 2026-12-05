package com.kursbul.api.controller.account;

import com.kursbul.api.dto.account.SessionResponse;
import com.kursbul.api.security.Caller;
import com.kursbul.api.service.account.AccountSessionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Active sessions of the account (doc 13). Self only: an admin gets 403 as well. "Log out everywhere" stays on {@link AccountController}. */
@Tag(name = "Accounts", description = "Active sessions: list and end one")
@RestController
@RequestMapping(path = "/api/v1/accounts/{accountId}/sessions", produces = MediaType.APPLICATION_JSON_VALUE)
public class AccountSessionController {

    private final AccountSessionService sessions;

    public AccountSessionController(AccountSessionService sessions) {
        this.sessions = sessions;
    }

    @Operation(summary = "My active sessions (id, createdAt, lastUsedAt, deviceLabel, current), most recently used first")
    @GetMapping
    @PreAuthorize("@access.isSelf(#accountId)")
    public List<SessionResponse> list(@PathVariable UUID accountId) {
        return sessions.list(accountId, Caller.current().sessionId());
    }

    @Operation(summary = "End one session (404 SESSION_NOT_FOUND for an unknown, foreign or already ended one)")
    @DeleteMapping("/{sessionId}")
    @PreAuthorize("@access.isSelf(#accountId)")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revoke(@PathVariable UUID accountId, @PathVariable UUID sessionId) {
        sessions.revoke(accountId, sessionId);
    }
}
