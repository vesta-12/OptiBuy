package kz.optibuy.procurement.persistence;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import jakarta.persistence.criteria.Predicate;

import org.springframework.data.jpa.domain.Specification;

/** The filters of the list of needs. The organization is always part of them: only its own needs. */
public final class CartSpecifications {

    private CartSpecifications() {
    }

    /**
     * @param statuses any of these; empty means any
     * @param branchId only this branch, or {@code null}
     */
    public record Filter(UUID organizationId, List<Cart.Status> statuses, UUID branchId) {
    }

    public static Specification<Cart> of(Filter filter) {
        return (root, query, builder) -> {
            List<Predicate> all = new ArrayList<>();
            all.add(builder.equal(root.get("organizationId"), filter.organizationId()));
            if (!filter.statuses().isEmpty()) {
                all.add(root.get("status").in(filter.statuses()));
            }
            if (filter.branchId() != null) {
                all.add(builder.equal(root.get("branchId"), filter.branchId()));
            }
            return builder.and(all.toArray(Predicate[]::new));
        };
    }
}
