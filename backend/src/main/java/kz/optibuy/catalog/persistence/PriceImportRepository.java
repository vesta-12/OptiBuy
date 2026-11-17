package kz.optibuy.catalog.persistence;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PriceImportRepository extends JpaRepository<PriceImport, UUID> {

    /** An import of this supplier; one of another supplier is simply not there. */
    Optional<PriceImport> findByIdAndSupplierIdAndTarget(UUID id, UUID supplierId, String target);

    Page<PriceImport> findBySupplierIdAndTarget(UUID supplierId, String target, Pageable pageable);
}
