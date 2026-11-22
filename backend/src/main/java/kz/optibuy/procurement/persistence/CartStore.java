package kz.optibuy.procurement.persistence;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The active cart of a branch and its lines (tables {@code cart}, {@code cart_line}, D-33). A branch has at most one
 * {@code ACTIVE} cart (a unique index); a checked-out cart stays as history ({@code CHECKED_OUT}). Every lookup goes through
 * the organization: an id from a request is not proof of access.
 */
@Repository
public class CartStore {

    public record CartRow(UUID id, UUID organizationId, UUID branchId, Instant updatedAt) {
    }

    public record LineRow(UUID id, UUID cartId, UUID offerId, BigDecimal quantity, int position, boolean locked, Instant addedAt,
            Instant updatedAt) {
    }

    private final NamedParameterJdbcTemplate jdbc;

    CartStore(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static OffsetDateTime utc(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    public Optional<CartRow> findActive(UUID organizationId, UUID branchId) {
        return jdbc.query("select id, organization_id, branch_id, updated_at from cart where organization_id = :org "
                + "and branch_id = :branch and status = 'ACTIVE'",
                new MapSqlParameterSource().addValue("org", organizationId).addValue("branch", branchId),
                (rs, n) -> new CartRow(rs.getObject("id", UUID.class), rs.getObject("organization_id", UUID.class),
                        rs.getObject("branch_id", UUID.class), rs.getObject("updated_at", OffsetDateTime.class).toInstant()))
                .stream().findFirst();
    }

    /** The active cart of the branch, made when there is none. */
    public CartRow activeOrCreate(UUID organizationId, UUID branchId, UUID userId, Instant now) {
        Optional<CartRow> found = findActive(organizationId, branchId);
        if (found.isPresent()) {
            return found.get();
        }
        try {
            jdbc.update("insert into cart (id, organization_id, branch_id, status, created_by, created_at, updated_at, version) "
                    + "values (:id, :org, :branch, 'ACTIVE', :by, :at, :at, 0)",
                    new MapSqlParameterSource().addValue("id", UUID.randomUUID()).addValue("org", organizationId)
                            .addValue("branch", branchId).addValue("by", userId).addValue("at", utc(now)));
        } catch (DuplicateKeyException madeMeanwhile) {
            // another request made it first: the unique index says there is one
        }
        return findActive(organizationId, branchId).orElseThrow();
    }

    /** Locks the cart for the length of the transaction (checkout), so that two checkouts of it cannot both win. */
    /** Locks the cart row until the end of the transaction; {@code false} when it is no longer active (checked out meanwhile). */
    public boolean lockActive(UUID cartId) {
        return !jdbc.queryForList("select id from cart where id = :id and status = 'ACTIVE' for update",
                new MapSqlParameterSource("id", cartId), UUID.class).isEmpty();
    }

    public List<LineRow> lines(UUID cartId) {
        return jdbc.query("select id, cart_id, offer_id, quantity, position, locked, added_at, updated_at from cart_line "
                + "where cart_id = :cart order by position, id", new MapSqlParameterSource("cart", cartId),
                (rs, n) -> new LineRow(rs.getObject("id", UUID.class), rs.getObject("cart_id", UUID.class),
                        rs.getObject("offer_id", UUID.class), rs.getBigDecimal("quantity"), rs.getInt("position"), rs.getBoolean("locked"),
                        rs.getObject("added_at", OffsetDateTime.class).toInstant(),
                        rs.getObject("updated_at", OffsetDateTime.class).toInstant()));
    }

    /** Adds the offer or sets its quantity; the last write wins. */
    public void putLine(UUID cartId, UUID offerId, BigDecimal quantity, Boolean locked, Instant now) {
        jdbc.update("insert into cart_line (id, cart_id, offer_id, quantity, position, locked, added_at, updated_at) "
                + "values (:id, :cart, :offer, :quantity, (select coalesce(max(position), 0) + 1 from cart_line where cart_id = :cart), "
                + "coalesce(cast(:locked as boolean), false), :at, :at) on conflict (cart_id, offer_id) do update set quantity = excluded.quantity, "
                + "locked = coalesce(cast(:locked as boolean), cart_line.locked), updated_at = excluded.updated_at",
                new MapSqlParameterSource().addValue("id", UUID.randomUUID()).addValue("cart", cartId)
                        .addValue("offer", offerId).addValue("quantity", quantity).addValue("locked", locked).addValue("at", utc(now)));
        touch(cartId, now);
    }

    public void removeLine(UUID cartId, UUID offerId, Instant now) {
        jdbc.update("delete from cart_line where cart_id = :cart and offer_id = :offer",
                new MapSqlParameterSource().addValue("cart", cartId).addValue("offer", offerId));
        touch(cartId, now);
    }

    public void clear(UUID cartId, Instant now) {
        jdbc.update("delete from cart_line where cart_id = :cart", new MapSqlParameterSource("cart", cartId));
        jdbc.update("delete from cart_supplier_pickup where cart_id = :cart", new MapSqlParameterSource("cart", cartId));
        touch(cartId, now);
    }

    /** D-38: the suppliers of this cart the café chose to pick the order up from. */
    public Set<UUID> pickupSuppliers(UUID cartId) {
        return new HashSet<>(jdbc.queryForList("select supplier_id from cart_supplier_pickup where cart_id = :cart",
                new MapSqlParameterSource("cart", cartId), UUID.class));
    }

    /** D-38: sets or clears the pickup flag of a supplier; the cart changes, so a calculation made before is stale. */
    public void setPickup(UUID cartId, UUID supplierId, boolean pickup, Instant now) {
        MapSqlParameterSource params = new MapSqlParameterSource().addValue("cart", cartId).addValue("supplier", supplierId);
        if (pickup) {
            jdbc.update("insert into cart_supplier_pickup (cart_id, supplier_id) values (:cart, :supplier) on conflict do nothing", params);
        } else {
            jdbc.update("delete from cart_supplier_pickup where cart_id = :cart and supplier_id = :supplier", params);
        }
        touch(cartId, now);
    }

    /** D-38: a supplier that left the cart (its last line was removed) keeps no flag. */
    public void retainPickup(UUID cartId, Collection<UUID> suppliersInCart) {
        if (suppliersInCart.isEmpty()) {
            jdbc.update("delete from cart_supplier_pickup where cart_id = :cart", new MapSqlParameterSource("cart", cartId));
            return;
        }
        jdbc.update("delete from cart_supplier_pickup where cart_id = :cart and supplier_id not in (:suppliers)",
                new MapSqlParameterSource().addValue("cart", cartId).addValue("suppliers", suppliersInCart));
    }

    public void checkOut(UUID cartId, Instant now) {
        // the flags belong to the cart that has just become an order: they are cleared with it
        jdbc.update("delete from cart_supplier_pickup where cart_id = :cart", new MapSqlParameterSource("cart", cartId));
        jdbc.update("update cart set status = 'CHECKED_OUT', updated_at = :at, version = version + 1 where id = :id",
                new MapSqlParameterSource().addValue("id", cartId).addValue("at", utc(now)));
    }

    private void touch(UUID cartId, Instant now) {
        jdbc.update("update cart set updated_at = :at, version = version + 1 where id = :id",
                new MapSqlParameterSource().addValue("id", cartId).addValue("at", utc(now)));
    }
}
