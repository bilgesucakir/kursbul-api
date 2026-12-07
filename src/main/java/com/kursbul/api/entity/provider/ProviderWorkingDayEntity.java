package com.kursbul.api.entity.provider;

import com.kursbul.api.entity.common.AbstractEntity;
import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.MapsId;
import jakarta.persistence.Table;
import java.time.LocalTime;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

/**
 * One day of a provider's working hours (doc 12, section 3). PK (provider_id, day_of_week), 1 = Monday.
 * <p>CHECK in the migration: open means both times set and {@code closes_at > opens_at}; closed means both null.
 */
@Entity
@Table(name = "provider_working_day")
public class ProviderWorkingDayEntity extends AbstractEntity<ProviderWorkingDayId> {

    @EmbeddedId
    private ProviderWorkingDayId id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @MapsId("providerId")
    @JoinColumn(name = "provider_id")
    @OnDelete(action = OnDeleteAction.CASCADE)
    private ProviderEntity provider;

    @Column(name = "is_open", nullable = false)
    private boolean open;

    @Column(name = "opens_at")
    private LocalTime opensAt;

    @Column(name = "closes_at")
    private LocalTime closesAt;

    @Override
    public ProviderWorkingDayId getId() {
        return id;
    }

    public void setId(ProviderWorkingDayId id) {
        this.id = id;
    }

    public ProviderEntity getProvider() {
        return provider;
    }

    public void setProvider(ProviderEntity provider) {
        this.provider = provider;
    }

    public boolean isOpen() {
        return open;
    }

    public void setOpen(boolean open) {
        this.open = open;
    }

    public LocalTime getOpensAt() {
        return opensAt;
    }

    public void setOpensAt(LocalTime opensAt) {
        this.opensAt = opensAt;
    }

    public LocalTime getClosesAt() {
        return closesAt;
    }

    public void setClosesAt(LocalTime closesAt) {
        this.closesAt = closesAt;
    }
}
