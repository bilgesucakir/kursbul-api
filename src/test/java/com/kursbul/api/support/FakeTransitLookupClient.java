package com.kursbul.api.support;

import com.kursbul.api.client.OsmClientException;
import com.kursbul.api.client.TransitCandidate;
import com.kursbul.api.client.TransitLookupClient;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Test double for Overpass: no network. Returns what the test sets, counts the calls, can be told to fail. */
public class FakeTransitLookupClient implements TransitLookupClient {

    public final List<double[]> calls = new CopyOnWriteArrayList<>();
    public volatile List<TransitCandidate> candidates = new ArrayList<>();
    public volatile boolean fail;

    public void reset() {
        calls.clear();
        candidates = new ArrayList<>();
        fail = false;
    }

    @Override
    public List<TransitCandidate> around(double lat, double lng, int radiusM) {
        calls.add(new double[] {lat, lng, radiusM});
        if (fail) {
            throw new OsmClientException("stub is down");
        }
        return candidates;
    }
}
