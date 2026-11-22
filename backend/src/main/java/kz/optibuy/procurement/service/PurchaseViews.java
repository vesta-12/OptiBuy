package kz.optibuy.procurement.service;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Component;

import kz.optibuy.identity.UserDirectory;
import kz.optibuy.procurement.persistence.PurchaseStore;
import kz.optibuy.procurement.persistence.PurchaseStore.EventRow;
import kz.optibuy.procurement.persistence.PurchaseStore.PurchaseRow;
import kz.optibuy.procurement.persistence.PurchaseStore.SubOrderRow;
import kz.optibuy.procurement.service.PurchaseView.EventView;
import kz.optibuy.procurement.service.PurchaseView.SavedView;
import kz.optibuy.procurement.service.PurchaseView.SubOrderView;
import kz.optibuy.procurement.service.PurchaseView.Summary;
import kz.optibuy.procurement.service.PurchaseView.UserView;
import kz.optibuy.shared.money.Money;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Reads a purchase back from its rows and turns it into the contract's shape (M-09). */
@Component
class PurchaseViews {

    private final PurchaseStore store;
    private final UserDirectory users;
    private final JsonMapper json;

    PurchaseViews(PurchaseStore store, UserDirectory users, JsonMapper json) {
        this.store = store;
        this.users = users;
        this.json = json;
    }

    PurchaseView purchase(PurchaseRow purchase) {
        List<SubOrderRow> rows = store.subOrdersOf(List.of(purchase.id()));
        Map<UUID, List<EventRow>> events = eventsBy(rows);
        Set<UUID> userIds = new HashSet<>(List.of(purchase.createdBy()));
        if (purchase.savedBy() != null) {
            userIds.add(purchase.savedBy());
        }
        events.values().forEach(list -> list.forEach(event -> userIds.add(event.byUserId())));
        Map<UUID, String> names = users.displayNames(userIds);
        List<SubOrderView> subOrders = rows.stream().map(row -> subOrder(row, events.getOrDefault(row.id(), List.of()), names)).toList();
        return new PurchaseView(purchase.id(), purchase.cartId(), json.readTree(purchase.branchSnapshot()),
                purchase.desiredDeliveryDate(), purchase.plan(), node(purchase.options()), totals(purchase), saved(purchase, names), subOrders, counts(rows),
                rows.stream().anyMatch(SubOrderRow::termsChanged), user(purchase.createdBy(), names), purchase.createdAt());
    }

    SubOrderView subOrder(SubOrderRow row) {
        List<EventRow> events = store.eventsOf(List.of(row.id()));
        return subOrder(row, events, users.displayNames(events.stream().map(EventRow::byUserId).collect(java.util.stream.Collectors.toSet())));
    }

    List<Summary> summaries(List<PurchaseRow> purchases) {
        List<SubOrderRow> all = store.subOrdersOf(purchases.stream().map(PurchaseRow::id).toList());
        Map<UUID, List<SubOrderRow>> byPurchase = new LinkedHashMap<>();
        all.forEach(row -> byPurchase.computeIfAbsent(row.purchaseId(), id -> new ArrayList<>()).add(row));
        Set<UUID> people = new HashSet<>();
        purchases.forEach(purchase -> {
            people.add(purchase.createdBy());
            if (purchase.savedBy() != null) {
                people.add(purchase.savedBy());
            }
        });
        Map<UUID, String> names = users.displayNames(people);
        List<Summary> result = new ArrayList<>();
        for (PurchaseRow purchase : purchases) {
            List<SubOrderRow> rows = byPurchase.getOrDefault(purchase.id(), List.of());
            JsonNode totals = totals(purchase);
            Money goods = money(totals.path("goodsKnown"));
            Money delivery = money(totals.path("deliveryKnown"));
            Money known = goods == null ? Money.zero(Money.KZT) : delivery == null ? goods : goods.add(delivery);
            int linesCount = rows.stream().mapToInt(row -> json.readTree(row.lines()).size()).sum();
            List<String> suppliers = new ArrayList<>(new LinkedHashSet<>(rows.stream()
                    .map(row -> json.readTree(row.supplierSnapshot()).path("supplier").path("name").asString("")).toList()));
            result.add(new Summary(purchase.id(), json.readTree(purchase.branchSnapshot()), purchase.desiredDeliveryDate(),
                    counts(rows), rows.stream().anyMatch(SubOrderRow::termsChanged), purchase.createdAt(),
                    user(purchase.createdBy(), names), saved(purchase, names), suppliers, linesCount, known,
                    money(totals.path("total"))));
        }
        return result;
    }

    private Map<UUID, List<EventRow>> eventsBy(List<SubOrderRow> rows) {
        Map<UUID, List<EventRow>> events = new LinkedHashMap<>();
        store.eventsOf(rows.stream().map(SubOrderRow::id).toList())
                .forEach(event -> events.computeIfAbsent(event.subOrderId(), id -> new ArrayList<>()).add(event));
        return events;
    }

    private SubOrderView subOrder(SubOrderRow row, List<EventRow> events, Map<UUID, String> names) {
        JsonNode supplier = json.readTree(row.supplierSnapshot());
        List<EventView> eventViews = events.stream().map(event -> new EventView(event.id(), event.type(), event.at(),
                user(event.byUserId(), names), true, event.comment(), node(event.previousTerms()), node(event.newTerms()))).toList();
        return new SubOrderView(row.id(), supplier.path("supplier"), supplier.path("contacts"), linesOf(row.lines()),
                row.goodsTotalAmount() == null ? null : Money.ofRounded(row.goodsTotalAmount(), row.goodsTotalCurrency()),
                json.readTree(row.delivery()), row.fulfillment(), row.pickupAddress(), node(row.deliveryAddress()),
                row.deliveryAddressChanged(), json.readTree(row.minimumOrder()),
                row.totalAmount() == null ? null : Money.ofRounded(row.totalAmount(), row.totalCurrency()),
                json.readTree(row.openQuestions()), RequestStatus.valueOf(row.status()), row.requestText(),
                row.requestTextEdited(), row.termsChanged(), eventViews, row.version());
    }

    /** {@code goodsKnown, deliveryKnown, total}; a purchase from before D-33 keeps more in its stored totals, which is not shown. */
    private JsonNode totals(PurchaseRow purchase) {
        JsonNode stored = purchase.totals() == null ? json.createObjectNode() : json.readTree(purchase.totals());
        tools.jackson.databind.node.ObjectNode out = json.createObjectNode();
        out.set("goodsKnown", stored.path("goodsKnown").isMissingNode() ? json.nullNode() : stored.path("goodsKnown"));
        out.set("deliveryKnown", stored.path("deliveryKnown").isMissingNode() ? json.nullNode() : stored.path("deliveryKnown"));
        out.set("total", stored.path("total").isMissingNode() ? json.nullNode() : stored.path("total"));
        return out;
    }

    private static SavedView saved(PurchaseRow purchase, Map<UUID, String> names) {
        return purchase.savedAt() == null ? null
                : new SavedView(purchase.savedTitle(), purchase.savedAt(), user(purchase.savedBy(), names));
    }

    /** A line of a purchase from before D-33 has an {@code itemId}; it is sent as it was, marked {@code legacy}. */
    private JsonNode linesOf(String stored) {
        JsonNode lines = json.readTree(stored);
        for (JsonNode line : lines) {
            if (line.has("itemId") && line instanceof tools.jackson.databind.node.ObjectNode object) {
                object.put("legacy", true);
            }
        }
        return lines;
    }

    private JsonNode node(String text) {
        return text == null ? null : json.readTree(text);
    }

    private static Map<RequestStatus, Long> counts(List<SubOrderRow> rows) {
        Map<RequestStatus, Long> counts = new EnumMap<>(RequestStatus.class);
        for (RequestStatus status : RequestStatus.values()) {
            counts.put(status, rows.stream().filter(row -> row.status().equals(status.name())).count());
        }
        return counts;
    }

    private static UserView user(UUID id, Map<UUID, String> names) {
        return new UserView(id, names.getOrDefault(id, ""));
    }

    private Money money(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return null;
        }
        return json.treeToValue(node, Money.class);
    }
}
