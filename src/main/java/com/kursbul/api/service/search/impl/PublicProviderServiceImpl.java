package com.kursbul.api.service.search.impl;

import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.dto.image.ImageResponse;
import com.kursbul.api.dto.search.CourseCardResponse;
import com.kursbul.api.dto.search.ExactVenueResponse;
import com.kursbul.api.dto.search.PlaceResponse;
import com.kursbul.api.dto.search.ProviderCardResponse;
import com.kursbul.api.dto.search.ProviderContactResponse;
import com.kursbul.api.dto.search.PublicProviderResponse;
import com.kursbul.api.dto.search.PublicTransitStopResponse;
import com.kursbul.api.entity.common.enums.DisabilityType;
import com.kursbul.api.entity.image.enums.ImageKind;
import com.kursbul.api.entity.location.enums.AccessibilityFeature;
import com.kursbul.api.entity.provider.ProviderEntity;
import com.kursbul.api.entity.provider.enums.ProviderDisabilityApproach;
import com.kursbul.api.entity.provider.enums.ProviderType;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.repository.provider.ProviderRepository;
import com.kursbul.api.repository.provider.ProviderWorkingDayRepository;
import com.kursbul.api.util.provider.WorkingHoursRules;
import com.kursbul.api.service.image.support.ImageViews;
import com.kursbul.api.service.search.PublicProviderService;
import com.kursbul.api.service.search.support.CourseCardQueries;
import com.kursbul.api.util.Text;
import com.kursbul.api.util.search.CourseFilters;
import com.kursbul.api.util.search.PublicVenuePhotos;
import com.kursbul.api.service.search.support.PublicVisibilitySql;
import com.kursbul.api.util.search.PublicVisibility;
import com.kursbul.api.util.search.PublicTransitStops;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Public provider browsing (doc 18): search and the public page. Only active providers (see {@link PublicVisibility});
 * anything else answers 404 PROVIDER_NOT_FOUND, like an id that does not exist. Contact data (phone, email), key
 * people and members are never part of the public answers.
 */
@Service
public class PublicProviderServiceImpl implements PublicProviderService {

    static final int MAX_PAGE_COURSES = 50;
    private static final int MAX_PLACES_ON_CARD = 5;
    private static final int SHORT_DESCRIPTION_LENGTH = 200;

    private final CourseCardQueries queries;
    private final ProviderRepository providers;
    private final ImageViews images;
    private final PublicVisibilitySql publicSql;
    private final ProviderWorkingDayRepository workingDays;

    public PublicProviderServiceImpl(CourseCardQueries queries, ProviderRepository providers, ImageViews images,
                                     PublicVisibilitySql publicSql, ProviderWorkingDayRepository workingDays) {
        this.workingDays = workingDays;
        this.publicSql = publicSql;
        this.queries = queries;
        this.providers = providers;
        this.images = images;
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<ProviderCardResponse> search(String q, List<ProviderType> types, Integer cityId, Integer districtId,
                                                     int page, int size) {
        List<String> tokens = CourseFilters.tokens(q);
        MapSqlParameterSource params = new MapSqlParameterSource();
        StringBuilder where = new StringBuilder(" where " + publicSql.providerActive());
        int n = 0;
        for (String token : tokens) {
            String name = "t" + n++;
            params.addValue(name, "%" + Text.escapeLike(token) + "%");
            where.append(" and fold_tr(p.name) like :").append(name).append(" escape '\\'");
        }
        if (types != null && !types.isEmpty()) {
            params.addValue("types", types.stream().map(Enum::name).toList());
            where.append(" and p.provider_type in (:types)");
        }
        if (cityId != null || districtId != null) {
            // Where the provider has a venue, or lists a service area.
            String venue = "select 1 from location l join district d on d.id = l.district_id where l.provider_id = p.id";
            String area = "select 1 from provider_service_area sa join district d on d.id = sa.district_id where sa.provider_id = p.id";
            StringBuilder filter = new StringBuilder();
            if (districtId != null) {
                params.addValue("district", districtId);
                filter.append(" and d.id = :district");
            }
            if (cityId != null) {
                params.addValue("city", cityId);
                filter.append(" and d.city_id = :city");
            }
            where.append(" and (exists (").append(venue).append(filter).append(") or exists (").append(area).append(filter).append("))");
        }
        Long total = queries.jdbc().queryForObject("select count(*) from provider p" + where, params, Long.class);
        long totalElements = total == null ? 0 : total;
        MapSqlParameterSource pageParams = new MapSqlParameterSource(params.getValues());
        pageParams.addValue("limit", size);
        pageParams.addValue("offset", (long) page * size);
        List<Object[]> rows = new ArrayList<>();
        queries.jdbc().query("select p.id, p.name, p.provider_type, p.description, p.works_with_disabilities, p.disability_approach, "
                + "(select count(*) from course c where c.provider_id = p.id and c.status = 'PUBLISHED') as course_count "
                + "from provider p" + where + " order by fold_tr(p.name), p.id limit :limit offset :offset", pageParams, rs -> {
            String approach = rs.getString("disability_approach");
            rows.add(new Object[] {rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("provider_type"),
                    rs.getString("description"), rs.getObject("works_with_disabilities"), approach, rs.getLong("course_count")});
        });
        List<UUID> ids = rows.stream().map(r -> (UUID) r[0]).toList();
        Map<UUID, List<PlaceResponse>> places = placesOf(ids);
        List<ProviderCardResponse> items = new ArrayList<>();
        for (Object[] r : rows) {
            UUID id = (UUID) r[0];
            items.add(new ProviderCardResponse(id, (String) r[1], ProviderType.valueOf((String) r[2]),
                    shorten((String) r[3]), places.getOrDefault(id, List.of()), (Long) r[6], (Boolean) r[4],
                    r[5] == null ? null : ProviderDisabilityApproach.valueOf((String) r[5])));
        }
        int totalPages = (int) ((totalElements + size - 1) / size);
        return new PageResponse<>(items, page, size, totalElements, totalPages);
    }

    @Override
    @Transactional(readOnly = true)
    public PublicProviderResponse get(UUID providerId) {
        MapSqlParameterSource p = new MapSqlParameterSource("id", providerId);
        Boolean active = queries.jdbc().queryForObject("select exists (select 1 from provider p where p.id = :id and "
                + publicSql.providerActive() + ")", p, Boolean.class);
        ProviderEntity e = Boolean.TRUE.equals(active) ? providers.findById(providerId).orElse(null) : null;
        if (e == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "PROVIDER_NOT_FOUND", "Provider not found.");
        }
        Map<String, String> social = null;
        if (e.getSocialLinks() != null) {
            social = new LinkedHashMap<>();
            for (Map.Entry<String, Object> s : e.getSocialLinks().entrySet()) {
                social.put(s.getKey(), String.valueOf(s.getValue()));
            }
        }
        List<DisabilityType> types = queries.jdbc().queryForList("select disability_type from provider_disability_type "
                + "where provider_id = :id order by disability_type", p, String.class).stream().map(DisabilityType::valueOf).toList();

        Map<ImageKind, ImageResponse> pictures = images.providerImages(providerId);
        MapSqlParameterSource coursesParams = new MapSqlParameterSource("providerId", providerId);
        List<CourseCardResponse> courses = queries.fetch(" and c.provider_id = :providerId", "0", false,
                "c.published_at desc, c.id", coursesParams, MAX_PAGE_COURSES, 0);
        long courseCount = queries.count(" and c.provider_id = :providerId", new MapSqlParameterSource("providerId", providerId));

        return new PublicProviderResponse(e.getId(), e.getName(), e.getProviderType(), e.getDescription(), new ProviderContactResponse(e.getPhone(), e.getEmail()), e.getWebsite(), social,
                WorkingHoursRules.toResponse(e.getPublicHolidaysClosed(), workingDays.findByProviderId(providerId)),
                e.getWorkingHoursText(), e.getAgeMin(), e.getAgeMax(), e.getActivitiesText(), e.getActiveAthleteCount(),
                e.getWorksWithDisabilities(), e.getDisabilityApproach(), types, e.getStaffExperienceText(), e.getDisabilityNotes(),
                e.getDisabilityOtherText(), pictures.get(ImageKind.PROVIDER_LOGO), pictures.get(ImageKind.PROVIDER_COVER), venues(p), serviceAreas(p), courseCount, courses);
    }

    // ---------------------------------------------------------------- helpers

    private List<PublicProviderResponse.VenueResponse> venues(MapSqlParameterSource p) {
        Map<UUID, Map<AccessibilityFeature, Boolean>> accessibility = new HashMap<>();
        queries.jdbc().query("select la.location_id, la.feature, la.available from location_accessibility la "
                + "join location l on l.id = la.location_id where l.provider_id = :id", p, rs -> {
            accessibility.computeIfAbsent(rs.getObject("location_id", UUID.class), k -> new EnumMap<>(AccessibilityFeature.class))
                    .put(AccessibilityFeature.valueOf(rs.getString("feature")), rs.getBoolean("available"));
        });
        Map<UUID, List<PublicTransitStopResponse>> stops = new HashMap<>();
        queries.jdbc().query("select " + PublicTransitStops.COLUMNS + " from location_transit_stop s join location l on l.id = s.location_id "
                + "where l.provider_id = :id and " + PublicTransitStops.VISIBLE + " order by " + PublicTransitStops.ORDER, p, rs -> {
            stops.computeIfAbsent(rs.getObject("location_id", UUID.class), k -> new ArrayList<>()).add(PublicTransitStops.read(rs));
        });
        // A photo of the building would reveal a hidden venue: only venues that show their exact address have photos here (doc 25).
        List<UUID> exactVenueIds = queries.jdbc().queryForList("select l.id from location l where l.provider_id = :id and " + PublicVenuePhotos.VISIBLE, p, UUID.class);
        Map<UUID, List<ImageResponse>> venuePhotos = images.locationPhotos(exactVenueIds);
        List<PublicProviderResponse.VenueResponse> venues = new ArrayList<>();
        queries.jdbc().query("select l.id, l.is_primary, l.other_accessibility_text, "
                + "case when l.show_exact_address then l.label end as x_label, case when l.show_exact_address then l.address_line end as x_address, "
                + "l.show_exact_address as x_shown, case when l.show_exact_address and l.has_coordinates then ST_Y(cast(l.geo as geometry)) end as x_lat, case when l.show_exact_address and l.has_coordinates then ST_X(cast(l.geo as geometry)) end as x_lon, ci.id as city_id, ci.name as city_name, "
                + "d.id as district_id, d.name as district_name, nb.name as neighborhood_name from location l "
                + "join district d on d.id = l.district_id join city ci on ci.id = d.city_id "
                + "left join neighborhood nb on nb.id = l.neighborhood_id where l.provider_id = :id "
                + "order by l.is_primary desc, l.created_at, l.id", p, rs -> {
            UUID id = rs.getObject("id", UUID.class);
            ExactVenueResponse exact = null;
            if (rs.getBoolean("x_shown")) {
                double xLat = rs.getDouble("x_lat");
                Double lat = rs.wasNull() ? null : xLat;
                double xLon = rs.getDouble("x_lon");
                Double lon = rs.wasNull() ? null : xLon;
                exact = new ExactVenueResponse(rs.getString("x_label"), rs.getString("x_address"), lat, lon);
            }
            venues.add(new PublicProviderResponse.VenueResponse(
                    new PlaceResponse(rs.getInt("city_id"), rs.getString("city_name"), rs.getInt("district_id"),
                            rs.getString("district_name"), rs.getString("neighborhood_name")),
                    exact, rs.getBoolean("is_primary"), accessibility.getOrDefault(id, new EnumMap<>(AccessibilityFeature.class)),
                    rs.getString("other_accessibility_text"), stops.getOrDefault(id, List.of()),
                    exact != null ? venuePhotos.getOrDefault(id, List.of()) : List.of()));
        });
        return venues;
    }

    private List<PlaceResponse> serviceAreas(MapSqlParameterSource p) {
        List<PlaceResponse> out = new ArrayList<>();
        queries.jdbc().query("select ci.id as city_id, ci.name as city_name, d.id as district_id, d.name as district_name "
                + "from provider_service_area sa join district d on d.id = sa.district_id join city ci on ci.id = d.city_id "
                + "where sa.provider_id = :id order by ci.name, d.name", p, rs -> {
            out.add(new PlaceResponse(rs.getInt("city_id"), rs.getString("city_name"), rs.getInt("district_id"),
                    rs.getString("district_name"), null));
        });
        return out;
    }

    /** Distinct districts of the venues and service areas of the providers, at most five each, venues first. */
    private Map<UUID, List<PlaceResponse>> placesOf(List<UUID> ids) {
        Map<UUID, List<PlaceResponse>> out = new HashMap<>();
        if (ids.isEmpty()) {
            return out;
        }
        Map<UUID, Set<Integer>> seen = new HashMap<>();
        queries.jdbc().query("select provider_id, city_id, city_name, district_id, district_name from ("
                + "select l.provider_id, ci.id as city_id, ci.name as city_name, d.id as district_id, d.name as district_name, 0 as src "
                + "from location l join district d on d.id = l.district_id join city ci on ci.id = d.city_id where l.provider_id in (:ids) "
                + "union all "
                + "select sa.provider_id, ci.id, ci.name, d.id, d.name, 1 from provider_service_area sa "
                + "join district d on d.id = sa.district_id join city ci on ci.id = d.city_id where sa.provider_id in (:ids)) x "
                + "order by provider_id, src, city_name, district_name", new MapSqlParameterSource("ids", ids), rs -> {
            UUID provider = rs.getObject("provider_id", UUID.class);
            int district = rs.getInt("district_id");
            List<PlaceResponse> list = out.computeIfAbsent(provider, k -> new ArrayList<>());
            if (list.size() < MAX_PLACES_ON_CARD && seen.computeIfAbsent(provider, k -> new LinkedHashSet<>()).add(district)) {
                list.add(new PlaceResponse(rs.getInt("city_id"), rs.getString("city_name"), district, rs.getString("district_name"), null));
            }
        });
        return out;
    }

    private static String shorten(String text) {
        if (text == null) {
            return null;
        }
        String t = text.strip();
        return t.length() <= SHORT_DESCRIPTION_LENGTH ? t : t.substring(0, SHORT_DESCRIPTION_LENGTH).stripTrailing() + "…";
    }
}
