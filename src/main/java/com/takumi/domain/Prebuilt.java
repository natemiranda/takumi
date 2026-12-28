package com.takumi.domain;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * A ready-made PC sold by one retailer. The price is the retailer's price for the whole machine. The
 * components are shown on the product page and checked for tier, but they are not separate purchases.
 * The summary says what the machine is for, and howItWorks says why its parts suit each other.
 */
public record Prebuilt(UUID prebuiltId, String name, String useCase, Retailer retailer, BigDecimal price,
                       String productUrl, List<Component> components, String summary, String howItWorks) {

    public record Component(UUID partId, int quantity) {
    }
}
