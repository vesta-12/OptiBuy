package kz.optibuy.catalog.persistence;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OfferRepository extends JpaRepository<Offer, UUID>, JpaSpecificationExecutor<Offer> {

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

    /** Whether the supplier already has an offer with this article, whatever its status (D-32: an article is never reused). */
    boolean existsBySupplierIdAndSku(UUID supplierId, String sku);

    /** One public offer of this supplier, whatever its status; a private price list of a café is never the supplier's. */
    @Query("select o from Offer o where o.id = :id and o.supplierId = :supplierId and o.visibility = 'PUBLIC'")
    Optional<Offer> findOwn(@Param("id") UUID id, @Param("supplierId") UUID supplierId);

    /** The offers a price list of this supplier can change: public, not archived (M-04). */
    @Query("select o from Offer o where o.supplierId = :supplierId and o.visibility = 'PUBLIC' and o.status <> 'ARCHIVED'")
    List<Offer> findLive(@Param("supplierId") UUID supplierId);

    /** The public offers of this supplier among the ids; an id of another supplier or a missing one is simply not there. */
    @Query("select o from Offer o where o.id in :ids and o.supplierId = :supplierId and o.visibility = 'PUBLIC'")
    List<Offer> findOwnAll(@Param("ids") Collection<UUID> ids, @Param("supplierId") UUID supplierId);
}
