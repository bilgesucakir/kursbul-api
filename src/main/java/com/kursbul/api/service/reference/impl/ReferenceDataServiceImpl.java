package com.kursbul.api.service.reference.impl;

import com.kursbul.api.dto.reference.BranchCategoryResponse;
import com.kursbul.api.dto.reference.BranchDetailResponse;
import com.kursbul.api.dto.reference.BranchResponse;
import com.kursbul.api.dto.reference.CityResponse;
import com.kursbul.api.dto.reference.CourseTypeResponse;
import com.kursbul.api.dto.reference.DisabilityTypeResponse;
import com.kursbul.api.dto.reference.DistrictResponse;
import com.kursbul.api.dto.reference.LessonFormatResponse;
import com.kursbul.api.dto.reference.NeighborhoodResponse;
import com.kursbul.api.dto.reference.SubBranchResponse;
import com.kursbul.api.entity.common.enums.DisabilityType;
import com.kursbul.api.entity.course.enums.LessonFormat;
import com.kursbul.api.entity.reference.BranchCategoryEntity;
import com.kursbul.api.entity.reference.BranchEntity;
import com.kursbul.api.entity.reference.DistrictEntity;
import com.kursbul.api.entity.reference.SubBranchEntity;
import com.kursbul.api.entity.reference.enums.CourseType;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.repository.reference.BranchAliasRepository;
import com.kursbul.api.repository.reference.BranchCategoryRepository;
import com.kursbul.api.repository.reference.BranchRepository;
import com.kursbul.api.repository.reference.CityRepository;
import com.kursbul.api.repository.reference.DistrictRepository;
import com.kursbul.api.repository.reference.NeighborhoodRepository;
import com.kursbul.api.repository.reference.SubBranchRepository;
import com.kursbul.api.service.reference.ReferenceDataService;
import java.text.Collator;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Read-only reference data. It only changes through migrations, so every list is built once (on first use) and kept
 * in memory as an immutable snapshot until the app restarts. Unknown ids are never cached (they throw before storing).
 * Lists are sorted with a Turkish {@link Collator} so that C, Ç, G, Ğ, I, İ, O, Ö, S, Ş, U, Ü sort the Turkish way.
 */
@Service
public class ReferenceDataServiceImpl implements ReferenceDataService {

    private static final Locale TR = Locale.forLanguageTag("tr-TR");

    private final CityRepository cities;
    private final DistrictRepository districts;
    private final NeighborhoodRepository neighborhoods;
    private final BranchCategoryRepository categories;
    private final BranchRepository branches;
    private final SubBranchRepository subBranches;
    private final BranchAliasRepository aliases;

    private final Map<String, Object> cache = new ConcurrentHashMap<>();

    public ReferenceDataServiceImpl(CityRepository cities, DistrictRepository districts, NeighborhoodRepository neighborhoods,
                                    BranchCategoryRepository categories, BranchRepository branches,
                                    SubBranchRepository subBranches, BranchAliasRepository aliases) {
        this.cities = cities;
        this.districts = districts;
        this.neighborhoods = neighborhoods;
        this.categories = categories;
        this.branches = branches;
        this.subBranches = subBranches;
        this.aliases = aliases;
    }

    @SuppressWarnings("unchecked")
    private <T> T cached(String key, Supplier<T> loader) {
        return (T) cache.computeIfAbsent(key, k -> loader.get());
    }

    private static Collator turkishCollator() {
        // Collator instances are not thread-safe, so every sort makes its own.
        Collator c = Collator.getInstance(TR);
        c.setStrength(Collator.TERTIARY);
        return c;
    }

    // ---- Geography ----

    @Override
    @Transactional(readOnly = true)
    public List<CityResponse> cities() {
        return cached("cities", () -> cities.findAllByOrderByPlateCodeAsc().stream()
                .map(c -> new CityResponse(c.getId(), c.getSlug(), c.getName(), c.getPlateCode())).toList());
    }

    @Override
    @Transactional(readOnly = true)
    public List<DistrictResponse> districts(Integer cityId) {
        if (!cities.existsById(cityId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "CITY_NOT_FOUND", "The city was not found.");
        }
        return cached("districts:" + cityId, () -> {
            Collator collator = turkishCollator();
            return districts.findByCity_Id(cityId).stream()
                    .sorted(Comparator.comparing(DistrictEntity::getName, collator))
                    .map(d -> new DistrictResponse(d.getId(), d.getSlug(), d.getName(),
                            d.getCentroid() == null ? null
                                    : new DistrictResponse.Centroid(d.getCentroid().getY(), d.getCentroid().getX())))
                    .toList();
        });
    }

    @Override
    @Transactional(readOnly = true)
    public List<NeighborhoodResponse> neighborhoods(Integer districtId) {
        if (!districts.existsById(districtId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "DISTRICT_NOT_FOUND", "The district was not found.");
        }
        return cached("neighborhoods:" + districtId, () -> {
            Collator collator = turkishCollator();
            return neighborhoods.findByDistrict_Id(districtId).stream()
                    .sorted(Comparator.comparing(n -> n.getName(), collator))
                    .map(n -> new NeighborhoodResponse(n.getId(), n.getSlug(), n.getName()))
                    .toList();
        });
    }

    // ---- Enum lists ----

    @Override
    public List<CourseTypeResponse> courseTypes() {
        return cached("courseTypes", () -> Arrays.stream(CourseType.values()).map(t -> switch (t) {
            case SPORTS -> new CourseTypeResponse(t.name(), "Spor", "Sports");
            case ART -> new CourseTypeResponse(t.name(), "Sanat", "Art");
            case MUSIC -> new CourseTypeResponse(t.name(), "Müzik", "Music");
            case CRAFTS_HOBBIES -> new CourseTypeResponse(t.name(), "El İşi & Hobi", "Crafts & Hobbies");
            case EDUCATION -> new CourseTypeResponse(t.name(), "Eğitim", "Education");
        }).toList());
    }

    @Override
    public List<DisabilityTypeResponse> disabilityTypes() {
        return cached("disabilityTypes", () -> Arrays.stream(DisabilityType.values()).map(t -> switch (t) {
            case PHYSICAL -> new DisabilityTypeResponse(t.name(), "Fiziksel / Hareket", "Physical / mobility");
            case VISUAL -> new DisabilityTypeResponse(t.name(), "Görme", "Visual");
            case HEARING -> new DisabilityTypeResponse(t.name(), "İşitme", "Hearing");
            case INTELLECTUAL -> new DisabilityTypeResponse(t.name(), "Zihinsel", "Intellectual");
            case AUTISM_SPECTRUM -> new DisabilityTypeResponse(t.name(), "Otizm spektrumu", "Autism spectrum");
            case OTHER -> new DisabilityTypeResponse(t.name(), "Diğer", "Other");
        }).toList());
    }

    @Override
    public List<LessonFormatResponse> lessonFormats() {
        return cached("lessonFormats", () -> Arrays.stream(LessonFormat.values()).map(f -> switch (f) {
            case ONE_TO_ONE -> new LessonFormatResponse(f.name(), "Birebir", "One to one");
            case GROUP -> new LessonFormatResponse(f.name(), "Grup", "Group");
        }).toList());
    }

    // ---- Branches ----

    @Override
    public void evictBranches() {
        cache.remove("branches");
        cache.remove("branchCategories");
    }

    @Override
    @Transactional(readOnly = true)
    public List<BranchCategoryResponse> branchCategories(CourseType type) {
        List<BranchCategoryResponse> all = cached("branchCategories", () -> categories.findByActiveTrue().stream()
                .sorted(Comparator.comparing(BranchCategoryEntity::getType)
                        .thenComparing(BranchCategoryEntity::getSortOrder)
                        .thenComparing(BranchCategoryEntity::getId))
                .map(c -> new BranchCategoryResponse(c.getId(), c.getSlug(), c.getType().name(), c.getNameTr(),
                        c.getNameEn(), c.getSortOrder()))
                .toList());
        return type == null ? all : all.stream().filter(c -> c.type().equals(type.name())).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<BranchResponse> branches(CourseType type, Integer categoryId, Boolean featured) {
        return branchSnapshot().list().stream()
                .filter(b -> type == null || b.type().equals(type.name()))
                .filter(b -> categoryId == null || b.categoryId().equals(categoryId))
                .filter(b -> featured == null || b.featured() == featured)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public BranchDetailResponse branch(Integer branchId) {
        BranchDetailResponse detail = branchSnapshot().byId().get(branchId);
        if (detail == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "BRANCH_NOT_FOUND", "The branch was not found.");
        }
        return detail;
    }

    private record BranchSnapshot(List<BranchResponse> list, Map<Integer, BranchDetailResponse> byId) {
    }

    /** Three queries in total (branches, sub-branches, aliases), grouped in memory. */
    private BranchSnapshot branchSnapshot() {
        return cached("branches", () -> {
            Collator collator = turkishCollator();
            Map<Integer, List<SubBranchResponse>> subsByBranch = subBranches.findActiveWithBranch().stream()
                    .sorted(Comparator.comparing(SubBranchEntity::getNameTr, collator))
                    .collect(Collectors.groupingBy(s -> s.getBranch().getId(), Collectors.mapping(
                            s -> new SubBranchResponse(s.getId(), s.getSlug(), s.getNameTr(), s.getNameEn()),
                            Collectors.toList())));
            Map<Integer, List<String>> aliasesByBranch = aliases.findAllWithBranch().stream()
                    .map(a -> Map.entry(a.getBranch().getId(), a.getAlias()))
                    .sorted(Map.Entry.comparingByValue(collator))
                    .collect(Collectors.groupingBy(Map.Entry::getKey, Collectors.mapping(Map.Entry::getValue,
                            Collectors.toList())));
            List<BranchEntity> sorted = branches.findActiveWithCategory().stream()
                    .sorted(Comparator.comparing(BranchEntity::getNameTr, collator))
                    .toList();
            List<BranchDetailResponse> details = sorted.stream().map(b -> new BranchDetailResponse(
                    b.getId(), b.getSlug(), b.getCategory().getId(), b.getCategory().getType().name(), b.getNameTr(),
                    b.getNameEn(), Boolean.TRUE.equals(b.getFeatured()),
                    List.copyOf(subsByBranch.getOrDefault(b.getId(), List.of())),
                    List.copyOf(aliasesByBranch.getOrDefault(b.getId(), List.of())))).toList();
            List<BranchResponse> list = details.stream().map(d -> new BranchResponse(d.id(), d.slug(), d.categoryId(),
                    d.type(), d.nameTr(), d.nameEn(), d.featured(), d.subBranches())).toList();
            Map<Integer, BranchDetailResponse> byId = details.stream().collect(Collectors.toUnmodifiableMap(
                    BranchDetailResponse::id, Function.identity()));
            return new BranchSnapshot(list, byId);
        });
    }
}
