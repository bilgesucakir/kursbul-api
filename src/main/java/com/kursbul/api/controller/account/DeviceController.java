package com.kursbul.api.controller.account;

import com.kursbul.api.dto.account.DeviceRequest;
import com.kursbul.api.dto.account.DeviceResponse;
import com.kursbul.api.service.account.DeviceService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** The phones that get push notifications (docs/35-api-push.md). Self only. */
@Tag(name = "Devices", description = "Push notification targets")
@RestController
@RequestMapping(path = "/api/v1/accounts/{accountId}/devices", produces = MediaType.APPLICATION_JSON_VALUE)
public class DeviceController {

    private static final String SELF = "@access.isSelf(#accountId)";

    private final DeviceService devices;

    public DeviceController(DeviceService devices) {
        this.devices = devices;
    }

    @Operation(summary = "Register this phone's push token (again after the token changes; idempotent)")
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(SELF)
    public DeviceResponse register(@PathVariable UUID accountId, @Valid @RequestBody DeviceRequest request) {
        return devices.register(accountId, request);
    }

    @Operation(summary = "Stop push to one phone (at sign-out)")
    @DeleteMapping("/{deviceId}")
    @PreAuthorize(SELF)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(@PathVariable UUID accountId, @PathVariable UUID deviceId) {
        devices.remove(accountId, deviceId);
    }
}
