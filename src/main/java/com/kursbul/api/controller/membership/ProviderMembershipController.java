package com.kursbul.api.controller.membership;

import com.kursbul.api.dto.membership.AppleAttachRequest;
import com.kursbul.api.dto.membership.GoogleAttachRequest;
import com.kursbul.api.dto.membership.MembershipResponse;
import com.kursbul.api.service.membership.AppleStoreService;
import com.kursbul.api.service.membership.GoogleStoreService;
import com.kursbul.api.service.membership.MembershipService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The membership of a provider (docs/27-api-membership.md): read it, and attach an Apple or a Google Play purchase. */
@Tag(name = "Provider membership", description = "Membership state and entitlements of a provider; attach an App Store or Google Play purchase")
@RestController
@RequestMapping(path = "/api/v1/providers/{providerId}/membership", produces = MediaType.APPLICATION_JSON_VALUE)
public class ProviderMembershipController {

    private final MembershipService memberships;
    private final AppleStoreService apple;
    private final GoogleStoreService google;

    public ProviderMembershipController(MembershipService memberships, AppleStoreService apple, GoogleStoreService google) {
        this.memberships = memberships;
        this.apple = apple;
        this.google = google;
    }

    @Operation(summary = "The membership state and entitlements of the provider (any manager; admins too)")
    @GetMapping
    @PreAuthorize("@access.isProviderMember(#providerId) or @access.isAdmin()")
    public MembershipResponse get(@PathVariable UUID providerId) {
        return memberships.get(providerId);
    }

    @Operation(summary = "Attach the App Store purchase of the iOS app to this provider (owner only)")
    @PostMapping(path = "/apple", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("@access.isProviderMember(#providerId)")
    public MembershipResponse attachApple(@PathVariable UUID providerId, @Valid @RequestBody AppleAttachRequest request) {
        return apple.attach(providerId, request);
    }

    @Operation(summary = "Attach the Google Play purchase of the Android app to this provider (owner only)")
    @PostMapping(path = "/google", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("@access.isProviderMember(#providerId)")
    public MembershipResponse attachGoogle(@PathVariable UUID providerId, @Valid @RequestBody GoogleAttachRequest request) {
        return google.attach(providerId, request);
    }
}
