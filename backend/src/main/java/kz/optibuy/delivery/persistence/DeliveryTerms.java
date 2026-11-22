package kz.optibuy.delivery.persistence;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * The delivery terms of a supplier: one row per supplier that has filled them in, with its minimum order and notes.
 * The zones are {@link DeliveryZoneTerms}. {@code version} is a wrapper so that a new row is recognised as new
 * although its id is assigned.
 */
@Entity
@Table(name = "delivery_terms")
public class DeliveryTerms {

    @Id
    @Column(name = "supplier_id")
    private UUID supplierId;

    @Column(name = "min_order_kind", nullable = false, length = 32)
    private String minOrderKind;

    @Column(name = "min_order_amount", precision = 19, scale = 4)
    private BigDecimal minOrderAmount;

    @Column(name = "min_order_currency", length = 3)
    private String minOrderCurrency;

    @Column(name = "min_order_includes_delivery", nullable = false, length = 32)
    private String minOrderIncludesDelivery;

    @Column(name = "notes_ru", length = 2000)
    private String notesRu;

    @Column(name = "notes_kk", length = 2000)
    private String notesKk;

    @Column(name = "pickup_available", nullable = false)
    private boolean pickupAvailable;

    @Column(name = "pickup_note_ru", length = 500)
    private String pickupNoteRu;

    @Column(name = "pickup_note_kk", length = 500)
    private String pickupNoteKk;

    @Column(name = "source_kind", nullable = false, length = 32)
    private String sourceKind;

    @Column(name = "source_label", length = 300)
    private String sourceLabel;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private Long version;

    protected DeliveryTerms() {
    }

    /** Terms filled in by the supplier itself. */
    public DeliveryTerms(UUID supplierId, Instant now) {
        this.supplierId = supplierId;
        this.sourceKind = "SUPPLIER";
        this.createdAt = now;
        this.updatedAt = now;
    }

    public UUID getSupplierId() {
        return supplierId;
    }

    public String getMinOrderKind() {
        return minOrderKind;
    }

    public BigDecimal getMinOrderAmount() {
        return minOrderAmount;
    }

    public String getMinOrderCurrency() {
        return minOrderCurrency;
    }

    public String getMinOrderIncludesDelivery() {
        return minOrderIncludesDelivery;
    }

    public String getNotesRu() {
        return notesRu;
    }

    public String getNotesKk() {
        return notesKk;
    }

    public boolean isPickupAvailable() {
        return pickupAvailable;
    }

    public String getPickupNoteRu() {
        return pickupNoteRu;
    }

    public String getPickupNoteKk() {
        return pickupNoteKk;
    }

    /** D-38: replaces the pickup terms; the note is kept only with its Russian text. */
    public void replacePickup(boolean available, String russianNote, String kazakhNote) {
        this.pickupAvailable = available;
        this.pickupNoteRu = russianNote;
        this.pickupNoteKk = russianNote == null ? null : kazakhNote;
    }

    public String getSourceKind() {
        return sourceKind;
    }

    public String getSourceLabel() {
        return sourceLabel;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public long getVersion() {
        return version == null ? 0 : version;
    }

    /** Replaces everything the supplier says besides the zones. */
    public void replace(String kind, BigDecimal amount, String currency, String includesDelivery, String russianNotes,
            String kazakhNotes, Instant now) {
        this.minOrderKind = kind;
        this.minOrderAmount = amount;
        this.minOrderCurrency = currency;
        this.minOrderIncludesDelivery = includesDelivery;
        this.notesRu = russianNotes;
        this.notesKk = russianNotes == null ? null : kazakhNotes;
        this.sourceKind = "SUPPLIER";
        this.sourceLabel = null;
        this.updatedAt = now;
    }
}
