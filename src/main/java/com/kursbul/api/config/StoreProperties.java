package com.kursbul.api.config;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Store settings ({@code kursbul.store.*}, docs/27-api-membership.md). Apple only for now (Google Play comes later).
 * Without {@code bundle-id} the Apple endpoints answer 503 {@code STORE_NOT_CONFIGURED}.
 */
@ConfigurationProperties("kursbul.store")
public record StoreProperties(@DefaultValue Apple apple) {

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
            Map<String, List<String>> normalised = new HashMap<>();
            if (products != null) {
                products.forEach((plan, ids) -> normalised.put(plan.trim().toUpperCase(Locale.ROOT), clean(ids)));
            }
            products = Map.copyOf(normalised);
        }

        public boolean configured() {
            return !bundleId.isEmpty();
        }

        public boolean allowsEnvironment(String environment) {
            return environment != null && environments.stream().anyMatch(e -> e.equalsIgnoreCase(environment));
        }

        /** The plan code that sells this product id, if any. */
        public Optional<String> planCodeOf(String productId) {
            if (productId == null) {
                return Optional.empty();
            }
            return products.entrySet().stream().filter(e -> e.getValue().contains(productId)).map(Map.Entry::getKey).sorted().findFirst();
        }
    }

    private static List<String> clean(List<String> values) {
        return values == null ? List.of() : values.stream().map(String::trim).filter(s -> !s.isEmpty()).toList();
    }
}
