package kz.optibuy.delivery.persistence;

import java.util.UUID;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.Immutable;

/**
 * The delivery terms of a supplier: one row per supplier that has filled them in. Read-only here, and mapped only
 * as far as the coverage of a zone needs it.
 */
@Entity
@Immutable
@Table(name = "delivery_terms")
public class DeliveryTerms {

    @Id
    private UUID supplierId;

    protected DeliveryTerms() {
    }

    public UUID getSupplierId() {
        return supplierId;
    }
}
