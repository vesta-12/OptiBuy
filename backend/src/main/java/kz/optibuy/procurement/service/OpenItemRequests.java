package kz.optibuy.procurement.service;

import static kz.optibuy.identity.Permission.PURCHASES_READ;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import kz.optibuy.catalog.CatalogProductLookup;
import kz.optibuy.catalog.ProductRef;
import kz.optibuy.identity.CafeBranches;
import kz.optibuy.identity.OrganizationAccess;
import kz.optibuy.procurement.persistence.Cart;
import kz.optibuy.procurement.persistence.CartItem;
import kz.optibuy.procurement.persistence.CartRepository;
import kz.optibuy.procurement.service.CalculationView.SupplierRefView;
import kz.optibuy.shared.api.ApiException;
import kz.optibuy.supplier.SupplierCard;
import kz.optibuy.supplier.SupplierContact;
import kz.optibuy.supplier.SupplierDirectory;

import tools.jackson.databind.json.JsonMapper;

/**
 * The text of a request to one supplier about one item that no offer covers (M-09; F-PRC-02, G-5, C-03). Nothing is stored
 * or sent: the user reads the text and writes to the supplier themselves. The text asks about availability and price and
 * holds no price. Only a published supplier can be asked (what a café sees); an unpublished or missing one is "not found".
 */
@Service
public class OpenItemRequests {

    /** {@code OpenItemRequest} of the contract. */
    public record OpenItemRequest(UUID itemId, SupplierRefView supplier, List<SupplierContact> contacts, String requestText) {
    }

    private final OrganizationAccess access;
    private final CafeBranches cafes;
    private final CartRepository carts;
    private final SupplierDirectory suppliers;
    private final CatalogProductLookup products;
    private final RequestTexts texts;
    private final JsonMapper json;

    OpenItemRequests(OrganizationAccess access, CafeBranches cafes, CartRepository carts, SupplierDirectory suppliers,
            CatalogProductLookup products, RequestTexts texts, JsonMapper json) {
        this.access = access;
        this.cafes = cafes;
        this.carts = carts;
        this.suppliers = suppliers;
        this.products = products;
        this.texts = texts;
        this.json = json;
    }

    @Transactional(readOnly = true)
    public OpenItemRequest of(UUID organizationId, UUID userId, UUID cartId, UUID itemId, UUID supplierId, Locale language) {
        access.require(organizationId, userId, PURCHASES_READ);
        cafes.requireCafe(organizationId);
        Cart cart = carts.findByIdAndOrganizationId(cartId, organizationId)
                .orElseThrow(() -> ApiException.notFound("Need not found").withMessage("NOT_FOUND.cart"));
        CartItem item = cart.getItems().stream().filter(candidate -> candidate.getId().equals(itemId)).findFirst()
                .orElseThrow(() -> ApiException.notFound("Need item not found").withMessage("NOT_FOUND.cartItem"));
        SupplierCard card = suppliers.find(supplierId).filter(SupplierCard::published)
                .orElseThrow(() -> ApiException.notFound("Supplier not found").withMessage("NOT_FOUND.supplier"));

        String name = item.getName();
        if (item.getProductId() != null) {
            Map<UUID, ProductRef> found = products.findAll(Set.of(item.getProductId()));
            ProductRef product = found.get(item.getProductId());
            if (product != null) {
                name = product.name().in(language);
            }
        }
        String text = texts.openItem(language, name, json.valueToTree(item.quantity()), item.getRequiredBrands(), item.getNote());
        SupplierRefView ref = new SupplierRefView(card.id(), card.name(), card.verificationStatus(), card.managed(), false, false);
        return new OpenItemRequest(item.getId(), ref, card.contacts(), text);
    }
}
