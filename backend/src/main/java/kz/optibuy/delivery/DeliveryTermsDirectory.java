package kz.optibuy.delivery;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import kz.optibuy.delivery.persistence.DeliveryTerms;
import kz.optibuy.delivery.persistence.DeliveryTermsRepository;
import kz.optibuy.delivery.persistence.DeliveryZoneTerms;
import kz.optibuy.delivery.persistence.DeliveryZoneTermsRepository;
import kz.optibuy.shared.measure.DataSource;
import kz.optibuy.shared.measure.LocalizedText;
import kz.optibuy.shared.measure.Tri;
import kz.optibuy.shared.money.Money;

/**
 * What suppliers have said about their delivery, for the modules above {@code delivery}. A supplier that never
 * filled in its terms has no entry: every answer about it is unknown, never "free" and never "not served".
 */
@Service
public class DeliveryTermsDirectory {

    private final DeliveryTermsRepository terms;
    private final DeliveryZoneTermsRepository zoneTerms;

    DeliveryTermsDirectory(DeliveryTermsRepository terms, DeliveryZoneTermsRepository zoneTerms) {
        this.terms = terms;
        this.zoneTerms = zoneTerms;
    }

    /** Empty when the supplier has never filled in its terms. */
    @Transactional(readOnly = true)
    public Optional<DeliveryTermsInfo> termsOf(UUID supplierId) {
        return Optional.ofNullable(termsOf(List.of(supplierId)).get(supplierId));
    }

    /** The terms of the suppliers that have filled them in; a supplier without terms is not in the map. */
    @Transactional(readOnly = true)
    public Map<UUID, DeliveryTermsInfo> termsOf(Collection<UUID> supplierIds) {
        Map<UUID, DeliveryTermsInfo> result = new LinkedHashMap<>();
        if (supplierIds.isEmpty()) {
            return result;
        }
        Map<UUID, List<ZoneTermsInfo>> zonesBySupplier = new HashMap<>();
        for (DeliveryZoneTerms row : zoneTerms.findBySupplierIdInOrderBySupplierIdAscZoneIdAsc(supplierIds)) {
            zonesBySupplier.computeIfAbsent(row.getSupplierId(), id -> new ArrayList<>()).add(toInfo(row));
        }
        for (DeliveryTerms row : terms.findAllById(supplierIds)) {
            result.put(row.getSupplierId(), toInfo(row, zonesBySupplier.getOrDefault(row.getSupplierId(), List.of())));
        }
        return result;
    }

    /** The suppliers among those asked about that allow pickup (D-38); one query, a supplier without terms does not. */
    @Transactional(readOnly = true)
    public Set<UUID> pickupAvailable(Collection<UUID> supplierIds) {
        return supplierIds.isEmpty() ? Set.of() : new HashSet<>(terms.findPickupSupplierIds(supplierIds));
    }

    private static DeliveryTermsInfo toInfo(DeliveryTerms row, List<ZoneTermsInfo> zones) {
        Money amount = row.getMinOrderAmount() == null ? null : Money.of(row.getMinOrderAmount(), row.getMinOrderCurrency());
        MinimumOrderInfo minimumOrder = new MinimumOrderInfo(row.getMinOrderKind(), amount,
                Tri.valueOf(row.getMinOrderIncludesDelivery()));
        LocalizedText notes = row.getNotesRu() == null || row.getNotesRu().isBlank() ? null
                : new LocalizedText(row.getNotesRu(), row.getNotesKk() == null || row.getNotesKk().isBlank() ? null : row.getNotesKk());
        DataSource source = new DataSource(DataSource.Kind.valueOf(row.getSourceKind()),
                row.getSourceLabel() == null || row.getSourceLabel().isBlank() ? null : row.getSourceLabel(), null);
        LocalizedText pickupNote = row.getPickupNoteRu() == null || row.getPickupNoteRu().isBlank() ? null
                : new LocalizedText(row.getPickupNoteRu(), row.getPickupNoteKk() == null || row.getPickupNoteKk().isBlank() ? null : row.getPickupNoteKk());
        return new DeliveryTermsInfo(row.getSupplierId(), zones, minimumOrder, new PickupInfo(row.isPickupAvailable(), pickupNote),
                notes, row.getUpdatedAt(), source, row.getVersion());
    }

    private static ZoneTermsInfo toInfo(DeliveryZoneTerms row) {
        return new ZoneTermsInfo(row.getZoneId(), row.getCostKind(), money(row.getCostAmount(), row.getCurrency()),
                money(row.getThresholdAmount(), row.getCurrency()), money(row.getOtherwiseAmount(), row.getCurrency()),
                row.getLeadTimeDays(), row.getDeliveryDays(), row.getCutoffTime());
    }

    private static Money money(BigDecimal amount, String currency) {
        return amount == null ? null : Money.of(amount, currency);
    }
}
