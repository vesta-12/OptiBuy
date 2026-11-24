package kz.optibuy.procurement.service;

import static kz.optibuy.identity.Permission.PURCHASES_EDIT;
import static kz.optibuy.identity.Permission.PURCHASES_READ;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import kz.optibuy.catalog.CartOffer;
import kz.optibuy.identity.BranchAddress;
import kz.optibuy.identity.BranchRef;
import kz.optibuy.identity.CafeBranches;
import kz.optibuy.optimization.OptimizerInput;
import kz.optibuy.optimization.OptimizerResult;
import kz.optibuy.optimization.OptimizerResult.DeliveryKind;
import kz.optibuy.optimization.OptimizerResult.Part;
import kz.optibuy.optimization.OptimizerResult.Plan;
import kz.optibuy.optimization.OptimizerResult.PlanLine;
import kz.optibuy.procurement.persistence.CartStore;
import kz.optibuy.procurement.persistence.CartStore.CartRow;
import kz.optibuy.procurement.persistence.PurchaseStore;
import kz.optibuy.procurement.persistence.PurchaseStore.EventRow;
import kz.optibuy.procurement.persistence.PurchaseStore.PurchaseRow;
import kz.optibuy.procurement.persistence.PurchaseStore.SubOrderRow;
import kz.optibuy.procurement.service.CartCalculator.Snapshot;
import kz.optibuy.procurement.service.RequestTexts.TextLine;
import kz.optibuy.shared.api.ApiException;
import kz.optibuy.shared.api.FieldValidationException;
import kz.optibuy.shared.measure.Tri;
import kz.optibuy.shared.money.Money;
import kz.optibuy.supplier.SupplierCard;

import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The preview and the checkout of the cart of a branch (D-33; F-CRT-04, F-OPT-10, F-REQ-01, 02; C-10; T-02). The preview shows
 * the plan "as in the cart" and, when it has fewer deliveries, "fewer deliveries"; the user chooses. The checkout builds the
 * chosen plan again from current data and fails with {@code OFFERS_CHANGED} when it is not what the user saw (the fingerprint).
 * One transaction: the purchase with one sub-order for each supplier of the plan, each with a text of its own, and the cart
 * is checked out. <b>Nothing is sent to a supplier</b>: a cart is not an order and a prepared request is not a sent one.
 */
@Service
public class Checkouts {

    public static final String CART_EMPTY = "CART_EMPTY";
    public static final String CART_HAS_UNAVAILABLE_LINES = "CART_HAS_UNAVAILABLE_LINES";
    public static final String PLAN_NOT_AVAILABLE = "PLAN_NOT_AVAILABLE";
    public static final String OFFERS_CHANGED = "OFFERS_CHANGED";

    private static final ZoneId ALMATY = ZoneId.of("Asia/Almaty");
    private static final String CITY_ALMATY = "ALMATY";
    private static final BigDecimal MAX_LATITUDE = new BigDecimal("90");
    private static final BigDecimal MAX_LONGITUDE = new BigDecimal("180");
    private static final int COORDINATE_SCALE = 6;

    /** An address of delivery as it came (D-39): the type {@code Address} of the contract; {@code lat} and {@code lng} both or none. */
    public record DeliveryAddress(String city, String street, String building, String unit, String comment, BigDecimal lat,
            BigDecimal lng) {
    }

    /** The address of the delivery of one supplier of the plan. */
    public record SupplierDeliveryAddress(UUID supplierId, DeliveryAddress address) {
    }

    private final Carts carts;
    private final CafeBranches cafes;
    private final CartStore cartStore;
    private final CartCalculator calculator;
    private final CartViewBuilder viewBuilder;
    private final PurchaseStore store;
    private final PurchaseViews views;
    private final RequestTexts texts;
    private final JsonMapper json;
    private final Clock clock;

    Checkouts(Carts carts, CafeBranches cafes, CartStore cartStore, CartCalculator calculator, CartViewBuilder viewBuilder,
            PurchaseStore store, PurchaseViews views, RequestTexts texts, JsonMapper json, ObjectProvider<Clock> clock) {
        this.carts = carts;
        this.cafes = cafes;
        this.cartStore = cartStore;
        this.calculator = calculator;
        this.viewBuilder = viewBuilder;
        this.store = store;
        this.views = views;
        this.texts = texts;
        this.json = json;
        this.clock = clock.getIfAvailable(Clock::systemUTC);
    }

    /** @throws ApiException 404 for a branch that is not the café's; 409 {@code BRANCH_ARCHIVED}, {@code CART_EMPTY} */
    @Transactional(readOnly = true)
    public CheckoutPreview preview(UUID organizationId, UUID userId, UUID branchId, OptimizerInput.Options options, Locale language) {
        BranchRef branch = carts.enter(organizationId, userId, branchId, PURCHASES_READ);
        Carts.requireActive(branch);
        CartRow cart = nonEmpty(organizationId, branchId);
        Snapshot snapshot = calculator.snapshot(organizationId, branch, cartStore.lines(cart.id()), cartStore.pickupSuppliers(cart.id()),
                language, options);
        return viewBuilder.preview(snapshot, options, clock.instant(), cart.updatedAt());
    }

    /**
     * @param plan {@code AS_IS} or {@code FEWER_DELIVERIES}
     * @throws ApiException 404; 409 {@code BRANCH_ARCHIVED}, {@code CART_EMPTY}, {@code CART_HAS_UNAVAILABLE_LINES} (with
     *         {@code offerIds}), {@code OFFERS_CHANGED}, {@code PLAN_NOT_AVAILABLE}
     * @throws FieldValidationException 400 on {@code desiredDeliveryDate} (required, not before today in Almaty), on the addresses
     *         of delivery (D-39: judged like the address of a branch; {@code supplierId} not in the plan)
     */
    @Transactional
    public PurchaseView checkout(UUID organizationId, UUID userId, UUID branchId, OptimizerResult.Kind plan,
            OptimizerInput.Options options, String fingerprint, LocalDate date, DeliveryAddress commonAddress,
            List<SupplierDeliveryAddress> supplierAddresses, Locale language) {
        BranchRef branch = carts.enter(organizationId, userId, branchId, PURCHASES_EDIT);
        Carts.requireActive(branch);
        if (date == null) {
            throw new FieldValidationException("desiredDeliveryDate", "VALIDATION.required");
        }
        if (date.isBefore(LocalDate.now(clock.withZone(ALMATY)))) {
            throw new FieldValidationException("desiredDeliveryDate", "VALIDATION.dateInPast");
        }
        DeliveryAddress common = commonAddress == null ? null : checkedAddress("deliveryAddress", commonAddress);
        Map<UUID, DeliveryAddress> bySupplier = checkedSupplierAddresses(supplierAddresses);
        CartRow cart = nonEmpty(organizationId, branchId);
        if (!cartStore.lockActive(cart.id())) {
            // another checkout of this cart committed while we waited for the lock: the branch cart is empty now
            throw ApiException.conflict(CART_EMPTY, "The cart is empty");
        }
        Snapshot snapshot = calculator.snapshot(organizationId, branch, cartStore.lines(cart.id()), cartStore.pickupSuppliers(cart.id()),
                language, options);
        if (!snapshot.blockedOfferIds().isEmpty()) {
            throw ApiException.conflict(CART_HAS_UNAVAILABLE_LINES, "Some lines are not available any more")
                    .withProperty("offerIds", snapshot.blockedOfferIds());
        }
        if (!snapshot.fingerprint().equals(fingerprint)) {
            throw ApiException.conflict(OFFERS_CHANGED, "Prices, availability or delivery terms changed since the preview");
        }
        Plan chosen = snapshot.result().plan(plan);
        if (chosen == null || !chosen.feasible()) {
            throw ApiException.conflict(PLAN_NOT_AVAILABLE, "This plan is not available for the cart");
        }

        Set<UUID> inPlan = new HashSet<>();
        chosen.parts().forEach(part -> inPlan.add(part.supplierId()));
        int position = 0;
        for (SupplierDeliveryAddress given : supplierAddresses) {
            if (!inPlan.contains(given.supplierId())) {
                throw new FieldValidationException("supplierDeliveryAddresses[" + position + "].supplierId", "VALIDATION.supplierNotInPlan");
            }
            position++;
        }

        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        UUID purchaseId = UUID.randomUUID();
        BranchAddress address = cafes.addressOf(organizationId, branch.id());
        ObjectNode branchSnapshot = json.createObjectNode();
        branchSnapshot.put("id", branch.id().toString());
        branchSnapshot.put("name", branch.name());
        branchSnapshot.set("address", addressNode(address));
        StoredTotals totals = new StoredTotals(chosen.totals().goodsKnown(), chosen.totals().deliveryKnown(), chosen.totals().total());
        store.insertPurchase(new PurchaseRow(purchaseId, organizationId, cart.id(), null, null, branch.id(), branchSnapshot.toString(),
                date, null, userId, now, plan.name(), json.valueToTree(totals).toString(), null, null, null, optionsJson(options)));

        // D-40: "from the first line of the cart to the checkout" (the lines are still there: only the cart changes its status)
        store.stampCartStart(purchaseId, cart.id());

        String cafeName = cafes.cafeName(organizationId);
        for (Part part : chosen.parts()) {
            // D-39: the address of the supplier, else the common one, else the address of the branch; pickup has none
            DeliveryAddress chosenAddress = bySupplier.getOrDefault(part.supplierId(), common);
            tools.jackson.databind.JsonNode deliveryAddress = chosenAddress == null ? branchSnapshot.path("address")
                    : addressNode(chosenAddress);
            insertSubOrder(purchaseId, userId, part, snapshot, cafeName, deliveryAddress,
                    !sameAddress(deliveryAddress, branchSnapshot.path("address")), date, language, now);
        }
        cartStore.checkOut(cart.id(), clock.instant());
        return views.purchase(store.findPurchase(organizationId, purchaseId).orElseThrow());
    }

    /** What a purchase keeps of its totals (the overbuy count is not stored). */
    private record StoredTotals(Money goodsKnown, Money deliveryKnown, Money total) {
    }

    private String optionsJson(OptimizerInput.Options options) {
        ObjectNode node = json.createObjectNode();
        node.put("allowAlternatives", options.allowAlternatives());
        node.put("allowOverbuy", options.allowOverbuy());
        node.put("desiredDeliveryDate", options.desiredDeliveryDate() == null ? null : options.desiredDeliveryDate().toString());
        return node.toString();
    }

    private CartRow nonEmpty(UUID organizationId, UUID branchId) {
        Optional<CartRow> cart = cartStore.findActive(organizationId, branchId);
        if (cart.isEmpty() || cartStore.lines(cart.get().id()).isEmpty()) {
            throw ApiException.conflict(CART_EMPTY, "The cart is empty");
        }
        return cart.get();
    }

    private void insertSubOrder(UUID purchaseId, UUID userId, Part part, Snapshot snapshot, String cafeName,
            tools.jackson.databind.JsonNode address, boolean addressChanged, LocalDate date, Locale language, Instant now) {
        boolean pickup = part.delivery().kind() == DeliveryKind.PICKUP;
        SupplierCard card = snapshot.suppliers().get(part.supplierId());
        String pickupAddress = pickup && card != null && card.address() != null ? card.address().line(language) : null;
        boolean otherAddress = !pickup && addressChanged;
        ArrayNode lines = json.createArrayNode();
        List<TextLine> textLines = new ArrayList<>();
        List<String> unknownPrice = new ArrayList<>();
        List<String> unknownAvailability = new ArrayList<>();
        for (PlanLine line : part.lines()) {
            CartOffer offer = snapshot.offers().get(line.offerId());
            ObjectNode out = json.createObjectNode();
            out.put("id", UUID.randomUUID().toString());
            out.put("offerId", offer.offerId().toString());
            out.put("productId", offer.productId() == null ? null : offer.productId().toString());
            out.put("name", offer.title());
            out.put("brand", offer.brand());
            out.set("saleUnit", json.valueToTree(offer.saleUnit()));
            out.put("quantity", QuantityRules.text(line.quantity()));
            out.set("unitPrice", json.valueToTree(line.unitPrice()));
            out.set("lineTotal", json.valueToTree(line.lineTotal()));
            out.set("need", json.valueToTree(line.need()));
            out.set("purchased", json.valueToTree(line.purchased()));
            out.set("overbuy", json.valueToTree(line.overbuy()));
            out.put("change", line.change() == null ? null : line.change().name());
            lines.add(out);
            textLines.add(new TextLine(offer.title(), offer.brand(), offer.saleUnit(), line.quantity()));
            if (line.lineTotal() == null) {
                unknownPrice.add(offer.title());
            }
            if (!"CONFIRMED".equals(offer.availability())) {
                unknownAvailability.add(offer.title());
            }
        }
        List<String> unknownParts = new ArrayList<>();
        if (part.goodsTotal() == null) {
            unknownParts.add("PRICE");
        }
        if (part.delivery().kind() == DeliveryKind.UNKNOWN) {
            unknownParts.add("DELIVERY");
        }
        if (!unknownAvailability.isEmpty()) {
            unknownParts.add("AVAILABILITY");
        }
        if (part.minimumOrder().met() == Tri.UNKNOWN) {
            unknownParts.add("MINIMUM_ORDER");
        }
        if (otherAddress) {
            // the cost of the delivery is calculated by the zone of the branch: at another address it has to be asked again
            unknownParts.add("OTHER_ADDRESS");
        }
        List<String> questions = texts.questions(language, unknownParts, unknownPrice, unknownAvailability, date);
        String text = texts.generate(language, cafeName,
                pickup ? RequestTexts.Fulfillment.pickup(pickupAddress) : RequestTexts.Fulfillment.delivery(address), date, textLines,
                questions);

        ObjectNode supplier = json.createObjectNode();
        supplier.set("supplier", json.valueToTree(viewBuilder.supplier(part.supplierId(), snapshot)));
        supplier.set("contacts", json.valueToTree(card == null ? List.of() : card.contacts()));
        ObjectNode minimum = json.createObjectNode();
        minimum.set("rule", json.valueToTree(viewBuilder.minimumOrder(part, snapshot).rule()));
        minimum.set("met", json.valueToTree(part.minimumOrder().met()));
        ArrayNode questionNodes = json.createArrayNode();
        questions.forEach(questionNodes::add);

        UUID subOrderId = UUID.randomUUID();
        store.insertSubOrder(new SubOrderRow(subOrderId, purchaseId, part.supplierId(), supplier.toString(), lines.toString(),
                amount(part.goodsTotal()), currency(part.goodsTotal()), json.valueToTree(part.delivery()).toString(),
                minimum.toString(), amount(part.total()), currency(part.total()), questionNodes.toString(),
                RequestStatus.PREPARED.name(), text, text, false, false, now, now, 1, pickup ? "PICKUP" : "DELIVERY", pickupAddress,
                pickup ? null : address.toString(), otherAddress));
        store.insertEvent(new EventRow(UUID.randomUUID(), subOrderId, "CREATED", now, userId, null, null, null));
    }

    private ObjectNode addressNode(DeliveryAddress address) {
        return addressNode(new BranchAddress(address.city(), address.street(), address.building(), address.unit(), address.comment(),
                address.lat(), address.lng()));
    }

    /** Same city, street, building, office and comment, ignoring case and the spaces around; the point does not make another address. */
    private static boolean sameAddress(tools.jackson.databind.JsonNode first, tools.jackson.databind.JsonNode second) {
        for (String field : List.of("city", "street", "building", "unit", "comment")) {
            if (!normalized(first.path(field)).equals(normalized(second.path(field)))) {
                return false;
            }
        }
        return true;
    }

    private static String normalized(tools.jackson.databind.JsonNode text) {
        return text.isString() ? text.asString().strip().toLowerCase(Locale.ROOT) : "";
    }

    private Map<UUID, DeliveryAddress> checkedSupplierAddresses(List<SupplierDeliveryAddress> given) {
        Map<UUID, DeliveryAddress> bySupplier = new HashMap<>();
        for (int i = 0; i < given.size(); i++) {
            String path = "supplierDeliveryAddresses[" + i + "]";
            SupplierDeliveryAddress entry = given.get(i);
            if (bySupplier.containsKey(entry.supplierId())) {
                throw new FieldValidationException(path + ".supplierId", "VALIDATION.duplicate");
            }
            bySupplier.put(entry.supplierId(), checkedAddress(path + ".address", entry.address()));
        }
        return bySupplier;
    }

    /** Judged like the address of a branch: the city, the street and the building are there, texts are trimmed, the point is whole and in range. */
    private static DeliveryAddress checkedAddress(String path, DeliveryAddress address) {
        if (address.city() == null || address.city().isBlank()) {
            throw new FieldValidationException(path + ".city", "VALIDATION.required");
        }
        if (!CITY_ALMATY.equals(address.city())) {
            throw new FieldValidationException(path + ".city", "VALIDATION.invalid");
        }
        BigDecimal lat = address.lat();
        BigDecimal lng = address.lng();
        if ((lat == null) != (lng == null) || lat != null && (lat.abs().compareTo(MAX_LATITUDE) > 0
                || lng.abs().compareTo(MAX_LONGITUDE) > 0)) {
            throw new FieldValidationException(path + ".location", "VALIDATION.locationOutOfRange");
        }
        return new DeliveryAddress(address.city(), requiredText(path + ".street", address.street()),
                requiredText(path + ".building", address.building()), optionalText(address.unit()), optionalText(address.comment()),
                lat == null ? null : lat.setScale(COORDINATE_SCALE, java.math.RoundingMode.HALF_UP),
                lng == null ? null : lng.setScale(COORDINATE_SCALE, java.math.RoundingMode.HALF_UP));
    }

    private static String requiredText(String path, String value) {
        if (value == null || value.isBlank()) {
            throw new FieldValidationException(path, "VALIDATION.required");
        }
        return value.strip();
    }

    private static String optionalText(String value) {
        return value == null || value.isBlank() ? null : value.strip();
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

    private static BigDecimal amount(Money money) {
        return money == null ? null : money.amount();
    }

    private static String currency(Money money) {
        return money == null ? null : money.currency();
    }
}
