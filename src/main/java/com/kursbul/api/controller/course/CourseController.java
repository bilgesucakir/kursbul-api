package com.kursbul.api.controller.course;

import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.dto.course.AcceptingApplicationsRequest;
import com.kursbul.api.dto.course.CourseCountsResponse;
import com.kursbul.api.dto.course.CourseListSort;
import com.kursbul.api.dto.course.CourseRequest;
import com.kursbul.api.dto.course.CourseResponse;
import com.kursbul.api.dto.course.CourseSummaryResponse;
import com.kursbul.api.entity.course.enums.CourseStatus;
import com.kursbul.api.entity.reference.enums.CourseType;
import com.kursbul.api.service.course.CourseService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Courses of a provider, the provider side (doc 16). OWNER and STAFF of the provider (and admins) may do everything
 * here; any other account gets 403, also for ids that do not exist (no id probing). Public reading comes with search.
 */
@Tag(name = "Courses", description = "Courses of a provider: draft, publish, unpublish, archive, duplicate")
@RestController
@RequestMapping(path = "/api/v1/providers/{providerId}/courses", produces = MediaType.APPLICATION_JSON_VALUE)
public class CourseController {

    private static final String MEMBER = "@access.isProviderMember(#providerId) or @access.isAdmin()";

    private final CourseService courses;

    public CourseController(CourseService courses) {
        this.courses = courses;
    }

    @Operation(summary = "List the courses of a provider (filters status, type, q = part of the name, up to 100 characters; sort NEWEST (default, latest change first) / OLDEST / NAME_ASC / NAME_DESC, else 400; page, size up to 100)")
    @GetMapping
    @PreAuthorize(MEMBER)
    public PageResponse<CourseSummaryResponse> list(@PathVariable UUID providerId,
                                                    @RequestParam(required = false) CourseStatus status,
                                                    @RequestParam(required = false) CourseType type,
                                                    @RequestParam(required = false) @Size(max = 100) String q,
                                                    @RequestParam(required = false) CourseListSort sort,
                                                    @RequestParam(defaultValue = "0") @Min(0) int page,
                                                    @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return courses.list(providerId, status, type, q, sort, page, size);
    }

    @Operation(summary = "Courses per status (DRAFT, PUBLISHED, ARCHIVED, zeros included) and the total, optional filter type: the numbers of the list tabs")
    @GetMapping("/counts")
    @PreAuthorize(MEMBER)
    public CourseCountsResponse counts(@PathVariable UUID providerId, @RequestParam(required = false) CourseType type) {
        return courses.counts(providerId, type);
    }

    @Operation(summary = "Create a course as a draft")
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(MEMBER)
    @ResponseStatus(HttpStatus.CREATED)
    public CourseResponse create(@PathVariable UUID providerId, @Valid @RequestBody CourseRequest request) {
        return courses.create(providerId, request);
    }

    @Operation(summary = "Get a course")
    @GetMapping("/{courseId}")
    @PreAuthorize(MEMBER)
    public CourseResponse get(@PathVariable UUID providerId, @PathVariable UUID courseId) {
        return courses.get(providerId, courseId);
    }

    @Operation(summary = "Update a course: full replace, needs the version (409 STALE_VERSION if it changed meanwhile)")
    @PutMapping(path = "/{courseId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(MEMBER)
    public CourseResponse update(@PathVariable UUID providerId, @PathVariable UUID courseId,
                                 @Valid @RequestBody CourseRequest request) {
        return courses.update(providerId, courseId, request);
    }

    @Operation(summary = "Delete a course (409 COURSE_HAS_APPLICATIONS when it has applications: archive it instead)")
    @DeleteMapping("/{courseId}")
    @PreAuthorize(MEMBER)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID providerId, @PathVariable UUID courseId) {
        courses.delete(providerId, courseId);
    }

    @Operation(summary = "Publish a draft (409 PROVIDER_INCOMPLETE while the provider page is incomplete)")
    @PostMapping("/{courseId}/publish")
    @PreAuthorize(MEMBER)
    public CourseResponse publish(@PathVariable UUID providerId, @PathVariable UUID courseId) {
        return courses.publish(providerId, courseId);
    }

    @Operation(summary = "Unpublish a published course (back to draft)")
    @PostMapping("/{courseId}/unpublish")
    @PreAuthorize(MEMBER)
    public CourseResponse unpublish(@PathVariable UUID providerId, @PathVariable UUID courseId) {
        return courses.unpublish(providerId, courseId);
    }

    @Operation(summary = "Archive a course (ended: kept, not editable, not accepting applications)")
    @PostMapping("/{courseId}/archive")
    @PreAuthorize(MEMBER)
    public CourseResponse archive(@PathVariable UUID providerId, @PathVariable UUID courseId) {
        return courses.archive(providerId, courseId);
    }

    @Operation(summary = "Duplicate a course into a new draft named \"<name> (kopya)\"")
    @PostMapping("/{courseId}/duplicate")
    @PreAuthorize(MEMBER)
    @ResponseStatus(HttpStatus.CREATED)
    public CourseResponse duplicate(@PathVariable UUID providerId, @PathVariable UUID courseId) {
        return courses.duplicate(providerId, courseId);
    }

    @Operation(summary = "Switch \"accepting applications\" on or off by hand")
    @PutMapping(path = "/{courseId}/accepting-applications", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(MEMBER)
    public CourseResponse setAccepting(@PathVariable UUID providerId, @PathVariable UUID courseId,
                                       @Valid @RequestBody AcceptingApplicationsRequest request) {
        return courses.setAccepting(providerId, courseId, request);
    }
}
