package com.kursbul.api.client;

import com.kursbul.api.entity.account.enums.AuthMethod;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** Finds the verifier of a provider. */
@Component
public class SocialVerifiers {

    private final Map<AuthMethod, SocialTokenVerifier> byMethod;

    public SocialVerifiers(List<SocialTokenVerifier> verifiers) {
        this.byMethod = verifiers.stream().collect(Collectors.toMap(SocialTokenVerifier::method, Function.identity()));
    }

    public SocialTokenVerifier get(AuthMethod method) {
        SocialTokenVerifier v = byMethod.get(method);
        if (v == null) {
            throw new IllegalArgumentException("No social verifier for " + method);
        }
        return v;
    }
}
