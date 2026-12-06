package com.kursbul.api.util.search;

import java.time.Period;

/**
 * The one place that says what the public may see (doc 18, doc 27). Every public query includes these fragments, so a new
 * public query cannot forget them. The fragments depend on the settings, so the queries get them from the
 * {@code PublicVisibilitySql} bean (which calls the methods here), never as constants:
 * <ul>
 *   <li>a course is public only while it is {@code PUBLISHED} (never DRAFT or ARCHIVED; a deleted course has no row);</li>
 *   <li>a provider is public only while it has at least one manager whose account is {@code ACTIVE}. A provider whose
 *       managers are all disabled (suspended), or that has no manager left, is hidden together with its courses.
 *       (The provider table has no status column of its own; a deleted provider has no row.)</li>
 *   <li>when membership is enforced ({@code kursbul.membership.enforce}), the provider also needs a free period or a
 *       running membership (ACTIVE, or GRACE until the grace end). A provider without one is hidden like an inactive
 *       provider: its data stays and is back when a membership returns.</li>
 * </ul>
 * Table aliases: {@code c} = course, {@code p} = provider.
 */
public final class PublicVisibility {

    private static final String PROVIDER_ACTIVE = "p.active and exists (select 1 from provider_member pm join account pa on pa.id = pm.account_id "
            + "where pm.provider_id = p.id and pa.status = 'ACTIVE')";

    private PublicVisibility() {
    }

    /**
     * The membership part (alias {@code p}): inside the free period, or a running ACTIVE / GRACE membership. The free period is
     * added in UTC so the answer does not depend on the session time zone. The period text comes from {@link Period#toString()}
     * (digits and letters only), never from user input.
     */
    public static String membershipCondition(Period freePeriod) {
        return "((p.created_at at time zone 'UTC' + interval '" + freePeriod + "') at time zone 'UTC' > now() or exists ("
                + "select 1 from provider_membership pmem where pmem.provider_id = p.id and ("
                + "(pmem.status = 'ACTIVE' and pmem.expires_at > now()) or (pmem.status = 'GRACE' and pmem.grace_expires_at > now()))))";
    }

    /** The provider is public. {@code membership} is null when membership is not enforced. */
    public static String providerActive(String membership) {
        return membership == null ? PROVIDER_ACTIVE : PROVIDER_ACTIVE + " and " + membership;
    }

    /** The course is public: published, and its provider is public. */
    public static String coursePublic(String membership) {
        return "c.status = 'PUBLISHED' and " + providerActive(membership);
    }
}
