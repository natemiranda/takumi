package com.takumi.repo.jdbc;

import com.takumi.order.Order;
import com.takumi.order.OrderStatus;
import com.takumi.repo.OrderRepository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.takumi.repo.jdbc.JdbcSession.instant;
import static com.takumi.repo.jdbc.JdbcSession.uuid;

public final class JdbcOrderRepository implements OrderRepository {

    private final JdbcSession session;

    public JdbcOrderRepository(JdbcSession session) {
        this.session = session;
    }

    @Override
    public Optional<Order> find(UUID orderId) {
        return session.query(Sql.FIND_ORDER, this::toOrder, orderId).stream().findFirst();
    }

    @Override
    public List<Order> findByUser(UUID userId) {
        return session.query(Sql.FIND_ORDERS_BY_USER, this::toOrder, userId);
    }

    @Override
    public void save(Order order) {
        session.inTransaction(() -> {
            session.update(Sql.UPSERT_ORDER, order.orderId(), order.userId(), order.status(), order.total(),
                    order.placedAt());
            int position = 0;
            for (Order.Item item : order.items()) {
                session.update(Sql.UPSERT_ORDER_ITEM, item.orderItemId(), order.orderId(), item.listingId(),
                        item.prebuiltId(), item.unitPrice(), item.quantity(), item.retailerUrl(), item.redirectedAt(), position++);
            }
            return null;
        });
    }

    private Order toOrder(ResultSet rs) throws SQLException {
        Order order = new Order(uuid(rs, "order_id"), uuid(rs, "user_id"), OrderStatus.valueOf(rs.getString("status")),
                rs.getBigDecimal("total"), instant(rs, "placed_at"));
        session.query(Sql.FIND_ORDER_ITEMS, r -> new Order.Item(uuid(r, "order_item_id"), uuid(r, "listing_id"),
                uuid(r, "prebuilt_id"), r.getBigDecimal("unit_price"), r.getInt("quantity"), r.getString("retailer_url"),
                instant(r, "redirected_at")), order.orderId()).forEach(order.items()::add);
        return order;
    }
}
