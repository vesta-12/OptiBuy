package kz.optibuy.procurement.service;

import static kz.optibuy.identity.Permission.PURCHASES_EDIT;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import kz.optibuy.identity.BranchAddress;
import kz.optibuy.identity.BranchRef;
import kz.optibuy.identity.CafeBranches;
import kz.optibuy.identity.OrganizationAccess;
import kz.optibuy.procurement.persistence.CalculationStore;
import kz.optibuy.procurement.persistence.CalculationStore.StoredCalculation;
import kz.optibuy.procurement.persistence.Cart;
import kz.optibuy.procurement.persistence.CartRepository;
import kz.optibuy.procurement.persistence.PurchaseStore;
import kz.optibuy.procurement.persistence.PurchaseStore.EventRow;
import kz.optibuy.procurement.persistence.PurchaseStore.PurchaseRow;
import kz.optibuy.procurement.persistence.PurchaseStore.SubOrderRow;
import kz.optibuy.procurement.service.CalculationInputs.Prepared;
import kz.optibuy.procurement.service.CartView.Missing;
import kz.optibuy.shared.api.ApiException;
import kz.optibuy.shared.api.VersionCheck;
import kz.optibuy.supplier.SupplierCard;
import kz.optibuy.supplier.SupplierDirectory;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Checkout of a calculated variant (M-09; F-REQ-01, 02; C-10; T-02). One transaction: the need and its version, the
 * calculation and its freshness, the variant, the check of its offers against what is visible now, then the purchase
 * with one sub-order for each supplier, each with a text of its own. <b>Nothing is sent to a supplier</b>: a calculation is
 * not an order and a prepared request is not a sent one. A preliminary variant can be checked out: what is unknown becomes
 * a question in the text of the request, never a zero.
 */
@Service
public class Checkouts {

    public static final String RECALCULATION_REQUIRED = "RECALCULATION_REQUIRED";
    public static final String OFFERS_CHANGED = "OFFERS_CHANGED";
    public static final String NO_FEASIBLE_OPTION = "NO_FEASIBLE_OPTION";

    private static final ZoneId ALMATY = ZoneId.of("Asia/Almaty");

    private final OrganizationAccess access;
    private final CafeBranches cafes;
    private final CartRepository carts;
    private final CalculationStore calculations;
    private final CalculationInputs inputs;
    private final OfferRechecks rechecks;
    private final PurchaseStore store;
    private final PurchaseViews views;
    private final RequestTexts texts;
    private final SupplierDirectory suppliers;
    private final JsonMapper json;
    private final Clock clock;

    Checkouts(OrganizationAccess access, CafeBranches cafes, CartRepository carts, CalculationStore calculations,
            CalculationInputs inputs, OfferRechecks rechecks, PurchaseStore store, PurchaseViews views, RequestTexts texts,
            SupplierDirectory suppliers, JsonMapper json, ObjectProvider<Clock> clock) {
        this.access = access;
        this.cafes = cafes;
        this.carts = carts;
        this.calculations = calculations;
        this.inputs = inputs;
        this.rechecks = rechecks;
        this.store = store;
        this.views = views;
        this.texts = texts;
        this.suppliers = suppliers;
        this.json = json;
        this.clock = clock.getIfAvailable(Clock::systemUTC);
    }

    /**
     * @throws ApiException 404 for an organization or need that is not the user's, a calculation or variant that is not of
     *         this need; 403 without the permission; 409 {@code CART_CHECKED_OUT} (with {@code purchaseId}),
     *         {@code CONCURRENT_MODIFICATION}, {@code RECALCULATION_REQUIRED}, {@code NO_FEASIBLE_OPTION},
     *         {@code OFFERS_CHANGED} (with {@code changedOfferIds}), {@code CALCULATION_PRECONDITION}
     */
    @Transactional
    public PurchaseView checkout(UUID organizationId, UUID userId, UUID cartId, UUID calculationId, UUID variantId,
            long cartVersion, Locale language) {
        access.require(organizationId, userId, PURCHASES_EDIT);
        cafes.requireCafe(organizationId);
        Cart cart = carts.findByIdAndOrganizationId(cartId, organizationId)
                .orElseThrow(() -> ApiException.notFound("Need not found").withMessage("NOT_FOUND.cart"));
        if (cart.isCheckedOut()) {
            ApiException conflict = ApiException.conflict(Carts.CART_CHECKED_OUT, "The need is checked out and read-only");
            throw carts.findPurchaseId(cart.getId()).map(id -> conflict.withProperty("purchaseId", id)).orElse(conflict);
        }
        VersionCheck.require(cartVersion, cart.getVersion());
        StoredCalculation stored = calculations.find(organizationId, cartId, calculationId)
                .orElseThrow(() -> ApiException.notFound("Calculation not found").withMessage("NOT_FOUND.calculation"));
        if (CalculationReader.stale(cart, stored.cartVersion())) {
            throw ApiException.conflict(RECALCULATION_REQUIRED, "The calculation is out of date");
        }
        JsonNode calculation = json.readTree(stored.resultJson());
        JsonNode variant = null;
        for (JsonNode candidate : calculation.path("variants")) {
            if (variantId.toString().equals(candidate.path("id").asString())) {
                variant = candidate;
            }
        }
        if (variant == null) {
            if ("NO_FEASIBLE_OPTION".equals(stored.outcome())) {
                throw ApiException.conflict(NO_FEASIBLE_OPTION, "A calculation without a feasible option cannot be checked out");
            }
            throw ApiException.notFound("Variant not found").withMessage("NOT_FOUND.variant");
        }
        if (variant.path("parts").isEmpty()) {
            throw ApiException.conflict(NO_FEASIBLE_OPTION, "The variant covers nothing");
        }

        BranchRef branch = cart.getBranchId() == null ? null
                : cafes.branches(organizationId, Set.of(cart.getBranchId())).get(cart.getBranchId());
        List<Missing> missing = Carts.missing(cart, branch);
        if (!missing.isEmpty()) {
            throw ApiException.conflict(Calculations.CALCULATION_PRECONDITION, "Not enough data").withProperty("missing", missing);
        }
        Prepared prepared = inputs.prepare(cart, branch, LocalDate.now(clock.withZone(ALMATY)), language);
        Set<UUID> changed = rechecks.changedOffers(variant, prepared);
        if (!changed.isEmpty()) {
            throw ApiException.conflict(OFFERS_CHANGED, "Prices or terms changed since the calculation")
                    .withProperty("changedOfferIds", changed);
        }

        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        UUID purchaseId = UUID.randomUUID();
        BranchAddress address = cafes.addressOf(organizationId, branch.id());
        ObjectNode branchSnapshot = json.createObjectNode();
        branchSnapshot.put("id", branch.id().toString());
        branchSnapshot.put("name", branch.name());
        branchSnapshot.set("address", addressNode(address));
        ObjectNode variantSnapshot = json.createObjectNode();
        variantSnapshot.set("strategies", variant.path("strategies"));
        variantSnapshot.set("preliminary", variant.path("preliminary"));
        variantSnapshot.set("totals", variant.path("totals"));
        store.insertPurchase(new PurchaseRow(purchaseId, organizationId, cartId, calculationId, variantId, branch.id(),
                branchSnapshot.toString(), cart.getDesiredDeliveryDate(), variantSnapshot.toString(), userId, now));

        String cafeName = cafes.cafeName(organizationId);
        List<UUID> supplierIds = new ArrayList<>();
        variant.path("parts").forEach(part -> supplierIds.add(UUID.fromString(part.path("supplier").path("id").asString())));
        Map<UUID, SupplierCard> cards = suppliers.findAll(supplierIds);
        for (JsonNode part : variant.path("parts")) {
            insertSubOrder(purchaseId, userId, part, prepared, cards, cafeName, branchSnapshot.path("address"),
                    cart.getDesiredDeliveryDate(), language, now);
        }
        cart.checkOut(clock.instant());
        carts.saveAndFlush(cart);
        return views.purchase(store.findPurchase(organizationId, purchaseId).orElseThrow());
    }

    private void insertSubOrder(UUID purchaseId, UUID userId, JsonNode part, Prepared prepared, Map<UUID, SupplierCard> cards,
            String cafeName, JsonNode address, LocalDate date, Locale language, Instant now) {
        UUID supplierId = UUID.fromString(part.path("supplier").path("id").asString());
        ArrayNode lines = json.createArrayNode();
        List<JsonNode> lineList = new ArrayList<>();
        List<String> unknownPrice = new ArrayList<>();
        List<String> unknownAvailability = new ArrayList<>();
        for (JsonNode line : part.path("lines")) {
            JsonNode snapshot = line.path("offerSnapshot");
            ObjectNode out = json.createObjectNode();
            UUID itemId = UUID.fromString(line.path("itemId").asString());
            String name = prepared.itemNames().getOrDefault(itemId, "");
            out.put("id", UUID.randomUUID().toString());
            out.put("itemId", itemId.toString());
            out.put("name", name);
            out.set("pack", snapshot.path("pack"));
            out.set("packs", line.path("packs"));
            out.set("purchasedQuantity", line.path("purchasedQuantity"));
            out.set("neededQuantity", line.path("neededQuantity"));
            out.set("overbuy", line.path("overbuy"));
            out.set("price", snapshot.path("price"));
            out.set("lineTotal", line.path("lineTotal"));
            out.set("match", line.path("match"));
            lines.add(out);
            lineList.add(out);
            if (line.path("lineTotal").isNull() || line.path("lineTotal").isMissingNode()) {
                unknownPrice.add(name);
            }
            if (!"CONFIRMED".equals(snapshot.path("availability").asString(""))) {
                unknownAvailability.add(name);
            }
        }
        List<String> unknownParts = new ArrayList<>();
        part.path("unknownParts").forEach(unknown -> unknownParts.add(unknown.asString()));
        List<String> questions = texts.questions(language, unknownParts, unknownPrice, unknownAvailability, date);
        String text = texts.generate(language, cafeName, address, date, lineList, questions);

        ObjectNode supplier = json.createObjectNode();
        supplier.set("supplier", part.path("supplier"));
        supplier.set("contacts", json.valueToTree(cards.containsKey(supplierId) ? cards.get(supplierId).contacts() : List.of()));
        ObjectNode minimum = json.createObjectNode();
        minimum.set("rule", part.path("minimumOrder").path("rule"));
        minimum.set("met", part.path("minimumOrder").path("met"));
        ArrayNode questionNodes = json.createArrayNode();
        questions.forEach(questionNodes::add);

        UUID subOrderId = UUID.randomUUID();
        store.insertSubOrder(new SubOrderRow(subOrderId, purchaseId, supplierId, supplier.toString(), lines.toString(),
                amount(part.path("goodsTotal")), currency(part.path("goodsTotal")), part.path("delivery").toString(),
                minimum.toString(), amount(part.path("total")), currency(part.path("total")), questionNodes.toString(),
                RequestStatus.PREPARED.name(), text, text, false, false, now, now, 1));
        store.insertEvent(new EventRow(UUID.randomUUID(), subOrderId, "CREATED", now, userId, null, null, null));
    }

    private ObjectNode addressNode(BranchAddress address) {
        ObjectNode node = json.createObjectNode();
        node.put("city", address.city());
        node.put("street", address.street());
        node.put("building", address.building());
        node.put("unit", address.unit());
        node.put("comment", address.comment());
        if (address.latitude() == null) {
            node.putNull("location");
        } else {
            ObjectNode location = node.putObject("location");
            location.put("lat", address.latitude());
            location.put("lng", address.longitude());
        }
        return node;
    }

    private static BigDecimal amount(JsonNode money) {
        return money.isObject() ? new BigDecimal(money.path("amount").asString()) : null;
    }

    private static String currency(JsonNode money) {
        return money.isObject() ? money.path("currency").asString() : null;
    }
}
