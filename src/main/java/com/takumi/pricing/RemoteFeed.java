package com.takumi.pricing;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.takumi.catalog.Catalog;
import com.takumi.domain.Part;
import com.takumi.domain.PartListing;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Reads a price list from a web address (http or https) or a local file, every time the sync runs. Whoever
 * keeps the list up to date (a group member's Google Sheet published as CSV, a script, a price service)
 * changes what the site shows without a rebuild or a restart.
 *
 * <p>Two formats are accepted, told apart by the first character:
 * <ul>
 *   <li>CSV with a header row naming the columns {@code part}, {@code retailer}, {@code price} and, optionally,
 *       {@code in_stock} (yes/no, true/false or 1/0). Prices may carry a $ sign and thousands commas.</li>
 *   <li>JSON: an object keyed {@code "Part name|Retailer"}, whose values are a price or
 *       {@code {"price": 219, "inStock": true}}. This is the format of {@code tools/vendor_prices.json}.</li>
 * </ul>
 * Rows are matched to listings by part name (with or without the brand in front, so "Ryzen 5 9600" and
 * "AMD Ryzen 5 9600" both work) and retailer name, ignoring case.
 */
public final class RemoteFeed implements PriceFeed {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final BigDecimal MAX_PRICE = new BigDecimal("100000");

    private final String location;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NORMAL).build();

    public RemoteFeed(String location) {
        this.location = location;
    }

    @Override
    public String name() {
        return location;
    }

    @Override
    public Result fetch(Catalog catalog) throws IOException {
        return parse(read(), catalog);
    }

    private String read() throws IOException {
        if (location.startsWith("http://") || location.startsWith("https://")) {
            HttpRequest request = HttpRequest.newBuilder(URI.create(location)).timeout(Duration.ofSeconds(15)).GET().build();
            try {
                HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                if (response.statusCode() != 200) {
                    throw new IOException("Price feed answered " + response.statusCode() + ".");
                }
                return response.body();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("Price feed request was interrupted.", e);
            }
        }
        String path = location.startsWith("file:") ? Path.of(URI.create(location)).toString() : location;
        return Files.readString(Path.of(path), StandardCharsets.UTF_8);
    }

    /** Turns the feed's text into quotes. Package-private so tests can call it without a server. */
    static Result parse(String text, Catalog catalog) throws IOException {
        Map<String, PartListing> byKey = new HashMap<>();
        for (Part part : catalog.parts()) {
            for (PartListing listing : catalog.listings(part.partId())) {
                byKey.put(key(part.name(), listing.retailer().name()), listing);
                byKey.put(key(part.brand() + " " + part.name(), listing.retailer().name()), listing);
            }
        }
        List<Row> rows = text.stripLeading().startsWith("{") ? json(text) : csv(text);
        List<PriceQuote> quotes = new ArrayList<>();
        int unmatched = 0;
        for (Row row : rows) {
            PartListing listing = byKey.get(key(row.part, row.retailer));
            if (listing == null || row.price == null || row.price.signum() <= 0 || row.price.compareTo(MAX_PRICE) >= 0) {
                unmatched++;
                continue;
            }
            quotes.add(new PriceQuote(listing.listingId(), row.price, row.inStock));
        }
        return new Result(quotes, unmatched);
    }

    private record Row(String part, String retailer, BigDecimal price, Boolean inStock) {
    }

    private static String key(String part, String retailer) {
        return part.trim().toLowerCase(Locale.ROOT) + "|" + retailer.trim().toLowerCase(Locale.ROOT);
    }

    private static List<Row> json(String text) throws IOException {
        JsonNode root = MAPPER.readTree(text);
        List<Row> rows = new ArrayList<>();
        Iterator<Map.Entry<String, JsonNode>> fields = root.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> e = fields.next();
            int bar = e.getKey().lastIndexOf('|');
            if (bar < 0) {
                rows.add(new Row(e.getKey(), "", null, null));
                continue;
            }
            JsonNode v = e.getValue();
            JsonNode priceNode = v.isObject() ? v.get("price") : v;
            BigDecimal price = priceNode != null && priceNode.isNumber() ? priceNode.decimalValue() : null;
            Boolean inStock = v.isObject() && v.has("inStock") ? v.get("inStock").asBoolean() : null;
            rows.add(new Row(e.getKey().substring(0, bar), e.getKey().substring(bar + 1), price, inStock));
        }
        return rows;
    }

    private static List<Row> csv(String text) throws IOException {
        List<List<String>> lines = splitCsv(text);
        if (lines.isEmpty()) {
            return List.of();
        }
        List<String> header = lines.get(0).stream().map(h -> h.trim().toLowerCase(Locale.ROOT).replace(' ', '_')).toList();
        int part = header.indexOf("part"), retailer = header.indexOf("retailer"), price = header.indexOf("price");
        int stock = header.indexOf("in_stock");
        if (part < 0 || retailer < 0 || price < 0) {
            throw new IOException("Price feed CSV needs part, retailer and price columns.");
        }
        List<Row> rows = new ArrayList<>();
        for (List<String> cells : lines.subList(1, lines.size())) {
            if (cells.stream().allMatch(String::isBlank)) {
                continue;
            }
            String p = cell(cells, part), r = cell(cells, retailer);
            BigDecimal amount = money(cell(cells, price));
            Boolean inStock = stock < 0 || cell(cells, stock).isBlank() ? null : yes(cell(cells, stock));
            rows.add(new Row(p, r, amount, inStock));
        }
        return rows;
    }

    private static String cell(List<String> cells, int i) {
        return i < cells.size() ? cells.get(i) : "";
    }

    private static BigDecimal money(String text) {
        String clean = text.replace("$", "").replace(",", "").trim();
        try {
            return clean.isEmpty() ? null : new BigDecimal(clean);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static boolean yes(String text) {
        String t = text.trim().toLowerCase(Locale.ROOT);
        return t.equals("yes") || t.equals("true") || t.equals("1") || t.equals("y");
    }

    /** Splits CSV text into rows of cells. Handles quoted cells, doubled quotes and commas or line breaks inside quotes. */
    private static List<List<String>> splitCsv(String text) {
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quoted) {
                if (c == '"' && i + 1 < text.length() && text.charAt(i + 1) == '"') {
                    cell.append('"');
                    i++;
                } else if (c == '"') {
                    quoted = false;
                } else {
                    cell.append(c);
                }
            } else if (c == '"') {
                quoted = true;
            } else if (c == ',') {
                row.add(cell.toString());
                cell.setLength(0);
            } else if (c == '\n' || c == '\r') {
                if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') {
                    i++;
                }
                row.add(cell.toString());
                cell.setLength(0);
                rows.add(row);
                row = new ArrayList<>();
            } else {
                cell.append(c);
            }
        }
        if (cell.length() > 0 || !row.isEmpty()) {
            row.add(cell.toString());
            rows.add(row);
        }
        return rows;
    }
}
