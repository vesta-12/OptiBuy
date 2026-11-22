package kz.optibuy.delivery.persistence;

import java.util.Collection;
import java.util.Set;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DeliveryTermsRepository extends JpaRepository<DeliveryTerms, UUID> {

    /** The suppliers, among the given ones, that have filled in their delivery terms. */
    @Query("select t.supplierId from DeliveryTerms t where t.supplierId in :supplierIds")
    Set<UUID> findSupplierIdsWithTerms(@Param("supplierIds") Collection<UUID> supplierIds);

    /** The suppliers, among the given ones, that allow pickup (D-38). */
    @Query("select t.supplierId from DeliveryTerms t where t.pickupAvailable = true and t.supplierId in :supplierIds")
    Set<UUID> findPickupSupplierIds(@Param("supplierIds") Collection<UUID> supplierIds);

    /** The suppliers, among the given ones, that name this zone in their terms. */
    @Query("select z.supplierId from DeliveryZoneTerms z where z.zoneId = :zoneId and z.supplierId in :supplierIds")
    Set<UUID> findSupplierIdsServing(@Param("zoneId") UUID zoneId, @Param("supplierIds") Collection<UUID> supplierIds);
}
