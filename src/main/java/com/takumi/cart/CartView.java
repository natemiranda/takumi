package com.takumi.cart;

import com.takumi.domain.Part;
import com.takumi.domain.PartListing;
import com.takumi.domain.Prebuilt;
import com.takumi.engine.BuildIssue;
import com.takumi.engine.Tier;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * The cart as shown to the user: live prices, plus one compatibility check over the parts in it.
 *
 * @param itemCount total quantity across all lines
 * @param tier      null when the cart has no CPU or GPU
 */
public record CartView(List<Line> items, int itemCount, BigDecimal subtotal, List<BuildIssue> issues, Tier tier,
                       boolean hasBottleneck, boolean hasParts) {

    /** A part line has {@code listing} and {@code part}. A prebuilt line has {@code prebuilt}. The other fields are null. */
    public record Line(UUID cartItemId, PartListing listing, Part part, Prebuilt prebuilt, int quantity,
                       BigDecimal unitPrice, BigDecimal lineTotal, String retailerName) {

        public boolean isPrebuilt() {
            return prebuilt != null;
        }
    }
}
