package kz.optibuy.procurement.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.springframework.stereotype.Component;

import kz.optibuy.shared.i18n.ApiMessages;

import tools.jackson.databind.JsonNode;

/**
 * The texts of requests to suppliers, in the language of the request, from the message bundles (M-09; C-10). A text holds
 * only what one supplier is asked about: its own lines, the delivery date and address, the questions about what is
 * unknown. It never holds a price, and nothing of another supplier. The texts are drafts for the user to read and send
 * themselves; nothing is sent from here.
 */
@Component
class RequestTexts {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    private final ApiMessages messages;

    RequestTexts(ApiMessages messages) {
        this.messages = messages;
    }

    /** @param lines the lines of one supplier as stored in the sub-order ({@code SubOrderLine}) */
    String generate(Locale language, String cafeName, JsonNode address, LocalDate date, List<JsonNode> lines, List<String> questions) {
        StringBuilder text = new StringBuilder(msg("REQUEST_TEXT.greeting", language, cafeName)).append("\n\n");
        int number = 1;
        for (JsonNode line : lines) {
            String pack = packLabel(line.path("pack"), language);
            String purchased = quantity(line.path("purchasedQuantity"), language);
            long packs = line.path("packs").asLong();
            JsonNode overbuy = line.path("overbuy");
            String name = line.path("name").asString("");
            String needed = quantity(line.path("neededQuantity"), language);
            // the pack description is printed once: when the name already holds it, the short form is used
            boolean packInName = containsNormalized(name, pack);
            String key = "REQUEST_TEXT.line" + (overbuy.isObject() ? "Overbuy" : "") + (packInName ? "Short" : "");
            if (packInName) {
                text.append(overbuy.isObject() ? msg(key, language, number, name, packs, purchased, needed)
                        : msg(key, language, number, name, packs, purchased));
            } else {
                text.append(overbuy.isObject() ? msg(key, language, number, name, packs, pack, purchased, needed)
                        : msg(key, language, number, name, packs, pack, purchased));
            }
            text.append('\n');
            number++;
        }
        text.append('\n');
        if (date != null) {
            text.append(msg("REQUEST_TEXT.deliveryDate", language, DATE.format(date))).append('\n');
        }
        text.append(msg("REQUEST_TEXT.address", language, address(address, language))).append('\n');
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
                default -> { }
            }
        }
        return questions;
    }

    /** The text of a request about one open item (no price anywhere). */
    String openItem(Locale language, String name, JsonNode quantity, List<String> brands, String note) {
        StringBuilder text = new StringBuilder(msg("OPEN_ITEM_REQUEST.text", language, name, quantity(quantity, language)));
        if (!brands.isEmpty()) {
            text.append(' ').append(msg("OPEN_ITEM_REQUEST.brands", language, String.join(", ", brands)));
        }
        if (note != null && !note.isBlank()) {
            text.append(' ').append(msg("OPEN_ITEM_REQUEST.note", language, note));
        }
        return text.toString();
    }

    /** The title of a repeated or revised need: the old title with a mark, within the limit of a title. */
    String titleOf(String key, String title, Locale language) {
        String text = msg(key, language, title);
        return text.length() > 200 ? text.substring(0, 200) : text;
    }

    String note(String key, Locale language) {
        return msg(key, language);
    }

    String quantity(JsonNode quantity, Locale language) {
        BigDecimal value = new BigDecimal(quantity.path("value").asString("0")).stripTrailingZeros();
        String unit = quantity.path("unit").asString("");
        return value.toPlainString() + " " + msg("REFERENCE.unit." + unit + ".short", language);
    }

    /** Case-insensitive, commas and runs of spaces ignored: is the text already part of the name. */
    static boolean containsNormalized(String name, String part) {
        String needle = normalize(part);
        return !needle.isEmpty() && normalize(name).contains(needle);
    }

    private static String normalize(String text) {
        return text == null ? "" : text.toLowerCase(Locale.ROOT).replace(',', ' ').replaceAll("\\s+", " ").trim();
    }

    private String packLabel(JsonNode pack, Locale language) {
        JsonNode label = pack.path("label");
        if (label.isString() && !label.asString().isBlank()) {
            return label.asString();
        }
        String content = quantity(pack.path("content"), language);
        long inner = pack.path("innerCount").asLong(1);
        return inner > 1 ? inner + " × " + content : content;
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
