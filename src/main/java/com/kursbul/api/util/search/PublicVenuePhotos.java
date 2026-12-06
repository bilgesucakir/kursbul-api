package com.kursbul.api.util.search;

/**
 * Venue (location) photos on the public pages (doc 18, doc 25). A photo of the building would reveal the place of a venue whose
 * address is hidden, so a venue's photos are public only while the venue has {@code show_exact_address} (the same rule as the
 * saved transit stops, {@link PublicTransitStops}). The provider's own responses always list them.
 * Table alias: {@code l} = location.
 */
public final class PublicVenuePhotos {

    public static final String VISIBLE = "l.show_exact_address";

    private PublicVenuePhotos() {
    }
}
