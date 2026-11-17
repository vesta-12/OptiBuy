package kz.optibuy.procurement.persistence;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CartRepository extends JpaRepository<Cart, UUID>, JpaSpecificationExecutor<Cart> {

    /** Every lookup of one need goes through the organization: an id from a request is not proof of access. */
    Optional<Cart> findByIdAndOrganizationId(UUID id, UUID organizationId);

    /** How many items each of the needs has. A need without items is not in the answer. */
    @Query("select i.cart.id as cartId, count(i) as itemsCount from CartItem i where i.cart.id in :cartIds group by i.cart.id")
    List<ItemsCount> countItems(@Param("cartIds") Collection<UUID> cartIds);

    interface ItemsCount {

        UUID getCartId();

        long getItemsCount();
    }

    /** The purchase made from the need, once it is checked out. */
    @Query(value = "select id from purchase where cart_id = :cartId", nativeQuery = true)
    Optional<UUID> findPurchaseId(@Param("cartId") UUID cartId);

    /** The calculations of a need go with it: they have no meaning without it, and the table refers to it. */
    @Modifying
    @Query(value = "delete from calculation where cart_id = :cartId", nativeQuery = true)
    void deleteCalculations(@Param("cartId") UUID cartId);

    /**
     * M-08: a calculation makes the need {@code CALCULATED}. A bulk update, so the version of the need does not grow: the
     * version says what the user changed, and a calculation changes nothing of it. A checked-out need stays as it is.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Cart c set c.status = kz.optibuy.procurement.persistence.Cart.Status.CALCULATED "
            + "where c.id = :cartId and c.status <> kz.optibuy.procurement.persistence.Cart.Status.CHECKED_OUT")
    void markCalculated(@Param("cartId") UUID cartId);
}
