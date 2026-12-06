package com.kursbul.api.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Image settings ({@code kursbul.images.*}, docs/25-api-images.md, docs/setup/r2.md). The five R2 values come from the
 * environment: R2_ENDPOINT, R2_ACCESS_KEY_ID, R2_SECRET_ACCESS_KEY, R2_BUCKET and R2_PUBLIC_BASE_URL. All empty means "no R2":
 * the local profile then keeps files in a local folder, any other profile answers uploads with 503 IMAGES_NOT_CONFIGURED.
 *
 * @param endpoint             the S3 API address of the R2 account (https://&lt;account&gt;.r2.cloudflarestorage.com)
 * @param publicBaseUrl        where the public reads the files (https://images.kursbul.app), no trailing slash needed
 * @param localDir             folder of the local storage (local profile only)
 * @param localBaseUrl         the address under which the API serves {@code localDir} (local profile only)
 * @param maxBytes             biggest upload in bytes (the multipart limit is set to the same value)
 * @param maxPixels            most pixels (width x height) read from an upload, before decoding (decompression bombs)
 * @param maxSide              longest side in pixels
 * @param processingConcurrency how many uploads are decoded at the same time (a 40 megapixel picture needs a lot of memory)
 * @param processingWait       how long an upload waits for a free place before 503 IMAGE_PROCESSING_BUSY
 */
@ConfigurationProperties("kursbul.images")
public record ImageProperties(
        @DefaultValue("") String endpoint,
        @DefaultValue("") String accessKeyId,
        @DefaultValue("") String secretAccessKey,
        @DefaultValue("") String bucket,
        @DefaultValue("") String publicBaseUrl,
        @DefaultValue("./local-images") String localDir,
        @DefaultValue("http://localhost:8080/local-images") String localBaseUrl,
        @DefaultValue("10485760") long maxBytes,
        @DefaultValue("40000000") long maxPixels,
        @DefaultValue("10000") int maxSide,
        @DefaultValue("2") int processingConcurrency,
        @DefaultValue("10s") Duration processingWait) {

    public ImageProperties {
        if (maxBytes < 1 || maxPixels < 1 || maxSide < 1 || processingConcurrency < 1) {
            throw new IllegalArgumentException("kursbul.images limits must be at least 1");
        }
    }

    /** True when all five R2 values are set. */
    public boolean r2Configured() {
        return missingR2Settings().isEmpty();
    }

    /** True when at least one of the five R2 values is set (a half-finished setup). */
    public boolean r2PartlyConfigured() {
        return !r2Configured() && missingR2Settings().size() < 5;
    }

    /** Names of the R2 environment variables that are empty. Names only, never values. */
    public java.util.List<String> missingR2Settings() {
        java.util.List<String> missing = new java.util.ArrayList<>();
        addIfBlank(missing, "R2_ENDPOINT", endpoint);
        addIfBlank(missing, "R2_ACCESS_KEY_ID", accessKeyId);
        addIfBlank(missing, "R2_SECRET_ACCESS_KEY", secretAccessKey);
        addIfBlank(missing, "R2_BUCKET", bucket);
        addIfBlank(missing, "R2_PUBLIC_BASE_URL", publicBaseUrl);
        return missing;
    }

    private static void addIfBlank(java.util.List<String> out, String name, String value) {
        if (value == null || value.isBlank()) {
            out.add(name);
        }
    }

    /** Never prints the keys. */
    @Override
    public String toString() {
        return "ImageProperties[r2Configured=" + r2Configured() + "]";
    }
}
