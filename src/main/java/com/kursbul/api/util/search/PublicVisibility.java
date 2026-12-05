package com.kursbul.api.util.search;

/**
 * The one place that says what the public may see (doc 18). Every public query includes these fragments, so a new
 * public query cannot forget them:
 * <ul>
 *   <li>a course is public only while it is {@code PUBLISHED} (never DRAFT or ARCHIVED; a deleted course has no row);</li>
 *   <li>a provider is public only while it has at least one manager whose account is {@code ACTIVE}. A provider whose
 *       managers are all disabled (suspended), or that has no manager left, is hidden together with its courses.
 *       (The provider table has no status column of its own; a deleted provider has no row.)</li>
 * </ul>
 * Table aliases: {@code c} = course, {@code p} = provider.
 */
public final class PublicVisibility {

    public static final String PROVIDER_ACTIVE = "p.active and exists (select 1 from provider_member pm join account pa on pa.id = pm.account_id "
            + "where pm.provider_id = p.id and pa.status = 'ACTIVE')";

    public static final String COURSE_PUBLIC = "c.status = 'PUBLISHED' and " + PROVIDER_ACTIVE;

    private PublicVisibility() {
    }
}
