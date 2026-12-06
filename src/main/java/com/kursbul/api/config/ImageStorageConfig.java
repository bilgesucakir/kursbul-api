package com.kursbul.api.config;

import com.kursbul.api.client.ImageStorage;
import com.kursbul.api.client.LocalImageStorage;
import com.kursbul.api.client.NotConfiguredImageStorage;
import com.kursbul.api.client.R2ImageStorage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;

/**
 * Picks the image storage (docs/25-api-images.md): R2 when its five settings are given; else a local folder on the local profile;
 * else none (the app starts, one warning is logged, uploads answer 503 IMAGES_NOT_CONFIGURED). Logs setting NAMES only, never values.
 * On prod a half-finished R2 setup or an address that is not https stops the start (see {@link SecretsValidator#validateImages}).
 */
@Configuration
public class ImageStorageConfig {

    private static final Logger log = LoggerFactory.getLogger(ImageStorageConfig.class);

    @Bean
    public ImageStorage imageStorage(ImageProperties props, Environment env) {
        boolean prod = env.acceptsProfiles(Profiles.of("prod"));
        SecretsValidator.validateImages(props, prod);
        if (props.r2Configured()) {
            return new R2ImageStorage(props);
        }
        if (props.r2PartlyConfigured()) {
            log.warn("Image storage: these R2 settings are empty, so R2 is not used: {}", String.join(", ", props.missingR2Settings()));
        }
        if (!prod && env.acceptsProfiles(Profiles.of("local"))) {
            log.info("Image storage: no R2 settings, pictures are kept in a local folder.");
            return new LocalImageStorage(props);
        }
        log.warn("Image storage is not configured (the R2 settings are empty): picture uploads answer 503 IMAGES_NOT_CONFIGURED.");
        return new NotConfiguredImageStorage();
    }
}
