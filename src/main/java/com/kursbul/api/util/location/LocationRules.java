package com.kursbul.api.util.location;

/** Numbers shared by the location rules (docs 15). */
public final class LocationRules {

    /**
     * How far a pin may lie from the centre point of its district. District centres are one representative point (usually the
     * seat, from GeoNames). The largest rural districts reach about 50 km from their seat, Istanbul districts about 40 km, while the
     * centres of neighbouring provinces are further apart than that. 60 km therefore lets every real venue through and stops a pin
     * in another city, which is the mistake the check is for. It is a sanity check, not a border check.
     */
    public static final double MAX_PIN_DISTANCE_M = 60_000;

    /** What a suggestion screen must show next to OpenStreetMap data (their licence asks for it). */
    public static final String OSM_ATTRIBUTION = "© OpenStreetMap contributors";

    private LocationRules() {
    }
}
