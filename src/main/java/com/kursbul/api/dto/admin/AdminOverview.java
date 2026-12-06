package com.kursbul.api.dto.admin;

import java.util.Map;

/**
 * Numbers at a glance for the admin panel's first tab (admin panel 3.1). Counts only, no names or ids.
 *
 * @param accountsByType           {@code USER}, {@code PROVIDER_MANAGER}, {@code ADMIN} (every key present, 0 when none)
 * @param accountsByStatus         {@code ACTIVE}, {@code DISABLED} (suspended)
 * @param providers                {@code active}, {@code inactive} (switched off by an admin) and {@code noActiveManager} (active, but
 *                                 every manager is suspended, so hidden from the public)
 * @param coursesByStatus          {@code DRAFT}, {@code PUBLISHED}, {@code ARCHIVED}
 * @param coursesOnAdminHold       courses taken down by an admin and not released yet
 * @param applicationsLast30Days   applications sent in the last 30 days
 * @param openReports              reports waiting in the queue
 */
public record AdminOverview(Map<String, Long> accountsByType, Map<String, Long> accountsByStatus, Map<String, Long> providers,
                            Map<String, Long> coursesByStatus, long coursesOnAdminHold, long applicationsLast30Days, long openReports) {
}
