package com.kursbul.api.service.admin;

import com.kursbul.api.dto.admin.AdminCourseDetail;
import com.kursbul.api.dto.admin.AdminCourseItem;
import com.kursbul.api.dto.admin.AdminImageItem;
import com.kursbul.api.dto.admin.AdminMembershipItem;
import com.kursbul.api.dto.admin.AdminProviderItem;
import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.entity.course.enums.CourseStatus;
import com.kursbul.api.entity.image.enums.ImageKind;
import com.kursbul.api.entity.membership.enums.MembershipSource;
import com.kursbul.api.entity.membership.enums.MembershipState;
import com.kursbul.api.entity.provider.enums.ProviderType;
import com.kursbul.api.entity.reference.enums.CourseType;
import java.util.UUID;

/**
 * The admin panel's lists of providers, courses, pictures and memberships and the course view (doc 23 section 8). Read only, newest first.
 * They hold no email, phone, birth date or health data, so reading them is not logged (only the single views of people are, doc 23 section 4).
 */
public interface AdminCatalogService {

    /** {@code q} = part of the name (Turkish folded). {@code active} is the provider switch, {@code visible} what the public sees. */
    PageResponse<AdminProviderItem> providers(String q, Boolean active, Boolean visible, ProviderType type, int page, int size);

    PageResponse<AdminCourseItem> courses(String q, CourseStatus status, CourseType type, UUID providerId, Boolean onHold, int page, int size);

    /** 404 {@code COURSE_NOT_FOUND}. */
    AdminCourseDetail course(UUID courseId);

    PageResponse<AdminImageItem> images(ImageKind kind, UUID providerId, int page, int size);

    /** One row per provider. {@code plan} is STARTER or PRO; {@code freeTrial} keeps the ones in (true) or out of (false) the free month. */
    PageResponse<AdminMembershipItem> memberships(MembershipState state, String plan, Boolean freeTrial, MembershipSource source, int page, int size);
}
