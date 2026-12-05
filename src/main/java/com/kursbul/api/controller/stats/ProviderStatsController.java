package com.kursbul.api.controller.stats;

import com.kursbul.api.dto.stats.ApplicationStatsResponse;
import com.kursbul.api.dto.stats.DemandResponse;
import com.kursbul.api.dto.stats.FunnelResponse;
import com.kursbul.api.dto.stats.OverviewResponse;
import com.kursbul.api.dto.stats.StatsFilter;
import com.kursbul.api.dto.stats.WhoAppliesResponse;
import com.kursbul.api.entity.course.enums.LessonFormat;
import com.kursbul.api.entity.reference.enums.CourseType;
import com.kursbul.api.service.stats.ApplicationStatsService;
import com.kursbul.api.service.stats.DemandStatsService;
import com.kursbul.api.service.stats.FunnelStatsService;
import com.kursbul.api.service.stats.FunnelStatsService.Granularity;
import com.kursbul.api.service.stats.OverviewStatsService;
import com.kursbul.api.service.stats.WhoAppliesStatsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The provider stats (doc 10, doc 22). OWNER and STAFF of the provider only; an admin gets 403 as on the application routes
 * (the numbers come from applications of children). Every query is limited to the provider of the path; a {@code courseId}
 * filter that is not one of its courses is a 404. Period: {@code from} and {@code to} (inclusive dates), default the last 30
 * days, at most 400 days.
 */
@Tag(name = "Stats (provider)", description = "Dashboard numbers of a provider: overview, funnel, applications, who applies, demand")
@RestController
@RequestMapping(path = "/api/v1/providers/{providerId}/stats", produces = MediaType.APPLICATION_JSON_VALUE)
public class ProviderStatsController {

    private static final String MEMBER = "@access.isProviderMember(#providerId)";

    private final OverviewStatsService overview;
    private final FunnelStatsService funnel;
    private final ApplicationStatsService applications;
    private final WhoAppliesStatsService whoApplies;
    private final DemandStatsService demand;

    public ProviderStatsController(OverviewStatsService overview, FunnelStatsService funnel, ApplicationStatsService applications,
                                   WhoAppliesStatsService whoApplies, DemandStatsService demand) {
        this.overview = overview;
        this.funnel = funnel;
        this.applications = applications;
        this.whoApplies = whoApplies;
        this.demand = demand;
    }

    @Operation(summary = "The course overview table: capacity, accepted, applications, rejections by reason, page views, popularity rank (filters type, lessonFormat, courseId)")
    @GetMapping("/overview")
    @PreAuthorize(MEMBER)
    public OverviewResponse overview(@PathVariable UUID providerId,
                                     @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                     @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                     @RequestParam(required = false) CourseType type,
                                     @RequestParam(required = false) LessonFormat lessonFormat,
                                     @RequestParam(required = false) UUID courseId) {
        return overview.overview(providerId, from, to, new StatsFilter(type, lessonFormat, courseId));
    }

    @Operation(summary = "The visibility funnel per course and in total, with conversion rates, the previous period and a weekly or monthly series")
    @GetMapping("/funnel")
    @PreAuthorize(MEMBER)
    public FunnelResponse funnel(@PathVariable UUID providerId,
                                 @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                 @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                 @RequestParam(required = false) CourseType type,
                                 @RequestParam(required = false) LessonFormat lessonFormat,
                                 @RequestParam(required = false) UUID courseId,
                                 @RequestParam(required = false) Granularity granularity) {
        return funnel.funnel(providerId, from, to, new StatsFilter(type, lessonFormat, courseId), granularity);
    }

    @Operation(summary = "Applications by status, acceptance rate, rejection reasons, response time, tryouts (sports), retention, active students")
    @GetMapping("/applications")
    @PreAuthorize(MEMBER)
    public ApplicationStatsResponse applications(@PathVariable UUID providerId,
                                                 @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                                 @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                                 @RequestParam(required = false) CourseType type,
                                                 @RequestParam(required = false) LessonFormat lessonFormat,
                                                 @RequestParam(required = false) UUID courseId) {
        return applications.applications(providerId, from, to, new StatsFilter(type, lessonFormat, courseId));
    }

    @Operation(summary = "Who applies: age bands, grades (Egitim), gender (sports), support needs. Groups under 5 are hidden or merged")
    @GetMapping("/who-applies")
    @PreAuthorize(MEMBER)
    public WhoAppliesResponse whoApplies(@PathVariable UUID providerId,
                                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                         @RequestParam(required = false) CourseType type,
                                         @RequestParam(required = false) LessonFormat lessonFormat,
                                         @RequestParam(required = false) UUID courseId) {
        return whoApplies.whoApplies(providerId, from, to, new StatsFilter(type, lessonFormat, courseId));
    }

    @Operation(summary = "Demand insights of the provider's districts: top branches, age bands, unmet demand, peak days, accessibility, price context")
    @GetMapping("/demand")
    @PreAuthorize(MEMBER)
    public DemandResponse demand(@PathVariable UUID providerId,
                                 @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                 @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return demand.demand(providerId, from, to);
    }
}
