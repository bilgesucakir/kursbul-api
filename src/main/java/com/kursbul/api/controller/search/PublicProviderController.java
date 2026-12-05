package com.kursbul.api.controller.search;

import com.kursbul.api.config.RateLimitProperties;
import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.dto.search.ProviderCardResponse;
import com.kursbul.api.dto.search.PublicProviderResponse;
import com.kursbul.api.entity.provider.enums.ProviderType;
import com.kursbul.api.security.ratelimit.RateLimiter;
import com.kursbul.api.service.search.PublicProviderService;
import com.kursbul.api.util.ClientIp;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Public provider search and provider page (doc 18). No token needed; read only; rate limited per IP. */
@Tag(name = "Search", description = "Public course search and course pages (no login needed)")
@RestController
@RequestMapping(path = "/api/v1/providers", produces = MediaType.APPLICATION_JSON_VALUE)
public class PublicProviderController {

    private final PublicProviderService providers;
    private final RateLimiter limiter;
    private final RateLimitProperties limits;

    public PublicProviderController(PublicProviderService providers, RateLimiter limiter, RateLimitProperties limits) {
        this.providers = providers;
        this.limiter = limiter;
        this.limits = limits;
    }

    @Operation(summary = "Search active providers by name, type and place (public)")
    @GetMapping("/search")
    public PageResponse<ProviderCardResponse> search(@RequestParam(required = false) String q,
                                                     @RequestParam(required = false) @Size(max = 4) List<ProviderType> providerTypes,
                                                     @RequestParam(required = false) Integer cityId,
                                                     @RequestParam(required = false) Integer districtId,
                                                     @RequestParam(defaultValue = "0") @Min(0) @Max(10000) int page,
                                                     @RequestParam(defaultValue = "20") @Min(1) @Max(50) int size,
                                                     HttpServletRequest http) {
        limiter.check("search-ip", ClientIp.of(http), limits.searchPerIp(), limits.publicReadWindow());
        return providers.search(q, providerTypes, cityId, districtId, page, size);
    }

    @Operation(summary = "The public page of an active provider with its published courses (404 PROVIDER_NOT_FOUND otherwise)")
    @GetMapping("/{providerId}/public")
    public PublicProviderResponse get(@PathVariable UUID providerId, HttpServletRequest http) {
        limiter.check("public-read-ip", ClientIp.of(http), limits.publicReadPerIp(), limits.publicReadWindow());
        return providers.get(providerId);
    }
}
