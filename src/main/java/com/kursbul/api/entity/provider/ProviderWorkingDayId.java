package com.kursbul.api.entity.provider;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

/** Composite primary key of {@link ProviderWorkingDayEntity}: the provider and the day (1 = Monday ... 7 = Sunday). */
@Embeddable
public class ProviderWorkingDayId implements Serializable {

    private static final long serialVersionUID = 1L;

    @Column(name = "provider_id", nullable = false)
    private UUID providerId;

    @Column(name = "day_of_week", nullable = false)
    private Short dayOfWeek;

    public ProviderWorkingDayId() {
    }

    public ProviderWorkingDayId(UUID providerId, Short dayOfWeek) {
        this.providerId = providerId;
        this.dayOfWeek = dayOfWeek;
    }

    public UUID getProviderId() {
        return providerId;
    }

    public void setProviderId(UUID providerId) {
        this.providerId = providerId;
    }

    public Short getDayOfWeek() {
        return dayOfWeek;
    }

    public void setDayOfWeek(Short dayOfWeek) {
        this.dayOfWeek = dayOfWeek;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof ProviderWorkingDayId other)) {
            return false;
        }
        return Objects.equals(providerId, other.providerId) && Objects.equals(dayOfWeek, other.dayOfWeek);
    }

    @Override
    public int hashCode() {
        return Objects.hash(providerId, dayOfWeek);
    }
}
