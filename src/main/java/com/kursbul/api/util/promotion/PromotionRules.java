package com.kursbul.api.util.promotion;

import com.kursbul.api.exception.ApiException;
import com.kursbul.api.util.provider.ProviderRules;
import java.time.Instant;
import org.springframework.http.HttpStatus;

/** Pure rules of sponsor promotions (doc 28): the https-only link and the period. */
public final class PromotionRules {

    private PromotionRules() {
    }

    /** An absolute https URL (the other URL rules of the API, doc 15, minus plain http); null for blank; 400 INVALID_URL otherwise. */
    public static String httpsUrl(String raw, int maxLength) {
        String url = ProviderRules.httpUrl(raw, maxLength);
        if (url != null && !url.regionMatches(true, 0, "https://", 0, 8)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_URL", "Promotion links must be absolute https:// addresses.");
        }
        return url;
    }

    /** Both dates are given and {@code endsAt} is after {@code startsAt}; 400 INVALID_PROMOTION_PERIOD otherwise. */
    public static void checkPeriod(Instant startsAt, Instant endsAt) {
        if (startsAt == null || endsAt == null || !endsAt.isAfter(startsAt)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PROMOTION_PERIOD", "The end must be after the start.");
        }
    }

}
