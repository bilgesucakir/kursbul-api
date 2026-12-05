package com.kursbul.api.util.search;

import java.util.ArrayList;
import java.util.List;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;

/** Collects conditions and bound values while a public course query is built (search and map share it). */
public final class SqlWhere {

    private final List<String> conditions = new ArrayList<>();
    private final MapSqlParameterSource params = new MapSqlParameterSource();
    private int counter;

    /** Binds a value and returns its placeholder, e.g. ":p3". */
    public String bind(Object value) {
        String name = "p" + counter++;
        params.addValue(name, value);
        return ":" + name;
    }

    public void add(String condition) {
        conditions.add(condition);
    }

    public MapSqlParameterSource params() {
        return params;
    }

    /** Empty, or " and c1 and c2 ...". */
    public String sql() {
        return conditions.isEmpty() ? "" : " and " + String.join(" and ", conditions);
    }
}
