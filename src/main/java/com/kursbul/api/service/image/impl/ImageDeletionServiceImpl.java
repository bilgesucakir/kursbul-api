package com.kursbul.api.service.image.impl;

import com.kursbul.api.client.ImageStorage;
import com.kursbul.api.client.ImageStorageException;
import com.kursbul.api.entity.image.ImageDeletionEntity;
import com.kursbul.api.repository.image.ImageDeletionRepository;
import com.kursbul.api.service.image.ImageDeletionService;
import java.time.Clock;
import java.util.List;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Works off the queue of image files to delete (doc 25). Only prefixes of the exact shape {@code img/<uuid>/} are ever sent to
 * the storage, so a wrong queue row can never delete anything else (an empty prefix would mean "everything"). Logs counts only.
 */
@Service
public class ImageDeletionServiceImpl implements ImageDeletionService {

    private static final Logger log = LoggerFactory.getLogger(ImageDeletionServiceImpl.class);
    private static final Pattern PREFIX = Pattern.compile("^img/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/$");

    private final ImageDeletionRepository queue;
    private final ImageStorage storage;
    private final Clock clock;

    public ImageDeletionServiceImpl(ImageDeletionRepository queue, ImageStorage storage, Clock clock) {
        this.queue = queue;
        this.storage = storage;
        this.clock = clock;
    }

    @Override
    public Result run() {
        if (!storage.isAvailable()) {
            return new Result(0, 0, queue.count()); // nothing can be deleted without a storage; the rows wait
        }
        int deleted = 0;
        int failed = 0;
        List<ImageDeletionEntity> batch = queue.findTop100ByOrderByIdAsc();
        for (ImageDeletionEntity row : batch) {
            if (!PREFIX.matcher(row.getKeyPrefix()).matches()) {
                queue.delete(row); // not one of ours: never sent to the storage
                continue;
            }
            try {
                storage.deleteByPrefix(row.getKeyPrefix());
                queue.delete(row);
                deleted++;
            } catch (ImageStorageException e) {
                row.setAttempts(row.getAttempts() + 1);
                row.setLastAttemptAt(clock.instant());
                queue.save(row);
                failed++;
            }
        }
        long pending = queue.count();
        if (deleted > 0 || failed > 0) {
            log.info("Image deletion queue: {} deleted, {} failed (will be retried), {} pending.", deleted, failed, pending);
        }
        return new Result(deleted, failed, pending);
    }
}
