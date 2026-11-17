package kz.optibuy.catalog.persistence;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PriceImportRowRepository extends JpaRepository<PriceImportRow, UUID> {

    Optional<PriceImportRow> findByIdAndPriceImportId(UUID id, UUID priceImportId);

    List<PriceImportRow> findByPriceImportIdAndIdIn(UUID priceImportId, Collection<UUID> ids);

    List<PriceImportRow> findByPriceImportIdOrderByRowNumber(UUID priceImportId);

    /**
     * The rows of an import in the order of the file, with the statuses and the issue wanted. {@code issueFilter} is a
     * JSON array that the issues must contain ({@code [{"code":"PRICE_MISSING"}]}); {@code []} matches every row. The
     * page must not carry a sort: the order is the row number.
     */
    @Query(value = "select * from price_import_row r where r.price_import_id = :importId and r.status in (:statuses) "
            + "and r.issues @> cast(:issueFilter as jsonb) order by r.row_number",
            countQuery = "select count(*) from price_import_row r where r.price_import_id = :importId and r.status in (:statuses) "
                    + "and r.issues @> cast(:issueFilter as jsonb)", nativeQuery = true)
    Page<PriceImportRow> search(@Param("importId") UUID importId, @Param("statuses") Collection<String> statuses,
            @Param("issueFilter") String issueFilter, Pageable pageable);

    @Query("select r.status, count(r) from PriceImportRow r where r.priceImportId = :importId group by r.status")
    List<Object[]> countByStatus(@Param("importId") UUID importId);

    @Modifying
    @Query("delete from PriceImportRow r where r.priceImportId = :importId")
    void deleteAllOf(@Param("importId") UUID importId);
}
