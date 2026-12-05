package com.kursbul.api.util.provider;

import com.kursbul.api.exception.ApiException;
import org.springframework.http.HttpStatus;

/** Static helpers shared by the provider services. */
public final class ProviderSupport {

    private ProviderSupport() {
    }

    public static ApiException staleVersion() {
        return new ApiException(HttpStatus.CONFLICT, "STALE_VERSION", "Someone else changed this. Reload it and try again.");
    }
}
