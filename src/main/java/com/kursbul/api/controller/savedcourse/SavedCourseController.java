package com.kursbul.api.controller.savedcourse;

import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.dto.savedcourse.SavedCourseIdsResponse;
import com.kursbul.api.dto.savedcourse.SavedCourseResponse;
import com.kursbul.api.service.savedcourse.SavedCourseService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Kaydettiklerim: the courses an account saved to apply later (doc 17). Self only: an admin gets 403 as well. */
@Tag(name = "Saved courses", description = "Kaydettiklerim: courses saved to apply later")
@RestController
@RequestMapping(path = "/api/v1/accounts/{accountId}/saved-courses", produces = MediaType.APPLICATION_JSON_VALUE)
public class SavedCourseController {

    private static final String SELF = "@access.isSelf(#accountId)";

    private final SavedCourseService saved;

    public SavedCourseController(SavedCourseService saved) {
        this.saved = saved;
    }

    @Operation(summary = "Kaydettiklerim: my saved courses, newest saved first (page, size up to 100). A course that is not public any more has available=false and only id, name and provider name")
    @GetMapping
    @PreAuthorize(SELF)
    public PageResponse<SavedCourseResponse> list(@PathVariable UUID accountId,
                                                  @RequestParam(defaultValue = "0") @Min(0) int page,
                                                  @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return saved.list(accountId, page, size);
    }

    @Operation(summary = "The ids of my saved courses that are public now (for the hearts on search results and the map)")
    @GetMapping("/ids")
    @PreAuthorize(SELF)
    public SavedCourseIdsResponse ids(@PathVariable UUID accountId) {
        return saved.ids(accountId);
    }

    @Operation(summary = "Save a course (idempotent, 204). 404 COURSE_NOT_FOUND for a course that is not public; 409 SAVED_COURSES_LIMIT after 500; 429 when too fast")
    @PutMapping("/{courseId}")
    @PreAuthorize(SELF)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void save(@PathVariable UUID accountId, @PathVariable UUID courseId) {
        saved.save(accountId, courseId);
    }

    @Operation(summary = "Remove a saved course (idempotent, 204 also when it was not saved)")
    @DeleteMapping("/{courseId}")
    @PreAuthorize(SELF)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unsave(@PathVariable UUID accountId, @PathVariable UUID courseId) {
        saved.unsave(accountId, courseId);
    }
}
