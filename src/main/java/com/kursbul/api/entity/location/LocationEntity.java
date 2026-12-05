package com.kursbul.api.entity.location;

import com.kursbul.api.entity.common.AuditedEntity;
import com.kursbul.api.entity.provider.ProviderEntity;
import com.kursbul.api.entity.reference.DistrictEntity;
import com.kursbul.api.entity.reference.NeighborhoodEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import org.hibernate.type.SqlTypes;
import org.locationtech.jts.geom.Point;

/**
 * A venue of a provider (doc 12, section 4).
 * <p>Indexes for the migration: GiST on {@code geo}; partial unique index on {@code (provider_id) WHERE is_primary} (one primary location per provider).
 */
@Entity
@Table(name = "location")
public class LocationEntity extends AuditedEntity {

    @Version
    @Column(name = "version", nullable = false)
    private Integer version;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "provider_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private ProviderEntity provider;

    @Column(name = "label", length = 100)
    private String label;

    @Column(name = "address_line", length = 300)
    private String addressLine;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "district_id", nullable = false)
    private DistrictEntity district;

    /** Optional mahalle; must belong to {@code district} (service rule). */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "neighborhood_id")
    @OnDelete(action = OnDeleteAction.SET_NULL)
    private NeighborhoodEntity neighborhood;

    @JdbcTypeCode(SqlTypes.GEOGRAPHY)
    @Column(name = "geo", nullable = false, columnDefinition = "geography(Point,4326)")
    private Point geo;

    @Column(name = "is_primary", nullable = false)
    private Boolean primary = false;

    @Column(name = "show_exact_address", nullable = false)
    private Boolean showExactAddress = false;

    /** True when {@code geo} is a point the provider placed; false when it is only the district centre (V22). */
    @Column(name = "has_coordinates", nullable = false)
    private Boolean hasCoordinates = false;

    @Column(name = "other_accessibility_text", length = 500)
    private String otherAccessibilityText;

    public Boolean getHasCoordinates() {
        return hasCoordinates;
    }

    public void setHasCoordinates(Boolean hasCoordinates) {
        this.hasCoordinates = hasCoordinates;
    }

    public Boolean getShowExactAddress() {
        return showExactAddress;
    }

    public void setShowExactAddress(Boolean showExactAddress) {
        this.showExactAddress = showExactAddress;
    }

    public Integer getVersion() {
        return version;
    }

    public void setVersion(Integer version) {
        this.version = version;
    }

    public ProviderEntity getProvider() {
        return provider;
    }

    public void setProvider(ProviderEntity provider) {
        this.provider = provider;
    }

    public String getLabel() {
        return label;
    }

    public void setLabel(String label) {
        this.label = label;
    }

    public String getAddressLine() {
        return addressLine;
    }

    public void setAddressLine(String addressLine) {
        this.addressLine = addressLine;
    }

    public DistrictEntity getDistrict() {
        return district;
    }

    public void setDistrict(DistrictEntity district) {
        this.district = district;
    }

    public NeighborhoodEntity getNeighborhood() {
        return neighborhood;
    }

    public void setNeighborhood(NeighborhoodEntity neighborhood) {
        this.neighborhood = neighborhood;
    }

    public Point getGeo() {
        return geo;
    }

    public void setGeo(Point geo) {
        this.geo = geo;
    }

    public Boolean getPrimary() {
        return primary;
    }

    public void setPrimary(Boolean primary) {
        this.primary = primary;
    }

    public String getOtherAccessibilityText() {
        return otherAccessibilityText;
    }

    public void setOtherAccessibilityText(String otherAccessibilityText) {
        this.otherAccessibilityText = otherAccessibilityText;
    }
}
