package com.kursbul.api.support;

import com.kursbul.api.client.GooglePlayClient;
import com.kursbul.api.client.PlaySubscription;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/** Google Play in memory: tests put purchases in under a token of their own. A token that starts with "down" is a Google outage. */
public class FakeGooglePlay implements GooglePlayClient {

    public final Map<String, PlaySubscription> purchases = new ConcurrentHashMap<>();
    public final List<String> acknowledged = new CopyOnWriteArrayList<>();

    @Override
    public boolean isConfigured() {
        return true;
    }

    @Override
    public Optional<PlaySubscription> find(String purchaseToken) {
        if (purchaseToken.startsWith("down")) {
            throw new GooglePlayUnavailableException("down");
        }
        return Optional.ofNullable(purchases.get(purchaseToken));
    }

    @Override
    public void acknowledge(String productId, String purchaseToken) {
        acknowledged.add(purchaseToken);
    }
}
