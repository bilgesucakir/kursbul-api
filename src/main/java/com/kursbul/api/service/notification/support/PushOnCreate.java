package com.kursbul.api.service.notification.support;

import com.kursbul.api.entity.notification.NotificationEntity;
import jakarta.persistence.PostPersist;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * JPA listener of {@link NotificationEntity}: every notification row, whichever notifier writes it, also goes out as a push
 * (docs/35-api-push.md). Hibernate makes it through Spring's bean container; the dispatcher is looked up at call time.
 */
public class PushOnCreate {

    @Autowired
    private ObjectProvider<PushDispatcher> dispatcher;

    @PostPersist
    void created(NotificationEntity n) {
        PushDispatcher d = dispatcher == null ? null : dispatcher.getIfAvailable();
        if (d != null) {
            d.created(n.getId());
        }
    }
}
