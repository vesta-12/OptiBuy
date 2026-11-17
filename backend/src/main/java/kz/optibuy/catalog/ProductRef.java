package kz.optibuy.catalog;

import java.util.UUID;

import kz.optibuy.shared.measure.LocalizedText;
import kz.optibuy.shared.measure.MeasureUnit;

/** A product of the common catalog as other modules see it (M-05: what a need item takes from it). */
public record ProductRef(UUID id, LocalizedText name, UUID categoryId, MeasureUnit baseUnit) {
}
