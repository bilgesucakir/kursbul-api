package com.kursbul.api.entity.chat;

import com.kursbul.api.entity.account.AccountEntity;
import com.kursbul.api.entity.application.enums.ApplicationStatus;
import com.kursbul.api.entity.chat.enums.ChatSide;
import com.kursbul.api.entity.chat.enums.MessageKind;
import com.kursbul.api.entity.common.CreatedEntity;
import com.kursbul.api.entity.course.CourseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

/**
 * A chat message (doc 12, section 10).
 */
@Entity
@Table(name = "message")
public class MessageEntity extends CreatedEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "conversation_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private ConversationEntity conversation;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "sender_account_id")
    @OnDelete(action = OnDeleteAction.SET_NULL)
    private AccountEntity senderAccount;

    @Enumerated(EnumType.STRING)
    @Column(name = "sender_side", nullable = false, length = 30)
    private ChatSide senderSide;

    @Column(name = "body", length = 2000)
    private String body;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "course_id")
    @OnDelete(action = OnDeleteAction.SET_NULL)
    private CourseEntity course;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, length = 30)
    private MessageKind kind = MessageKind.TEXT;

    /** Step lines only (V35). Plain id: the foreign key sets it to null when the application is deleted. */
    @Column(name = "application_id")
    private UUID applicationId;

    @Enumerated(EnumType.STRING)
    @Column(name = "event_status", length = 30)
    private ApplicationStatus eventStatus;

    @Column(name = "event_course_name", length = 150)
    private String eventCourseName;

    @Column(name = "tryout_at")
    private Instant tryoutAt;

    @Column(name = "tryout_place", length = 200)
    private String tryoutPlace;

    public MessageKind getKind() {
        return kind;
    }

    public void setKind(MessageKind kind) {
        this.kind = kind;
    }

    public UUID getApplicationId() {
        return applicationId;
    }

    public void setApplicationId(UUID applicationId) {
        this.applicationId = applicationId;
    }

    public ApplicationStatus getEventStatus() {
        return eventStatus;
    }

    public void setEventStatus(ApplicationStatus eventStatus) {
        this.eventStatus = eventStatus;
    }

    public String getEventCourseName() {
        return eventCourseName;
    }

    public void setEventCourseName(String eventCourseName) {
        this.eventCourseName = eventCourseName;
    }

    public Instant getTryoutAt() {
        return tryoutAt;
    }

    public void setTryoutAt(Instant tryoutAt) {
        this.tryoutAt = tryoutAt;
    }

    public String getTryoutPlace() {
        return tryoutPlace;
    }

    public void setTryoutPlace(String tryoutPlace) {
        this.tryoutPlace = tryoutPlace;
    }

    public ConversationEntity getConversation() {
        return conversation;
    }

    public void setConversation(ConversationEntity conversation) {
        this.conversation = conversation;
    }

    public AccountEntity getSenderAccount() {
        return senderAccount;
    }

    public void setSenderAccount(AccountEntity senderAccount) {
        this.senderAccount = senderAccount;
    }

    public ChatSide getSenderSide() {
        return senderSide;
    }

    public void setSenderSide(ChatSide senderSide) {
        this.senderSide = senderSide;
    }

    public String getBody() {
        return body;
    }

    public void setBody(String body) {
        this.body = body;
    }

    public CourseEntity getCourse() {
        return course;
    }

    public void setCourse(CourseEntity course) {
        this.course = course;
    }
}
