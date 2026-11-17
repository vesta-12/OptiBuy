package kz.optibuy.procurement.service;

import static kz.optibuy.identity.Permission.PURCHASES_EDIT;
import static kz.optibuy.identity.Permission.PURCHASES_READ;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import kz.optibuy.identity.BranchRef;
import kz.optibuy.identity.CafeBranches;
import kz.optibuy.identity.OrganizationAccess;
import kz.optibuy.identity.Permission;
import kz.optibuy.optimization.Solver;
import kz.optibuy.optimization.SolverResult;
import kz.optibuy.optimization.SolverResult.VariantResult;
import kz.optibuy.procurement.persistence.CalculationStore;
import kz.optibuy.procurement.persistence.CalculationStore.StoredCalculation;
import kz.optibuy.procurement.persistence.Cart;
import kz.optibuy.procurement.persistence.CartItem;
import kz.optibuy.procurement.persistence.CartRepository;
import kz.optibuy.procurement.service.CalculationInputs.Prepared;
import kz.optibuy.procurement.service.CartView.Coverage;
import kz.optibuy.procurement.service.CartView.Missing;
import kz.optibuy.shared.api.ApiException;
import kz.optibuy.shared.api.VersionCheck;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Calculations of a need (M-08; F-OPT-01..07; C-02, C-03, C-07, T-01, T-02, T-06).
 * <p>
 * A calculation is a <b>snapshot</b>: the solver runs on the data of this moment ({@link CalculationInputs}) and the
 * answer is stored whole, with the offers and suppliers as they were, so later price changes do not rewrite it. It is
 * immutable; {@code stale} is computed when it is read. A calculation is not an order: nothing is sent and nothing is
 * reserved. The server never relaxes a constraint: a suggestion only tells the client which constraint it could change.
 * <p>
 * The version of the need does <b>not</b> grow with a calculation (the version says what the user changed): the
 * calculation stores the version it was made for, and the need becomes {@code CALCULATED} without a new version.
 */
@Service
public class Calculations {

    public static final String CALCULATION_PRECONDITION = "CALCULATION_PRECONDITION";

    private static final ZoneId ALMATY = ZoneId.of("Asia/Almaty");

    private final OrganizationAccess access;
    private final CafeBranches cafes;
    private final CartRepository carts;
    private final CalculationStore store;
    private final CalculationInputs inputs;
    private final CalculationResults results;
    private final JsonMapper json;
    private final Clock clock;

    Calculations(OrganizationAccess access, CafeBranches cafes, CartRepository carts, CalculationStore store,
            CalculationInputs inputs, CalculationResults results, JsonMapper json, ObjectProvider<Clock> clock) {
        this.access = access;
        this.cafes = cafes;
        this.carts = carts;
        this.store = store;
        this.inputs = inputs;
        this.results = results;
        this.json = json;
        this.clock = clock.getIfAvailable(Clock::systemUTC);
    }

    /**
     * Calculates the need and stores the result. The checks go in this order: access, the need of this organization, the
     * version the client saw, a checked-out need, what is missing.
     *
     * @return the contract's {@code Calculation}, {@code stale} false
     * @throws ApiException 404 for an organization that is not the user's, not a café, or a need that is not its own; 403
     *         without the permission; 409 {@code CONCURRENT_MODIFICATION}, {@code CART_CHECKED_OUT},
     *         {@code CALCULATION_PRECONDITION} (with {@code missing})
     */
    @Transactional
    public JsonNode calculate(UUID organizationId, UUID userId, UUID cartId, long cartVersion, Locale language) {
        enter(organizationId, userId, PURCHASES_EDIT);
        Cart cart = ownCart(organizationId, cartId);
        VersionCheck.require(cartVersion, cart.getVersion());
        if (cart.isCheckedOut()) {
            ApiException conflict = ApiException.conflict(Carts.CART_CHECKED_OUT, "The need is checked out and read-only");
            throw carts.findPurchaseId(cart.getId()).map(purchase -> conflict.withProperty("purchaseId", purchase)).orElse(conflict);
        }
        BranchRef branch = cart.getBranchId() == null ? null
                : cafes.branches(organizationId, Set.of(cart.getBranchId())).get(cart.getBranchId());
        List<Missing> missing = Carts.missing(cart, branch);
        if (!missing.isEmpty()) {
            throw ApiException.conflict(CALCULATION_PRECONDITION, "Not enough data for a calculation").withProperty("missing", missing);
        }

        LocalDate today = LocalDate.now(clock.withZone(ALMATY));
        Prepared prepared = inputs.prepare(cart, branch, today, language);
        SolverResult solved = Solver.solve(prepared.input());

        Instant now = clock.instant();
        UUID id = UUID.randomUUID();
        CalculationView view = results.build(id, cart, now, solved, prepared, language);
        ObjectNode node = json.valueToTree(view);
        node.remove("stale");
        node.set("itemStates", itemStates(cart, solved));
        store.insert(id, cart.getId(), organizationId, cart.getVersion(), solved.outcome().name(), node.toString(), userId, now);
        carts.markCalculated(cart.getId());

        node.remove("itemStates");
        node.put("stale", false);
        return node;
    }

    /** @throws ApiException 404 {@code NOT_FOUND.calculation} when the need was never calculated */
    @Transactional(readOnly = true)
    public JsonNode latest(UUID organizationId, UUID userId, UUID cartId) {
        enter(organizationId, userId, PURCHASES_READ);
        Cart cart = ownCart(organizationId, cartId);
        StoredCalculation stored = store.latest(organizationId, cartId).orElseThrow(Calculations::notFound);
        return read(stored, cart);
    }

    /** A calculation of this need and this organization; the id of another need's calculation is "not found". */
    @Transactional(readOnly = true)
    public JsonNode get(UUID organizationId, UUID userId, UUID cartId, UUID calculationId) {
        enter(organizationId, userId, PURCHASES_READ);
        Cart cart = ownCart(organizationId, cartId);
        StoredCalculation stored = store.find(organizationId, cartId, calculationId).orElseThrow(Calculations::notFound);
        return read(stored, cart);
    }

    // ------------------------------------------------------------------------------------------------ helpers

    private void enter(UUID organizationId, UUID userId, Permission permission) {
        access.require(organizationId, userId, permission);
        cafes.requireCafe(organizationId);
    }

    private Cart ownCart(UUID organizationId, UUID cartId) {
        return carts.findByIdAndOrganizationId(cartId, organizationId)
                .orElseThrow(() -> ApiException.notFound("Need not found").withMessage("NOT_FOUND.cart"));
    }

    private static ApiException notFound() {
        return ApiException.notFound("Calculation not found").withMessage("NOT_FOUND.calculation");
    }

    private JsonNode read(StoredCalculation stored, Cart cart) {
        ObjectNode node = (ObjectNode) json.readTree(stored.resultJson());
        node.remove("itemStates");
        node.put("stale", CalculationReader.stale(cart, stored.cartVersion()));
        return node;
    }

    /**
     * What the need shows after the calculation: for each item the version it was calculated at and whether the newest
     * variant covers it. Without a variant nothing is covered, so every item is open.
     */
    private ObjectNode itemStates(Cart cart, SolverResult solved) {
        VariantResult best = solved.variants().isEmpty() ? null : solved.variants().getFirst();
        Map<String, Object> states = new LinkedHashMap<>();
        for (CartItem item : cart.getItems()) {
            boolean open = best == null || best.uncoveredItemIds().contains(item.getId());
            states.put(item.getId().toString(), new CalculationReader.ItemState(item.getVersion(),
                    open ? Coverage.OPEN : Coverage.COVERED));
        }
        return json.valueToTree(states);
    }
}
