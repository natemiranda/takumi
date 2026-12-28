package com.takumi.build;

import java.util.UUID;

/**
 * One line of a build. It points at a shared catalog part and at the retailer listing the user picked,
 * so a price change shows up in every build that uses the listing.
 */
public final class BuildPart {

    private final UUID buildPartId;
    private final UUID partId;
    private UUID listingId;
    private int quantity;
    private String slotLabel;

    public BuildPart(UUID buildPartId, UUID partId, UUID listingId, int quantity, String slotLabel) {
        this.buildPartId = buildPartId;
        this.partId = partId;
        this.listingId = listingId;
        this.quantity = quantity;
        this.slotLabel = slotLabel;
    }

    public UUID buildPartId() {
        return buildPartId;
    }

    public UUID partId() {
        return partId;
    }

    public UUID listingId() {
        return listingId;
    }

    public void setListingId(UUID listingId) {
        this.listingId = listingId;
    }

    public int quantity() {
        return quantity;
    }

    public void setQuantity(int quantity) {
        this.quantity = quantity;
    }

    /** "Storage" for a lone part, "Storage 1", "Storage 2" when a multi-slot category has several. */
    public String slotLabel() {
        return slotLabel;
    }

    public void setSlotLabel(String slotLabel) {
        this.slotLabel = slotLabel;
    }

    BuildPart copy() {
        return new BuildPart(buildPartId, partId, listingId, quantity, slotLabel);
    }
}
