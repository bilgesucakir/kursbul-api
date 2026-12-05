package com.kursbul.api.service.tracking;

import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.dto.search.CourseCardResponse;
import com.kursbul.api.dto.search.CourseSearchRequest;
import java.util.UUID;

/**
 * Anonymous tracking (doc 10 section 3, doc 22): the funnel counters of {@code course_daily_counter} and the
 * {@code search_log} rows. Nothing personal is stored: no account id, no IP address, no free text, no coordinates.
 * <p>Every counter change is ONE statement ({@code insert ... on conflict do update}), also for the 20 or 50 cards of a
 * search page, so tracking adds one round trip to a search. Callers on the public read routes catch failures: a
 * tracking problem must never break a search or a course page.
 */
public interface TrackingService {

    /** After a course search: one search_log row (first page only) and one impression for each returned card. */
    void afterSearch(CourseSearchRequest request, PageResponse<CourseCardResponse> result);

    /** After a public course page was served: one page view. Provider pages are not counted (doc 22). */
    void pageView(UUID courseId);

    void contactTap(UUID courseId);

    void applyStart(UUID courseId);
}
