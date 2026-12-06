package com.kursbul.api.service.search.support;

import com.kursbul.api.config.MembershipProperties;
import com.kursbul.api.util.search.PublicVisibility;
import org.springframework.stereotype.Component;

/**
 * The SQL fragments of {@link PublicVisibility} for the current settings (membership enforced or not). Every public
 * query takes its visibility condition from here. The membership condition is plain SQL (no extra query per course).
 */
@Component
public class PublicVisibilitySql {

    private final String providerActive;
    private final String coursePublic;

    public PublicVisibilitySql(MembershipProperties props) {
        String membership = props.enforce() ? PublicVisibility.membershipCondition(props.freePeriod()) : null;
        this.providerActive = PublicVisibility.providerActive(membership);
        this.coursePublic = PublicVisibility.coursePublic(membership);
    }

    /** Alias {@code p} = provider. */
    public String providerActive() {
        return providerActive;
    }

    /** Aliases {@code c} = course, {@code p} = provider. */
    public String coursePublic() {
        return coursePublic;
    }
}
