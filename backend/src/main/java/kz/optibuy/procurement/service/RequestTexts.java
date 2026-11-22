package kz.optibuy.procurement.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.springframework.stereotype.Component;

import kz.optibuy.catalog.SaleUnit;
import kz.optibuy.shared.i18n.ApiMessages;

import tools.jackson.databind.JsonNode;

/**
 * The texts of requests to suppliers, in the language of the request, from the message bundles (F-REQ-01; C-10; D-33). A text
 * holds only what one supplier is asked about: its own lines as "Name (brand) — 3 × Bottle 1,5 l" or "Name — 2,5 kg", the
 * delivery date and address, the questions about what is unknown. It never holds a price, and nothing of another supplier.
 * The texts are drafts for the user to read and send themselves; nothing is sent from here.
 */
@Component
class RequestTexts {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    /** One line of a request: the name the supplier gave, the brand, how much in the sale unit. */
    record TextLine(String name, String brand, SaleUnit saleUnit, BigDecimal quantity) {
    }

    /**
     * How the order is handed over (D-38, D-39): picked up at the address of the supplier ({@code pickupAddress} null when the
     * supplier gave none), or delivered to {@code deliveryAddress}.
     */
    record Fulfillment(boolean pickup, String pickupAddress, JsonNode deliveryAddress) {

        static Fulfillment pickup(String pickupAddress) {
            return new Fulfillment(true, pickupAddress, null);
        }

        static Fulfillment delivery(JsonNode deliveryAddress) {
            return new Fulfillment(false, null, deliveryAddress);
        }
    }

    private final ApiMessages messages;

    RequestTexts(ApiMessages messages) {
        this.messages = messages;
    }

    String generate(Locale language, String cafeName, Fulfillment fulfillment, LocalDate date, List<TextLine> lines,
            List<String> questions) {
        StringBuilder text = new StringBuilder(msg("REQUEST_TEXT.greeting", language, cafeName)).append("\n\n");
        int number = 1;
        for (TextLine line : lines) {
            text.append(number++).append(". ").append(title(line)).append(" — ").append(quantity(line)).append('\n');
        }
        text.append('\n');
        if (fulfillment.pickup()) {
            // D-38: the café comes itself; the address of the branch is not in the text, the address of the supplier is, when known
            text.append(msg("REQUEST_TEXT.pickup", language)).append('\n');
            if (fulfillment.pickupAddress() != null && !fulfillment.pickupAddress().isBlank()) {
                text.append(msg("REQUEST_TEXT.address", language, fulfillment.pickupAddress())).append('\n');
            }
            if (date != null) {
                text.append(msg("REQUEST_TEXT.pickupDate", language, DATE.format(date))).append('\n');
            }
        } else {
            if (date != null) {
                text.append(msg("REQUEST_TEXT.deliveryDate", language, DATE.format(date))).append('\n');
            }
            text.append(msg("REQUEST_TEXT.delivery", language, address(fulfillment.deliveryAddress(), language))).append('\n');
        }
        if (!questions.isEmpty()) {
            text.append('\n').append(msg("REQUEST_TEXT.questions", language)).append('\n');
            questions.forEach(question -> text.append("- ").append(question).append('\n'));
        }
        text.append('\n').append(msg("REQUEST_TEXT.closing", language));
        return text.toString();
    }

    /** One question for each unknown of the part: the price, the delivery, the availability, the minimum order. */
    List<String> questions(Locale language, List<String> unknownParts, List<String> unknownPriceNames,
            List<String> unknownAvailabilityNames, LocalDate date) {
        List<String> questions = new ArrayList<>();
        for (String part : unknownParts) {
            switch (part) {
                case "PRICE" -> questions.add(msg("REQUEST_TEXT.question.price", language, String.join(", ", unknownPriceNames)));
                case "DELIVERY" -> questions.add(msg("REQUEST_TEXT.question.delivery", language, date == null ? "" : DATE.format(date)));
                case "AVAILABILITY" -> questions.add(msg("REQUEST_TEXT.question.availability", language,
                        String.join(", ", unknownAvailabilityNames)));
                case "MINIMUM_ORDER" -> questions.add(msg("REQUEST_TEXT.question.minimumOrder", language));
                case "OTHER_ADDRESS" -> questions.add(msg("REQUEST_TEXT.question.otherAddress", language));
                default -> { }
            }
        }
        return questions;
    }

    /** "Name (brand)": the brand is added unless the name already has it. */
    static String title(TextLine line) {
        String name = line.name() == null ? "" : line.name();
        String brand = line.brand();
        if (brand == null || brand.isBlank() || name.toLowerCase(Locale.ROOT).contains(brand.toLowerCase(Locale.ROOT))) {
            return name;
        }
        return name + " (" + brand + ")";
    }

    /** "3 × Bottle 1,5 l" for packs, "2,5 kg" by weight. */
    static String quantity(TextLine line) {
        String number = QuantityRules.text(line.quantity()).replace('.', ',');
        return line.saleUnit().kind() == SaleUnit.Kind.WEIGHT ? number + " " + line.saleUnit().label()
                : number + " × " + line.saleUnit().label();
    }

    private String address(JsonNode address, Locale language) {
        StringBuilder text = new StringBuilder(msg("REQUEST_TEXT_CITY." + address.path("city").asString("ALMATY"), language));
        text.append(", ").append(address.path("street").asString("")).append(", ").append(address.path("building").asString(""));
        if (address.path("unit").isString() && !address.path("unit").asString().isBlank()) {
            text.append(", ").append(address.path("unit").asString());
        }
        if (address.path("comment").isString() && !address.path("comment").asString().isBlank()) {
            text.append(" (").append(address.path("comment").asString()).append(')');
        }
        return text.toString();
    }

    private String msg(String key, Locale language, Object... args) {
        return messages.text(key, args, language).text();
    }
}
