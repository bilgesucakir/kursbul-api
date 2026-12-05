package com.kursbul.api.entity.location;

import com.kursbul.api.entity.location.enums.AccessibilityFeature;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

/**
 * Composite primary key of {@link LocationAccessibilityEntity}.
 */
@Embeddable
public class LocationAccessibilityId implements Serializable {

    private static final long serialVersionUID = 1L;

    @Column(name = "location_id", nullable = false)
    private UUID locationId;

    @Enumerated(EnumType.STRING)
    @Column(name = "feature", nullable = false, length = 30)
    private AccessibilityFeature feature;

    public LocationAccessibilityId() {
    }

    public LocationAccessibilityId(UUID locationId, AccessibilityFeature feature) {
        this.locationId = locationId;
        this.feature = feature;
    }

    public UUID getLocationId() {
        return locationId;
    }

    public void setLocationId(UUID locationId) {
        this.locationId = locationId;
    }

    public AccessibilityFeature getFeature() {
        return feature;
    }

    public void setFeature(AccessibilityFeature feature) {
        this.feature = feature;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof LocationAccessibilityId other)) {
            return false;
        }
        return Objects.equals(locationId, other.locationId)
                && Objects.equals(feature, other.feature);
    }

    @Override
    public int hashCode() {
        return Objects.hash(locationId, feature);
    }
}
