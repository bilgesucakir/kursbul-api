package com.kursbul.api.config;

import com.kursbul.api.util.FieldEncryptor;
import com.kursbul.api.util.TokenHasher;
import java.time.Clock;
import java.util.Base64;
import java.util.Map;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;

/**
 * Validates the secrets at startup (the app refuses to start when they are wrong) and builds the objects made from them.
 * Every consumer gets the secrets through these beans, so no code path can skip the check.
 */
@Configuration
public class AppSecrets {

    private final byte[] jwtSecret;
    private final byte[] pepper;
    private final byte[] encryptionKey;

    public AppSecrets(SecurityProperties props, MailProperties mail, Environment env,
                      @Value("${spring.mail.host:}") String mailHost) {
        boolean prod = env.acceptsProfiles(Profiles.of("prod"));
        boolean devAllowed = !prod && env.acceptsProfiles(Profiles.of("local", "test"));
        SecretsValidator.validate(props, mail, mailHost, prod, devAllowed);
        this.jwtSecret = Base64.getDecoder().decode(props.jwtSecret().trim());
        this.pepper = Base64.getDecoder().decode(props.tokenPepper().trim());
        this.encryptionKey = Base64.getDecoder().decode(props.encryptionKey().trim());
    }

    @Bean
    public SecretKey jwtSigningKey() {
        return new SecretKeySpec(jwtSecret, "HmacSHA256");
    }

    @Bean
    public TokenHasher tokenHasher() {
        return new TokenHasher(pepper);
    }

    @Bean
    public FieldEncryptor fieldEncryptor() {
        return new FieldEncryptor("v1", Map.of("v1", encryptionKey));
    }

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}
