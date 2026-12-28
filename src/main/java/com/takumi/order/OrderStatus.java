package com.takumi.order;

/** Takumi takes no payment: checkout sends the user to the retailers, so an order starts PLACED and becomes REDIRECTED. */
public enum OrderStatus {
    PLACED,
    REDIRECTED,
    COMPLETED,
    CANCELLED
}
