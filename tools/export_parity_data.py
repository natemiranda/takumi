"""Export the JavaScript prototype's catalog and behaviour so the Java port can be checked against it.

Usage:
    python3 -I tools/export_parity_data.py <path-to-takumi.html> <test-resources-dir> <main-resources-dir>

Writes catalog.json into <main-resources-dir> (src/main/resources, because the server uses it too) and
the two parity files into <test-resources-dir> (src/test/resources):
    catalog.json         categories, retailers, brands, all parts with specs, all listings and prebuilt PCs.
                         Every row has a stable UUID (uuid5 of its prototype id). The SQL seed and the
                         Java tests both read this file, so they always agree on ids.
    engine-parity.json   500 seeded builds with the JavaScript Engine and Flows results for each.
    service-parity.json  seeded scenarios run through the JavaScript Api (builds, cart, orders), with
                         the result of every step.

Needs Playwright with a Chromium or Chrome install. Re-run it whenever the engine, the catalog or the
Api in the HTML change, then run `mvn test`. A failing parity test means the Java port and the
JavaScript prototype disagree.
"""
import asyncio
import json
import random
import sys
import uuid
from pathlib import Path

from playwright.async_api import async_playwright

NAMESPACE = uuid.UUID("7a6b2f0e-5c1d-4b8e-9f3a-2d4c6e8a0b1c")
ENGINE_BUILDS = 500
BUILD_SCENARIOS = 80
CART_SCENARIOS = 60
STEPS = ["CPU", "MOTHERBOARD", "MEMORY_STORAGE", "GPU", "POWER_COOLING", "CASE", "REVIEW"]


def uid(kind: str, key: str) -> str:
    return str(uuid.uuid5(NAMESPACE, f"{kind}:{key}"))


CATALOG_JS = """
async () => ({
  prebuilts: (await Api.listPrebuilts()).map(b => ({prebuiltId: b.prebuiltId, name: b.name, useCase: b.useCase,
    retailerId: b.retailerId, price: b.price, productUrl: b.productUrl,
    components: b.components.map(c => ({partId: c.part.partId, quantity: c.quantity}))})),
  categories: Catalog.categories.map(c => ({slug: c.slug, name: c.name, partType: c.partType,
    beginnerBlurb: c.beginnerBlurb, slotLabel: c.slotLabel, multi: c.multi})),
  retailers: Catalog.RETAILERS.map(r => ({retailerId: r.retailerId, name: r.name, baseUrl: r.baseUrl, logoUrl: r.logoUrl})),
  parts: Catalog.parts.map(p => ({
    partId: p.partId, partType: p.partType, categorySlug: p.category.slug, name: p.name,
    modelNumber: p.modelNumber, msrp: p.msrp, performanceScore: p.performanceScore,
    brand: p.brand, brandUrl: p.brandUrl, specs: p.specs,
    listings: p.listings.map(l => ({listingId: l.listingId, retailerId: l.retailerId, price: l.price,
      inStock: l.inStock, productUrl: l.productUrl, lastCheckedAt: l.lastCheckedAt}))
  }))
})
"""

ENGINE_JS = """
(count) => {
  // mulberry32: small seeded PRNG so the exported builds are the same on every run.
  let seed = 20261116;
  const rnd = () => {
    seed |= 0; seed = seed + 0x6D2B79F5 | 0;
    let t = Math.imul(seed ^ seed >>> 15, 1 | seed);
    t = t + Math.imul(t ^ t >>> 7, 61 | t) ^ t;
    return ((t ^ t >>> 14) >>> 0) / 4294967296;
  };
  const pick = list => list[Math.floor(rnd() * list.length)];
  const byType = {};
  for (const p of Catalog.parts) (byType[p.partType] = byType[p.partType] || []).push(p);
  const ref = r => r ? {partId: r.partId, name: r.name, categorySlug: r.categorySlug, slotLabel: r.slotLabel} : null;
  const builds = [];
  for (let i = 0; i < count; i++) {
    const chosen = [];
    const maybe = (type, prob = 0.85) => (rnd() < prob && byType[type]) ? pick(byType[type]) : null;
    const cpu = maybe('CPU');
    // Bias toward compatible picks so the rules see both passing and failing builds.
    let mb = null;
    if (rnd() < 0.85) {
      const same = cpu ? byType.MOTHERBOARD.filter(m => m.specs.socket === cpu.specs.socket) : [];
      mb = (cpu && same.length && rnd() < 0.7) ? pick(same) : pick(byType.MOTHERBOARD);
    }
    let ram = null;
    if (rnd() < 0.85) {
      const same = mb ? byType.MEMORY.filter(m => m.specs.memoryType === mb.specs.memoryType) : [];
      ram = (mb && same.length && rnd() < 0.7) ? pick(same) : pick(byType.MEMORY);
    }
    let cooler = null;
    if (rnd() < 0.8) {
      const sock = cpu ? cpu.specs.socket : (mb ? mb.specs.socket : null);
      const fits = sock ? byType.COOLER.filter(c => c.specs.sockets.includes(sock)) : [];
      cooler = (fits.length && rnd() < 0.7) ? pick(fits) : pick(byType.COOLER);
    }
    for (const p of [cpu, mb, ram, cooler, maybe('GPU'), maybe('POWER_SUPPLY'), maybe('CASE'), maybe('STORAGE', 0.7)]) if (p) chosen.push(p);
    if (rnd() < 0.3 && byType.FAN) chosen.push(pick(byType.FAN));
    if (rnd() < 0.2 && byType.MONITOR) chosen.push(pick(byType.MONITOR));
    const issues = Engine.validate(chosen).map(x => ({
      type: x.type, severity: x.severity, part: ref(x.part),
      conflictingPart: ref(x.conflictingPart), message: x.message
    }));
    const missing = {};
    for (const s of Flows.STEPS) missing[s.step] = Flows.missing(s, chosen);
    builds.push({
      partIds: chosen.map(p => p.partId), issues,
      tier: Engine.rateTier(chosen), hasBottleneck: Engine.detectBottleneck(chosen),
      flow: {firstIncomplete: Flows.firstIncomplete(chosen), missing}
    });
  }
  return builds;
}
"""

# Runs one scenario through the real Api. Objects are referred to by position (build part 0, cart item 1)
# because the prototype generates its own ids. A step whose target does not exist is skipped.
SCENARIO_JS = """
async (scn) => {
  const sumIssue = i => ({type: i.type, severity: i.severity,
    partId: i.part ? i.part.partId : null, conflictingPartId: i.conflictingPart ? i.conflictingPart.partId : null,
    message: i.message,
    suggestion: i.suggestion ? {kind: i.suggestion.kind, listingId: i.suggestion.listingId || null,
      partId: i.suggestion.partId || null, buildPartId: i.suggestion.buildPartId || null, label: i.suggestion.label} : null});
  const build = d => ({name: d.name, status: d.status, mode: d.mode, currentStep: d.currentStep,
    totalPrice: d.totalPrice, tier: d.tier, hasBottleneck: d.hasBottleneck,
    parts: d.parts.map(r => ({partId: r.part.partId, listingId: r.listing.listingId, quantity: r.quantity,
      slotLabel: r.slotLabel, lineTotal: r.lineTotal})),
    issues: d.issues.map(sumIssue),
    flow: {canAdvance: d.flow.canAdvance, blockedReason: d.flow.blockedReason, nextStep: d.flow.nextStep,
      requiredNow: d.flow.requiredNow, availableCategories: d.flow.availableCategories,
      steps: d.flow.steps.map(s => ({step: s.step, complete: s.complete, reachable: s.reachable}))}});
  const cart = d => ({itemCount: d.itemCount, subtotal: d.subtotal,
    items: d.items.map(i => ({listingId: i.listing.listingId, partId: i.part.partId, quantity: i.quantity,
      unitPrice: i.unitPrice, lineTotal: i.lineTotal, retailerName: i.retailerName})),
    issues: d.analysis.issues.map(sumIssue), tier: d.analysis.tier, hasBottleneck: d.analysis.hasBottleneck,
    hasParts: d.analysis.hasParts});
  const order = o => ({status: o.status, total: o.total,
    items: o.items.map(i => ({listingId: i.listingId, name: i.name, unitPrice: i.unitPrice, quantity: i.quantity,
      lineTotal: i.lineTotal, retailerName: i.retailerName, retailerUrl: i.retailerUrl, redirected: !!i.redirectedAt}))});

  if (scn.signedIn) await Api.login({email: 'demo@takumi.test'});
  const cur = {build: null, buildId: null, cart: null, order: null};
  const results = [];
  for (const s of scn.ops) {
    const r = {op: s.op};
    try {
      switch (s.op) {
        case 'create': cur.build = await Api.createBuild(s.mode ? {mode: s.mode} : {}); cur.buildId = cur.build.buildId; r.build = build(cur.build); break;
        case 'add': {
          const part = Catalog.byId[s.partId];
          const l = s.listingIdx == null ? undefined : part.listings[s.listingIdx].listingId;
          cur.build = await Api.addBuildPart(cur.buildId, {partId: s.partId, listingId: l, quantity: s.quantity});
          r.build = build(cur.build); break; }
        case 'setListing': {
          const row = cur.build && cur.build.parts[s.idx]; if (!row) { r.skipped = true; break; }
          cur.build = await Api.setBuildPartListing(cur.buildId, row.buildPartId, row.part.listings[s.listingIdx].listingId);
          r.build = build(cur.build); break; }
        case 'remove': {
          const row = cur.build && cur.build.parts[s.idx]; if (!row) { r.skipped = true; break; }
          cur.build = await Api.removeBuildPart(cur.buildId, row.buildPartId); r.build = build(cur.build); break; }
        case 'step': cur.build = await Api.setBuildStep(cur.buildId, s.step); r.build = build(cur.build); break;
        case 'rename': cur.build = await Api.updateBuild(cur.buildId, {name: s.name}); r.build = build(cur.build); break;
        case 'mode': cur.build = await Api.updateBuild(cur.buildId, {mode: s.mode}); r.build = build(cur.build); break;
        case 'save': cur.build = await Api.saveBuild(cur.buildId); r.build = build(cur.build); break;
        case 'delete': await Api.deleteBuild(cur.buildId); r.deleted = true; break;
        case 'options': {
          const o = await Api.getBuildOptions(cur.buildId, s.slug);
          r.options = {hiddenCount: o.hiddenCount, options: o.options.map(x => ({partId: x.part.partId, selected: x.selected,
            conflicts: x.conflicts.map(sumIssue)}))}; break; }
        case 'cheaper': {
          const row = cur.build && cur.build.parts[s.idx]; if (!row) { r.skipped = true; break; }
          r.partIds = (await Api.suggestCheaper(cur.buildId, row.part.partId)).map(p => p.partId); break; }
        case 'cartAddBuild': cur.cart = await Api.addCartBuild(cur.buildId); r.cart = cart(cur.cart); break;
        case 'cartAdd': {
          const part = Catalog.byId[s.partId];
          cur.cart = await Api.addCartListing({listingId: part.listings[s.listingIdx].listingId, quantity: s.quantity});
          r.cart = cart(cur.cart); break; }
        case 'cartQty': {
          const it = cur.cart && cur.cart.items[s.idx]; if (!it) { r.skipped = true; break; }
          cur.cart = await Api.setCartQuantity(it.cartItemId, s.quantity); r.cart = cart(cur.cart); break; }
        case 'cartRemove': {
          const it = cur.cart && cur.cart.items[s.idx]; if (!it) { r.skipped = true; break; }
          cur.cart = await Api.removeCartItem(it.cartItemId); r.cart = cart(cur.cart); break; }
        case 'cartGet': cur.cart = await Api.getCart(); r.cart = cart(cur.cart); break;
        case 'checkout': cur.order = await Api.checkout(); r.order = order(cur.order); break;
        case 'redirect': {
          const it = cur.order && cur.order.items[s.idx]; if (!it) { r.skipped = true; break; }
          cur.order = await Api.markItemRedirected(cur.order.orderId, it.orderItemId); r.order = order(cur.order); break; }
        case 'orderStatus': {
          if (!cur.order) { r.skipped = true; break; }
          cur.order = await Api.setOrderStatus(cur.order.orderId, s.status); r.order = order(cur.order); break; }
        case 'listOrders': r.orders = (await Api.listOrders()).map(order); break;
        case 'listBuilds': r.builds = (await Api.listBuilds()).map(b => ({name: b.name, status: b.status, partCount: b.partCount,
          totalPrice: b.totalPrice, tier: b.tier, hasBottleneck: b.hasBottleneck, blocking: b.blocking, mode: b.mode})); break;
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


def make_scenarios(parts, rng):
    """Seeded random scenarios. They lean on valid moves but include wrong ones (locked steps, guests saving)."""
    by_type = {}
    for p in parts:
        by_type.setdefault(p["partType"], []).append(p)
    type_order = ["CPU", "MOTHERBOARD", "MEMORY", "STORAGE", "GPU", "POWER_SUPPLY", "COOLER", "CASE", "FAN", "MONITOR"]
    slugs = {"CPU": "cpu", "GPU": "gpu", "MOTHERBOARD": "motherboard", "MEMORY": "ram", "STORAGE": "storage",
             "POWER_SUPPLY": "psu", "CASE": "case", "COOLER": "cooler", "FAN": "fans", "MONITOR": "monitor"}

    def add_op(compatible_with=None):
        t = rng.choice(type_order)
        pool = by_type[t]
        if compatible_with and t == "MOTHERBOARD" and rng.random() < 0.7:
            pool = [p for p in pool if p["specs"]["socket"] == compatible_with] or pool
        p = rng.choice(pool)
        return {"op": "add", "partId": p["partId"], "listingIdx": rng.choice([None, 0, 1, 2]),
                "quantity": rng.choice([None, None, 1, 2])}

    scenarios = []
    for n in range(BUILD_SCENARIOS + CART_SCENARIOS):
        cart_heavy = n >= BUILD_SCENARIOS
        ops = [{"op": "create", "mode": rng.choice([None, "GUIDED", "FREE"])}]
        cpu = rng.choice(by_type["CPU"])
        ops.append({"op": "add", "partId": cpu["partId"], "listingIdx": None, "quantity": None})
        for _ in range(rng.randint(6, 12)):
            r = rng.random()
            if r < 0.50:
                ops.append(add_op(cpu["specs"]["socket"]))
            elif r < 0.58:
                ops.append({"op": "setListing", "idx": rng.randint(0, 6), "listingIdx": rng.randint(0, 2)})
            elif r < 0.66:
                ops.append({"op": "remove", "idx": rng.randint(0, 6)})
            elif r < 0.76:
                ops.append({"op": "step", "step": rng.choice(STEPS)})
            elif r < 0.79:
                ops.append({"op": "rename", "name": rng.choice(["  My rig ", "", "Work PC"])})
            elif r < 0.83:
                ops.append({"op": "mode", "mode": rng.choice(["GUIDED", "FREE"])})
            elif r < 0.87:
                ops.append({"op": "save"})
            elif r < 0.93:
                ops.append({"op": "options", "slug": slugs[rng.choice(type_order)]})
            else:
                ops.append({"op": "cheaper", "idx": rng.randint(0, 6)})
        ops.append({"op": "listBuilds"})
        if cart_heavy:
            if rng.random() < 0.8:
                ops.append({"op": "cartAddBuild"})
            for _ in range(rng.randint(1, 4)):
                p = rng.choice(parts)
                ops.append({"op": "cartAdd", "partId": p["partId"], "listingIdx": rng.randint(0, 2),
                            "quantity": rng.choice([None, 1, 2, 3])})
            for _ in range(rng.randint(0, 3)):
                r = rng.random()
                if r < 0.45:
                    ops.append({"op": "cartQty", "idx": rng.randint(0, 5), "quantity": rng.choice([0, 1, 2, 5])})
                elif r < 0.8:
                    ops.append({"op": "cartRemove", "idx": rng.randint(0, 5)})
                else:
                    ops.append({"op": "cartGet"})
            ops.append({"op": "checkout"})
            for _ in range(rng.randint(0, 4)):
                r = rng.random()
                if r < 0.7:
                    ops.append({"op": "redirect", "idx": rng.randint(0, 5)})
                else:
                    ops.append({"op": "orderStatus", "status": rng.choice(["COMPLETED", "CANCELLED", "PLACED"])})
            ops.append({"op": "listOrders"})
            ops.append({"op": "cartGet"})
        if rng.random() < 0.1:
            ops.append({"op": "delete"})
            ops.append({"op": "add", "partId": cpu["partId"], "listingIdx": None, "quantity": None})
        scenarios.append({"signedIn": rng.random() < (0.8 if cart_heavy else 0.35), "ops": ops})
    return scenarios


def with_uuids(catalog):
    for c in catalog["categories"]:
        c["uuid"] = uid("category", c["slug"])
    for r in catalog["retailers"]:
        r["uuid"] = uid("retailer", r["retailerId"])
    brands = {}
    for p in catalog["parts"]:
        p["uuid"] = uid("part", p["partId"])
        p["categoryUuid"] = uid("category", p["categorySlug"])
        p["brandUuid"] = brands.setdefault(p["brand"], uid("brand", p["brand"]))
        for l in p["listings"]:
            l["uuid"] = uid("listing", l["listingId"])
            l["partUuid"] = p["uuid"]
            l["retailerUuid"] = uid("retailer", l["retailerId"])
    for b in catalog["prebuilts"]:
        b["uuid"] = uid("prebuilt", b["prebuiltId"])
        b["retailerUuid"] = uid("retailer", b["retailerId"])
        for c in b["components"]:
            c["partUuid"] = uid("part", c["partId"])
    catalog["brands"] = sorted(
        ({"name": n, "uuid": u,
          "websiteUrl": next(p["brandUrl"] for p in catalog["parts"] if p["brand"] == n)} for n, u in brands.items()),
        key=lambda b: b["name"])
    return catalog


async def main(site: Path, out_dir: Path, catalog_dir: Path) -> None:
    async with async_playwright() as p:
        browser = await p.chromium.launch(executable_path="/usr/bin/google-chrome", args=["--no-sandbox"])
        page = await browser.new_page()
        uri = site.resolve().as_uri()
        await page.goto(uri)
        await page.wait_for_timeout(800)
        catalog = with_uuids(await page.evaluate(CATALOG_JS))
        builds = await page.evaluate(ENGINE_JS, ENGINE_BUILDS)

        rng = random.Random(20261116)
        scenarios = make_scenarios(catalog["parts"], rng)
        for scn in scenarios:
            await page.goto(uri)
            await page.evaluate("localStorage.clear()")
            await page.goto(uri)
            await page.wait_for_timeout(150)
            scn["results"] = await page.evaluate(SCENARIO_JS, scn)
        await browser.close()

    out_dir.mkdir(parents=True, exist_ok=True)
    catalog_dir.mkdir(parents=True, exist_ok=True)
    (catalog_dir / "catalog.json").write_text(json.dumps(catalog, indent=1) + "\n")
    (out_dir / "engine-parity.json").write_text(json.dumps({"builds": builds}, indent=1) + "\n")
    (out_dir / "service-parity.json").write_text(json.dumps({"scenarios": scenarios}) + "\n")

    kinds, errors, ops = {}, {}, {}
    for b in builds:
        for i in b["issues"]:
            kinds[i["type"] + ":" + i["severity"]] = kinds.get(i["type"] + ":" + i["severity"], 0) + 1
    for scn in scenarios:
        for r in scn["results"]:
            ops[r["op"]] = ops.get(r["op"], 0) + 1
            if "error" in r:
                errors[r["error"]["code"]] = errors.get(r["error"]["code"], 0) + 1
    print(f"parts: {len(catalog['parts'])}, listings: {sum(len(p['listings']) for p in catalog['parts'])}, "
          f"brands: {len(catalog['brands'])}, engine builds: {len(builds)}, scenarios: {len(scenarios)}")
    print("engine issue coverage:", json.dumps(kinds, sort_keys=True))
    print("scenario ops:", json.dumps(ops, sort_keys=True))
    print("scenario errors:", json.dumps(errors, sort_keys=True))


if __name__ == "__main__":
    if len(sys.argv) != 4:
        sys.exit(__doc__)
    asyncio.run(main(Path(sys.argv[1]), Path(sys.argv[2]), Path(sys.argv[3])))
