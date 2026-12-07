package com.kursbul.api.controller.coursejoin;

import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.dto.coursejoin.CourseJoinRequest;
import com.kursbul.api.dto.coursejoin.CourseJoinResponse;
import com.kursbul.api.dto.coursejoin.JoinCodeLookupRequest;
import com.kursbul.api.dto.coursejoin.JoinCodeLookupResponse;
import com.kursbul.api.entity.coursejoin.enums.CourseJoinStatus;
import com.kursbul.api.service.coursejoin.CourseJoinService;
import com.kursbul.api.util.ClientIp;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Joining a course with a code, user side (doc 31). Self only, an admin gets 403 as well (children's data): {@code @access.isSelf}. A join id of
 * another account under your own account id is a 404. The code travels in the body, never in a URL (access logs).
 */
@Tag(name = "Course joins (user)", description = "Look up a join code, join a course with it, my joins, withdraw (doc 31)")
@RestController
@RequestMapping(path = "/api/v1/accounts/{accountId}/course-joins", produces = MediaType.APPLICATION_JSON_VALUE)
public class AccountCourseJoinController {

    private static final String SELF = "@access.isSelf(#accountId)";

    private final CourseJoinService joins;

    public AccountCourseJoinController(CourseJoinService joins) {
        this.joins = joins;
    }

    @Operation(summary = "Which course does this code open? The course, the kurum and the fields the form needs. A wrong, expired or disabled code is one generic 404 JOIN_CODE_NOT_FOUND; rate limited per IP and account, wrong codes included")
    @PostMapping(path = "/lookup", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(SELF)
    public JoinCodeLookupResponse lookup(@PathVariable UUID accountId, @Valid @RequestBody JoinCodeLookupRequest request, HttpServletRequest http) {
        return joins.lookup(accountId, request, ClientIp.of(http));
    }

    @Operation(summary = "Join a course with its code for one student (201 a PENDING join; no access until a kurum member accepts)")
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(SELF)
    @ResponseStatus(HttpStatus.CREATED)
    public CourseJoinResponse create(@PathVariable UUID accountId, @Valid @RequestBody CourseJoinRequest request, HttpServletRequest http) {
        return joins.create(accountId, request, ClientIp.of(http));
    }

    @Operation(summary = "My joins (filter status; newest first; page, size up to 100): PENDING ones show as \"Onay bekleniyor\" in Kurslarım")
    @GetMapping
    @PreAuthorize(SELF)
    public PageResponse<CourseJoinResponse> list(@PathVariable UUID accountId,
                                                 @RequestParam(required = false) CourseJoinStatus status,
                                                 @RequestParam(defaultValue = "0") @Min(0) int page,
                                                 @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return joins.list(accountId, status, page, size);
    }

    @Operation(summary = "One of my joins")
    @GetMapping("/{joinId}")
    @PreAuthorize(SELF)
    public CourseJoinResponse get(@PathVariable UUID accountId, @PathVariable UUID joinId) {
        return joins.get(accountId, joinId);
    }

    @Operation(summary = "Withdraw a pending join (409 JOIN_NOT_PENDING otherwise)")
    @PostMapping("/{joinId}/withdraw")
    @PreAuthorize(SELF)
    public CourseJoinResponse withdraw(@PathVariable UUID accountId, @PathVariable UUID joinId) {
        return joins.withdraw(accountId, joinId);
    }
}
