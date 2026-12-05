package com.kursbul.api.service.auth.impl;

import com.kursbul.api.config.RateLimitProperties;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.service.auth.PasswordService;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

/**
 * Password rules and Argon2id hashing.
 * <p>Hashing is the most expensive step of login, so it runs behind a concurrency cap (a semaphore). When the cap
 * is reached the call waits a very short time and then fails fast with 503, instead of piling up CPU and memory.
 * Parameters follow the OWASP minimum for Argon2id (19 MiB memory, 2 iterations, 1 lane), a little above Spring's defaults.
 */
@Service
public class PasswordServiceImpl implements PasswordService {

    public static final int MIN_LENGTH = 10;
    public static final int MAX_LENGTH = 128;

    private final PasswordEncoder encoder = new Argon2PasswordEncoder(16, 32, 1, 19_456, 2);
    private final Semaphore gate;
    private final long waitMillis;
    /** A hash of a random value, checked when the email is unknown so that timing stays the same. */
    private final String dummyHash;

    public PasswordServiceImpl(RateLimitProperties props) {
        this.gate = new Semaphore(props.hashConcurrency(), true);
        this.waitMillis = props.hashWait().toMillis();
        byte[] random = new byte[24];
        new SecureRandom().nextBytes(random);
        this.dummyHash = encoder.encode(Base64.getEncoder().encodeToString(random));
    }

    /** Server-side password rules: 10 to 128 characters, at least one letter and one digit. */
    @Override
    public void checkPolicy(String password) {
        boolean ok = password != null && password.length() >= MIN_LENGTH && password.length() <= MAX_LENGTH
                && password.chars().anyMatch(Character::isLetter)
                && password.chars().anyMatch(Character::isDigit);
        if (!ok) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "WEAK_PASSWORD",
                    "The password must be 10 to 128 characters and contain at least one letter and one digit.");
        }
    }

    @Override
    public String hash(String password) {
        requireLength(password);
        return withGate(() -> encoder.encode(password));
    }

    /**
     * Checks a password. With no stored hash (unknown email, or an account without a password) it still does the
     * full Argon2 work against a dummy hash and returns false, so the response time does not reveal anything.
     */
    @Override
    public boolean verify(String password, String storedHash) {
        if (password == null || password.length() > MAX_LENGTH) {
            return false;
        }
        return withGate(() -> {
            if (storedHash == null) {
                encoder.matches(password, dummyHash);
                return false;
            }
            return encoder.matches(password, storedHash);
        });
    }

    private static void requireLength(String password) {
        // The length is limited BEFORE hashing, so a huge password can never cost CPU.
        if (password == null || password.length() > MAX_LENGTH) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "WEAK_PASSWORD", "The password is too long.");
        }
    }

    private <T> T withGate(java.util.function.Supplier<T> work) {
        boolean acquired;
        try {
            acquired = gate.tryAcquire(waitMillis, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw busy();
        }
        if (!acquired) {
            throw busy();
        }
        try {
            return work.get();
        } finally {
            gate.release();
        }
    }

    private static ApiException busy() {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "SERVER_BUSY", "The server is busy. Please try again shortly.", 2L);
    }
}
