package com.kursbul.api.controller.reference;

import com.kursbul.api.dto.reference.BranchCategoryResponse;
import com.kursbul.api.dto.reference.BranchDetailResponse;
import com.kursbul.api.dto.reference.BranchResponse;
import com.kursbul.api.dto.reference.CityResponse;
import com.kursbul.api.dto.reference.CourseTypeResponse;
import com.kursbul.api.dto.reference.DisabilityTypeResponse;
import com.kursbul.api.dto.reference.DistrictResponse;
import com.kursbul.api.dto.reference.LessonFormatResponse;
import com.kursbul.api.dto.reference.NeighborhoodResponse;
import com.kursbul.api.service.reference.ReferenceDataService;
import com.kursbul.api.util.reference.ReferenceSupport;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Duration;
import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Read-only reference data (doc 14). Needs a logged-in, email-verified account like every other endpoint. */
@Tag(name = "Reference data", description = "Read-only lists: cities, districts, branches, enums (docs/14)")
@RestController
@RequestMapping("/api/v1/reference")
public class ReferenceDataController {

    /** private: the responses need a login, so shared caches (proxies, CDNs) must not store them. */
    private static final CacheControl CACHE = CacheControl.maxAge(Duration.ofHours(1)).cachePrivate();

    private final ReferenceDataService service;

    public ReferenceDataController(ReferenceDataService service) {
        this.service = service;
    }

    private static <T> ResponseEntity<T> ok(T body) {
        return ResponseEntity.ok().cacheControl(CACHE).body(body);
    }

    @Operation(summary = "List the 81 cities")
    @GetMapping("/cities")
    public ResponseEntity<List<CityResponse>> cities() {
        return ok(service.cities());
    }

    @Operation(summary = "List districts of a city")
    @GetMapping("/cities/{cityId}/districts")
    public ResponseEntity<List<DistrictResponse>> districts(@PathVariable Integer cityId) {
        return ok(service.districts(cityId));
    }

    @Operation(summary = "List neighborhoods of a district")
    @GetMapping("/districts/{districtId}/neighborhoods")
    public ResponseEntity<List<NeighborhoodResponse>> neighborhoods(@PathVariable Integer districtId) {
        return ok(service.neighborhoods(districtId));
    }

    @Operation(summary = "List course types")
    @GetMapping("/course-types")
    public ResponseEntity<List<CourseTypeResponse>> courseTypes() {
        return ok(service.courseTypes());
    }

    @Operation(summary = "List branch categories (optional type filter)")
    @GetMapping("/branch-categories")
    public ResponseEntity<List<BranchCategoryResponse>> branchCategories(@RequestParam(required = false) String type) {
        return ok(service.branchCategories(ReferenceSupport.parseCourseType(type)));
    }

    @Operation(summary = "List branches (filter by type, category, featured)")
    @GetMapping("/branches")
    public ResponseEntity<List<BranchResponse>> branches(@RequestParam(required = false) String type,
                                                         @RequestParam(required = false) Integer categoryId,
                                                         @RequestParam(required = false) Boolean featured) {
        return ok(service.branches(ReferenceSupport.parseCourseType(type), categoryId, featured));
    }

    @Operation(summary = "Get one branch with its details")
    @GetMapping("/branches/{branchId}")
    public ResponseEntity<BranchDetailResponse> branch(@PathVariable Integer branchId) {
        return ok(service.branch(branchId));
    }

    @Operation(summary = "List disability types")
    @GetMapping("/disability-types")
    public ResponseEntity<List<DisabilityTypeResponse>> disabilityTypes() {
        return ok(service.disabilityTypes());
    }

    @Operation(summary = "List lesson formats")
    @GetMapping("/lesson-formats")
    public ResponseEntity<List<LessonFormatResponse>> lessonFormats() {
        return ok(service.lessonFormats());
    }
}
