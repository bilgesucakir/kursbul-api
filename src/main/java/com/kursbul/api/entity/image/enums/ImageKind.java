package com.kursbul.api.entity.image.enums;

/** What a picture is (doc 25). The parent it belongs to follows from the kind (check constraint {@code ck_image_parent}). */
public enum ImageKind {
    /** The provider's logo. At most one per provider; keeps transparency (PNG) when the upload has it. */
    PROVIDER_LOGO,
    /** The provider's cover photo. At most one per provider. */
    PROVIDER_COVER,
    /** A photo of a course. At most 8 per course, ordered. */
    COURSE_PHOTO,
    /** A photo of a venue (location). At most 8 per venue, ordered. Public only while the venue shows its exact address. */
    LOCATION_PHOTO
}
