package com.takumi.web;

import com.takumi.build.BuildMode;
import com.takumi.domain.Category;
import com.takumi.domain.Part;
import com.takumi.domain.User;
import com.takumi.flow.BuildStep;
import com.takumi.order.OrderStatus;
import com.takumi.service.ServiceException;

import java.util.List;
import java.util.UUID;

import static com.takumi.web.Dto.obj;
import static com.takumi.web.Response.noContent;
import static com.takumi.web.Response.ok;

/**
 * Every route the server offers. Each one reads the request, calls one service method, and maps the
 * result to JSON. No rules live here: they are all in the services.
 */
final class Routes {

    private Routes() {
    }

    static void register(Router r, Services s, Dto dto, Sessions sessions) {
        // ----- Session -----
        r.add("GET", "/api/session", q -> ok(dto.user(s.accounts().me(q.userId()))));
        r.add("POST", "/api/session/register", q -> ok(dto.user(s.accounts().register(q.userId(),
                q.text("email"), q.text("password"), q.text("displayName")))));
        r.add("POST", "/api/session/login", q -> {
            User user = s.accounts().login(q.userId(), q.text("email"), q.text("password"));
            q.session().setUserId(user.userId());
            return ok(dto.user(user));
        });
        r.add("POST", "/api/session/logout", q -> {
            User guest = sessions.newGuest();
            q.session().setUserId(guest.userId());
            return ok(dto.user(guest));
        });
        r.add("PATCH", "/api/me", q -> ok(dto.user(s.accounts().updateProfile(q.userId(), q.map()))));
        r.add("PUT", "/api/me/password", q -> {
            s.accounts().changePassword(q.userId(), q.text("currentPassword"), q.text("newPassword"));
            return noContent();
        });
        r.add("PATCH", "/api/me/settings", q -> ok(dto.user(s.accounts().updateSettings(q.userId(), q.map()))));
        r.add("DELETE", "/api/me", q -> {
            s.accounts().deleteAccount(q.userId());
            User guest = sessions.newGuest();
            q.session().setUserId(guest.userId());
            return ok(dto.user(guest));
        });

        // ----- Catalog -----
        r.add("GET", "/api/categories", q -> ok(s.catalog().categories().stream().map(dto::category).toList()));
        r.add("GET", "/api/categories/{slug}/parts", q -> {
            Category category = s.catalog().category(q.param("slug"));
            if (category == null) {
                throw new ServiceException(404, "NOT_FOUND", "That category does not exist.");
            }
            return ok(obj("category", dto.category(category),
                    "parts", s.catalog().parts(category.type()).stream().map(dto::part).toList()));
        });
        r.add("GET", "/api/parts/{partId}", q -> {
            Part part = s.catalog().part(q.id("partId"));
            if (part == null) {
                throw new ServiceException(404, "NOT_FOUND", "That part does not exist.");
            }
            return ok(dto.part(part));
        });

        // ----- Prebuilts, search, price history -----
        r.add("GET", "/api/prebuilts", q -> ok(s.catalogs().prebuilts(q.param("useCase"), q.decimalParam("maxPrice"))
                .stream().map(dto::prebuilt).toList()));
        r.add("GET", "/api/prebuilts/{id}", q -> ok(dto.prebuilt(s.catalogs().prebuilt(q.id("id")))));
        r.add("POST", "/api/prebuilts/compare", q -> ok(s.catalogs().compare(q.uuidList("ids")).stream()
                .map(dto::prebuilt).toList()));
        r.add("GET", "/api/parts/{partId}/price-history", q -> ok(dto.priceHistory(s.catalogs().priceHistory(q.id("partId")))));
        r.add("POST", "/api/price-sync", q -> ok(dto.priceSync(s.pricing().run())));
        r.add("GET", "/api/price-sync", q -> {
            var last = s.pricing().last();
            return ok(obj("feed", s.pricing().feed().name(), "last", last == null ? null : dto.priceSync(last)));
        });
        r.add("GET", "/api/search", q -> ok(dto.search(s.search().search(q.param("q")))));

        // ----- Showcase -----
        r.add("GET", "/api/posts", q -> ok(s.showcase().list().stream().map(dto::post).toList()));
        r.add("GET", "/api/posts/{id}", q -> ok(dto.post(s.showcase().get(q.id("id")))));
        r.add("POST", "/api/posts/{id}/copy-to-cart", q -> ok(dto.cart(s.showcase().copyToCart(q.userId(), q.id("id")))));
        r.add("POST", "/api/builds/{id}/publish", q -> Response.created(dto.post(s.showcase().publish(q.userId(),
                q.id("id"), q.text("title"), q.text("description"), q.stringList("photos")))));

        // ----- Builds -----
        r.add("GET", "/api/builds", q -> ok(s.builds().listBuilds(uid(s, q)).stream().map(dto::summary).toList()));
        r.add("POST", "/api/builds", q -> Response.created(dto.build(
                s.builds().createBuild(uid(s, q), q.enumValue("mode", BuildMode.class)))));
        r.add("GET", "/api/builds/{id}", q -> ok(dto.build(s.builds().getBuild(uid(s, q), q.id("id")))));
        r.add("PATCH", "/api/builds/{id}", q -> ok(dto.build(
                s.builds().updateBuild(uid(s, q), q.id("id"), q.text("name"), q.enumValue("mode", BuildMode.class)))));
        r.add("DELETE", "/api/builds/{id}", q -> {
            s.builds().deleteBuild(uid(s, q), q.id("id"));
            return noContent();
        });
        r.add("PUT", "/api/builds/{id}/step", q -> {
            BuildStep step = q.enumValue("step", BuildStep.class);
            if (step == null) {
                throw Request.bad("'step' is required.");
            }
            return ok(dto.build(s.builds().setStep(uid(s, q), q.id("id"), step)));
        });
        r.add("POST", "/api/builds/{id}/save", q -> ok(dto.build(s.builds().saveBuild(uid(s, q), q.id("id")))));
        r.add("GET", "/api/builds/{id}/options/{slug}", q -> {
            Category category = s.catalog().category(q.param("slug"));
            if (category == null) {
                throw new ServiceException(404, "NOT_FOUND", "That category does not exist.");
            }
            return ok(dto.options(s.builds().options(uid(s, q), q.id("id"), category.type())));
        });
        r.add("POST", "/api/builds/{id}/parts", q -> ok(dto.build(s.builds().addPart(uid(s, q), q.id("id"),
                q.uuid("partId"), q.uuid("listingId"), q.integer("quantity")))));
        r.add("PUT", "/api/builds/{id}/parts/{buildPartId}/listing", q -> ok(dto.build(s.builds().setListing(
                uid(s, q), q.id("id"), q.id("buildPartId"), q.uuid("listingId")))));
        r.add("DELETE", "/api/builds/{id}/parts/{buildPartId}", q -> ok(dto.build(
                s.builds().removePart(uid(s, q), q.id("id"), q.id("buildPartId")))));
        r.add("GET", "/api/builds/{id}/cheaper/{partId}", q -> ok(
                s.builds().suggestCheaper(uid(s, q), q.id("id"), q.id("partId")).stream().map(dto::part).toList()));

        // ----- Cart -----
        r.add("GET", "/api/cart", q -> ok(dto.cart(s.carts().getCart(uid(s, q)))));
        r.add("POST", "/api/cart/items", q -> ok(dto.cart(
                s.carts().addListing(uid(s, q), q.uuid("listingId"), q.integer("quantity")))));
        r.add("POST", "/api/cart/prebuilts/{id}", q -> ok(dto.cart(s.carts().addPrebuilt(uid(s, q), q.id("id")))));
        r.add("POST", "/api/cart/builds/{buildId}", q -> ok(dto.cart(s.carts().addBuild(uid(s, q), q.id("buildId")))));
        r.add("PUT", "/api/cart/items/{itemId}", q -> {
            Integer quantity = q.integer("quantity");
            if (quantity == null) {
                throw Request.bad("'quantity' is required.");
            }
            return ok(dto.cart(s.carts().setQuantity(uid(s, q), q.id("itemId"), quantity)));
        });
        r.add("DELETE", "/api/cart/items/{itemId}", q -> ok(dto.cart(s.carts().removeItem(uid(s, q), q.id("itemId")))));

        // ----- Orders -----
        r.add("POST", "/api/orders", q -> Response.created(dto.order(s.orders().checkout(uid(s, q)))));
        r.add("GET", "/api/orders", q -> ok(s.orders().listOrders(uid(s, q)).stream().map(dto::order).toList()));
        r.add("GET", "/api/orders/{id}", q -> ok(dto.order(s.orders().getOrder(uid(s, q), q.id("id")))));
        r.add("POST", "/api/orders/{id}/items/{itemId}/redirect", q -> ok(dto.order(
                s.orders().markItemRedirected(uid(s, q), q.id("id"), q.id("itemId")))));
        r.add("PUT", "/api/orders/{id}/status", q -> {
            OrderStatus status = q.enumValue("status", OrderStatus.class);
            if (status == null) {
                throw Request.bad("'status' is required.");
            }
            return ok(dto.order(s.orders().setOrderStatus(uid(s, q), q.id("id"), status)));
        });
    }

    private static UUID uid(Services s, Request q) {
        return q.userId();
    }

    private static User currentUser(Services s, Request q) {
        return s.users().find(q.userId()).orElseThrow(() -> new ServiceException(401, "SIGN_IN_REQUIRED", "Sign in to do that."));
    }
}
