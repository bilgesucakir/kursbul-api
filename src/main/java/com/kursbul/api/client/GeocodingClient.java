package com.kursbul.api.client;

import java.util.List;

/**
 * Address to coordinates (docs 15). The real implementation is {@link NominatimGeocodingClient}; tests use a stub, never the
 * network. Only the typed address text and the place names go out, never account data. Throws {@link OsmClientException}
 * when the service cannot be reached or answers with an error.
 */
public interface GeocodingClient {

    /** Free-text search in Turkey, at most 5 results, nearest to the best match first. */
    List<GeocodingHit> search(String query);
}
