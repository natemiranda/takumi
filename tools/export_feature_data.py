"""Export the JavaScript prototype's account, showcase, prebuilt, search and price-history behaviour.

Usage:
    python3 -I tools/export_feature_data.py <path-to-takumi.html> <test-resources-dir> <main-resources-dir>

Writes account-parity.json, showcase-parity.json and extras-parity.json into <test-resources-dir>, and
showcase-seed.json (the sample authors and posts the server starts with) into <main-resources-dir>.
Each file holds scenarios: a list of steps and the prototype's result for every step (a summary of the
answer, or the error status, code and message). The Java tests replay the same steps and require the same
results. Run it after export_parity_data.py so both read the same catalog.

Needs Playwright with Chrome. Re-run it whenever the prototype's Api changes.
"""
import asyncio
import json
import sys
from pathlib import Path

from playwright.async_api import async_playwright

ACCOUNT_JS = """
async (scn) => {
  const user = d => ({email: d.email, displayName: d.displayName, bio: d.bio, avatarUrl: d.avatarUrl,
    isGuest: d.isGuest, settings: d.settings});
  const results = [];
  for (const s of scn.ops) {
    const r = {op: s.op};
    try {
      switch (s.op) {
        case 'me': r.user = user(await Api.me()); break;
        case 'register': r.user = user(await Api.register({email: s.email, password: s.password, displayName: s.displayName})); break;
        case 'login': r.user = user(await Api.login({email: s.email})); break;
        case 'logout': r.user = user(await Api.logout()); break;
        case 'updateProfile': r.user = user(await Api.updateProfile(s.patch)); break;
        case 'changePassword': await Api.changePassword({currentPassword: s.currentPassword, newPassword: s.newPassword}); r.ok = true; break;
        case 'updateSettings': r.user = user(await Api.updateSettings(s.patch)); break;
        case 'deleteAccount': r.user = user(await Api.deleteAccount()); break;
        case 'createBuild': {
          const b = await Api.createBuild({});
          if (s.name) await Api.updateBuild(b.buildId, {name: s.name});
          r.ok = true; break; }
        case 'cartAdd': {
          const part = Catalog.byId[s.partId];
          const c = await Api.addCartListing({listingId: part.listings[s.listingIdx].listingId, quantity: s.quantity});
          r.cart = {itemCount: c.itemCount, subtotal: c.subtotal}; break; }
        case 'getCart': { const c = await Api.getCart(); r.cart = {itemCount: c.itemCount, subtotal: c.subtotal}; break; }
        case 'listBuilds': r.names = (await Api.listBuilds()).map(b => b.name); break;
        default: throw new Error('unknown op ' + s.op);
      }
    } catch (e) {
      if (e && e.code) r.error = {status: e.status, code: e.code, message: e.message}; else throw e;
    }
    results.push(r);
  }
  return results;
}
"""


SHOWCASE_JS = """
async (scn) => {
  const summary = p => ({title: p.title, description: p.description, author: p.author.displayName,
    totalPrice: p.totalPrice, tier: p.tier, photoCount: p.photos.length});
  const full = p => ({...summary(p), build: {name: p.build.name, status: p.build.status,
    partIds: p.build.parts.map(r => r.part.partId), totalPrice: p.build.totalPrice,
    issueTypes: p.build.issues.map(i => i.type)}});
  const cart = c => ({itemCount: c.itemCount, subtotal: c.subtotal,
    lines: c.items.map(i => ({partId: i.part.partId, quantity: i.quantity}))});
  const cur = {buildId: null};
  const results = [];
  for (const s of scn.ops) {
    const r = {op: s.op};
    try {
      switch (s.op) {
        case 'login': await Api.login({email: s.email}); r.ok = true; break;
        case 'create': cur.buildId = (await Api.createBuild({})).buildId; r.ok = true; break;
        case 'add': await Api.addBuildPart(cur.buildId, {partId: s.partId, quantity: s.quantity}); r.ok = true; break;
        case 'publish': r.post = full(await Api.publishBuild(cur.buildId, {title: s.title, description: s.description, photos: s.photos})); break;
        case 'listPosts': r.posts = (await Api.listPosts()).map(summary); break;
        case 'getPost': { const l = await Api.listPosts(); r.post = full(await Api.getPost(l[s.idx].postId)); break; }
        case 'getPostBad': await Api.getPost('s-nope'); break;
        case 'copyPost': { const l = await Api.listPosts(); r.cart = cart(await Api.copyPostToCart(l[s.idx].postId)); break; }
        case 'copyPostBad': await Api.copyPostToCart('s-nope'); break;
        case 'getCart': r.cart = cart(await Api.getCart()); break;
        case 'deleteBuild': await Api.deleteBuild(cur.buildId); r.ok = true; break;
        case 'listBuilds': r.builds = (await Api.listBuilds()).map(b => ({name: b.name, status: b.status})); break;
        default: throw new Error('unknown op ' + s.op);
      }
    } catch (e) {
      if (e && e.code) r.error = {status: e.status, code: e.code, message: e.message}; else throw e;
    }
    results.push(r);
  }
  return results;
}
"""

EXTRAS_JS = """
async (scn) => {
  const all = await Api.listPrebuilts();
  const byName = n => all.find(p => p.name === n);
  const idOf = n => byName(n) ? byName(n).prebuiltId : 'pc-nope';
  const pb = p => ({name: p.name, useCase: p.useCase, price: p.price, retailerName: p.retailerName, productUrl: p.productUrl,
    tier: p.tier, parts: p.components.map(c => ({partId: c.part.partId, quantity: c.quantity}))});
  const cart = c => ({itemCount: c.itemCount, subtotal: c.subtotal, tier: c.analysis.tier, hasParts: c.analysis.hasParts,
    issueTypes: c.analysis.issues.map(i => i.type),
    items: c.items.map(i => i.kind === 'PREBUILT'
      ? {kind: 'PREBUILT', name: i.prebuilt.name, quantity: i.quantity, unitPrice: i.unitPrice, lineTotal: i.lineTotal, retailerName: i.retailerName}
      : {kind: 'PART', partId: i.part.partId, quantity: i.quantity, unitPrice: i.unitPrice, lineTotal: i.lineTotal, retailerName: i.retailerName})});
  const order = o => ({status: o.status, total: o.total, items: o.items.map(i => ({name: i.name, unitPrice: i.unitPrice,
    quantity: i.quantity, lineTotal: i.lineTotal, retailerName: i.retailerName, retailerUrl: i.retailerUrl,
    isPrebuilt: !!i.prebuiltId, redirected: !!i.redirectedAt}))});
  const cur = {cart: null, order: null};
  const results = [];
  for (const s of scn.ops) {
    const r = {op: s.op};
    try {
      switch (s.op) {
        case 'login': await Api.login({email: s.email}); r.ok = true; break;
        case 'listPrebuilts': r.prebuilts = (await Api.listPrebuilts(s.filter || {})).map(pb); break;
        case 'getPrebuilt': r.prebuilt = pb(await Api.getPrebuilt(idOf(s.name))); break;
        case 'comparePrebuilts': r.prebuilts = (await Api.comparePrebuilts(s.names.map(idOf))).map(pb); break;
        case 'cartAddPrebuilt': cur.cart = await Api.addCartPrebuilt(idOf(s.name)); r.cart = cart(cur.cart); break;
        case 'cartAdd': {
          const part = Catalog.byId[s.partId];
          cur.cart = await Api.addCartListing({listingId: part.listings[s.listingIdx].listingId, quantity: s.quantity});
          r.cart = cart(cur.cart); break; }
        case 'cartQty': cur.cart = await Api.setCartQuantity(cur.cart.items[s.idx].cartItemId, s.quantity); r.cart = cart(cur.cart); break;
        case 'cartRemove': cur.cart = await Api.removeCartItem(cur.cart.items[s.idx].cartItemId); r.cart = cart(cur.cart); break;
        case 'getCart': cur.cart = await Api.getCart(); r.cart = cart(cur.cart); break;
        case 'checkout': cur.order = await Api.checkout(); r.order = order(cur.order); break;
        case 'redirect': cur.order = await Api.markItemRedirected(cur.order.orderId, cur.order.items[s.idx].orderItemId); r.order = order(cur.order); break;
        case 'search': { const x = await Api.search(s.q);
          r.search = {parts: x.parts.map(p => p.partId), brands: x.brands, prebuilts: x.prebuilts.map(p => p.name), posts: x.posts.map(p => p.title)}; break; }
        case 'priceHistory': { const h = await Api.getPriceHistory(s.partId);
          r.history = {count: h.points.length, current: h.current, low: h.low, high: h.high, last: h.points[h.points.length - 1].price,
            allPositive: h.points.every(p => p.price > 0)}; break; }
        default: throw new Error('unknown op ' + s.op);
      }
    } catch (e) {
      if (e && e.code) r.error = {status: e.status, code: e.code, message: e.message}; else throw e;
    }
    results.push(r);
  }
  return results;
}
"""

SEED_JS = """
async () => {
  const posts = [];
  for (const p of await Api.listPosts()) {
    const f = await Api.getPost(p.postId);
    posts.push({title: f.title, description: f.description, author: f.author, buildName: f.build.name,
      parts: f.build.parts.map(r => ({partId: r.part.partId, quantity: r.quantity}))});
  }
  return posts;
}
"""

SEED_EMAILS = {"u-auser": "auser@takumi.test", "u-mara": "mara@takumi.test", "u-theo": "theo@takumi.test"}


def showcase_scenarios(parts):
    by = lambda t, i=0: [p for p in parts if p["partType"] == t][i]["partId"]
    login = {"op": "login", "email": "demo@takumi.test"}
    add = lambda p, q=None: {"op": "add", "partId": p, "quantity": q}
    pub = lambda t="My rig", d="  nice  ", ph=None: {"op": "publish", "title": t, "description": d, "photos": ph if ph is not None else []}
    S = []
    S.append({"name": "seed posts", "ops": [{"op": "listPosts"}, {"op": "getPost", "idx": 0}, {"op": "getPost", "idx": 1}, {"op": "getPost", "idx": 2}]})
    S.append({"name": "guest cannot publish", "ops": [{"op": "create"}, add(by("CPU")), pub()]})
    S.append({"name": "publish validation order", "ops": [login, {"op": "create"}, pub(), add(by("CPU")), pub(""), pub("   "), pub("Good title")]})
    S.append({"name": "publish twice", "ops": [login, {"op": "create"}, add(by("CPU")), pub("First"), pub("Second"), {"op": "listBuilds"}]})
    S.append({"name": "published post leads the list", "ops": [login, {"op": "create"}, add(by("CPU")), add(by("GPU")), pub("Newest", "text", ["a.png", "b.png"]),
                                                              {"op": "listPosts"}, {"op": "getPost", "idx": 0}]})
    S.append({"name": "trim title and description", "ops": [login, {"op": "create"}, add(by("CPU")), pub("  Padded  ", "  words  "), {"op": "getPost", "idx": 0}]})
    S.append({"name": "copy a seed post as guest", "ops": [{"op": "copyPost", "idx": 0}, {"op": "copyPost", "idx": 0}, {"op": "getCart"}]})
    S.append({"name": "copy into an account cart", "ops": [login, add(by("CPU")) if False else {"op": "getCart"}, {"op": "copyPost", "idx": 1}]})
    S.append({"name": "unknown post", "ops": [{"op": "getPostBad"}, {"op": "copyPostBad"}]})
    S.append({"name": "deleting the build removes the post", "ops": [login, {"op": "create"}, add(by("CPU")), pub("Short lived"), {"op": "listPosts"},
                                                                    {"op": "deleteBuild"}, {"op": "listPosts"}]})
    S.append({"name": "post shows live issues", "ops": [login, {"op": "create"}, add(by("CPU")), add(by("MOTHERBOARD", 3)), add(by("GPU")), pub("Mismatch maybe"), {"op": "getPost", "idx": 0}]})
    return S


def extras_scenarios(parts):
    by = lambda t, i=0: [p for p in parts if p["partType"] == t][i]["partId"]
    login = {"op": "login", "email": "demo@takumi.test"}
    names = ["Starter G1", "Sprint 5070", "Apex X3D", "Titan 5090", "Studio 270", "Render 9950", "Everyday R5", "Home Office Pro"]
    S = []
    S.append({"name": "prebuilt lists", "ops": [{"op": "listPrebuilts"}, {"op": "listPrebuilts", "filter": {"useCase": "GAMING"}},
                                                 {"op": "listPrebuilts", "filter": {"maxPrice": 1500}},
                                                 {"op": "listPrebuilts", "filter": {"useCase": "GENERAL", "maxPrice": 1000}},
                                                 {"op": "listPrebuilts", "filter": {"useCase": "NOPE"}}]})
    S.append({"name": "prebuilt detail", "ops": [{"op": "getPrebuilt", "name": n} for n in names] + [{"op": "getPrebuilt", "name": None}]})
    S.append({"name": "compare", "ops": [{"op": "comparePrebuilts", "names": ["Starter G1"]}, {"op": "comparePrebuilts", "names": []},
                                         {"op": "comparePrebuilts", "names": ["Starter G1", "Nope"]},
                                         {"op": "comparePrebuilts", "names": ["Apex X3D", "Titan 5090", "Nope"]}]})
    S.append({"name": "prebuilt in the cart", "ops": [{"op": "cartAddPrebuilt", "name": "Sprint 5070"}, {"op": "cartAddPrebuilt", "name": "Sprint 5070"},
                                                       {"op": "cartQty", "idx": 0, "quantity": 1}, {"op": "cartQty", "idx": 0, "quantity": 0}, {"op": "getCart"}]})
    S.append({"name": "prebuilts and parts together", "ops": [{"op": "cartAdd", "partId": by("CPU"), "listingIdx": 0, "quantity": 1},
                                                              {"op": "cartAddPrebuilt", "name": "Everyday R5"}, {"op": "cartAdd", "partId": by("GPU"), "listingIdx": 1, "quantity": 2},
                                                              {"op": "getCart"}, {"op": "cartRemove", "idx": 1}]})
    S.append({"name": "prebuilt only cart has no parts", "ops": [{"op": "cartAddPrebuilt", "name": "Titan 5090"}, {"op": "getCart"}]})
    S.append({"name": "checkout with a prebuilt", "ops": [login, {"op": "cartAddPrebuilt", "name": "Apex X3D"}, {"op": "cartAdd", "partId": by("MONITOR"), "listingIdx": 0, "quantity": 1},
                                                          {"op": "checkout"}, {"op": "redirect", "idx": 0}, {"op": "redirect", "idx": 1}, {"op": "getCart"}]})
    S.append({"name": "checkout prebuilt only as guest", "ops": [{"op": "cartAddPrebuilt", "name": "Studio 270"}, {"op": "checkout"}]})
    qs = ["ryzen", "RTX", "  amd ", "gpu", "graphics", "memory", "g1", "gaming", "x3d", "battle", "shoebox", "user", "zzz", "", "   ", "a", "msi", "case", "wd_black"]
    S.append({"name": "search", "ops": [{"op": "search", "q": q} for q in qs]})
    S.append({"name": "price history", "ops": [{"op": "priceHistory", "partId": by(t, i)} for t in ("CPU", "GPU", "MEMORY", "MONITOR", "FAN") for i in (0, 1)]
              + [{"op": "priceHistory", "partId": "p-nope"}]})
    return S


def account_scenarios(parts):
    cpu = next(p for p in parts if p["partType"] == "CPU")["partId"]
    gpu = next(p for p in parts if p["partType"] == "GPU")["partId"]
    ram = next(p for p in parts if p["partType"] == "MEMORY")["partId"]
    reg = lambda e, pw="longenough1", n="New Person": {"op": "register", "email": e, "password": pw, "displayName": n}
    login = lambda e: {"op": "login", "email": e}
    add = lambda p, i=0, q=None: {"op": "cartAdd", "partId": p, "listingIdx": i, "quantity": q}
    S = []

    S.append({"name": "register validation order", "ops": [
        {"op": "me"}, reg("not-an-email"), reg("a@b.co", "short"), reg("a@b.co", "longenough1", "   "),
        reg("demo@takumi.test"), reg("  New.Person@Example.COM  ", "longenough1", "  Nova  "), {"op": "me"}]})
    S.append({"name": "register keeps guest builds and cart", "ops": [
        {"op": "createBuild", "name": "Mine"}, add(cpu, 0, 2), reg("kept@example.com"), {"op": "listBuilds"}, {"op": "getCart"}]})
    S.append({"name": "login unknown email", "ops": [login("nobody@example.com"), login(""), {"op": "me"}]})
    S.append({"name": "login demo", "ops": [login("demo@takumi.test"), {"op": "me"}, {"op": "logout"}, {"op": "me"}]})
    S.append({"name": "login email is trimmed and case blind", "ops": [login("  DEMO@takumi.test ")]})
    S.append({"name": "guest builds and cart move into the account", "ops": [
        {"op": "createBuild", "name": "Guest rig"}, {"op": "createBuild", "name": "Second"}, add(cpu, 0, 1), add(gpu, 1, 2),
        login("demo@takumi.test"), {"op": "listBuilds"}, {"op": "getCart"}]})
    S.append({"name": "adoption merges into the account's existing cart", "ops": [
        login("demo@takumi.test"), add(ram, 0, 1), {"op": "logout"}, add(cpu, 0, 1), add(ram, 0, 2),
        login("demo@takumi.test"), {"op": "getCart"}]})
    S.append({"name": "guest settings fill blanks on login", "ops": [
        {"op": "updateSettings", "patch": {"experienceLevel": "BEGINNER", "darkMode": True}},
        login("demo@takumi.test"), {"op": "me"}]})
    S.append({"name": "guest settings fill blanks after register", "ops": [
        {"op": "updateSettings", "patch": {"experienceLevel": "BEGINNER", "darkMode": False}}, reg("blank@example.com"), {"op": "me"}]})
    S.append({"name": "profile needs an account", "ops": [
        {"op": "updateProfile", "patch": {"displayName": "X"}}, {"op": "changePassword", "currentPassword": "x", "newPassword": "longenough1"},
        {"op": "deleteAccount"}]})
    S.append({"name": "profile edits", "ops": [
        login("demo@takumi.test"),
        {"op": "updateProfile", "patch": {"displayName": "  Renamed  "}},
        {"op": "updateProfile", "patch": {"bio": "New bio", "avatarUrl": "https://example.com/a.png"}},
        {"op": "updateProfile", "patch": {"avatarUrl": None}},
        {"op": "updateProfile", "patch": {"displayName": "   "}},
        {"op": "updateProfile", "patch": {"email": "bad"}},
        {"op": "updateProfile", "patch": {"email": "auser@takumi.test"}},
        {"op": "updateProfile", "patch": {"email": "  Fresh@Example.com "}},
        {"op": "updateProfile", "patch": {"email": "fresh@example.com"}},
        {"op": "updateProfile", "patch": {}}]})
    S.append({"name": "change password validation", "ops": [
        login("demo@takumi.test"),
        {"op": "changePassword", "currentPassword": "", "newPassword": "longenough1"},
        {"op": "changePassword", "currentPassword": None, "newPassword": "longenough1"},
        {"op": "changePassword", "currentPassword": "x", "newPassword": "short"},
        {"op": "changePassword", "currentPassword": "x", "newPassword": None}]})
    S.append({"name": "settings", "ops": [
        {"op": "updateSettings", "patch": {"textSize": "LARGE"}},
        {"op": "updateSettings", "patch": {"highContrast": True, "reduceMotion": True}},
        {"op": "updateSettings", "patch": {"darkMode": True}},
        {"op": "updateSettings", "patch": {"darkMode": None}},
        {"op": "updateSettings", "patch": {"experienceLevel": "EXPERIENCED"}},
        {"op": "updateSettings", "patch": {"experienceLevel": None}},
        {"op": "updateSettings", "patch": {}}]})
    S.append({"name": "delete account removes everything", "ops": [
        reg("gone@example.com"), {"op": "createBuild", "name": "Doomed"}, add(cpu), {"op": "deleteAccount"}, {"op": "me"},
        {"op": "listBuilds"}, {"op": "getCart"}, login("gone@example.com")]})
    S.append({"name": "logout gives a fresh guest", "ops": [
        login("demo@takumi.test"), {"op": "createBuild", "name": "Demo build"}, {"op": "logout"}, {"op": "listBuilds"}, {"op": "me"}]})
    S.append({"name": "register after logout", "ops": [
        login("demo@takumi.test"), {"op": "logout"}, reg("second@example.com", "longenough1", "Second"), {"op": "me"}]})
    return S


def write_seed(posts, catalog, seed_dir: Path) -> None:
    """showcase-seed.json: the prototype's three sample authors and their published builds, by part UUID."""
    import uuid
    ns = uuid.UUID("7a6b2f0e-5c1d-4b8e-9f3a-2d4c6e8a0b1c")
    uuids = {p["partId"]: p["uuid"] for p in catalog["parts"]}
    authors, out = {}, []
    for p in posts:
        a = p["author"]
        authors[a["userId"]] = {"userId": str(uuid.uuid5(ns, "user:" + a["userId"])), "email": SEED_EMAILS[a["userId"]],
                                "displayName": a["displayName"], "bio": a["bio"]}
        out.append({"author": a["userId"], "title": p["title"], "description": p["description"], "buildName": p["buildName"],
                    "parts": [{"partId": uuids[r["partId"]], "quantity": r["quantity"]} for r in p["parts"]]})
    seed_dir.mkdir(parents=True, exist_ok=True)
    (seed_dir / "showcase-seed.json").write_text(json.dumps({"authors": list(authors.values()),
        "posts": [{**o, "author": authors[o["author"]]["userId"]} for o in out]}, indent=1) + "\n")


async def main(site: Path, out_dir: Path, seed_dir: Path) -> None:
    catalog = json.loads((Path(__file__).resolve().parent.parent / "src/main/resources/catalog.json").read_text())
    async with async_playwright() as p:
        browser = await p.chromium.launch(executable_path="/usr/bin/google-chrome", args=["--no-sandbox"])
        page = await browser.new_page()
        uri = site.resolve().as_uri()

        async def fresh():
            await page.goto(uri)
            await page.evaluate("localStorage.clear()")
            await page.goto(uri)
            await page.wait_for_timeout(150)

        accounts = account_scenarios(catalog["parts"])
        for scn in accounts:
            await fresh()
            scn["results"] = await page.evaluate(ACCOUNT_JS, scn)
        showcase = showcase_scenarios(catalog["parts"])
        for scn in showcase:
            await fresh()
            scn["results"] = await page.evaluate(SHOWCASE_JS, scn)
        extras = extras_scenarios(catalog["parts"])
        for scn in extras:
            await fresh()
            scn["results"] = await page.evaluate(EXTRAS_JS, scn)
        await fresh()
        seed_posts = await page.evaluate(SEED_JS)
        await browser.close()

    out_dir.mkdir(parents=True, exist_ok=True)
    (out_dir / "account-parity.json").write_text(json.dumps({"scenarios": accounts}, indent=1) + "\n")
    (out_dir / "showcase-parity.json").write_text(json.dumps({"scenarios": showcase}, indent=1) + "\n")
    (out_dir / "extras-parity.json").write_text(json.dumps({"scenarios": extras}, indent=1) + "\n")
    write_seed(seed_posts, catalog, seed_dir)
    errors = {}
    for scn in accounts:
        for r in scn["results"]:
            if "error" in r:
                errors[r["error"]["code"]] = errors.get(r["error"]["code"], 0) + 1
    print("account scenarios:", len(accounts), "errors seen:", errors)


if __name__ == "__main__":
    asyncio.run(main(Path(sys.argv[1]), Path(sys.argv[2]), Path(sys.argv[3])))
