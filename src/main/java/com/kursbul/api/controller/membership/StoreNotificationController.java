package com.kursbul.api.controller.membership;

import com.kursbul.api.dto.membership.AppleNotificationRequest;
import com.kursbul.api.dto.membership.GoogleNotificationRequest;
import com.kursbul.api.service.membership.AppleStoreService;
import com.kursbul.api.service.membership.GoogleStoreService;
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

/** Store server-to-server notifications. Public (no token, SecurityConfig). Apple: the signature is the proof. Google: the
 * notification proves nothing, the purchase is read from Google. Rate limited per IP. */
@Tag(name = "Store notifications", description = "App Store Server Notifications V2 and Google Play Real-time developer notifications")
@RestController
@RequestMapping(path = "/api/v1/store", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
public class StoreNotificationController {

    private final AppleStoreService apple;
    private final GoogleStoreService google;

    public StoreNotificationController(AppleStoreService apple, GoogleStoreService google) {
        this.apple = apple;
        this.google = google;
    }

    /** Called by Apple, not by our apps. 200 for every verified notification, 400 for a bad signature. */
    @Operation(summary = "App Store Server Notification V2 (Apple only)")
    @PostMapping("/apple/notifications")
    public void appleNotification(@Valid @RequestBody AppleNotificationRequest request, HttpServletRequest http) {
        apple.handleNotification(request.signedPayload(), ClientIp.of(http));
    }

    /** Called by Google Cloud Pub/Sub, not by our apps. 503 makes Pub/Sub send it again. */
    @Operation(summary = "Google Play Real-time developer notification (Pub/Sub push, Google only)")
    @PostMapping("/google/notifications")
    public void googleNotification(@Valid @RequestBody GoogleNotificationRequest request, HttpServletRequest http) {
        google.handleNotification(request, ClientIp.of(http));
    }
}
