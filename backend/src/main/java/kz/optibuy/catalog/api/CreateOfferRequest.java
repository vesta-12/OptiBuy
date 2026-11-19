package kz.optibuy.catalog.api;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import kz.optibuy.catalog.persistence.Offer.Availability;
import kz.optibuy.catalog.service.SupplierOffers;
import kz.optibuy.catalog.service.SupplierOffers.AttributeInput;
import kz.optibuy.catalog.service.SupplierOffers.NewOffer;
import kz.optibuy.shared.measure.PackSpec;
import kz.optibuy.shared.measure.Price;

/**
 * {@code OfferInput} of {@code docs/api/06-supplier.md}. The price may have no amount ("цена по запросу"); the pack and
 * the basis of the price are always there, and the server keeps exactly what was sent. The status of the match is not
 * here: the system sets it.
 */
public record CreateOfferRequest(
        @NotBlank @Size(max = 300) String title,
        @Size(max = 100) String sku,
        @Size(max = 200) String brand,
        UUID categoryId,
        UUID productId,
        @Valid List<AttributeRequest> attributes,
        @NotNull PackSpec pack,
        @NotNull Price price,
        LocalDate priceValidUntil,
        @NotNull Availability availability,
        Boolean soldByWeight,
        String weightStep,
        String weightMin) {

    public record AttributeRequest(@NotNull String key, @NotNull String value) {
    }

    NewOffer toService() {
        return new NewOffer(title, sku, brand, categoryId, productId, attributes(attributes), pack, price,
                priceValidUntil, availability, Boolean.TRUE.equals(soldByWeight),
                SupplierOffers.decimal("weightStep", weightStep), SupplierOffers.decimal("weightMin", weightMin));
    }

    static List<AttributeInput> attributes(List<AttributeRequest> attributes) {
        return attributes == null ? null : attributes.stream()
                .map(attribute -> attribute == null ? null : new AttributeInput(attribute.key(), attribute.value())).toList();
    }
}
