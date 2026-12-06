package com.kursbul.api.entity.membership;

import com.kursbul.api.entity.common.UuidEntity;
import com.kursbul.api.entity.membership.enums.MembershipSource;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;

/** A store notification that was already processed (idempotency). Only ids, type and result: never the signed payload. */
@Entity
@Table(name = "store_notification")
public class StoreNotificationEntity extends UuidEntity {

    @Enumerated(EnumType.STRING)
    @Column(name = "source", nullable = false, length = 20)
    private MembershipSource source;

    @Column(name = "notification_uuid", nullable = false, length = 64)
    private String notificationUuid;

    @Column(name = "notification_type", nullable = false, length = 40)
    private String notificationType;

    @Column(name = "subtype", length = 40)
    private String subtype;

    @Column(name = "received_at", nullable = false)
    private Instant receivedAt;

    @Column(name = "result", nullable = false, length = 40)
    private String result;

    public MembershipSource getSource() {
        return source;
    }

    public void setSource(MembershipSource source) {
        this.source = source;
    }

    public String getNotificationUuid() {
        return notificationUuid;
    }

    public void setNotificationUuid(String notificationUuid) {
        this.notificationUuid = notificationUuid;
    }

    public String getNotificationType() {
        return notificationType;
    }

    public void setNotificationType(String notificationType) {
        this.notificationType = notificationType;
    }

    public String getSubtype() {
        return subtype;
    }

    public void setSubtype(String subtype) {
        this.subtype = subtype;
    }

    public Instant getReceivedAt() {
        return receivedAt;
    }

    public void setReceivedAt(Instant receivedAt) {
        this.receivedAt = receivedAt;
    }

    public String getResult() {
        return result;
    }

    public void setResult(String result) {
        this.result = result;
    }
}
