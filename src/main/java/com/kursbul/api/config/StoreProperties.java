package com.kursbul.api.config;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Store settings ({@code kursbul.store.*}, docs/27-api-membership.md). App Store and Google Play.
 * Without {@code bundle-id} (Apple) or the service account key (Google) that store's endpoints answer 503 {@code STORE_NOT_CONFIGURED}.
 */
@ConfigurationProperties("kursbul.store")
public record StoreProperties(@DefaultValue Apple apple, @DefaultValue Google google) {

    /**
     * @param bundleId     the bundle id of the iOS app ({@code APPLE_BUNDLE_ID}); empty = not configured
     * @param environments the App Store environments that are accepted: {@code Production}, {@code Sandbox} or both
     * @param products     plan code ({@code STARTER}, {@code PRO}) to the App Store product ids that sell it
     */
    public record Apple(@DefaultValue("") String bundleId, @DefaultValue("Production") List<String> environments,
                        @DefaultValue Map<String, List<String>> products) {

        public Apple {
            bundleId = bundleId == null ? "" : bundleId.trim();
            environments = clean(environments);
            products = byPlan(products);
        }

        public boolean configured() {
            return !bundleId.isEmpty();
        }

        public boolean allowsEnvironment(String environment) {
            return environment != null && environments.stream().anyMatch(e -> e.equalsIgnoreCase(environment));
        }

        /** The plan code that sells this product id, if any. */
        public Optional<String> planCodeOf(String productId) {
            return planOf(products, productId);
        }
    }

    /**
     * @param packageName        the application id of the Android app
     * @param serviceAccountJson the JSON key of the service account {@code kursbul-play} ({@code GOOGLE_PLAY_SERVICE_ACCOUNT_JSON}); empty = not configured
     * @param allowTestPurchases accept purchases of license testers (no money moves); on only while testing
     * @param products           plan code ({@code STARTER}, {@code PRO}) to the Google Play subscription ids that sell it
     */
    public record Google(@DefaultValue("com.kursbul.app") String packageName, @DefaultValue("") String serviceAccountJson,
                         @DefaultValue("false") boolean allowTestPurchases, @DefaultValue Map<String, List<String>> products) {

        public Google {
            packageName = packageName == null ? "" : packageName.trim();
            serviceAccountJson = serviceAccountJson == null ? "" : serviceAccountJson.trim();
            products = byPlan(products);
        }

        /** The plan code that sells this subscription, if any. */
        public Optional<String> planCodeOf(String productId) {
            return planOf(products, productId);
        }

        /** Without the key, so it can never end up in a log. */
        @Override
        public String toString() {
            return "Google[packageName=" + packageName + ", allowTestPurchases=" + allowTestPurchases + ", products=" + products + "]";
        }
    }

    private static Map<String, List<String>> byPlan(Map<String, List<String>> products) {
        Map<String, List<String>> normalised = new HashMap<>();
        if (products != null) {
            products.forEach((plan, ids) -> normalised.put(plan.trim().toUpperCase(Locale.ROOT), clean(ids)));
        }
        return Map.copyOf(normalised);
    }

    private static Optional<String> planOf(Map<String, List<String>> products, String productId) {
        if (productId == null) {
            return Optional.empty();
        }
        return products.entrySet().stream().filter(e -> e.getValue().contains(productId)).map(Map.Entry::getKey).sorted().findFirst();
    }

    private static List<String> clean(List<String> values) {
        return values == null ? List.of() : values.stream().map(String::trim).filter(s -> !s.isEmpty()).toList();
    }
}
