-- V37: the provider cover photo (kapak fotoğrafı) is removed (owner decision 2026-12-13, docs 12, 15, 25). It was never shown
-- anywhere, so the data is no longer collected or stored.
-- Runs in schema "kursbul" (Flyway default schema).
--
-- 1. Delete every PROVIDER_COVER row. The trigger trg_image_queue_deletion (V23) queues the files of each deleted row in
--    image_deletion, and ImageDeletionJob deletes them from the image storage (R2) on its next runs, so no cover file stays
--    in storage. A report of a deleted cover shows the target as gone, like any other removed picture (doc 21, doc 23).
-- 2. The kind is no longer allowed: the kind and parent checks and the one-per-provider index only know PROVIDER_LOGO.
--    Activity log entries about covers stay as they are (the log is append-only, doc 11; they hold no key or address).

delete from image where kind = 'PROVIDER_COVER';

alter table image drop constraint ck_image_kind;
alter table image add constraint ck_image_kind check (kind in ('PROVIDER_LOGO', 'COURSE_PHOTO', 'LOCATION_PHOTO'));

alter table image drop constraint ck_image_parent;
alter table image add constraint ck_image_parent check (
    (kind = 'PROVIDER_LOGO' and course_id is null and location_id is null)
    or (kind = 'COURSE_PHOTO' and course_id is not null and location_id is null)
    or (kind = 'LOCATION_PHOTO' and location_id is not null and course_id is null));

-- A provider has at most one logo.
drop index uq_image_provider_single;
create unique index uq_image_provider_single on image (provider_id, kind) where kind = 'PROVIDER_LOGO';
