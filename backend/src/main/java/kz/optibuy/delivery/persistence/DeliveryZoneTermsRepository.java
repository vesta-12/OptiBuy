package kz.optibuy.delivery.persistence;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DeliveryZoneTermsRepository extends JpaRepository<DeliveryZoneTerms, UUID> {

    /** The zone rows of these suppliers, in the order of the zone ids: the same order on every read. */
    List<DeliveryZoneTerms> findBySupplierIdInOrderBySupplierIdAscZoneIdAsc(Collection<UUID> supplierIds);

    /** Before a replacement writes the new rows (a zone may stay, and a supplier has one row per zone). */
    @Modifying(flushAutomatically = true)
    @Query("delete from DeliveryZoneTerms z where z.supplierId = :supplierId")
    void deleteAllOf(@Param("supplierId") UUID supplierId);
}
