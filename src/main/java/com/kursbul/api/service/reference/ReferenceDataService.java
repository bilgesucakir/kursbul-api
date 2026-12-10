package com.kursbul.api.service.reference;

import com.kursbul.api.dto.reference.BranchCategoryResponse;
import com.kursbul.api.dto.reference.BranchDetailResponse;
import com.kursbul.api.dto.reference.BranchResponse;
import com.kursbul.api.dto.reference.CityResponse;
import com.kursbul.api.dto.reference.CourseTypeResponse;
import com.kursbul.api.dto.reference.DisabilityTypeResponse;
import com.kursbul.api.dto.reference.DistrictResponse;
import com.kursbul.api.dto.reference.LessonFormatResponse;
import com.kursbul.api.dto.reference.NeighborhoodResponse;
import com.kursbul.api.entity.reference.enums.CourseType;
import java.text.Collator;
import java.util.List;

/**
 * Read-only reference data. It only changes through migrations, so every list is built once (on first use) and kept
 * in memory as an immutable snapshot until the app restarts. Unknown ids are never cached (they throw before storing).
 * Lists are sorted with a Turkish {@link Collator} so that C, Ç, G, Ğ, I, İ, O, Ö, S, Ş, U, Ü sort the Turkish way.
 */
public interface ReferenceDataService {

    List<CityResponse> cities();

    List<DistrictResponse> districts(Integer cityId);

    List<NeighborhoodResponse> neighborhoods(Integer districtId);

    List<CourseTypeResponse> courseTypes();

    List<DisabilityTypeResponse> disabilityTypes();

    List<LessonFormatResponse> lessonFormats();

    List<BranchCategoryResponse> branchCategories(CourseType type);

    List<BranchResponse> branches(CourseType type, Integer categoryId, Boolean featured);

    BranchDetailResponse branch(Integer branchId);

    /** Forgets the cached branch and category snapshots; the next read rebuilds them. Called after an admin added a branch or sub-branch. */
    void evictBranches();
}
