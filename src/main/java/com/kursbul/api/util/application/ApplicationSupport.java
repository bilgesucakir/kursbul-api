package com.kursbul.api.util.application;

import com.kursbul.api.exception.ApiException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;

/** Small static helpers shared by the application services. */
public final class ApplicationSupport {

    private ApplicationSupport() {
    }

    public static PageRequest newestFirst(int page, int size) {
        return PageRequest.of(page, size, Sort.by(Sort.Order.desc("submittedAt"), Sort.Order.desc("id")));
    }

    public static ApiException bad(String code, String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, code, message);
    }

    public static ApiException invalidTransition(String message) {
        return new ApiException(HttpStatus.CONFLICT, "INVALID_STATUS_TRANSITION", message);
    }
}
