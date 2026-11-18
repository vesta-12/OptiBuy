package kz.optibuy.procurement.service;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import kz.optibuy.procurement.service.CartView.UserView;
import kz.optibuy.shared.money.Money;

import tools.jackson.databind.JsonNode;

/**
 * A purchase as in the contract ({@code Purchase}, {@code docs/api/04-procurement.md}, "Закупка и запросы
 * поставщикам"): the field names are the contract's. The snapshots are JSON written at checkout and sent as they were.
 */
public record PurchaseView(UUID id, UUID cartId, JsonNode branch, LocalDate desiredDeliveryDate, JsonNode variantSnapshot,
        List<SubOrderView> subOrders, Map<RequestStatus, Long> statusCounts, boolean needsRecalculation, UserView createdBy,
        Instant createdAt) {

    /** One mark or edit; {@code markedByUser} is always true: a mark is the user's act, never the supplier's answer (C-11). */
    public record EventView(UUID id, String type, Instant at, UserView by, boolean markedByUser, String comment,
            JsonNode previousTerms, JsonNode newTerms) {
    }

    public record SubOrderView(UUID id, JsonNode supplier, JsonNode contacts, JsonNode lines, Money goodsTotal,
            JsonNode delivery, JsonNode minimumOrder, Money total, JsonNode openQuestions, RequestStatus status,
            String requestText, boolean requestTextEdited, boolean termsChanged, List<EventView> events, long version) {
    }

    /** A row of the history ({@code PurchaseSummary}). */
    public record Summary(UUID id, JsonNode branch, LocalDate desiredDeliveryDate, Map<RequestStatus, Long> statusCounts,
            boolean needsRecalculation, Instant createdAt, UserView createdBy, List<String> supplierNames, Money totalKnown,
            Money total) {
    }
}
