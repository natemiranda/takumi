package com.takumi.catalog;

import com.takumi.domain.Part;
import com.takumi.showcase.ShowcaseService;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

/** One box that searches parts, brands, prebuilt PCs and showcase posts by plain text match. */
public final class SearchService {

    public record Result(List<Part> parts, List<String> brands, List<CatalogService.PrebuiltView> prebuilts,
                         List<ShowcaseService.PostView> posts) {
    }

    private final Catalog catalog;
    private final CatalogService catalogService;
    private final ShowcaseService showcase;

    public SearchService(Catalog catalog, CatalogService catalogService, ShowcaseService showcase) {
        this.catalog = catalog;
        this.catalogService = catalogService;
        this.showcase = showcase;
    }

    /** Matches ignore case and look anywhere in the text. A blank query finds nothing. */
    public Result search(String query) {
        String t = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        if (t.isEmpty()) {
            return new Result(List.of(), List.of(), List.of(), List.of());
        }
        List<Part> parts = catalog.parts().stream()
                .filter(p -> hit(p.name(), t) || hit(p.brand(), t) || hit(categoryName(p), t))
                .toList();
        List<String> brands = new LinkedHashSet<>(catalog.parts().stream().map(Part::brand)
                .filter(b -> hit(b, t)).toList()).stream().toList();
        List<CatalogService.PrebuiltView> prebuilts = catalogService.prebuilts(null, null).stream()
                .filter(v -> hit(v.prebuilt().name(), t) || hit(v.prebuilt().useCase(), t)
                        || v.components().stream().anyMatch(c -> hit(c.part().name(), t)))
                .toList();
        List<ShowcaseService.PostView> posts = showcase.list().stream()
                .filter(v -> hit(v.post().title(), t) || hit(v.post().description(), t))
                .toList();
        return new Result(parts, brands, prebuilts, posts);
    }

    private String categoryName(Part part) {
        var c = catalog.categories().stream().filter(x -> x.type() == part.type()).findFirst().orElse(null);
        return c == null ? "" : c.name();
    }

    private static boolean hit(String text, String lowerQuery) {
        return text != null && text.toLowerCase(Locale.ROOT).contains(lowerQuery);
    }
}
