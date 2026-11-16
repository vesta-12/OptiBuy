package kz.optibuy.delivery.persistence;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.Immutable;

/** The terms of a supplier for one delivery zone. Read-only here: only the fact that the zone is served matters. */
@Entity
@Immutable
@Table(name = "delivery_zone_terms")
public class DeliveryZoneTerms {

    @Id
    private UUID id;

    @Column(name = "supplier_id", nullable = false)
    private UUID supplierId;

    @Column(name = "zone_id", nullable = false)
    private UUID zoneId;

    protected DeliveryZoneTerms() {
    }

    public UUID getId() {
        return id;
    }

    public UUID getSupplierId() {
        return supplierId;
    }

    public UUID getZoneId() {
        return zoneId;
    }
}
