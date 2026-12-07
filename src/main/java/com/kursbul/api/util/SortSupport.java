package com.kursbul.api.util;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Order;

/**
 * Helpers for the fixed sort whitelists of the provider lists (courses, applications, conversations). A client never sends a
 * field name, only an enum value, and each service maps the value to the orders below. Names sort on the folded text
 * ({@code fold_tr}, V11), the same rule as the public provider search: "Çiğdem", "Cem" and "ÇİĞDEM" sit together, "Işık"
 * sorts with I and "İpek" with I as well, whatever the database collation is. The raw text and the id follow as tie breakers,
 * so a page never repeats or skips a row.
 */
public final class SortSupport {

    private SortSupport() {
    }

    /** {@code fold_tr(expression)}, the SQL function of V11. */
    public static Expression<String> fold(CriteriaBuilder cb, Expression<String> expression) {
        return cb.function("fold_tr", String.class, expression);
    }

    public static Order order(CriteriaBuilder cb, Expression<?> expression, boolean ascending) {
        return ascending ? cb.asc(expression) : cb.desc(expression);
    }

    /** The count query of a page must not carry an ORDER BY; only the row query does. */
    public static boolean isRowQuery(CriteriaQuery<?> query) {
        return query.getResultType() != Long.class && query.getResultType() != long.class;
    }
}
