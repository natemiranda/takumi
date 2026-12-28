package com.takumi.domain;

import java.util.UUID;

public record Retailer(UUID retailerId, String name, String baseUrl, String logoUrl) {
}
