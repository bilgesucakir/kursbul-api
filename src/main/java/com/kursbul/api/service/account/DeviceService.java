package com.kursbul.api.service.account;

import com.kursbul.api.dto.account.DeviceRequest;
import com.kursbul.api.dto.account.DeviceResponse;
import java.util.UUID;

/** Push targets of one account (docs/35-api-push.md). */
public interface DeviceService {

    /** Registers a token, or refreshes it; a token known on another account moves to this one (the phone changed hands). */
    DeviceResponse register(UUID accountId, DeviceRequest request);

    /** Removes one device of the account; an unknown id is a 404. */
    void remove(UUID accountId, UUID deviceId);
}
