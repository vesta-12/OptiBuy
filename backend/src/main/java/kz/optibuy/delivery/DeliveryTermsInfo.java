package kz.optibuy.delivery;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import kz.optibuy.shared.measure.DataSource;
import kz.optibuy.shared.measure.LocalizedText;

/**
 * What a supplier has said about its delivery. A zone that is not in {@code zones} is not served; a supplier with no
 * terms at all (see {@link DeliveryTermsDirectory#termsOf}) has said nothing, and everything about it is unknown.
 */
public record DeliveryTermsInfo(UUID supplierId, List<ZoneTermsInfo> zones, MinimumOrderInfo minimumOrder,
        LocalizedText notes, Instant updatedAt, DataSource source, long version) {

    public DeliveryTermsInfo {
        zones = List.copyOf(zones);
    }
}
