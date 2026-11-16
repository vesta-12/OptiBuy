package kz.optibuy.reference.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface DeliveryZoneRepository extends JpaRepository<DeliveryZone, UUID> {

    Optional<DeliveryZone> findByIdAndArchivedFalse(UUID id);

    List<DeliveryZone> findByArchivedFalseOrderBySortOrderAscNameRuAsc();
}
