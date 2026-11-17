package kz.optibuy.delivery.persistence;

import java.math.BigDecimal;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * The terms of a supplier for one delivery zone. The cost rule is a kind plus the amounts it needs: {@code FIXED}
 * has {@code costAmount}; {@code FREE_FROM} has {@code thresholdAmount} and maybe {@code otherwiseAmount}; the other
 * kinds have none (the table's CHECK says the same). The rows of a supplier are replaced as a whole.
 */
@Entity
@Table(name = "delivery_zone_terms")
public class DeliveryZoneTerms {

    @Id
    private UUID id;

    @Column(name = "supplier_id", nullable = false)
    private UUID supplierId;

    @Column(name = "zone_id", nullable = false)
    private UUID zoneId;

    @Column(name = "cost_kind", nullable = false, length = 32)
    private String costKind;

    @Column(name = "cost_amount", precision = 19, scale = 4)
    private BigDecimal costAmount;

    @Column(name = "threshold_amount", precision = 19, scale = 4)
    private BigDecimal thresholdAmount;

    @Column(name = "otherwise_amount", precision = 19, scale = 4)
    private BigDecimal otherwiseAmount;

    @Column(length = 3)
    private String currency;

    @Column(name = "lead_time_days")
    private Integer leadTimeDays;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "delivery_days", columnDefinition = "varchar(3)[]")
    private List<String> deliveryDays;

    // a wall-clock time: bound as a java.time.LocalTime, never through java.sql.Time and the JVM / jdbc time zones
    @JdbcTypeCode(SqlTypes.LOCAL_TIME)
    @Column(name = "cutoff_time")
    private LocalTime cutoffTime;

    protected DeliveryZoneTerms() {
    }

    public DeliveryZoneTerms(UUID supplierId, UUID zoneId, String costKind, BigDecimal costAmount,
            BigDecimal thresholdAmount, BigDecimal otherwiseAmount, String currency, Integer leadTimeDays,
            List<String> deliveryDays, LocalTime cutoffTime) {
        this.id = UUID.randomUUID();
        this.supplierId = supplierId;
        this.zoneId = zoneId;
        this.costKind = costKind;
        this.costAmount = costAmount;
        this.thresholdAmount = thresholdAmount;
        this.otherwiseAmount = otherwiseAmount;
        this.currency = currency;
        this.leadTimeDays = leadTimeDays;
        this.deliveryDays = deliveryDays == null ? null : List.copyOf(deliveryDays);
        this.cutoffTime = cutoffTime;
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

    public String getCostKind() {
        return costKind;
    }

    public BigDecimal getCostAmount() {
        return costAmount;
    }

    public BigDecimal getThresholdAmount() {
        return thresholdAmount;
    }

    public BigDecimal getOtherwiseAmount() {
        return otherwiseAmount;
    }

    public String getCurrency() {
        return currency;
    }

    public Integer getLeadTimeDays() {
        return leadTimeDays;
    }

    public List<String> getDeliveryDays() {
        return deliveryDays;
    }

    public LocalTime getCutoffTime() {
        return cutoffTime;
    }
}
