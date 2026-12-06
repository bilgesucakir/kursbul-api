package com.kursbul.api.controller.legal;

import com.kursbul.api.config.RateLimitProperties;
import com.kursbul.api.dto.legal.LegalVersionsResponse;
import com.kursbul.api.security.ratelimit.RateLimiter;
import com.kursbul.api.service.legal.LegalService;
import com.kursbul.api.util.ClientIp;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Duration;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The current legal text versions (docs/26-api-legal.md). Public (no token): the sign-up screens need them. Per-IP rate limit. */
@Tag(name = "Legal", description = "Current versions of the legal texts and where to read them (docs/26)")
@RestController
@RequestMapping(path = "/api/v1/legal", produces = MediaType.APPLICATION_JSON_VALUE)
public class LegalController {

    /** Public: the same answer for everyone, so browsers and shared caches may keep it for an hour. */
    private static final CacheControl CACHE = CacheControl.maxAge(Duration.ofHours(1)).cachePublic();

    private final LegalService legal;
    private final RateLimiter limiter;
    private final RateLimitProperties limits;
    private final HttpServletRequest http;

    public LegalController(LegalService legal, RateLimiter limiter, RateLimitProperties limits, HttpServletRequest http) {
        this.legal = legal;
        this.limiter = limiter;
        this.limits = limits;
        this.http = http;
    }

    @Operation(summary = "Current version and page addresses (Turkish, English) of the terms, privacy notice, health consent, guardian declaration and cookie policy")
    @GetMapping("/versions")
    public ResponseEntity<LegalVersionsResponse> versions() {
        limiter.check("legal-ip", ClientIp.of(http), limits.publicReadPerIp(), limits.publicReadWindow());
        return ResponseEntity.ok().cacheControl(CACHE).body(legal.versions());
    }
}
