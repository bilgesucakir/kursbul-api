package com.kursbul.api.support;

import com.kursbul.api.client.GeocodingClient;
import com.kursbul.api.client.GeocodingHit;
import com.kursbul.api.client.OsmClientException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Test double for Nominatim: no network. Returns what the test sets, records the queries, can be told to fail. */
public class FakeGeocodingClient implements GeocodingClient {

    public final List<String> queries = new CopyOnWriteArrayList<>();
    public volatile List<GeocodingHit> hits = new ArrayList<>();
    public volatile boolean fail;

    public void reset() {
        queries.clear();
        hits = new ArrayList<>();
        fail = false;
    }

    @Override
    public List<GeocodingHit> search(String query) {
        queries.add(query);
        if (fail) {
            throw new OsmClientException("stub is down");
        }
        return hits;
    }
}
