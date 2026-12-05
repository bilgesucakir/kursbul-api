package com.kursbul.api.entity.plan;

import com.kursbul.api.entity.plan.enums.FeatureKey;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

/**
 * Composite primary key of {@link PlanEntitlementEntity}.
 */
@Embeddable
public class PlanEntitlementId implements Serializable {

    private static final long serialVersionUID = 1L;

    @Column(name = "plan_id", nullable = false)
    private UUID planId;

    @Enumerated(EnumType.STRING)
    @Column(name = "feature_key", nullable = false, length = 30)
    private FeatureKey featureKey;

    public PlanEntitlementId() {
    }

    public PlanEntitlementId(UUID planId, FeatureKey featureKey) {
        this.planId = planId;
        this.featureKey = featureKey;
    }

    public UUID getPlanId() {
        return planId;
    }

    public void setPlanId(UUID planId) {
        this.planId = planId;
    }

    public FeatureKey getFeatureKey() {
        return featureKey;
    }

    public void setFeatureKey(FeatureKey featureKey) {
        this.featureKey = featureKey;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof PlanEntitlementId other)) {
            return false;
        }
        return Objects.equals(planId, other.planId)
                && Objects.equals(featureKey, other.featureKey);
    }

    @Override
    public int hashCode() {
        return Objects.hash(planId, featureKey);
    }
}
