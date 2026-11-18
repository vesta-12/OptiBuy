package kz.optibuy.procurement.service;

import static kz.optibuy.identity.Permission.PURCHASES_EDIT;
import static kz.optibuy.identity.Permission.PURCHASES_READ;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import kz.optibuy.identity.CafeBranches;
import kz.optibuy.identity.OrganizationAccess;
import kz.optibuy.identity.Permission;
import kz.optibuy.procurement.persistence.PurchaseStore;
import kz.optibuy.procurement.persistence.PurchaseStore.EventRow;
import kz.optibuy.procurement.persistence.PurchaseStore.Filter;
import kz.optibuy.procurement.persistence.PurchaseStore.PurchaseRow;
import kz.optibuy.procurement.persistence.PurchaseStore.SubOrderRow;
import kz.optibuy.procurement.service.PurchaseView.SubOrderView;
import kz.optibuy.procurement.service.PurchaseView.Summary;
import kz.optibuy.shared.api.ApiException;
import kz.optibuy.shared.api.ErrorCodes;
import kz.optibuy.shared.api.FieldValidationException;
import kz.optibuy.shared.api.PageRequests;
import kz.optibuy.shared.api.VersionCheck;
import kz.optibuy.shared.measure.Price;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The history of purchases and the requests to suppliers (M-09; F-REQ-03..07, F-HIS-01, 02; C-10, C-11, T-04).
 * <p>
 * Statuses are set <b>only by the user</b>, with a mark; an opened WhatsApp or a copied text changes nothing. A mark follows
 * the table below, anything else is {@code 409 INVALID_TRANSITION}. A mark {@code CHANGED} keeps the terms that were in
 * {@code previousTerms} and the new ones in {@code newTerms}; the public offer of the supplier is not touched (T-04), and the
 * calculated sub-order stays as it was. History is append-only: events are never changed or deleted.
 * <pre>
 *   PREPARED              SENT      -> AWAITING_CONFIRMATION
 *   AWAITING_CONFIRMATION CONFIRMED -> CONFIRMED_BY_USER, CHANGED -> CHANGED_BY_USER, DECLINED -> DECLINED_BY_USER
 *   CHANGED_BY_USER       CONFIRMED -> CONFIRMED_BY_USER, CHANGED -> CHANGED_BY_USER, DECLINED -> DECLINED_BY_USER
 *   CONFIRMED_BY_USER     CHANGED -> CHANGED_BY_USER, DECLINED -> DECLINED_BY_USER
 * </pre>
 * Every lookup goes through the organization: the id of a purchase or sub-order of another café is "not found".
 */
@Service
public class Purchases {

    public static final String INVALID_TRANSITION = "INVALID_TRANSITION";

    private static final int MAX_TEXT = 20000;
    private static final int MAX_COMMENT = 2000;
    private static final Map<String, String> SORTABLE = Map.of("createdAt", "createdAt");
    private static final Sort DEFAULT_SORT = Sort.by(Sort.Direction.DESC, "createdAt");

    private static final Map<RequestStatus, Map<MarkType, RequestStatus>> MOVES = new EnumMap<>(RequestStatus.class);

    static {
        MOVES.put(RequestStatus.PREPARED, Map.of(MarkType.SENT, RequestStatus.AWAITING_CONFIRMATION));
        MOVES.put(RequestStatus.AWAITING_CONFIRMATION, Map.of(MarkType.CONFIRMED, RequestStatus.CONFIRMED_BY_USER,
                MarkType.CHANGED, RequestStatus.CHANGED_BY_USER, MarkType.DECLINED, RequestStatus.DECLINED_BY_USER));
        MOVES.put(RequestStatus.CHANGED_BY_USER, Map.of(MarkType.CONFIRMED, RequestStatus.CONFIRMED_BY_USER,
                MarkType.CHANGED, RequestStatus.CHANGED_BY_USER, MarkType.DECLINED, RequestStatus.DECLINED_BY_USER));
        MOVES.put(RequestStatus.CONFIRMED_BY_USER, Map.of(MarkType.CHANGED, RequestStatus.CHANGED_BY_USER,
                MarkType.DECLINED, RequestStatus.DECLINED_BY_USER));
        MOVES.put(RequestStatus.DECLINED_BY_USER, Map.of());
    }

    private final OrganizationAccess access;
    private final CafeBranches cafes;
    private final PurchaseStore store;
    private final PurchaseViews views;
    private final JsonMapper json;
    private final Clock clock;

    Purchases(OrganizationAccess access, CafeBranches cafes, PurchaseStore store, PurchaseViews views, JsonMapper json,
            ObjectProvider<Clock> clock) {
        this.access = access;
        this.cafes = cafes;
        this.store = store;
        this.views = views;
        this.json = json;
        this.clock = clock.getIfAvailable(Clock::systemUTC);
    }

    // ------------------------------------------------------------------------------------------------ reads

    /** The history of the café: newest first by default. {@code statuses}: purchases with a sub-order in any of them. */
    @Transactional(readOnly = true)
    public Page<Summary> list(UUID organizationId, UUID userId, UUID branchId, UUID supplierId, List<RequestStatus> statuses,
            LocalDate from, LocalDate to, Pageable pageable) {
        enter(organizationId, userId, PURCHASES_READ);
        Pageable page = PageRequests.restrictSort(pageable, SORTABLE, DEFAULT_SORT);
        boolean newestFirst = page.getSort().getOrderFor("createdAt") == null
                || page.getSort().getOrderFor("createdAt").isDescending();
        Page<PurchaseRow> found = store.list(new Filter(organizationId, branchId, supplierId,
                statuses == null ? List.of() : statuses.stream().map(RequestStatus::name).toList(), from, to), page, newestFirst);
        return new PageImpl<>(views.summaries(found.getContent()), pageable, found.getTotalElements());
    }

    @Transactional(readOnly = true)
    public PurchaseView get(UUID organizationId, UUID userId, UUID purchaseId) {
        enter(organizationId, userId, PURCHASES_READ);
        return views.purchase(ownPurchase(organizationId, purchaseId));
    }

    // ------------------------------------------------------------------------------------------------ the text

    /** The user's own wording of the request; {@code requestTextEdited} says it differs from the generated one. */
    @Transactional
    public SubOrderView editText(UUID organizationId, UUID userId, UUID purchaseId, UUID subOrderId, String text, long version) {
        enter(organizationId, userId, PURCHASES_EDIT);
        PurchaseRow purchase = ownPurchase(organizationId, purchaseId);
        SubOrderRow sub = ownSubOrder(purchase, subOrderId);
        if (text == null || text.isBlank()) {
            throw new FieldValidationException("text", "VALIDATION.required");
        }
        if (text.length() > MAX_TEXT) {
            throw new FieldValidationException("text", "VALIDATION.tooLong");
        }
        VersionCheck.require(version, sub.version());
        return changeText(sub, userId, text, !text.equals(sub.generatedRequestText()));
    }

    /** Back to the text the server generated at checkout. */
    @Transactional
    public SubOrderView resetText(UUID organizationId, UUID userId, UUID purchaseId, UUID subOrderId) {
        enter(organizationId, userId, PURCHASES_EDIT);
        SubOrderRow sub = ownSubOrder(ownPurchase(organizationId, purchaseId), subOrderId);
        return changeText(sub, userId, sub.generatedRequestText(), false);
    }

    private SubOrderView changeText(SubOrderRow sub, UUID userId, String text, boolean edited) {
        Instant at = nextInstant(sub);
        if (!store.updateText(sub.id(), sub.version(), text, edited, at)) {
            throw ApiException.conflict(ErrorCodes.CONCURRENT_MODIFICATION, "The sub-order was changed meanwhile");
        }
        store.insertEvent(new EventRow(UUID.randomUUID(), sub.id(), "TEXT_EDITED", at, userId, null, null, null));
        return views.subOrder(store.findSubOrder(sub.purchaseId(), sub.id()).orElseThrow());
    }

    // ------------------------------------------------------------------------------------------------ marks

    /**
     * @param newTerms the terms the supplier named, required for {@code CHANGED} and only for it
     * @throws ApiException 404, 403; 409 {@code CONCURRENT_MODIFICATION}, {@code INVALID_TRANSITION}
     * @throws FieldValidationException 400 {@code newTerms} missing for {@code CHANGED}, given for another mark, or not valid
     */
    @Transactional
    public SubOrderView mark(UUID organizationId, UUID userId, UUID purchaseId, UUID subOrderId, MarkType type, String comment,
            JsonNode newTerms, long version) {
        enter(organizationId, userId, PURCHASES_EDIT);
        PurchaseRow purchase = ownPurchase(organizationId, purchaseId);
        SubOrderRow sub = ownSubOrder(purchase, subOrderId);
        boolean hasTerms = newTerms != null && !newTerms.isNull();
        if (type == MarkType.CHANGED && !hasTerms) {
            throw new FieldValidationException("newTerms", "VALIDATION.newTermsRequired");
        }
        if (type != MarkType.CHANGED && hasTerms) {
            throw new FieldValidationException("newTerms", "VALIDATION.newTermsNotExpected");
        }
        String note = comment == null || comment.isBlank() ? null : comment.strip();
        if (note != null && note.length() > MAX_COMMENT) {
            throw new FieldValidationException("comment", "VALIDATION.tooLong");
        }
        ObjectNode terms = hasTerms ? checkedTerms(newTerms, sub) : null;
        VersionCheck.require(version, sub.version());
        RequestStatus target = MOVES.get(RequestStatus.valueOf(sub.status())).get(type);
        if (target == null) {
            throw ApiException.conflict(INVALID_TRANSITION, "This mark is not allowed for the status of the sub-order");
        }

        List<EventRow> events = store.eventsOf(List.of(sub.id()));
        ObjectNode previous = terms == null ? null : previousTerms(sub, purchase, events, terms);
        Instant at = nextInstant(sub, events);
        boolean termsChanged = sub.termsChanged() || type == MarkType.CHANGED;
        if (!store.updateStatus(sub.id(), sub.version(), target.name(), termsChanged, at)) {
            throw ApiException.conflict(ErrorCodes.CONCURRENT_MODIFICATION, "The sub-order was changed meanwhile");
        }
        store.insertEvent(new EventRow(UUID.randomUUID(), sub.id(), "MARKED_" + type.name(), at, userId, note,
                previous == null ? null : previous.toString(), terms == null ? null : terms.toString()));
        return views.subOrder(store.findSubOrder(sub.purchaseId(), sub.id()).orElseThrow());
    }

    // ------------------------------------------------------------------------------------------------ terms

    /**
     * {@code TermsChange}: lines of this sub-order with a price, a number of packs or an availability, the delivery, the
     * date, the minimum order. Only these keys are kept; at least one thing must be named.
     */
    private ObjectNode checkedTerms(JsonNode terms, SubOrderRow sub) {
        if (!terms.isObject()) {
            throw new FieldValidationException("newTerms", "VALIDATION.invalid");
        }
        ObjectNode clean = json.createObjectNode();
        JsonNode lines = terms.path("lines");
        if (!lines.isMissingNode() && !lines.isNull()) {
            if (!lines.isArray()) {
                throw new FieldValidationException("newTerms.lines", "VALIDATION.invalid");
            }
            List<String> known = new ArrayList<>();
            json.readTree(sub.lines()).forEach(line -> known.add(line.path("id").asString()));
            ArrayNode out = clean.putArray("lines");
            int index = 0;
            for (JsonNode line : lines) {
                String field = "newTerms.lines[" + index++ + "]";
                if (!line.isObject() || !known.contains(line.path("lineId").asString(""))) {
                    throw new FieldValidationException(field + ".lineId", "VALIDATION.invalid");
                }
                ObjectNode item = out.addObject();
                item.put("lineId", line.path("lineId").asString());
                if (line.hasNonNull("price")) {
                    item.set("price", validPrice(line.get("price"), field + ".price"));
                }
                if (line.hasNonNull("packs")) {
                    if (!line.get("packs").isIntegralNumber() || line.get("packs").asLong() < 1) {
                        throw new FieldValidationException(field + ".packs", "VALIDATION.invalid");
                    }
                    item.set("packs", line.get("packs"));
                }
                if (line.hasNonNull("availability")) {
                    String availability = line.get("availability").asString("");
                    if (!List.of("CONFIRMED", "UNKNOWN", "ABSENT").contains(availability)) {
                        throw new FieldValidationException(field + ".availability", "VALIDATION.invalid");
                    }
                    item.put("availability", availability);
                }
            }
        }
        if (terms.hasNonNull("delivery")) {
            JsonNode delivery = terms.get("delivery");
            String kind = delivery.path("kind").asString("");
            if (!List.of("KNOWN", "FREE", "UNKNOWN").contains(kind)) {
                throw new FieldValidationException("newTerms.delivery.kind", "VALIDATION.invalid");
            }
            ObjectNode out = clean.putObject("delivery");
            out.put("kind", kind);
            if ("KNOWN".equals(kind)) {
                out.set("cost", validMoney(delivery.path("cost"), "newTerms.delivery.cost"));
            } else if ("UNKNOWN".equals(kind) && delivery.hasNonNull("reason")) {
                out.set("reason", delivery.get("reason"));
            }
        }
        if (terms.has("deliveryDate")) {
            JsonNode date = terms.get("deliveryDate");
            if (date.isNull()) {
                clean.putNull("deliveryDate");
            } else {
                try {
                    clean.put("deliveryDate", LocalDate.parse(date.asString("")).toString());
                } catch (java.time.DateTimeException invalid) {
                    throw new FieldValidationException("newTerms.deliveryDate", "VALIDATION.invalid");
                }
            }
        }
        if (terms.hasNonNull("minimumOrder")) {
            clean.set("minimumOrder", terms.get("minimumOrder"));
        }
        boolean empty = !clean.has("delivery") && !clean.has("deliveryDate") && !clean.has("minimumOrder")
                && clean.path("lines").isEmpty();
        if (empty) {
            throw new FieldValidationException("newTerms", "VALIDATION.newTermsRequired");
        }
        return clean;
    }

    private JsonNode validPrice(JsonNode price, String field) {
        try {
            return json.valueToTree(json.treeToValue(price, Price.class));
        } catch (RuntimeException invalid) {
            throw new FieldValidationException(field, "VALIDATION.invalid");
        }
    }

    private JsonNode validMoney(JsonNode money, String field) {
        try {
            return json.valueToTree(json.treeToValue(money, kz.optibuy.shared.money.Money.class));
        } catch (RuntimeException invalid) {
            throw new FieldValidationException(field, "VALIDATION.invalid");
        }
    }

    /**
     * What was in force for the things this change names: the calculated terms of the sub-order, overlaid by the earlier
     * changes. It is kept in the event so that the history shows what became of what.
     */
    private ObjectNode previousTerms(SubOrderRow sub, PurchaseRow purchase, List<EventRow> events, ObjectNode newTerms) {
        ObjectNode current = json.createObjectNode();
        Map<String, ObjectNode> lines = new java.util.LinkedHashMap<>();
        json.readTree(sub.lines()).forEach(line -> {
            ObjectNode node = json.createObjectNode();
            node.put("lineId", line.path("id").asString());
            node.set("price", line.path("price"));
            node.set("packs", line.path("packs"));
            lines.put(line.path("id").asString(), node);
        });
        JsonNode delivery = json.readTree(sub.delivery());
        ObjectNode holder = json.createObjectNode();
        holder.put("date", purchase.desiredDeliveryDate() == null ? null : purchase.desiredDeliveryDate().toString());
        JsonNode date = holder.path("date");
        JsonNode minimum = json.readTree(sub.minimumOrder()).path("rule");
        for (EventRow event : events) {
            if (event.newTerms() == null) {
                continue;
            }
            JsonNode earlier = json.readTree(event.newTerms());
            for (JsonNode line : earlier.path("lines")) {
                ObjectNode node = lines.get(line.path("lineId").asString());
                if (node != null) {
                    if (line.has("price")) {
                        node.set("price", line.get("price"));
                    }
                    if (line.has("packs")) {
                        node.set("packs", line.get("packs"));
                    }
                }
            }
            delivery = earlier.has("delivery") ? earlier.get("delivery") : delivery;
            date = earlier.has("deliveryDate") ? earlier.get("deliveryDate") : date;
            minimum = earlier.has("minimumOrder") ? earlier.get("minimumOrder") : minimum;
        }
        ArrayNode out = current.putArray("lines");
        for (JsonNode line : newTerms.path("lines")) {
            ObjectNode node = lines.get(line.path("lineId").asString());
            if (node != null) {
                ObjectNode copy = node.deepCopy();
                if (line.has("availability")) {
                    copy.putNull("availability");
                }
                out.add(copy);
            }
        }
        if (newTerms.has("delivery")) {
            current.set("delivery", delivery);
        }
        if (newTerms.has("deliveryDate")) {
            current.set("deliveryDate", date);
        }
        if (newTerms.has("minimumOrder")) {
            current.set("minimumOrder", minimum);
        }
        return current;
    }

    // ------------------------------------------------------------------------------------------------ helpers

    private void enter(UUID organizationId, UUID userId, Permission permission) {
        access.require(organizationId, userId, permission);
        cafes.requireCafe(organizationId);
    }

    private PurchaseRow ownPurchase(UUID organizationId, UUID purchaseId) {
        return store.findPurchase(organizationId, purchaseId)
                .orElseThrow(() -> ApiException.notFound("Purchase not found").withMessage("NOT_FOUND.purchase"));
    }

    private SubOrderRow ownSubOrder(PurchaseRow purchase, UUID subOrderId) {
        return store.findSubOrder(purchase.id(), subOrderId)
                .orElseThrow(() -> ApiException.notFound("Sub-order not found").withMessage("NOT_FOUND.subOrder"));
    }

    private Instant nextInstant(SubOrderRow sub) {
        return nextInstant(sub, store.eventsOf(List.of(sub.id())));
    }

    /** Events are ordered by time, so a new one is never earlier than the last, whatever the resolution of the clock. */
    private Instant nextInstant(SubOrderRow sub, List<EventRow> events) {
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        Instant last = events.isEmpty() ? sub.updatedAt() : events.getLast().at();
        return now.isAfter(last) ? now : last.plus(1, ChronoUnit.MICROS);
    }
}
