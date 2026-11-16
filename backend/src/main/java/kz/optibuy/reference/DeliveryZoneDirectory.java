package kz.optibuy.reference;

import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import kz.optibuy.reference.persistence.DeliveryZone;
import kz.optibuy.reference.persistence.DeliveryZoneRepository;
import kz.optibuy.shared.measure.LocalizedText;

/** Read-only view of the delivery zones for other modules. */
@Service
public class DeliveryZoneDirectory {

    private final DeliveryZoneRepository zones;

    DeliveryZoneDirectory(DeliveryZoneRepository zones) {
        this.zones = zones;
    }

    /** A zone that exists and is not archived: the only kind that may be chosen anew. */
    @Transactional(readOnly = true)
    public Optional<DeliveryZoneRef> findSelectable(UUID id) {
        return zones.findByIdAndArchivedFalse(id).map(DeliveryZoneDirectory::toRef);
    }

    /** Any zone, archived or not: to show the name of a zone that was chosen earlier. */
    @Transactional(readOnly = true)
    public Optional<DeliveryZoneRef> find(UUID id) {
        return zones.findById(id).map(DeliveryZoneDirectory::toRef);
    }

    private static DeliveryZoneRef toRef(DeliveryZone zone) {
        String kazakh = zone.getNameKk() == null || zone.getNameKk().isBlank() ? null : zone.getNameKk();
        return new DeliveryZoneRef(zone.getId(), new LocalizedText(zone.getNameRu(), kazakh));
    }
}
