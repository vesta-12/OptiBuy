package kz.optibuy.supplier.persistence;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SupplierRepository extends JpaRepository<Supplier, UUID>, JpaSpecificationExecutor<Supplier> {

    @Query("select s.id from Supplier s where s.publishedAt is not null")
    Set<UUID> findPublishedIds();

    /** D-42: published and not a test supplier, for the café when the administrator hides the test data. */
    @Query("select s.id from Supplier s where s.publishedAt is not null and s.demo = false")
    Set<UUID> findPublishedRealIds();

    List<Supplier> findByPublishedAtIsNotNullOrderByNameAscIdAsc();

    List<Supplier> findByPublishedAtIsNotNullAndDemoFalseOrderByNameAscIdAsc();

    Optional<Supplier> findByOrganizationId(UUID organizationId);

    /**
     * The managed profile of an organization, created on first use. Two first requests at once make one row: the
     * loser of the race does nothing and reads the winner's.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            insert into supplier (id, organization_id, name, verification_status, source_kind, is_demo,
                                  created_at, updated_at, version)
            values (:id, :organizationId, :name, 'UNVERIFIED', 'SUPPLIER', false, :now, :now, 0)
            on conflict (organization_id) do nothing""", nativeQuery = true)
    int insertManaged(@Param("id") UUID id, @Param("organizationId") UUID organizationId,
            @Param("name") String name, @Param("now") Instant now);
}
