package kz.optibuy.delivery;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import kz.optibuy.delivery.persistence.DeliveryTermsRepository;
import kz.optibuy.shared.measure.Tri;

/** Whether suppliers deliver to a zone. Unknown is never "no" and never "yes". */
@Service
public class DeliveryCoverage {

    private final DeliveryTermsRepository terms;

    DeliveryCoverage(DeliveryTermsRepository terms) {
        this.terms = terms;
    }

    /**
     * The coverage of the zone for each supplier asked about:
     * <ul>
     *   <li>no zone given, or the supplier has not filled in its delivery terms: {@code UNKNOWN};</li>
     *   <li>terms filled in and the zone is among them: {@code YES};</li>
     *   <li>terms filled in without the zone: {@code NO}.</li>
     * </ul>
     */
    @Transactional(readOnly = true)
    public Map<UUID, Tri> coverage(Set<UUID> supplierIds, UUID zoneId) {
        Map<UUID, Tri> result = new HashMap<>();
        if (supplierIds.isEmpty()) {
            return result;
        }
        if (zoneId == null) {
            supplierIds.forEach(id -> result.put(id, Tri.UNKNOWN));
            return result;
        }
        Collection<UUID> withTerms = terms.findSupplierIdsWithTerms(supplierIds);
        Set<UUID> serving = terms.findSupplierIdsServing(zoneId, supplierIds);
        for (UUID supplierId : supplierIds) {
            if (serving.contains(supplierId)) {
                result.put(supplierId, Tri.YES);
            } else {
                result.put(supplierId, withTerms.contains(supplierId) ? Tri.NO : Tri.UNKNOWN);
            }
        }
        return result;
    }
}
