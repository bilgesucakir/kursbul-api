package com.kursbul.api.service.auth;


/**
 * Password rules and Argon2id hashing.
 * <p>Hashing is the most expensive step of login, so it runs behind a concurrency cap (a semaphore). When the cap
 * is reached the call waits a very short time and then fails fast with 503, instead of piling up CPU and memory.
 * Parameters follow the OWASP minimum for Argon2id (19 MiB memory, 2 iterations, 1 lane), a little above Spring's defaults.
 */
public interface PasswordService {

    /** Server-side password rules: 10 to 128 characters, at least one letter and one digit. */
    void checkPolicy(String password);

    String hash(String password);

    /**
     * Checks a password. With no stored hash (unknown email, or an account without a password) it still does the
     * full Argon2 work against a dummy hash and returns false, so the response time does not reveal anything.
     */
    boolean verify(String password, String storedHash);
}
