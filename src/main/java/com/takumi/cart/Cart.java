package com.takumi.cart;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** A user's cart. Items point at live listings, so the cart always shows current prices. */
public final class Cart {

    /** One cart line: either a part listing or a prebuilt PC. Exactly one of {@code listingId} and {@code prebuiltId} is set. */
    public static final class Item {
        private final UUID cartItemId;
        private final UUID listingId;
        private final UUID prebuiltId;
        private int quantity;

        /** A part listing. */
        public Item(UUID cartItemId, UUID listingId, int quantity) {
            this(cartItemId, listingId, null, quantity);
        }

        public Item(UUID cartItemId, UUID listingId, UUID prebuiltId, int quantity) {
            if ((listingId == null) == (prebuiltId == null)) {
                throw new IllegalArgumentException("A cart item is either a listing or a prebuilt PC");
            }
            this.cartItemId = cartItemId;
            this.listingId = listingId;
            this.prebuiltId = prebuiltId;
            this.quantity = quantity;
        }

        public static Item prebuilt(UUID cartItemId, UUID prebuiltId, int quantity) {
            return new Item(cartItemId, null, prebuiltId, quantity);
        }

        /** The prebuilt PC, or null for a part listing. */
        public UUID prebuiltId() {
            return prebuiltId;
        }

        public UUID cartItemId() {
            return cartItemId;
        }

        public UUID listingId() {
            return listingId;
        }

        public int quantity() {
            return quantity;
        }

        public void setQuantity(int quantity) {
            this.quantity = quantity;
        }
    }

    private final UUID cartId;
    private final UUID userId;
    private Instant updatedAt;
    private final List<Item> items = new ArrayList<>();

    public Cart(UUID cartId, UUID userId, Instant updatedAt) {
        this.cartId = cartId;
        this.userId = userId;
        this.updatedAt = updatedAt;
    }

    public UUID cartId() {
        return cartId;
    }

    public UUID userId() {
        return userId;
    }

    public Instant updatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }

    /** The items in the order they were added. */
    public List<Item> items() {
        return items;
    }

    public Cart copy() {
        Cart c = new Cart(cartId, userId, updatedAt);
        items.forEach(i -> c.items.add(new Item(i.cartItemId, i.listingId, i.prebuiltId, i.quantity)));
        return c;
    }
}
