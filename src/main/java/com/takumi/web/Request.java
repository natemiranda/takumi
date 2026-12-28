package com.takumi.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.takumi.service.ServiceException;

import java.util.Map;
import java.util.UUID;

/**
 * One incoming call, with the pieces the handlers read: path parameters, the JSON body, and the current
 * session. Reading helpers turn missing or malformed values into 4xx errors instead of crashes.
 */
final class Request {

    private static final com.fasterxml.jackson.databind.ObjectMapper MAPPER = new com.fasterxml.jackson.databind.ObjectMapper();

    private final Map<String, String> params;
    private final JsonNode body;
    private final Session session;

    Request(Map<String, String> params, JsonNode body, Session session) {
        this.params = params;
        this.body = body;
        this.session = session;
    }

    Session session() {
        return session;
    }

    UUID userId() {
        return session.userId();
    }

    /** A path parameter that must be a UUID. Anything else cannot match a row, so it is a 404. */
    UUID id(String name) {
        return parseUuid(params.get(name));
    }

    String param(String name) {
        return params.get(name);
    }

    /** The whole body as a map. A field set to null stays in the map, so "clear this" differs from "not sent". */
    @SuppressWarnings("unchecked")
    Map<String, Object> map() {
        return MAPPER.convertValue(body, Map.class);
    }

    /** A query-string value (as a number) or null if absent. Not a number is a 400. */
    java.math.BigDecimal decimalParam(String name) {
        String v = params.get(name);
        if (v == null || v.isBlank()) {
            return null;
        }
        try {
            return new java.math.BigDecimal(v.trim());
        } catch (NumberFormatException e) {
            throw bad("'" + name + "' must be a number.");
        }
    }

    /** A body field holding a list of UUIDs. Absent means an empty list. Malformed ones are skipped as unknown. */
    java.util.List<UUID> uuidList(String field) {
        java.util.List<UUID> out = new java.util.ArrayList<>();
        JsonNode n = body.get(field);
        if (n != null && n.isArray()) {
            n.forEach(x -> {
                try {
                    out.add(UUID.fromString(x.asText()));
                } catch (IllegalArgumentException e) {
                    out.add(null);
                }
            });
        }
        return out;
    }

    /** A body field holding a list of strings. Absent means an empty list. */
    java.util.List<String> stringList(String field) {
        java.util.List<String> out = new java.util.ArrayList<>();
        JsonNode n = body.get(field);
        if (n != null && n.isArray()) {
            n.forEach(x -> out.add(x.asText()));
        }
        return out;
    }

    /** A string field of the body, or null if absent or null. */
    String text(String field) {
        JsonNode n = body.get(field);
        return n == null || n.isNull() ? null : n.asText();
    }

    /** An integer field of the body, or null if absent or null. A non-number is a 400. */
    Integer integer(String field) {
        JsonNode n = body.get(field);
        if (n == null || n.isNull()) {
            return null;
        }
        if (!n.isInt() && !(n.isTextual() && n.asText().matches("-?\\d{1,9}"))) {
            throw bad("'" + field + "' must be a whole number.");
        }
        return n.asInt();
    }

    /** A UUID field of the body, or null if absent or null. A malformed one is a 404 like a bad path id. */
    UUID uuid(String field) {
        String text = text(field);
        return text == null ? null : parseUuid(text);
    }

    /** An enum field of the body. Absent gives null. An unknown value is a 400. */
    <E extends Enum<E>> E enumValue(String field, Class<E> type) {
        String text = text(field);
        if (text == null) {
            return null;
        }
        try {
            return Enum.valueOf(type, text.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw bad("'" + field + "' is not a valid " + type.getSimpleName() + ".");
        }
    }

    private static UUID parseUuid(String text) {
        try {
            return UUID.fromString(text);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new ServiceException(404, "NOT_FOUND", "That does not exist.");
        }
    }

    static ServiceException bad(String message) {
        return new ServiceException(400, "BAD_REQUEST", message);
    }
}
