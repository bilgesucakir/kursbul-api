package com.kursbul.api.service.course;

import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.dto.course.AcceptingApplicationsRequest;
import com.kursbul.api.dto.course.CourseListSort;
import com.kursbul.api.dto.course.CourseRequest;
import com.kursbul.api.dto.course.CourseResponse;
import com.kursbul.api.dto.course.CourseCountsResponse;
import com.kursbul.api.dto.course.CourseSummaryResponse;
import com.kursbul.api.entity.course.enums.CourseStatus;
import com.kursbul.api.entity.reference.enums.CourseType;
import com.kursbul.api.util.course.CourseRules;
import java.util.UUID;

/**
 * Courses of a provider (doc 02 "Course", doc 16). The controller lets in the provider's managers (OWNER and STAFF)
 * and admins; this class looks every course up together with the provider id of the path (another provider's course
 * is a 404), applies the rules of {@link CourseRules} plus the branch / location lookups, and writes the activity log
 * in the same transaction.
 */
public interface CourseService {

    /** Every filter is optional; {@code q} keeps the courses whose name contains it (Turkish letters folded, {@code %} and {@code _} are literal). */
    PageResponse<CourseSummaryResponse> list(UUID providerId, CourseStatus status, CourseType type, String q, CourseListSort sort, int page, int size);

    /** Courses per status (all statuses, zeros included), optionally of one type: the numbers of the list tabs. */
    CourseCountsResponse counts(UUID providerId, CourseType type);

    CourseResponse get(UUID providerId, UUID courseId);

    CourseResponse create(UUID providerId, CourseRequest req);

    CourseResponse update(UUID providerId, UUID courseId, CourseRequest req);

    void delete(UUID providerId, UUID courseId);

    CourseResponse publish(UUID providerId, UUID courseId);

    CourseResponse unpublish(UUID providerId, UUID courseId);

    CourseResponse archive(UUID providerId, UUID courseId);

    /** A new draft with the same content, named "name (kopya)". Allowed for every status (an archived course too). */
    CourseResponse duplicate(UUID providerId, UUID courseId);

    CourseResponse setAccepting(UUID providerId, UUID courseId, AcceptingApplicationsRequest req);
}
