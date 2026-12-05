package com.kursbul.api.entity.location;

import com.kursbul.api.entity.common.CreatedEntity;
import com.kursbul.api.entity.location.enums.TransitMode;
import com.kursbul.api.entity.location.enums.TransitSource;
import com.kursbul.api.entity.location.enums.WheelchairAccess;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.List;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import org.hibernate.type.SqlTypes;

/**
 * Nearby public transport (doc 12, section 4).
 */
@Entity
@Table(name = "location_transit_stop")
public class LocationTransitStopEntity extends CreatedEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "location_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private LocationEntity location;

    @Column(name = "stop_name", nullable = false, length = 150)
    private String stopName;

    @Enumerated(EnumType.STRING)
    @Column(name = "mode", nullable = false, length = 30)
    private TransitMode mode;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "line_refs", columnDefinition = "text[]")
    private List<String> lineRefs;

    @Column(name = "distance_m")
    private Integer distanceM;

    @Enumerated(EnumType.STRING)
    @Column(name = "wheelchair", length = 30)
    private WheelchairAccess wheelchair;

    @Enumerated(EnumType.STRING)
    @Column(name = "source", nullable = false, length = 30)
    private TransitSource source;

    @Column(name = "confirmed_by_provider", nullable = false)
    private Boolean confirmedByProvider = false;

    @Column(name = "refreshed_at")
    private Instant refreshedAt;

    public LocationEntity getLocation() {
        return location;
    }

    public void setLocation(LocationEntity location) {
        this.location = location;
    }

    public String getStopName() {
        return stopName;
    }

    public void setStopName(String stopName) {
        this.stopName = stopName;
    }

    public TransitMode getMode() {
        return mode;
    }

    public void setMode(TransitMode mode) {
        this.mode = mode;
    }

    public List<String> getLineRefs() {
        return lineRefs;
    }

    public void setLineRefs(List<String> lineRefs) {
        this.lineRefs = lineRefs;
    }

    public Integer getDistanceM() {
        return distanceM;
    }

    public void setDistanceM(Integer distanceM) {
        this.distanceM = distanceM;
    }

    public WheelchairAccess getWheelchair() {
        return wheelchair;
    }

    public void setWheelchair(WheelchairAccess wheelchair) {
        this.wheelchair = wheelchair;
    }

    public TransitSource getSource() {
        return source;
    }

    public void setSource(TransitSource source) {
        this.source = source;
    }

    public Boolean getConfirmedByProvider() {
        return confirmedByProvider;
    }

    public void setConfirmedByProvider(Boolean confirmedByProvider) {
        this.confirmedByProvider = confirmedByProvider;
    }

    public Instant getRefreshedAt() {
        return refreshedAt;
    }

    public void setRefreshedAt(Instant refreshedAt) {
        this.refreshedAt = refreshedAt;
    }
}
