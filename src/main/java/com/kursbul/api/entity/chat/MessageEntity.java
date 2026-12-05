package com.kursbul.api.entity.chat;

import com.kursbul.api.entity.account.AccountEntity;
import com.kursbul.api.entity.chat.enums.ChatSide;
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

    @Column(name = "body", nullable = false, length = 2000)
    private String body;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "course_id")
    @OnDelete(action = OnDeleteAction.SET_NULL)
    private CourseEntity course;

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
