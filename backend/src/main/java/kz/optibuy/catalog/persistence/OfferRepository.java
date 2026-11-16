package kz.optibuy.catalog.persistence;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OfferRepository extends JpaRepository<Offer, UUID> {

    /**
     * The offers of the products that a café may see: published, from a published supplier, and either public or
     * from the private price list of this very café. This is the privacy rule of the catalog (T-05) and it lives in
     * the query, not in the screen. {@code ProductSearch} repeats the same rule in SQL for {@code onlyWithOffers}.
     * The caller passes a non-empty list of products and of suppliers.
     */
    @Query("""
            select o from Offer o
            where o.productId in :productIds
              and o.status = 'PUBLISHED'
              and o.supplierId in :publishedSupplierIds
              and (o.visibility = 'PUBLIC' or o.privateForOrganizationId = :organizationId)
            """)
    List<Offer> findVisible(@Param("productIds") Collection<UUID> productIds,
            @Param("publishedSupplierIds") Collection<UUID> publishedSupplierIds,
            @Param("organizationId") UUID organizationId);
}
