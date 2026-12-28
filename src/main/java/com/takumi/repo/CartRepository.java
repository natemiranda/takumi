package com.takumi.repo;

import com.takumi.cart.Cart;

import java.util.Optional;
import java.util.UUID;

public interface CartRepository {

    Optional<Cart> findByUser(UUID userId);

    /** Inserts or updates the cart and replaces its items. */
    void save(Cart cart);
}
