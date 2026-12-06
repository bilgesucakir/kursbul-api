package com.kursbul.api.entity.image;

import com.kursbul.api.entity.account.AccountEntity;
import com.kursbul.api.entity.common.CreatedEntity;
import com.kursbul.api.entity.course.CourseEntity;
import com.kursbul.api.entity.image.enums.ImageKind;
import com.kursbul.api.entity.location.LocationEntity;
import com.kursbul.api.entity.provider.ProviderEntity;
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
 * One uploaded picture (doc 12, doc 25). The files are in the image storage under {@code <baseKey>/<size>.jpg|png}; the
 * base key is a random {@code img/<uuid>}, never derived from an id or a name. When a row is deleted (by a delete route
 * or by a database cascade) a trigger queues its files for deletion ({@link ImageDeletionEntity}).
 */
@Entity
@Table(name = "image")
public class ImageEntity extends CreatedEntity {

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, length = 30)
    private ImageKind kind;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "provider_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private ProviderEntity provider;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "course_id")
    @OnDelete(action = OnDeleteAction.CASCADE)
    private CourseEntity course;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "location_id")
    @OnDelete(action = OnDeleteAction.CASCADE)
    private LocationEntity location;

    @Column(name = "position", nullable = false)
    private Integer position = 0;

    /** Size of the largest variant, in pixels. */
    @Column(name = "width", nullable = false)
    private Integer width;

    @Column(name = "height", nullable = false)
    private Integer height;

    @Column(name = "base_key", nullable = false, length = 100, updatable = false)
    private String baseKey;

    @Column(name = "content_type", nullable = false, length = 30, updatable = false)
    private String contentType;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "created_by")
    @OnDelete(action = OnDeleteAction.SET_NULL)
    private AccountEntity createdBy;

    public ImageKind getKind() {
        return kind;
    }

    public void setKind(ImageKind kind) {
        this.kind = kind;
    }

    public ProviderEntity getProvider() {
        return provider;
    }

    public void setProvider(ProviderEntity provider) {
        this.provider = provider;
    }

    public CourseEntity getCourse() {
        return course;
    }

    public void setCourse(CourseEntity course) {
        this.course = course;
    }

    public LocationEntity getLocation() {
        return location;
    }

    public void setLocation(LocationEntity location) {
        this.location = location;
    }

    public Integer getPosition() {
        return position;
    }

    public void setPosition(Integer position) {
        this.position = position;
    }

    public Integer getWidth() {
        return width;
    }

    public void setWidth(Integer width) {
        this.width = width;
    }

    public Integer getHeight() {
        return height;
    }

    public void setHeight(Integer height) {
        this.height = height;
    }

    public String getBaseKey() {
        return baseKey;
    }

    public void setBaseKey(String baseKey) {
        this.baseKey = baseKey;
    }

    public String getContentType() {
        return contentType;
    }

    public void setContentType(String contentType) {
        this.contentType = contentType;
    }

    public AccountEntity getCreatedBy() {
        return createdBy;
    }

    public void setCreatedBy(AccountEntity createdBy) {
        this.createdBy = createdBy;
    }
}
