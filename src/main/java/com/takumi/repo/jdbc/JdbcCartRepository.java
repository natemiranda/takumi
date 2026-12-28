package com.takumi.repo.jdbc;

import com.takumi.cart.Cart;
import com.takumi.repo.CartRepository;

import java.util.Optional;
import java.util.UUID;

import static com.takumi.repo.jdbc.JdbcSession.instant;
import static com.takumi.repo.jdbc.JdbcSession.uuid;

public final class JdbcCartRepository implements CartRepository {

    private final JdbcSession session;

    public JdbcCartRepository(JdbcSession session) {
        this.session = session;
    }

    @Override
    public Optional<Cart> findByUser(UUID userId) {
        return session.query(Sql.FIND_CART, rs -> {
            Cart cart = new Cart(uuid(rs, "cart_id"), uuid(rs, "user_id"), instant(rs, "updated_at"));
            session.query(Sql.FIND_CART_ITEMS, r -> new Cart.Item(uuid(r, "cart_item_id"), uuid(r, "listing_id"),
                    uuid(r, "prebuilt_id"), r.getInt("quantity")), cart.cartId()).forEach(cart.items()::add);
            return cart;
        }, userId).stream().findFirst();
    }

    @Override
    public void save(Cart cart) {
        session.inTransaction(() -> {
            session.update(Sql.UPSERT_CART, cart.cartId(), cart.userId(), cart.updatedAt());
            session.update(Sql.DELETE_CART_ITEMS, cart.cartId());
            int position = 0;
            for (Cart.Item item : cart.items()) {
                session.update(Sql.INSERT_CART_ITEM, item.cartItemId(), cart.cartId(), item.listingId(),
                        item.prebuiltId(), item.quantity(), position++);
            }
            return null;
        });
    }
}
