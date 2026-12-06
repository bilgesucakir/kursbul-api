package com.kursbul.api.service.image.impl;

import com.kursbul.api.client.ImageStorage;
import com.kursbul.api.client.ImageStorageException;
import com.kursbul.api.config.ImageProperties;
import com.kursbul.api.config.RateLimitProperties;
import com.kursbul.api.dto.image.ImageOrderRequest;
import com.kursbul.api.dto.image.ImageResponse;
import com.kursbul.api.entity.course.CourseEntity;
import com.kursbul.api.entity.course.enums.CourseStatus;
import com.kursbul.api.entity.image.ImageDeletionEntity;
import com.kursbul.api.entity.image.ImageEntity;
import com.kursbul.api.entity.image.enums.ImageKind;
import com.kursbul.api.entity.location.LocationEntity;
import com.kursbul.api.entity.provider.ProviderEntity;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.repository.account.AccountRepository;
import com.kursbul.api.repository.course.CourseRepository;
import com.kursbul.api.repository.image.ImageDeletionRepository;
import com.kursbul.api.repository.image.ImageRepository;
import com.kursbul.api.repository.location.LocationRepository;
import com.kursbul.api.repository.provider.ProviderRepository;
import com.kursbul.api.security.Caller;
import com.kursbul.api.security.ratelimit.RateLimiter;
import com.kursbul.api.service.activitylog.ActivityLogService;
import com.kursbul.api.service.image.ImageService;
import com.kursbul.api.service.image.support.ImageViews;
import com.kursbul.api.service.provider.support.ProviderAccess;
import com.kursbul.api.util.activitylog.ActivityActions;
import com.kursbul.api.util.image.ImageProcessor;
import com.kursbul.api.util.image.ProcessedImage;
import java.io.IOException;
import java.time.Duration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

/**
 * Pictures (doc 25). The upload is NOT one database transaction: decoding and writing files can take seconds and must not hold
 * a connection. The order is: checks, rate limit, decode and re-encode, write the files to the storage, then one short
 * transaction that locks the parent, re-checks the limit and saves the row and the activity-log entry. When that transaction
 * fails, the files just written are queued for deletion. A deleted row queues its files by itself (database trigger, V23).
 * Nothing here logs a key, a file name or a picture's content.
 */
@Service
public class ImageServiceImpl implements ImageService {

    static final int MAX_PHOTOS = 8;
    private static final Duration HOUR = Duration.ofHours(1);
    private static final Logger log = LoggerFactory.getLogger(ImageServiceImpl.class);

    private final ImageRepository images;
    private final ImageDeletionRepository deletions;
    private final ProviderRepository providers;
    private final CourseRepository courses;
    private final LocationRepository locations;
    private final AccountRepository accounts;
    private final ProviderAccess access;
    private final ActivityLogService activity;
    private final ImageStorage storage;
    private final ImageViews views;
    private final ImageProperties props;
    private final RateLimiter rateLimiter;
    private final RateLimitProperties limits;
    private final TransactionTemplate tx;
    private final TransactionTemplate newTx;
    private final Semaphore processing;

    public ImageServiceImpl(ImageRepository images, ImageDeletionRepository deletions, ProviderRepository providers,
                            CourseRepository courses, LocationRepository locations, AccountRepository accounts, ProviderAccess access,
                            ActivityLogService activity, ImageStorage storage, ImageViews views, ImageProperties props,
                            RateLimiter rateLimiter, RateLimitProperties limits, PlatformTransactionManager tm) {
        this.images = images;
        this.deletions = deletions;
        this.providers = providers;
        this.courses = courses;
        this.locations = locations;
        this.accounts = accounts;
        this.access = access;
        this.activity = activity;
        this.storage = storage;
        this.views = views;
        this.props = props;
        this.rateLimiter = rateLimiter;
        this.limits = limits;
        this.tx = new TransactionTemplate(tm);
        this.newTx = new TransactionTemplate(tm);
        this.newTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.processing = new Semaphore(props.processingConcurrency());
    }

    // ---------------------------------------------------------------- provider logo and cover

    @Override
    public ImageResponse setProviderImage(UUID providerId, ImageKind kind, MultipartFile file) {
        requireProviderKind(kind);
        access.requireOwnerOrAdmin(providerId); // same as editing the provider
        requireStorage();
        access.load(providerId);
        rateLimit();
        Stored stored = processAndStore(file, kind == ImageKind.PROVIDER_LOGO);
        try {
            return tx.execute(status -> {
                ProviderEntity provider = providers.findByIdForUpdate(providerId)
                        .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "PROVIDER_NOT_FOUND", "Provider not found."));
                images.findByProvider_IdAndKind(providerId, kind).ifPresent(old -> {
                    images.delete(old);
                    images.flush(); // the old row goes first (one logo / cover per provider); the trigger queues its files
                    logRemoved(providerId, old, Map.of("kind", kind.name(), "replaced", true));
                });
                ImageEntity e = newRow(kind, provider, stored);
                images.saveAndFlush(e);
                logAdded(providerId, e, Map.of("kind", kind.name()));
                return views.response(e);
            });
        } catch (RuntimeException ex) {
            queue(stored.baseKey());
            throw ex;
        }
    }

    @Override
    public void deleteProviderImage(UUID providerId, ImageKind kind) {
        requireProviderKind(kind);
        access.requireOwnerOrAdmin(providerId);
        access.load(providerId);
        tx.executeWithoutResult(status -> {
            providers.findByIdForUpdate(providerId)
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "PROVIDER_NOT_FOUND", "Provider not found."));
            ImageEntity e = images.findByProvider_IdAndKind(providerId, kind)
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "IMAGE_NOT_FOUND", "Picture not found."));
            images.delete(e);
            images.flush();
            logRemoved(providerId, e, Map.of("kind", kind.name()));
        });
    }

    // ---------------------------------------------------------------- course photos

    @Override
    public ImageResponse addCoursePhoto(UUID providerId, UUID courseId, MultipartFile file) {
        access.load(providerId);
        requireStorage();
        CourseEntity course = findCourse(providerId, courseId);
        requireNotArchived(course);
        rateLimit();
        requireRoom(images.countByCourse_Id(courseId));
        Stored stored = processAndStore(file, false);
        try {
            return tx.execute(status -> {
                CourseEntity c = courses.findOfProviderForUpdate(courseId, providerId)
                        .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Course not found."));
                List<ImageEntity> current = images.findCoursePhotos(courseId);
                requireRoom(current.size());
                ImageEntity e = newRow(ImageKind.COURSE_PHOTO, c.getProvider(), stored);
                e.setCourse(c);
                e.setPosition(nextPosition(current));
                images.saveAndFlush(e);
                Map<String, Object> details = new LinkedHashMap<>();
                details.put("kind", ImageKind.COURSE_PHOTO.name());
                details.put("courseId", courseId.toString());
                details.put("count", current.size() + 1);
                logAdded(providerId, e, details);
                return views.response(e);
            });
        } catch (RuntimeException ex) {
            queue(stored.baseKey());
            throw ex;
        }
    }

    @Override
    public void deleteCoursePhoto(UUID providerId, UUID courseId, UUID imageId) {
        access.load(providerId);
        requireNotArchived(findCourse(providerId, courseId));
        tx.executeWithoutResult(status -> {
            courses.findOfProviderForUpdate(courseId, providerId)
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Course not found."));
            ImageEntity e = images.findByIdAndCourse_IdAndCourse_Provider_Id(imageId, courseId, providerId)
                    .orElseThrow(() -> notFound());
            images.delete(e);
            images.flush();
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("kind", ImageKind.COURSE_PHOTO.name());
            details.put("courseId", courseId.toString());
            details.put("count", images.countByCourse_Id(courseId));
            logRemoved(providerId, e, details);
        });
    }

    @Override
    public List<ImageResponse> reorderCoursePhotos(UUID providerId, UUID courseId, ImageOrderRequest request) {
        access.load(providerId);
        requireNotArchived(findCourse(providerId, courseId));
        return tx.execute(status -> {
            courses.findOfProviderForUpdate(courseId, providerId)
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Course not found."));
            List<ImageResponse> out = reorder(images.findCoursePhotos(courseId), request.imageIds());
            activity.record(Caller.accountId(), access.actorRole(providerId), providerId, null, ActivityActions.IMAGE_REORDERED,
                    ActivityActions.TARGET_COURSE, courseId, Map.of("count", out.size()));
            return out;
        });
    }

    // ---------------------------------------------------------------- venue photos

    @Override
    public ImageResponse addLocationPhoto(UUID providerId, UUID locationId, MultipartFile file) {
        access.requireOwnerOrAdmin(providerId); // same as editing the venue
        access.load(providerId);
        requireStorage();
        findLocation(providerId, locationId);
        rateLimit();
        requireRoom(images.countByLocation_Id(locationId));
        Stored stored = processAndStore(file, false);
        try {
            return tx.execute(status -> {
                LocationEntity l = locations.findOfProviderForUpdate(locationId, providerId)
                        .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "LOCATION_NOT_FOUND", "Location not found."));
                List<ImageEntity> current = images.findLocationPhotos(List.of(locationId));
                requireRoom(current.size());
                ImageEntity e = newRow(ImageKind.LOCATION_PHOTO, l.getProvider(), stored);
                e.setLocation(l);
                e.setPosition(nextPosition(current));
                images.saveAndFlush(e);
                Map<String, Object> details = new LinkedHashMap<>();
                details.put("kind", ImageKind.LOCATION_PHOTO.name());
                details.put("locationId", locationId.toString());
                details.put("count", current.size() + 1);
                logAdded(providerId, e, details);
                return views.response(e);
            });
        } catch (RuntimeException ex) {
            queue(stored.baseKey());
            throw ex;
        }
    }

    @Override
    public void deleteLocationPhoto(UUID providerId, UUID locationId, UUID imageId) {
        access.requireOwnerOrAdmin(providerId);
        access.load(providerId);
        findLocation(providerId, locationId);
        tx.executeWithoutResult(status -> {
            locations.findOfProviderForUpdate(locationId, providerId)
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "LOCATION_NOT_FOUND", "Location not found."));
            ImageEntity e = images.findByIdAndLocation_IdAndLocation_Provider_Id(imageId, locationId, providerId)
                    .orElseThrow(() -> notFound());
            images.delete(e);
            images.flush();
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("kind", ImageKind.LOCATION_PHOTO.name());
            details.put("locationId", locationId.toString());
            details.put("count", images.countByLocation_Id(locationId));
            logRemoved(providerId, e, details);
        });
    }

    @Override
    public List<ImageResponse> reorderLocationPhotos(UUID providerId, UUID locationId, ImageOrderRequest request) {
        access.requireOwnerOrAdmin(providerId);
        access.load(providerId);
        findLocation(providerId, locationId);
        return tx.execute(status -> {
            locations.findOfProviderForUpdate(locationId, providerId)
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "LOCATION_NOT_FOUND", "Location not found."));
            List<ImageResponse> out = reorder(images.findLocationPhotos(List.of(locationId)), request.imageIds());
            activity.record(Caller.accountId(), access.actorRole(providerId), providerId, null, ActivityActions.IMAGE_REORDERED,
                    ActivityActions.TARGET_LOCATION, locationId, Map.of("count", out.size()));
            return out;
        });
    }

    // ---------------------------------------------------------------- upload pipeline

    private record Stored(String baseKey, ProcessedImage image) {
    }

    /** Reads, checks, decodes, re-encodes and writes the files. Nothing of the upload except the new pixels is kept. */
    private Stored processAndStore(MultipartFile file, boolean logo) {
        if (file == null || file.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "FILE_REQUIRED", "Send the picture in the multipart field \"file\".");
        }
        if (file.getSize() > props.maxBytes()) {
            throw tooBig();
        }
        byte[] data;
        try {
            data = file.getBytes();
        } catch (IOException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_IMAGE", "The file could not be read.");
        }
        if (data.length > props.maxBytes()) {
            throw tooBig();
        }
        ProcessedImage processed = decodeBounded(data, logo);
        // Random and unguessable: never derived from a name or an id. UUID.randomUUID() uses a secure random source.
        String baseKey = "img/" + UUID.randomUUID();
        try {
            for (ProcessedImage.Variant v : processed.variants()) {
                storage.put(ImageViews.variantKey(baseKey, v.nominalWidth(), processed.format()), v.bytes(), processed.format().contentType());
            }
        } catch (ImageStorageException e) {
            queue(baseKey); // some files may be there already
            log.warn("Writing a picture to the image storage failed.");
            throw new ApiException(HttpStatus.BAD_GATEWAY, "IMAGE_STORAGE_FAILED", "The picture could not be saved. Try again later.");
        }
        return new Stored(baseKey, processed);
    }

    /** At most {@code processingConcurrency} pictures are decoded at once (a big one needs a lot of memory). */
    private ProcessedImage decodeBounded(byte[] data, boolean logo) {
        boolean acquired;
        try {
            acquired = processing.tryAcquire(props.processingWait().toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw busy();
        }
        if (!acquired) {
            throw busy();
        }
        try {
            return ImageProcessor.process(data, logo, props.maxPixels(), props.maxSide());
        } finally {
            processing.release();
        }
    }

    private ImageEntity newRow(ImageKind kind, ProviderEntity provider, Stored stored) {
        ImageEntity e = new ImageEntity();
        e.setKind(kind);
        e.setProvider(provider);
        e.setPosition(0);
        e.setWidth(stored.image().width());
        e.setHeight(stored.image().height());
        e.setBaseKey(stored.baseKey());
        e.setContentType(stored.image().format().contentType());
        e.setCreatedBy(accounts.getReferenceById(Caller.accountId()));
        return e;
    }

    /** Queues the files of a prefix for deletion in a transaction of its own (the caller's one has failed). Never throws. */
    private void queue(String baseKey) {
        try {
            newTx.executeWithoutResult(status -> {
                ImageDeletionEntity d = new ImageDeletionEntity();
                d.setKeyPrefix(baseKey + "/");
                deletions.save(d);
            });
        } catch (RuntimeException e) {
            log.error("Queuing picture files for deletion failed ({}).", e.getClass().getSimpleName());
        }
    }

    // ---------------------------------------------------------------- helpers

    private List<ImageResponse> reorder(List<ImageEntity> current, List<UUID> ids) {
        Map<UUID, ImageEntity> byId = new LinkedHashMap<>();
        current.forEach(i -> byId.put(i.getId(), i));
        Set<UUID> sent = new HashSet<>(ids);
        if (ids.size() != current.size() || sent.size() != ids.size() || !sent.equals(byId.keySet())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_IMAGE_ORDER", "Send every photo id exactly once.");
        }
        List<ImageResponse> out = new java.util.ArrayList<>();
        for (int i = 0; i < ids.size(); i++) {
            ImageEntity e = byId.get(ids.get(i));
            e.setPosition(i);
            out.add(views.response(e));
        }
        images.flush();
        return out;
    }

    private static int nextPosition(List<ImageEntity> current) {
        return current.isEmpty() ? 0 : current.get(current.size() - 1).getPosition() + 1;
    }

    private static void requireRoom(long existing) {
        if (existing >= MAX_PHOTOS) {
            throw new ApiException(HttpStatus.CONFLICT, "PHOTO_LIMIT", "At most " + MAX_PHOTOS + " photos are allowed. Delete one first.");
        }
    }

    private static void requireProviderKind(ImageKind kind) {
        if (kind != ImageKind.PROVIDER_LOGO && kind != ImageKind.PROVIDER_COVER) {
            throw new IllegalArgumentException("Not a provider picture kind");
        }
    }

    private void requireStorage() {
        if (!storage.isAvailable()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "IMAGES_NOT_CONFIGURED", "Picture uploads are not available right now.");
        }
    }

    private void rateLimit() {
        rateLimiter.check("image-upload", Caller.accountId().toString(), limits.imageUploadsPerAccountPerHour(), HOUR);
    }

    private CourseEntity findCourse(UUID providerId, UUID courseId) {
        return courses.findByIdAndProvider_Id(courseId, providerId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Course not found."));
    }

    private void findLocation(UUID providerId, UUID locationId) {
        locations.findOfProvider(locationId, providerId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "LOCATION_NOT_FOUND", "Location not found."));
    }

    private static void requireNotArchived(CourseEntity c) {
        if (c.getStatus() == CourseStatus.ARCHIVED) {
            throw new ApiException(HttpStatus.CONFLICT, "COURSE_ARCHIVED", "An archived course cannot be changed. Duplicate it instead.");
        }
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "IMAGE_NOT_FOUND", "Picture not found.");
    }

    private static ApiException tooBig() {
        return new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "FILE_TOO_LARGE", "The file is too big. The most is 10 MB.");
    }

    private static ApiException busy() {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "IMAGE_PROCESSING_BUSY", "Many pictures are being processed. Try again in a moment.", 5L);
    }

    private void logAdded(UUID providerId, ImageEntity e, Map<String, Object> details) {
        activity.record(Caller.accountId(), access.actorRole(providerId), providerId, null, ActivityActions.IMAGE_ADDED,
                ActivityActions.TARGET_IMAGE, e.getId(), details);
    }

    private void logRemoved(UUID providerId, ImageEntity e, Map<String, Object> details) {
        activity.record(Caller.accountId(), access.actorRole(providerId), providerId, null, ActivityActions.IMAGE_REMOVED,
                ActivityActions.TARGET_IMAGE, e.getId(), details);
    }
}
