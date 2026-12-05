package com.kursbul.api.controller.tracking;

import com.kursbul.api.config.RateLimitProperties;
import com.kursbul.api.dto.tracking.ContactTapRequest;
import com.kursbul.api.security.ratelimit.RateLimiter;
import com.kursbul.api.service.tracking.TrackingService;
import com.kursbul.api.util.ClientIp;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Anonymous funnel beacons of the public course page (doc 22). No token needed (a token is ignored), POST only.
 * The client address is used in memory by the rate limiter and nowhere else. A course that is not public answers
 * 404 COURSE_NOT_FOUND, exactly like one that does not exist.
 */
@Tag(name = "Tracking", description = "Anonymous funnel beacons of the public course page (no login needed)")
@RestController
@RequestMapping(path = "/api/v1/courses/{courseId}/events", produces = MediaType.APPLICATION_JSON_VALUE)
public class TrackingController {

    private final TrackingService tracking;
    private final RateLimiter limiter;
    private final RateLimitProperties limits;

    public TrackingController(TrackingService tracking, RateLimiter limiter, RateLimitProperties limits) {
        this.tracking = tracking;
        this.limiter = limiter;
        this.limits = limits;
    }

    @Operation(summary = "A visitor tapped a contact option (PHONE, EMAIL, WEBSITE, SOCIAL) of a public course (204; public)")
    @PostMapping(path = "/contact-tap", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Void> contactTap(@PathVariable UUID courseId, @Valid @RequestBody ContactTapRequest request, HttpServletRequest http) {
        limit(http);
        tracking.contactTap(courseId);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "A visitor tapped \"Apply\" on a public course (204; public)")
    @PostMapping("/apply-start")
    public ResponseEntity<Void> applyStart(@PathVariable UUID courseId, HttpServletRequest http) {
        limit(http);
        tracking.applyStart(courseId);
        return ResponseEntity.noContent().build();
    }

    private void limit(HttpServletRequest http) {
        limiter.check("beacon-ip", ClientIp.of(http), limits.beaconPerIp(), limits.beaconWindow());
    }
}
