package kz.optibuy.shared.api;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

/**
 * Sorting is part of the public API, so a client may sort only by an explicit allow-list. Without
 * it {@code ?sort=user.passwordHash} would let a caller order (and so probe) any reachable column.
 */
public final class PageRequests {

    private PageRequests() {
    }

    /**
     * Maps the requested sort onto entity paths.
     *
     * @param sortable API property name to entity property path
     * @param defaultSort used when the client did not ask for any sort
     * @return the same page and size with the translated sort and {@code id} appended as a
     *         tie-breaker, so paging is stable
     * @throws ApiException 400 {@link ErrorCodes#INVALID_SORT} for a property that is not allowed
     */
    public static Pageable restrictSort(Pageable pageable, Map<String, String> sortable, Sort defaultSort) {
        List<Sort.Order> orders = new ArrayList<>();
        if (pageable.getSort().isUnsorted()) {
            defaultSort.forEach(orders::add);
        } else {
            for (Sort.Order requested : pageable.getSort()) {
                String path = sortable.get(requested.getProperty());
                if (path == null) {
                    throw ApiException.badRequest(ErrorCodes.INVALID_SORT,
                            "Sorting by '" + requested.getProperty() + "' is not supported. Allowed: "
                                    + String.join(", ", sortable.keySet().stream().sorted().toList()))
                            .withMessage("INVALID_SORT.allowed", requested.getProperty(),
                                    String.join(", ", sortable.keySet().stream().sorted().toList()));
                }
                orders.add(requested.withProperty(path));
            }
        }
        if (orders.stream().noneMatch(order -> order.getProperty().equals("id"))) {
            orders.add(Sort.Order.asc("id"));
        }
        return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), Sort.by(orders));
    }
}
