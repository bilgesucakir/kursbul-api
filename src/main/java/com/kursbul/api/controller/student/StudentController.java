package com.kursbul.api.controller.student;

import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.dto.student.EndEnrolmentRequest;
import com.kursbul.api.dto.student.EnrolRequest;
import com.kursbul.api.dto.student.EnrolmentResponse;
import com.kursbul.api.dto.student.EnrolmentUpdateRequest;
import com.kursbul.api.dto.student.StudentCountsResponse;
import com.kursbul.api.dto.student.StudentCreateRequest;
import com.kursbul.api.dto.student.StudentListSort;
import com.kursbul.api.dto.student.StudentResponse;
import com.kursbul.api.dto.student.StudentStatusRequest;
import com.kursbul.api.dto.student.StudentSummaryResponse;
import com.kursbul.api.dto.student.StudentUpdateRequest;
import com.kursbul.api.entity.student.enums.StudentSource;
import com.kursbul.api.entity.student.enums.StudentStatus;
import com.kursbul.api.service.student.StudentService;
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
 * The students of a provider and their enrolments (doc 30). OWNER and STAFF of the provider only: an admin gets 403 as well (data about
 * children), and any other account gets 403 also for ids that do not exist (no id probing). Another provider's student or course under your own
 * provider id is a 404. The writes need the entitlement {@code STUDENT_MANAGEMENT}; the reads stay open after a downgrade.
 */
@Tag(name = "Students (provider)", description = "The student list of a kurum, the enrolments in its courses (doc 30)")
@RestController
@RequestMapping(path = "/api/v1/providers/{providerId}/students", produces = MediaType.APPLICATION_JSON_VALUE)
public class StudentController {

    private static final String MEMBER = "@access.isProviderMember(#providerId)";

    private final StudentService students;

    public StudentController(StudentService students) {
        this.students = students;
    }

    @Operation(summary = "The students of the provider (filters courseId = open enrolment in that course, status, source, appliedViaApp, q = name search; sort NAME_ASC (default) / NAME_DESC / NEWEST / AGE_ASC / AGE_DESC / COURSE_ASC / COURSE_DESC, else 400; page, size up to 100). Each row holds the open courses")
    @GetMapping
    @PreAuthorize(MEMBER)
    public PageResponse<StudentSummaryResponse> list(@PathVariable UUID providerId,
                                                     @RequestParam(required = false) UUID courseId,
                                                     @RequestParam(required = false) StudentStatus status,
                                                     @RequestParam(required = false) StudentSource source,
                                                     @RequestParam(required = false) Boolean appliedViaApp,
                                                     @RequestParam(required = false) @Size(max = 100) String q,
                                                     @RequestParam(required = false) StudentListSort sort,
                                                     @RequestParam(defaultValue = "0") @Min(0) int page,
                                                     @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return students.list(providerId, courseId, status, source, appliedViaApp, q, sort, page, size);
    }

    @Operation(summary = "Students per status (ACTIVE, PASSIVE, zeros included) and the total; filters courseId, source, appliedViaApp, q as in the list (no status filter): the numbers of the list tabs")
    @GetMapping("/counts")
    @PreAuthorize(MEMBER)
    public StudentCountsResponse counts(@PathVariable UUID providerId,
                                        @RequestParam(required = false) UUID courseId,
                                        @RequestParam(required = false) StudentSource source,
                                        @RequestParam(required = false) Boolean appliedViaApp,
                                        @RequestParam(required = false) @Size(max = 100) String q) {
        return students.counts(providerId, courseId, source, appliedViaApp, q);
    }

    @Operation(summary = "One student with all fields and all enrolments (open first, then ended)")
    @GetMapping("/{studentId}")
    @PreAuthorize(MEMBER)
    public StudentResponse get(@PathVariable UUID providerId, @PathVariable UUID studentId) {
        return students.get(providerId, studentId);
    }

    @Operation(summary = "Add a student by hand (appliedViaApp false, source MANUAL), optionally enrolled in courseIds or in courses (per course startDate, firstDuesPeriodStart, keepDiscountedPrice), all or nothing. Needs STUDENT_MANAGEMENT")
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(MEMBER)
    public StudentResponse create(@PathVariable UUID providerId, @Valid @RequestBody StudentCreateRequest request) {
        return students.create(providerId, request);
    }

    @Operation(summary = "Edit a student (needs the version; appliedViaApp and source cannot be sent). Needs STUDENT_MANAGEMENT")
    @PutMapping(path = "/{studentId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(MEMBER)
    public StudentResponse update(@PathVariable UUID providerId, @PathVariable UUID studentId, @Valid @RequestBody StudentUpdateRequest request) {
        return students.update(providerId, studentId, request);
    }

    @Operation(summary = "ACTIVE or PASSIVE (PASSIVE ends the open enrolments; 409 when one came from an application). Needs STUDENT_MANAGEMENT")
    @PostMapping(path = "/{studentId}/status", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(MEMBER)
    public StudentResponse changeStatus(@PathVariable UUID providerId, @PathVariable UUID studentId, @Valid @RequestBody StudentStatusRequest request) {
        return students.changeStatus(providerId, studentId, request);
    }

    @Operation(summary = "Delete a student the kurum added by hand (409 STUDENT_FROM_APPLICATION for a student that came from an application). Needs STUDENT_MANAGEMENT")
    @DeleteMapping("/{studentId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize(MEMBER)
    public void delete(@PathVariable UUID providerId, @PathVariable UUID studentId) {
        students.delete(providerId, studentId);
    }

    @Operation(summary = "Enrol the student in a course of the provider (age, gender and grade rules; capacity counts the open enrolments; one open enrolment per course). Needs STUDENT_MANAGEMENT")
    @PostMapping(path = "/{studentId}/enrolments", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(MEMBER)
    public EnrolmentResponse enrol(@PathVariable UUID providerId, @PathVariable UUID studentId, @Valid @RequestBody EnrolRequest request) {
        return students.enrol(providerId, studentId, request);
    }

    @Operation(summary = "End an enrolment (the body with endDate may be left out; 409 for one that came from an application: use the application remove). Needs STUDENT_MANAGEMENT")
    @PostMapping(path = "/{studentId}/enrolments/{enrolmentId}/end")
    @PreAuthorize(MEMBER)
    public EnrolmentResponse endEnrolment(@PathVariable UUID providerId, @PathVariable UUID studentId, @PathVariable UUID enrolmentId,
                                          @Valid @RequestBody(required = false) EndEnrolmentRequest request) {
        return students.endEnrolment(providerId, studentId, enrolmentId, request);
    }

    @Operation(summary = "Change the start date and the first dues period of an enrolment. Needs STUDENT_MANAGEMENT")
    @PutMapping(path = "/{studentId}/enrolments/{enrolmentId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(MEMBER)
    public EnrolmentResponse updateEnrolment(@PathVariable UUID providerId, @PathVariable UUID studentId, @PathVariable UUID enrolmentId,
                                             @Valid @RequestBody EnrolmentUpdateRequest request) {
        return students.updateEnrolment(providerId, studentId, enrolmentId, request);
    }
}
