# 25. Images API (logo, course photos, venue photos)

Built on `feature/images` (2026-12-05, V23). Pictures live in **Cloudflare R2**; the API is the only way in (no direct uploads, no signed URLs for the apps). Setup of the bucket: [setup/r2.md](setup/r2.md). Privacy rules: [doc 07](07-privacy-kvkk.md). Table: [doc 12](12-data-model.md) (`image`, `image_deletion`).

> **Cover photo removed (2026-12-13, owner decision, V37).** The provider cover photo (kapak fotoğrafı) was never shown anywhere, so it is no longer collected or stored. `PUT` / `DELETE /providers/{p}/cover`, the `cover` field of `ProviderResponse` and of the public provider page, and the kind `PROVIDER_COVER` are gone. V37 deleted every cover row; the deletion trigger queued their files and `ImageDeletionJob` deletes them from R2 (see "Deletion: the queue"). Clients must not build a cover photo.

## What exists

| Picture | Count | Who may change it | Sizes (small / medium / large, wide side in px) | Format |
|---|---|---|---|---|
| Provider **logo** | 1 | every manager (owner and STAFF), admin | 128 / 256 / 512, **square** | PNG when the upload has transparency, else JPEG |
| **Course photos** | up to 8, ordered | owner **and STAFF**, admin | 320 / 800 / 1600 | JPEG |
| **Venue (location) photos** | up to 8, ordered | every manager (owner and STAFF), admin | 320 / 800 / 1600 | JPEG |

No profile photos of users, applicants or children. Not built: messages with pictures (doc 21).

## Endpoints (all need a logged-in, verified account; `{x}` ids are checked against the parent)

| Route | Answer |
|---|---|
| `PUT /providers/{p}/logo` | 200 `ImageResponse`. Replaces the old one (its files are queued for deletion) |
| `DELETE /providers/{p}/logo` | 204; 404 `IMAGE_NOT_FOUND` when there is none |
| `POST /providers/{p}/courses/{c}/photos` | 201 `ImageResponse`, added at the end. 409 `PHOTO_LIMIT` at 8 |
| `DELETE /providers/{p}/courses/{c}/photos/{imageId}` | 204 |
| `PUT /providers/{p}/courses/{c}/photos/order` | body `{"imageIds":[...]}` = every photo id of the course exactly once; 200 with the photos in the new order; 400 `INVALID_IMAGE_ORDER` otherwise |
| `POST /providers/{p}/locations/{l}/photos`, `DELETE .../photos/{imageId}`, `PUT .../photos/order` | the same three for a venue |
| `DELETE /admin/images/{imageId}` | admin only, optional `{"note":"..."}` (doc 23). Works for every kind. 200 `{id, kind, providerId}` |

Uploads are `multipart/form-data` with **one part named `file`**. Guards are the same as for editing the parent: a course photo like a course (every manager), the logo and venue photos like the provider and the venue (every manager since 2026-12-06, when STAFF got the right to edit the provider and its venues; a foreign manager gets 403 `FORBIDDEN`). A foreign provider id is 403 `FORBIDDEN`; an unknown or foreign course, venue or picture id under your own provider is 404. An archived course cannot change its photos (409 `COURSE_ARCHIVED`).

## Upload rules and processing

1. **Size:** at most **10 MB** (413 `FILE_TOO_LARGE`; multipart limit and a check in the service). A missing or empty `file` is 400 `FILE_REQUIRED`.
2. **Type by content, never by name or `Content-Type`:** only JPEG (`FF D8 FF`) and PNG (8-byte signature) are accepted, otherwise 415 `UNSUPPORTED_IMAGE_TYPE` (SVG, GIF, WebP, HEIC, PDF, text...).
3. **Dimensions are read from the header before anything is decoded:** more than **40 megapixels** or a side over **10000 px** is 400 `IMAGE_TOO_LARGE` (a decompression bomb is a small file with a huge picture inside). A file that cannot be decoded is 400 `INVALID_IMAGE`. At most 2 pictures are decoded at the same time; a third waits up to 10 s, then 503 `IMAGE_PROCESSING_BUSY` (with `Retry-After`).
4. **Orientation:** the EXIF orientation (1 to 8) is read from the APP1 segment by hand (bounds-checked, it never throws), and the picture is rotated or mirrored so that it is upright.
5. **Re-encoding drops all metadata:** the picture is decoded to pixels and written again with ImageIO, so **EXIF, GPS position, camera data, XMP, comments and PNG text chunks are gone**. Nothing of the uploaded file is kept, only the new pixels.
6. **Logo square (owner 2026-12-23):** a logo is first cut to the largest square around its centre (a wide one loses its left and right edges, a tall one its top and bottom), so every logo fills its square on the web and in the apps with no empty sides. Logos uploaded before this stay as they were until replaced. Photos keep their shape.
6. **Sizes:** widths as in the table, **never enlarged** (a 500 px wide picture has 320 and two 500 px files), height keeps the ratio. JPEG quality 0.85. Pictures with transparency are flattened on white to JPEG, except the **logo**, which stays a PNG with its transparency.
7. **Keys:** `img/<random uuid>/<nominal width>.jpg|png`, e.g. `img/6f1c.../320.jpg` (the logo has `128`, `256`, `512`). The folder name is `image.base_key`, a fresh random UUID: never derived from an id, a name or the file name. Files are written with `Cache-Control: public, max-age=31536000, immutable` and the right content type (a new upload always gets a new key, so the files never change).
8. **Rate limit:** 60 uploads per account per hour (`kursbul.rate-limit.image-uploads-per-account-per-hour`), 429 `TOO_MANY_REQUESTS` with `Retry-After`. Counted before the picture is processed.
9. **No secrets in logs:** no key, file name or content is logged; logs name only settings.

### Order of work (so a failure never leaves a row without files)

1. Guards, storage available (503 `IMAGES_NOT_CONFIGURED` if not), rate limit, limit check.
2. Decode and re-encode, write the files to R2.
3. **One short transaction:** lock the parent row, re-check the limit of 8, insert the `image` row, write the activity-log entry. (Two parallel uploads cannot both take the 8th place.)
4. If step 3 fails, the files just written are put in the deletion queue (see below). If a write to R2 fails half way (502 `IMAGE_STORAGE_FAILED`), the files already written are queued too.

## Response shape

One shape everywhere (`ImageResponse`):

```json
{ "id": "uuid", "width": 1200, "height": 800,
  "urls": { "small": "https://images.kursbul.app/img/<uuid>/320.jpg",
            "medium": "https://images.kursbul.app/img/<uuid>/800.jpg",
            "large":  "https://images.kursbul.app/img/<uuid>/1600.jpg" } }
```

`width` and `height` are those of the stored (rotated) picture. **A URL is always `R2_PUBLIC_BASE_URL + "/" + key`**; the bucket endpoint (`R2_ENDPOINT`) never appears in any answer. The URLs are built in one place (`ImageViews`) so no output can bypass this.

| Where | Field |
|---|---|
| Provider answers (`ProviderResponse`) and the public provider page | `logo` (an `ImageResponse` or null). `logoImageId` is gone, and so is `cover` (2026-12-13) |
| Course answers (`CourseResponse`) and the public course page | `photos`, in order |
| Course cards (search, map list rows, saved courses) | `thumbnailUrl` = the **first photo, small size** (null without a photo). Read in the same query as the card: no N+1 |
| Provider's own location answers (`LocationResponse`) | `photos`, always |
| Public provider page, `venues[].photos`, and public course page, `venuePhotos` | **only when the venue has `show_exact_address = true`** (same rule as the street address and the pin). A venue that hides its address never shows its photos in a public answer |

The photos of a course are public with the course (published, provider active). A draft's photos are not reachable publicly.

## Storage backends (`client/`)

`ImageStorage` (interface) with `put`, `deleteByPrefix`, `publicUrl`, `isAvailable`.

| Implementation | When |
|---|---|
| `R2ImageStorage` | all five R2 settings are given. AWS SDK v2 S3 client with endpoint override, region `auto`, path-style, checksums only when required (R2 does not support the newer default checksums), `UrlConnectionHttpClient` |
| `LocalImageStorage` | no R2 settings **and** the `local` profile: files in `./local-images`, served at `GET /local-images/**` (public, local profile only). No Cloudflare account needed to develop |
| `NotConfiguredImageStorage` | no R2 settings on any other profile (prod included): the app starts normally, logs **one warning** (setting names only), uploads answer **503 `IMAGES_NOT_CONFIGURED`**, everything else works, deletes still work (their files wait in the queue) |
| in-memory (tests only) | tests never touch R2 or the network |

Settings (`ImageProperties`, prefix `kursbul.images`): `R2_ENDPOINT`, `R2_ACCESS_KEY_ID`, `R2_SECRET_ACCESS_KEY`, `R2_BUCKET`, `R2_PUBLIC_BASE_URL`. On **prod**, a half-filled set (some but not all five) or an `R2_ENDPOINT` / `R2_PUBLIC_BASE_URL` that is not `https://` stops the start with a message that names the settings only.

## Deletion: the queue

- `image_deletion(id, key_prefix, queued_at, attempts, last_attempt_at)` holds R2 key prefixes (`img/<uuid>/`) to delete.
- A **database trigger** (`trg_image_queue_deletion`, V23) queues the prefix of **every** deleted `image` row, whatever deleted it: a delete route, a replaced logo, an admin removal, or a database cascade when a course, a venue or a provider is deleted. No application code can forget it.
- The job `ImageDeletionJob` (`job/`, only when `kursbul.stats.jobs-enabled` is on, every 10 minutes by default, `kursbul.images.deletion-cron`) lists and deletes the files of the oldest 100 queue rows (`ImageDeletionService.run()`), then removes the row. A failure keeps the row, counts `attempts` and is retried on the next run. Nothing is deleted while the storage is unavailable. A queue row whose prefix is not `img/<uuid>/` is dropped without calling the storage.
- Duplicating a course does **not** copy its photos.

## Reports and admin

- `IMAGE` is a report target type ([doc 21](21-api-chat-and-reports.md)). The picture must be publicly visible (provider active; the logo always, a course photo only of a published course, a venue photo only when the venue shows its address), else 404 `IMAGE_NOT_FOUND`, the same answer as for an unknown id.
- The admin report detail has `target.image` with kind, provider, course or venue, the three addresses and `publiclyVisible` ([doc 23](23-api-admin.md)).
- `DELETE /admin/images/{imageId}` removes the row (the trigger queues the files) and writes `ADMIN_IMAGE_REMOVED` (kind and note, no key) scoped to the provider.

## Activity log (doc 11)

`IMAGE_ADDED` and `IMAGE_REMOVED` (target type `IMAGE`, target = the picture id, details = kind, parent id, count; **no key, file name or url**), `IMAGE_REORDERED` (target = the course or venue), `ADMIN_IMAGE_REMOVED`. A replaced logo writes REMOVED then ADDED.

## Errors

| Status | Code |
|---|---|
| 400 | `FILE_REQUIRED`, `INVALID_IMAGE`, `IMAGE_TOO_LARGE`, `INVALID_IMAGE_ORDER` |
| 403 | `FORBIDDEN` |
| 404 | `IMAGE_NOT_FOUND`, `COURSE_NOT_FOUND`, `LOCATION_NOT_FOUND`, `PROVIDER_NOT_FOUND` |
| 409 | `PHOTO_LIMIT`, `COURSE_ARCHIVED` |
| 413 | `FILE_TOO_LARGE` |
| 415 | `UNSUPPORTED_IMAGE_TYPE` |
| 429 | `TOO_MANY_REQUESTS` |
| 502 | `IMAGE_STORAGE_FAILED` |
| 503 | `IMAGES_NOT_CONFIGURED`, `IMAGE_PROCESSING_BUSY` |

## Library (pinned)

`software.amazon.awssdk:s3:2.60.0` and `software.amazon.awssdk:url-connection-client:2.60.0`, pinned in `pom.xml` with a comment. The Netty, Apache 4 and Apache 5 HTTP clients are **excluded** (only the URL connection client is used). Both artifacts and their new transitive dependencies were checked on OSV.dev on 2026-12-05 (no known vulnerabilities, see the hand-over report).

## Tests

`ImageProcessorTest` (magic bytes, limits, bomb, sizes, no upscaling, all 8 orientations, EXIF with GPS gone and upright, PNG logo transparency, flattening, logo centre square, photos keep their shape), `ExifOrientationTest` (hostile input never throws), `ImageApiTest` (every route, limit of 8, order, guards for owner and STAFF, foreign ids, 415 / 413 / `IMAGE_TOO_LARGE`, keys and content type, activity log, 503 and 502 paths, a failing row insert leaves the files queued), `ImageRateLimitTest`, `ImageDeletionTest` (queue on direct delete and on cascade, the job, retries), `ImagePublicOutputTest` and `PublicSearchPrivacyTest` (hidden venue photos never appear, no storage address in public JSON), `ImageModerationTest` (admin removal, `IMAGE` reports), `IdorMatrixTest` (every picture route), `AdminAccessMatrixTest`, `ImageStorageConfigTest` (prod without R2 = no storage, partial settings stop prod), `LocalImageStorageTest`, `R2ImageStorageTest` (against a tiny server on 127.0.0.1: path style, region `auto`, content type, Cache-Control, list and delete; no internet), `MigrationsTest` (23).
