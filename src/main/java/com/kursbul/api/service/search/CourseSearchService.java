package com.kursbul.api.service.search;

import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.dto.search.CourseCardResponse;
import com.kursbul.api.dto.search.CourseSearchRequest;
import com.kursbul.api.service.search.support.CourseCardQueries;
import com.kursbul.api.util.search.CourseFilters;

/**
 * The public course search (doc 04, doc 18). Turns the validated query string into one parameterised SQL where-clause
 * (the filters live in {@link CourseFilters}, shared with the map): conditions are fixed text, every value is a bound
 * parameter ({@code :p0}, {@code :p1} ...). The visibility rules (published course, active provider) are added by
 * {@link CourseCardQueries} and cannot be switched off from here.
 */
public interface CourseSearchService {

    PageResponse<CourseCardResponse> search(CourseSearchRequest r);
}
