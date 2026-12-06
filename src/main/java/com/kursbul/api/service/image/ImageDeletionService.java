package com.kursbul.api.service.image;

/**
 * Deletes the files of deleted pictures from the image storage (doc 25). A database trigger queues the files of every
 * deleted {@code image} row (a delete route, or a cascade from a deleted course, venue or provider); the upload code queues the
 * files of an upload whose row could not be saved. This service works the queue off: a queue row is removed once its files are
 * gone, a failure stays in the queue (attempts are counted) and is tried again on the next run.
 */
public interface ImageDeletionService {

    /** One pass over the oldest queue rows. Safe to run on several instances at once (deleting twice is harmless). */
    Result run();

    /**
     * @param deleted queue rows whose files are gone
     * @param failed  queue rows that stay for the next run
     * @param pending queue rows left after this pass
     */
    record Result(int deleted, int failed, long pending) {
    }
}
