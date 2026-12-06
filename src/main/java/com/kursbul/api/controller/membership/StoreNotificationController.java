package com.kursbul.api.controller.membership;

import com.kursbul.api.dto.membership.AppleNotificationRequest;
import com.kursbul.api.service.membership.AppleStoreService;
import com.kursbul.api.util.ClientIp;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Store server-to-server notifications. Public (no token, SecurityConfig): the signature is the proof. Rate limited per IP. */
@Tag(name = "Store notifications", description = "App Store Server Notifications V2 (Apple only)")
@RestController
@RequestMapping(path = "/api/v1/store", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
public class StoreNotificationController {

    private final AppleStoreService apple;

    public StoreNotificationController(AppleStoreService apple) {
        this.apple = apple;
    }

    /** Called by Apple, not by our apps. 200 for every verified notification, 400 for a bad signature. */
    @Operation(summary = "App Store Server Notification V2 (Apple only)")
    @PostMapping("/apple/notifications")
    public void appleNotification(@Valid @RequestBody AppleNotificationRequest request, HttpServletRequest http) {
        apple.handleNotification(request.signedPayload(), ClientIp.of(http));
    }
}
