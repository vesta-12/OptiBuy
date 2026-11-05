package persistencecheck;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import kz.optibuy.shared.measure.DataSource;
import kz.optibuy.shared.measure.LocalizedText;
import kz.optibuy.shared.measure.PackSpec;
import kz.optibuy.shared.measure.Price;
import kz.optibuy.shared.measure.Quantity;
import kz.optibuy.shared.measure.Tri;
import kz.optibuy.shared.money.Money;

/** A payload shaped like a future snapshot, with every shared value type in it. Not a production model. */
public record MeasureSnapshot(
        int schemaVersion,
        Quantity need,
        Quantity needInGrams,
        Quantity nothing,
        PackSpec crate,
        PackSpec bag,
        Price knownPrice,
        Price unknownPrice,
        Money total,
        Tri coverage,
        Tri unknownCoverage,
        DataSource source,
        LocalizedText bothLanguages,
        LocalizedText russianOnly,
        List<Quantity> lines,
        Instant calculatedAt,
        LocalDate validUntil) {
}
