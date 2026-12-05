package com.kursbul.api.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * OpenStreetMap services we call from the server ({@code kursbul.osm.*}, docs 15 and 07): Nominatim (address to pin
 * suggestions) and Overpass (transit stops around a venue). {@code enabled=false} makes the real clients refuse to call out
 * (the test profile does that). The minimum intervals are the global throttle of the whole app (Nominatim policy: at most
 * one request a second); a request that would have to wait longer than {@code maxWait} is answered 503 instead.
 */
@ConfigurationProperties("kursbul.osm")
public record OsmProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("https://nominatim.openstreetmap.org") String nominatimUrl,
        @DefaultValue("https://overpass-api.de/api/interpreter") String overpassUrl,
        @DefaultValue("1s") Duration nominatimMinInterval,
        @DefaultValue("2s") Duration overpassMinInterval,
        @DefaultValue("2s") Duration maxWait,
        @DefaultValue("24h") Duration geocodeCacheTtl,
        @DefaultValue("7d") Duration transitCacheTtl,
        @DefaultValue("2000") int cacheMaxEntries,
        @DefaultValue("800") int transitRadiusM) {

    public OsmProperties {
        if (cacheMaxEntries < 1 || transitRadiusM < 50 || transitRadiusM > 3000) {
            throw new IllegalArgumentException("kursbul.osm.cache-max-entries must be at least 1 and transit-radius-m between 50 and 3000");
        }
    }
}
