package kz.optibuy.identity.service;

import java.util.Set;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

/** Builds an {@code order by} from a sort that {@code PageRequests.restrictSort} has already translated to SQL columns of an allow-list. */
final class AdminSql {

    private AdminSql() {
    }

    static String orderBy(Pageable pageable, Set<String> allowedColumns, String idColumn) {
        StringBuilder order = new StringBuilder();
        for (Sort.Order o : pageable.getSort()) {
            String column = "id".equals(o.getProperty()) ? idColumn : o.getProperty(); // restrictSort appends "id" as the tie-breaker
            if (!allowedColumns.contains(column)) {
                throw new IllegalStateException("Unexpected sort column");
            }
            order.append(order.isEmpty() ? "" : ", ").append(column).append(o.isAscending() ? " asc" : " desc nulls last");
        }
        return order.toString();
    }

    /** Escapes {@code \}, {@code %} and {@code _} for a {@code like} with the default escape character. */
    static String contains(String text) {
        return "%" + text.strip().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
    }
}
