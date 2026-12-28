package com.takumi.repo;

import java.util.function.Supplier;

/**
 * Runs several repository calls as one unit that either all happen or none do. Checkout uses it so an
 * order is never created without the cart being emptied, or the other way round.
 */
public interface Transactions {

    <T> T run(Supplier<T> work);
}
