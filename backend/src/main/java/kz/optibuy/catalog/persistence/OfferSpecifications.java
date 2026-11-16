package kz.optibuy.catalog.persistence;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import jakarta.persistence.criteria.Predicate;

import org.springframework.data.jpa.domain.Specification;

/** The filters of the offer list of a supplier's cabinet. The supplier is always part of them: only its own offers. */
public final class OfferSpecifications {

    private OfferSpecifications() {
    }

    /**
     * @param text a part of the title or the article, any case; {@code null} for any
     * @param status {@code DRAFT}, {@code PUBLISHED} or {@code ARCHIVED}; {@code null} for any
     * @param needsUpdate the price is marked for an update or its term has passed before {@code today}
     * @param unmatched the offer is not matched to a product
     */
    public record OwnOffers(UUID supplierId, String text, String status, UUID categoryId, boolean needsUpdate,
            boolean unmatched, LocalDate today) {
    }

    public static Specification<Offer> of(OwnOffers filter) {
        return (root, query, builder) -> {
            List<Predicate> all = new ArrayList<>();
            all.add(builder.equal(root.get("supplierId"), filter.supplierId()));
            // a private price list of a café is not the supplier's offer
            all.add(builder.equal(root.get("visibility"), Offer.VISIBILITY_PUBLIC));
            if (filter.status() != null) {
                all.add(builder.equal(root.get("status"), filter.status()));
            }
            if (filter.categoryId() != null) {
                all.add(builder.equal(root.get("categoryId"), filter.categoryId()));
            }
            if (filter.unmatched()) {
                all.add(builder.isNull(root.get("productId")));
            }
            if (filter.needsUpdate()) {
                all.add(builder.or(builder.equal(root.get("priceStatus"), "NEEDS_UPDATE"),
                        builder.lessThan(root.<LocalDate>get("priceValidUntil"), filter.today())));
            }
            if (filter.text() != null) {
                String pattern = "%" + escaped(filter.text().toLowerCase(Locale.ROOT)) + "%";
                all.add(builder.or(builder.like(builder.lower(root.get("title")), pattern, '\\'),
                        builder.like(builder.lower(root.get("sku")), pattern, '\\')));
            }
            return builder.and(all.toArray(Predicate[]::new));
        };
    }

    private static String escaped(String text) {
        return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
