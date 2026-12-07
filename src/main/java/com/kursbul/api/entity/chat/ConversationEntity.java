package com.kursbul.api.entity.chat;

import com.kursbul.api.entity.account.AccountEntity;
import com.kursbul.api.entity.chat.enums.ChatSide;
import com.kursbul.api.entity.common.CreatedEntity;
import com.kursbul.api.entity.course.CourseEntity;
import com.kursbul.api.entity.provider.ProviderEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

/**
 * One chat thread per user-provider pair (doc 12, section 10, Q-DM4).
 * <p>Service rule: a provider may start a conversation only if the user has an application to one of its courses.
 */
@Entity
@Table(name = "conversation", uniqueConstraints = {@UniqueConstraint(name = "uk_conversation_provider_user", columnNames = {"provider_id", "user_account_id"})})
public class ConversationEntity extends CreatedEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "provider_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private ProviderEntity provider;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_account_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private AccountEntity userAccount;

    @Enumerated(EnumType.STRING)
    @Column(name = "started_by", nullable = false, length = 30)
    private ChatSide startedBy;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "course_id")
    @OnDelete(action = OnDeleteAction.SET_NULL)
    private CourseEntity course;

    @Column(name = "last_message_at")
    private Instant lastMessageAt;

    @Column(name = "user_blocked_at")
    private Instant userBlockedAt;

    @Column(name = "provider_blocked_at")
    private Instant providerBlockedAt;

    /**
     * The one read mark of the whole provider side (V26): messages of the user up to this time are read for every manager.
     * Written only by {@code ConversationRepository.markReadByProvider} (forward only, one statement), never by Hibernate.
     */
    @Column(name = "provider_read_at", insertable = false, updatable = false)
    private Instant providerReadAt;

    public ProviderEntity getProvider() {
        return provider;
    }

    public void setProvider(ProviderEntity provider) {
        this.provider = provider;
    }

    public AccountEntity getUserAccount() {
        return userAccount;
    }

    public void setUserAccount(AccountEntity userAccount) {
        this.userAccount = userAccount;
    }

    public ChatSide getStartedBy() {
        return startedBy;
    }

    public void setStartedBy(ChatSide startedBy) {
        this.startedBy = startedBy;
    }

    public CourseEntity getCourse() {
        return course;
    }

    public void setCourse(CourseEntity course) {
        this.course = course;
    }

    public Instant getLastMessageAt() {
        return lastMessageAt;
    }

    public void setLastMessageAt(Instant lastMessageAt) {
        this.lastMessageAt = lastMessageAt;
    }

    public Instant getUserBlockedAt() {
        return userBlockedAt;
    }

    public void setUserBlockedAt(Instant userBlockedAt) {
        this.userBlockedAt = userBlockedAt;
    }

    public Instant getProviderReadAt() {
        return providerReadAt;
    }

    public Instant getProviderBlockedAt() {
        return providerBlockedAt;
    }

    public void setProviderBlockedAt(Instant providerBlockedAt) {
        this.providerBlockedAt = providerBlockedAt;
    }
}
