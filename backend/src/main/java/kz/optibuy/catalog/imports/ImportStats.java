package kz.optibuy.catalog.imports;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** {@code PriceImport.stats}: how many rows there are in each state; {@code published} is what the import published. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ImportStats(int total, int valid, int warnings, int errors, int excluded, int published) {

    public static ImportStats empty() {
        return new ImportStats(0, 0, 0, 0, 0, 0);
    }

    public ImportStats withPublished(int count) {
        return new ImportStats(total, valid, warnings, errors, excluded, count);
    }
}
