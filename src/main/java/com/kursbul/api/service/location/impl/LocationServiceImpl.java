package com.kursbul.api.service.location.impl;

import com.kursbul.api.dto.image.ImageResponse;
import com.kursbul.api.dto.location.LocationRequest;
import com.kursbul.api.dto.location.LocationResponse;
import com.kursbul.api.dto.location.TransitStopRequest;
import com.kursbul.api.dto.location.TransitStopResponse;
import com.kursbul.api.entity.course.enums.CourseStatus;
import com.kursbul.api.entity.course.enums.LocationMode;
import com.kursbul.api.entity.location.LocationAccessibilityEntity;
import com.kursbul.api.entity.location.LocationAccessibilityId;
import com.kursbul.api.entity.location.LocationEntity;
import com.kursbul.api.entity.location.LocationTransitStopEntity;
import com.kursbul.api.entity.location.enums.AccessibilityFeature;
import com.kursbul.api.entity.location.enums.TransitSource;
import com.kursbul.api.entity.location.enums.WheelchairAccess;
import com.kursbul.api.entity.provider.ProviderEntity;
import com.kursbul.api.entity.reference.DistrictEntity;
import com.kursbul.api.entity.reference.NeighborhoodEntity;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.repository.course.CourseRepository;
import com.kursbul.api.repository.location.LocationAccessibilityRepository;
import com.kursbul.api.repository.location.LocationRepository;
import com.kursbul.api.repository.location.LocationTransitStopRepository;
import com.kursbul.api.repository.reference.DistrictRepository;
import com.kursbul.api.repository.reference.NeighborhoodRepository;
import com.kursbul.api.security.Caller;
import com.kursbul.api.service.activitylog.ActivityLogService;
import com.kursbul.api.service.image.support.ImageViews;
import com.kursbul.api.service.membership.EntitlementService;
import com.kursbul.api.service.location.LocationService;
import com.kursbul.api.service.provider.support.ProviderAccess;
import com.kursbul.api.util.Text;
import com.kursbul.api.util.location.GeoMath;
import com.kursbul.api.util.location.LocationRules;
import com.kursbul.api.util.activitylog.ActivityActions;
import com.kursbul.api.util.provider.ProviderSupport;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.Point;
import org.locationtech.jts.geom.PrecisionModel;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Locations of a provider and their nearby transit stops (doc 02 "Location", doc 15). Owners (and admins) change them,
 * every member reads them. Every id in a path is looked up together with the provider id, so another provider's
 * location is a 404, never a leak.
 */
@Service
public class LocationServiceImpl implements LocationService {

    /** Rough bounding box of Turkey, a little generous. A sanity check, not a border check. */
    static final double MIN_LAT = 35.5;
    static final double MAX_LAT = 42.5;
    static final double MIN_LON = 25.5;
    static final double MAX_LON = 45.0;
    static final int MAX_LOCATIONS = 30;
    static final int MAX_STOPS_PER_LOCATION = 30;

    private static final GeometryFactory GEOMETRY = new GeometryFactory(new PrecisionModel(), 4326);

    private final LocationRepository locations;
    private final LocationAccessibilityRepository accessibility;
    private final LocationTransitStopRepository stops;
    private final CourseRepository courses;
    private final DistrictRepository districts;
    private final NeighborhoodRepository neighborhoods;
    private final ProviderAccess access;
    private final ActivityLogService activity;
    private final EntityManager em;
    private final Clock clock;
    private final ImageViews imageViews;
    private final EntitlementService entitlements;

    public LocationServiceImpl(LocationRepository locations, LocationAccessibilityRepository accessibility,
                               LocationTransitStopRepository stops, CourseRepository courses, DistrictRepository districts,
                               NeighborhoodRepository neighborhoods,
                               ProviderAccess access, ActivityLogService activity, EntityManager em, Clock clock,
                               ImageViews imageViews, EntitlementService entitlements) {
        this.imageViews = imageViews;
        this.entitlements = entitlements;
        this.locations = locations;
        this.accessibility = accessibility;
        this.stops = stops;
        this.courses = courses;
        this.districts = districts;
        this.neighborhoods = neighborhoods;
        this.access = access;
        this.activity = activity;
        this.em = em;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public List<LocationResponse> list(UUID providerId) {
        access.load(providerId);
        return toResponses(locations.findAllOfProvider(providerId));
    }

    @Override
    @Transactional(readOnly = true)
    public LocationResponse get(UUID providerId, UUID locationId) {
        access.load(providerId);
        return toResponses(List.of(find(providerId, locationId))).get(0);
    }

    @Override
    @Transactional
    public LocationResponse create(UUID providerId, LocationRequest req) {
        ProviderEntity provider = access.load(providerId);
        Checked c = check(req);
        entitlements.requireBelowLimit(providerId, com.kursbul.api.entity.plan.enums.FeatureKey.MAX_LOCATIONS, locations.countByProvider_Id(providerId));
        if (locations.countByProvider_Id(providerId) >= MAX_LOCATIONS) {
            throw new ApiException(HttpStatus.CONFLICT, "LOCATION_LIMIT_REACHED", "A provider can have at most 30 locations.");
        }
        boolean primary = Boolean.TRUE.equals(req.primary());
        if (primary) {
            locations.clearPrimary(providerId); // first, so the one-primary index is never violated
        }
        LocationEntity l = new LocationEntity();
        l.setProvider(provider);
        applyFields(l, req, c);
        l.setPrimary(primary);
        locations.saveAndFlush(l);
        upsertAnswers(l, c.answers());

        activity.record(Caller.accountId(), access.actorRole(providerId), providerId, null, ActivityActions.LOCATION_CREATED,
                ActivityActions.TARGET_LOCATION, l.getId(), Map.of("primary", primary));
        return toResponses(List.of(l)).get(0);
    }

    @Override
    @Transactional
    public LocationResponse update(UUID providerId, UUID locationId, LocationRequest req) {
        LocationEntity l = find(providerId, locationId);
        if (req.version() == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VERSION_REQUIRED", "Send the version you are editing.");
        }
        if (!req.version().equals(l.getVersion())) {
            throw ProviderSupport.staleVersion();
        }
        Checked c = check(req);
        boolean primary = Boolean.TRUE.equals(req.primary());
        if (primary && !Boolean.TRUE.equals(l.getPrimary())) {
            locations.clearPrimaryExcept(providerId, l.getId()); // before this location is changed
        }

        List<String> changed = new ArrayList<>();
        changed(changed, "label", l.getLabel(), Text.trimToNull(req.label()));
        changed(changed, "addressLine", l.getAddressLine(), Text.trimToNull(req.addressLine()));
        changed(changed, "showExactAddress", Boolean.TRUE.equals(l.getShowExactAddress()), c.showExact());
        changed(changed, "district", l.getDistrict().getId(), c.district().getId());
        changed(changed, "neighborhood", l.getNeighborhood() == null ? null : l.getNeighborhood().getId(),
                c.neighborhood() == null ? null : c.neighborhood().getId());
        changed(changed, "coordinates", List.of(l.getGeo().getY(), l.getGeo().getX()), List.of(c.geo().getY(), c.geo().getX()));
        changed(changed, "primary", Boolean.TRUE.equals(l.getPrimary()), primary);
        changed(changed, "otherAccessibilityText", l.getOtherAccessibilityText(), Text.trimToNull(req.otherAccessibilityText()));
        if (!currentAnswers(l.getId()).equals(c.answers())) {
            changed.add("accessibility");
        }

        applyFields(l, req, c);
        l.setPrimary(primary);
        l.setUpdatedAt(clock.instant()); // always touch the row, so every successful update bumps the version
        locations.saveAndFlush(l);
        upsertAnswers(l, c.answers());

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("fields", changed);
        activity.record(Caller.accountId(), access.actorRole(providerId), providerId, null, ActivityActions.LOCATION_UPDATED,
                ActivityActions.TARGET_LOCATION, l.getId(), details);
        return toResponses(List.of(l)).get(0);
    }

    /**
     * Deletes the location; its accessibility answers and transit stops go with it (database cascade). A location used by
     * a course that is not archived cannot be deleted (409 LOCATION_IN_USE). Archived courses (history) do not block it:
     * they are detached and become "to be agreed" (course.location_id has no cascade).
     */
    @Override
    @Transactional
    public void delete(UUID providerId, UUID locationId) {
        LocationEntity l = find(providerId, locationId);
        if (courses.existsByLocation_IdAndStatusNot(locationId, CourseStatus.ARCHIVED)) {
            throw new ApiException(HttpStatus.CONFLICT, "LOCATION_IN_USE",
                    "A course uses this location. Move or archive the course first.");
        }
        courses.detachLocation(locationId, LocationMode.TO_BE_AGREED);
        locations.delete(l);
        locations.flush();
        activity.record(Caller.accountId(), access.actorRole(providerId), providerId, null, ActivityActions.LOCATION_DELETED,
                ActivityActions.TARGET_LOCATION, locationId, null);
    }

    // ---------------------------------------------------------------- transit stops

    @Override
    @Transactional(readOnly = true)
    public List<TransitStopResponse> listStops(UUID providerId, UUID locationId) {
        access.load(providerId);
        find(providerId, locationId);
        return stops.findByLocation_IdInOrderByCreatedAtAsc(List.of(locationId)).stream().map(LocationServiceImpl::toResponse).toList();
    }

    @Override
    @Transactional
    public TransitStopResponse addStop(UUID providerId, UUID locationId, TransitStopRequest req) {
        LocationEntity l = find(providerId, locationId);
        if (stops.countByLocation_Id(locationId) >= MAX_STOPS_PER_LOCATION) {
            throw new ApiException(HttpStatus.CONFLICT, "TRANSIT_STOP_LIMIT_REACHED", "A location can have at most 30 transit stops.");
        }
        LocationTransitStopEntity s = newStop(l, req);
        stops.saveAndFlush(s);
        return toResponse(s);
    }

    /** Replaces every stop of the location with the given ones (the admin route); same rules per stop as {@link #addStop}. */
    @Override
    @Transactional
    public List<TransitStopResponse> replaceStops(UUID providerId, UUID locationId, List<TransitStopRequest> requests) {
        LocationEntity l = find(providerId, locationId);
        List<TransitStopRequest> wanted = requests == null ? List.of() : requests;
        if (wanted.size() > MAX_STOPS_PER_LOCATION) {
            throw new ApiException(HttpStatus.CONFLICT, "TRANSIT_STOP_LIMIT_REACHED", "A location can have at most 30 transit stops.");
        }
        List<LocationTransitStopEntity> fresh = wanted.stream().map(r -> newStop(l, r)).toList();
        stops.deleteAll(stops.findByLocation_IdInOrderByCreatedAtAsc(List.of(locationId)));
        stops.flush();
        List<TransitStopResponse> out = new java.util.ArrayList<>();
        for (LocationTransitStopEntity s : fresh) {
            stops.saveAndFlush(s);
            out.add(toResponse(s));
        }
        return out;
    }

    private LocationTransitStopEntity newStop(LocationEntity l, TransitStopRequest req) {
        LocationTransitStopEntity s = new LocationTransitStopEntity();
        s.setLocation(l);
        s.setStopName(req.stopName().trim());
        s.setMode(req.mode());
        List<String> lines = req.lineRefs() == null ? List.of() : req.lineRefs().stream().map(String::trim).filter(x -> !x.isEmpty()).toList();
        s.setLineRefs(lines.isEmpty() ? null : lines);
        s.setDistanceM(req.distanceM());
        s.setWheelchair(req.wheelchair() == null ? WheelchairAccess.UNKNOWN : req.wheelchair());
        TransitSource source = req.source() == null ? TransitSource.MANUAL : req.source();
        if (source == TransitSource.GTFS) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_TRANSIT_SOURCE", "The source can be MANUAL or OSM.");
        }
        s.setSource(source);
        if (source == TransitSource.OSM) {
            s.setRefreshedAt(clock.instant()); // the provider confirmed an OpenStreetMap suggestion now
        }
        s.setConfirmedByProvider(true);
        return s;
    }

    @Override
    @Transactional
    public void deleteStop(UUID providerId, UUID locationId, UUID stopId) {
        find(providerId, locationId);
        LocationTransitStopEntity s = stops.findByIdAndLocation_Id(stopId, locationId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "TRANSIT_STOP_NOT_FOUND", "Transit stop not found."));
        stops.delete(s);
    }

    // ---------------------------------------------------------------- helpers

    private LocationEntity find(UUID providerId, UUID locationId) {
        return locations.findOfProvider(locationId, providerId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "LOCATION_NOT_FOUND", "Location not found."));
    }

    /** What the request says, after the checks that need the database. */
    private record Checked(DistrictEntity district, NeighborhoodEntity neighborhood, Map<AccessibilityFeature, Boolean> answers,
                           Point geo, boolean showExact, boolean hasCoordinates) {
    }

    private Checked check(LocationRequest req) {
        Map<AccessibilityFeature, Boolean> answers = new EnumMap<>(AccessibilityFeature.class);
        if (req.accessibility() != null) {
            req.accessibility().forEach((k, v) -> {
                if (k != null && v != null) {
                    answers.put(k, v);
                }
            });
        }
        EnumSet<AccessibilityFeature> missing = EnumSet.allOf(AccessibilityFeature.class);
        missing.removeAll(answers.keySet());
        if (!missing.isEmpty()) {
            // Only our own enum names are listed, never request text.
            throw new ApiException(HttpStatus.BAD_REQUEST, "ACCESSIBILITY_INCOMPLETE",
                    "Answer every accessibility question with true or false. Missing: "
                            + missing.stream().map(Enum::name).collect(Collectors.joining(", ")));
        }
        DistrictEntity district = districts.findById(req.districtId())
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "UNKNOWN_DISTRICT", "The district does not exist."));
        NeighborhoodEntity neighborhood = neighborhoods.findById(req.neighborhoodId())
                .filter(n -> n.getDistrict().getId().equals(district.getId()))
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "UNKNOWN_NEIGHBORHOOD",
                        "The neighbourhood does not exist in this district."));
        boolean showExact = Boolean.TRUE.equals(req.showExactAddress());
        if (showExact && Text.trimToNull(req.addressLine()) == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "ADDRESS_REQUIRED", "Showing the exact address needs an address.");
        }
        Point geo = point(req, district);
        boolean hasCoordinates = req.latitude() != null && req.longitude() != null;
        if (showExact && !hasCoordinates) {
            // A venue that shows its exact address must have a real pin (V22): never the district centre.
            throw new ApiException(HttpStatus.BAD_REQUEST, "COORDINATES_REQUIRED",
                    "Showing the exact address needs a pin: send latitude and longitude (suggest one with the geocode route, then drag it).");
        }
        return new Checked(district, neighborhood, answers, geo, showExact, hasCoordinates);
    }

    /** The given coordinates (both or neither, inside Turkey), or else the centre point of the district. */
    private static Point point(LocationRequest req, DistrictEntity district) {
        if (req.latitude() == null && req.longitude() == null) {
            if (district.getCentroid() == null) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "COORDINATES_REQUIRED", "This district has no centre point: send latitude and longitude.");
            }
            return GEOMETRY.createPoint(new Coordinate(district.getCentroid().getX(), district.getCentroid().getY()));
        }
        if (req.latitude() == null || req.longitude() == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "COORDINATES_INCOMPLETE", "Send both latitude and longitude, or neither.");
        }
        double lat = req.latitude();
        double lon = req.longitude();
        if (!Double.isFinite(lat) || !Double.isFinite(lon) || lat < MIN_LAT || lat > MAX_LAT || lon < MIN_LON || lon > MAX_LON) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "LOCATION_OUTSIDE_TURKEY", "The coordinates are not inside Turkey.");
        }
        if (district.getCentroid() != null
                && GeoMath.distanceM(lat, lon, district.getCentroid().getY(), district.getCentroid().getX()) > LocationRules.MAX_PIN_DISTANCE_M) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "COORDINATES_OUTSIDE_DISTRICT", "The pin is too far from the chosen district. Check the district and the pin.");
        }
        return GEOMETRY.createPoint(new Coordinate(lon, lat));
    }

    private static void applyFields(LocationEntity l, LocationRequest req, Checked c) {
        l.setLabel(Text.trimToNull(req.label()));
        l.setAddressLine(Text.trimToNull(req.addressLine()));
        l.setShowExactAddress(c.showExact());
        l.setDistrict(c.district());
        l.setNeighborhood(c.neighborhood());
        l.setGeo(c.geo());
        l.setHasCoordinates(c.hasCoordinates());
        l.setOtherAccessibilityText(Text.trimToNull(req.otherAccessibilityText()));
    }

    private Map<AccessibilityFeature, Boolean> currentAnswers(UUID locationId) {
        Map<AccessibilityFeature, Boolean> out = new EnumMap<>(AccessibilityFeature.class);
        accessibility.findForLocations(List.of(locationId)).forEach(a -> out.put(a.getId().getFeature(), a.getAvailable()));
        return out;
    }

    private void upsertAnswers(LocationEntity l, Map<AccessibilityFeature, Boolean> answers) {
        Map<AccessibilityFeature, LocationAccessibilityEntity> existing = new HashMap<>();
        accessibility.findForLocations(List.of(l.getId())).forEach(a -> existing.put(a.getId().getFeature(), a));
        answers.forEach((feature, available) -> {
            LocationAccessibilityEntity row = existing.get(feature);
            if (row != null) {
                row.setAvailable(available);
            } else {
                row = new LocationAccessibilityEntity();
                row.setId(new LocationAccessibilityId(l.getId(), feature));
                row.setLocation(l);
                row.setAvailable(available);
                em.persist(row);
            }
        });
        em.flush();
    }

    private List<LocationResponse> toResponses(List<LocationEntity> list) {
        if (list.isEmpty()) {
            return List.of();
        }
        List<UUID> ids = list.stream().map(LocationEntity::getId).toList();
        Map<UUID, List<ImageResponse>> photos = imageViews.locationPhotos(ids);
        Map<UUID, Map<AccessibilityFeature, Boolean>> answers = new HashMap<>();
        accessibility.findForLocations(ids).forEach(a -> answers
                .computeIfAbsent(a.getId().getLocationId(), k -> new EnumMap<>(AccessibilityFeature.class))
                .put(a.getId().getFeature(), a.getAvailable()));
        Map<UUID, List<TransitStopResponse>> stopMap = new HashMap<>();
        for (LocationTransitStopEntity s : stops.findByLocation_IdInOrderByCreatedAtAsc(ids)) {
            stopMap.computeIfAbsent(s.getLocation().getId(), k -> new ArrayList<>()).add(toResponse(s));
        }
        List<LocationResponse> out = new ArrayList<>();
        for (LocationEntity l : list) {
            DistrictEntity d = l.getDistrict();
            NeighborhoodEntity n = l.getNeighborhood();
            out.add(new LocationResponse(l.getId(), l.getVersion(), l.getLabel(), l.getAddressLine(), Boolean.TRUE.equals(l.getShowExactAddress()), d.getId(), d.getName(),
                    d.getCity().getId(), d.getCity().getName(), n == null ? null : n.getId(), n == null ? null : n.getName(),
                    l.getGeo().getY(), l.getGeo().getX(), Boolean.TRUE.equals(l.getHasCoordinates()), Boolean.TRUE.equals(l.getPrimary()),
                    answers.getOrDefault(l.getId(), Map.of()), l.getOtherAccessibilityText(),
                    stopMap.getOrDefault(l.getId(), List.of()), photos.getOrDefault(l.getId(), List.of()), l.getCreatedAt(), l.getUpdatedAt()));
        }
        return out;
    }

    private static TransitStopResponse toResponse(LocationTransitStopEntity s) {
        return new TransitStopResponse(s.getId(), s.getStopName(), s.getMode(),
                s.getLineRefs() == null ? List.of() : List.copyOf(s.getLineRefs()), s.getDistanceM(), s.getWheelchair(),
                s.getSource(), Boolean.TRUE.equals(s.getConfirmedByProvider()));
    }

    private static void changed(List<String> out, String field, Object oldValue, Object newValue) {
        if (!Objects.equals(oldValue, newValue)) {
            out.add(field);
        }
    }

}
