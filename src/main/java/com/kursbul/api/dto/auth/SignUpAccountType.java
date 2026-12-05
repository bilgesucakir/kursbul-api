package com.kursbul.api.dto.auth;

/** The only account types a person can choose at sign-up. ADMIN is not here, so it can never be requested. */
public enum SignUpAccountType {
    USER,
    PROVIDER_MANAGER
}
