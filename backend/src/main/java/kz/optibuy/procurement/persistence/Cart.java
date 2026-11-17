package kz.optibuy.procurement.persistence;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UuidGenerator;
import org.hibernate.type.SqlTypes;

/**
 * The need of a café: what it must buy and the limits of the purchase (a "cart" in the contract). It is not a
 * purchase and holds no prices. The organization is held as an id and a need is always looked up by its id <em>and</em>
 * the organization id.
 * <p>
 * Every change of the need, of its items or of its limits goes through {@link #touch} or {@link #markChanged}: it moves
 * {@code updatedAt}, so that the row changes and {@code version} grows; {@code markChanged}, for what a calculation depends
 * on, also turns a calculated need into {@code RECALCULATION_REQUIRED}.
 * The version of the need is the one version a client keeps for the whole need, items included.
 */
@Entity
@Table(name = "cart")
public class Cart {

    public enum Status { DRAFT, CALCULATED, RECALCULATION_REQUIRED, CHECKED_OUT }

    public enum SupplierMode { ANY, MY_SUPPLIERS_ONLY, SELECTED_ONLY }

    @Id
    @GeneratedValue
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "branch_id")
    private UUID branchId;

    @Column(length = 200)
    private String title;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private Status status;

    @Column(name = "desired_delivery_date")
    private LocalDate desiredDeliveryDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "supplier_mode", nullable = false, length = 32)
    private SupplierMode supplierMode;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "selected_supplier_ids", nullable = false, columnDefinition = "uuid[]")
    private List<UUID> selectedSupplierIds;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "excluded_supplier_ids", nullable = false, columnDefinition = "uuid[]")
    private List<UUID> excludedSupplierIds;

    @Column(name = "max_suppliers")
    private Integer maxSuppliers;

    @Column(name = "repeated_from_purchase_id")
    private UUID repeatedFromPurchaseId;

    @Column(name = "created_by", nullable = false, updatable = false)
    private UUID createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private long version;

    @OneToMany(mappedBy = "cart", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("position asc, id asc")
    private List<CartItem> items = new ArrayList<>();

    protected Cart() {
    }

    public Cart(UUID organizationId, UUID branchId, String title, UUID createdBy, Instant now) {
        this.organizationId = organizationId;
        this.branchId = branchId;
        this.title = title;
        this.createdBy = createdBy;
        this.status = Status.DRAFT;
        this.supplierMode = SupplierMode.ANY;
        this.selectedSupplierIds = new ArrayList<>();
        this.excludedSupplierIds = new ArrayList<>();
        this.createdAt = now;
        this.updatedAt = now;
    }

    /** Any saved change: the row changes, so the version of the need grows (also for a change of an item only). */
    public void touch(Instant now) {
        // never the same value twice: an unchanged row would not grow the version
        updatedAt = now.isAfter(updatedAt) ? now : updatedAt.plusNanos(1_000);
    }

    /** A change that a calculation depends on (items, branch, limits): a calculation made before is out of date. */
    public void markChanged(Instant now) {
        if (status == Status.CALCULATED) {
            status = Status.RECALCULATION_REQUIRED;
        }
        touch(now);
    }

    /** M-09: the need becomes a purchase and read-only; the row changes, so the version grows. */
    public void checkOut(Instant now) {
        status = Status.CHECKED_OUT;
        touch(now);
    }

    /** M-09: this need is a repeat (or a revision) of a purchase. */
    public void repeatOf(UUID purchaseId) {
        this.repeatedFromPurchaseId = purchaseId;
    }

    public void retitle(String newTitle) {
        this.title = newTitle;
    }

    public void moveToBranch(UUID newBranchId) {
        this.branchId = newBranchId;
    }

    public void limit(LocalDate deliveryDate, SupplierMode mode, List<UUID> selected, List<UUID> excluded,
            Integer maxSupplierCount) {
        this.desiredDeliveryDate = deliveryDate;
        this.supplierMode = mode;
        this.selectedSupplierIds = new ArrayList<>(selected);
        this.excludedSupplierIds = new ArrayList<>(excluded);
        this.maxSuppliers = maxSupplierCount;
    }

    public CartItem addItem(CartItem item) {
        items.add(item);
        return item;
    }

    public void removeItem(CartItem item) {
        items.remove(item);
    }

    public boolean isCheckedOut() {
        return status == Status.CHECKED_OUT;
    }

    public UUID getId() {
        return id;
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    public UUID getBranchId() {
        return branchId;
    }

    public String getTitle() {
        return title;
    }

    public Status getStatus() {
        return status;
    }

    public LocalDate getDesiredDeliveryDate() {
        return desiredDeliveryDate;
    }

    public SupplierMode getSupplierMode() {
        return supplierMode;
    }

    public List<UUID> getSelectedSupplierIds() {
        return List.copyOf(selectedSupplierIds);
    }

    public List<UUID> getExcludedSupplierIds() {
        return List.copyOf(excludedSupplierIds);
    }

    public Integer getMaxSuppliers() {
        return maxSuppliers;
    }

    public UUID getRepeatedFromPurchaseId() {
        return repeatedFromPurchaseId;
    }

    public UUID getCreatedBy() {
        return createdBy;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public long getVersion() {
        return version;
    }

    /** The items in the order they were added. */
    public List<CartItem> getItems() {
        return List.copyOf(items);
    }
}
