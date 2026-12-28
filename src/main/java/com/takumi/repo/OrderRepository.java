package com.takumi.repo;

import com.takumi.order.Order;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OrderRepository {

    Optional<Order> find(UUID orderId);

    /** The user's orders, newest first. */
    List<Order> findByUser(UUID userId);

    /** Inserts or updates the order and its items. Item prices and quantities are never rewritten once stored. */
    void save(Order order);
}
