package com.kursbul.api.util.search;

import com.kursbul.api.service.search.support.CourseCardQueries;

/**
 * The monthly-equivalent price of doc 18 as SQL, for other features that compare prices (the price context of the provider
 * stats, doc 22). One definition, so a price compared there is the same figure the search card shows.
 * Aliases: {@code c} = course, {@code sch} = {@link #SESSIONS_JOIN}.
 */
public final class MonthlyPriceSql {

    /** The expression: null when no conversion is possible. */
    public static final String EXPRESSION = CourseCardQueries.MONTHLY_PRICE;

    /** The join that gives {@code sch.sessions} (weekly sessions) to {@link #EXPRESSION}. */
    public static final String SESSIONS_JOIN = "left join lateral (select count(*) as sessions from course_schedule_slot s where s.course_id = c.id) sch on true";

    private MonthlyPriceSql() {
    }
}
