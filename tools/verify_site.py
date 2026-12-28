#!/usr/bin/env python3
"""Runs one long scenario through the page's Api twice and compares the results.

  1. the original prototype page (its mock Api, opened from disk), and
  2. site/index.html served by the running Java server (its fetch Api).

Ids and timestamps are masked, lists whose order is not defined are sorted, and everything else must match:
every field the screens read, every error code and message. Then it clicks through the real screens of the
server-backed page and fails on any script error or console error.

Usage (server already running, serving site/):
    python3 tools/verify_site.py "path/to/takumi (15).html" http://localhost:8099/
"""
import asyncio
import json
import re
import sys
from pathlib import Path

from playwright.async_api import async_playwright

PROTOTYPE, SERVER = sys.argv[1], sys.argv[2]

SCENARIO = r"""
async () => {
  const out = {};
  try {
  const rec = async (k, f) => { try { out[k] = await f(); } catch (e) { out[k] = {ERR:[e.status, e.code, e.message]}; } return out[k]; };
  const pickFor = (o) => o.options.map(x => x.part).filter(p => !o.options.find(x => x.part.partId === p.partId).conflicts.some(i => i.severity === 'BLOCKING'))
                      .sort((a, b) => a.name.localeCompare(b.name))[0];

  await rec('me0', () => Api.me());
  await rec('cats', () => Api.listCategories());
  const cpus = await rec('cpuParts', () => Api.listParts('cpu'));
  await rec('badCat', () => Api.listParts('nope'));
  await rec('part', () => Api.getPart(cpus.parts[0].partId));
  await rec('history', () => Api.getPriceHistory(cpus.parts[0].partId));

  let b = await rec('create', () => Api.createBuild({mode:'GUIDED'}));
  await rec('lockedStep', () => Api.setBuildStep(b.buildId, 'GPU'));
  const slugs = ['cpu','motherboard','ram','storage','gpu','psu','cooler','case'];
  for (const s of slugs) {
    const o = await rec('opts-' + s, () => Api.getBuildOptions(b.buildId, s));
    if (o.ERR) continue;
    const p = pickFor(o);
    b = await rec('add-' + s, () => Api.addBuildPart(b.buildId, {partId:p.partId, quantity:1}));
    if (b.flow && b.flow.nextStep && b.flow.canAdvance) b = await rec('step-' + s, () => Api.setBuildStep(b.buildId, b.flow.nextStep));
  }
  b = await rec('rename', () => Api.updateBuild(b.buildId, {name:'  Test rig  '}));
  const first = b.parts[0];
  await rec('cheaper', () => Api.suggestCheaper(b.buildId, first.part.partId));
  const alt = first.part.listings.find(l => l.listingId !== first.listing.listingId);
  b = await rec('switchListing', () => Api.setBuildPartListing(b.buildId, first.buildPartId, alt.listingId));
  await rec('badListing', () => Api.setBuildPartListing(b.buildId, first.buildPartId, '00000000-0000-4000-8000-000000000000'));
  b = await rec('freeMode', () => Api.updateBuild(b.buildId, {mode:'FREE'}));
  const fans = await rec('fanOpts', () => Api.getBuildOptions(b.buildId, 'fans'));
  const fan = fans.options.map(x => x.part).sort((x, y) => x.name.localeCompare(y.name))[0];
  b = await rec('addFan', () => Api.addBuildPart(b.buildId, {partId:fan.partId, quantity:2}));
  b = await rec('addFanAgain', () => Api.addBuildPart(b.buildId, {partId:fan.partId, quantity:1}));
  const fanRow = b.parts.find(r => r.part.partId === fan.partId);
  b = await rec('removeFan', () => Api.removeBuildPart(b.buildId, fanRow.buildPartId));
  await rec('listBuilds', () => Api.listBuilds());
  await rec('guestSave', () => Api.saveBuild(b.buildId));
  await rec('guestCheckout', () => Api.checkout());
  await rec('guestOrders', () => Api.listOrders());

  await rec('cart0', () => Api.getCart());
  await rec('cartBuild', () => Api.addCartBuild(b.buildId));
  await rec('cartListing', () => Api.addCartListing({listingId:fan.listings[0].listingId, quantity:3}));
  const prebuilts = await rec('prebuilts', () => Api.listPrebuilts());
  await rec('prebuiltsGaming', () => Api.listPrebuilts({useCase:'GAMING', maxPrice:2500}));
  const pb = prebuilts.slice().sort((x, y) => x.name.localeCompare(y.name));
  await rec('prebuilt', () => Api.getPrebuilt(pb[0].prebuiltId));
  await rec('compare', () => Api.comparePrebuilts([pb[0].prebuiltId, pb[1].prebuiltId]));
  await rec('compareOne', () => Api.comparePrebuilts([pb[0].prebuiltId]));
  let cart = await rec('cartPrebuilt', () => Api.addCartPrebuilt(pb[0].prebuiltId));
  const line = cart.items.find(i => i.kind === 'PART');
  await rec('qty', () => Api.setCartQuantity(line.cartItemId, 2));
  await rec('qty0', () => Api.setCartQuantity(cart.items[cart.items.length - 1].cartItemId, 0));

  await rec('badLogin', () => Api.login({email:'nobody@x.test', password:'whatever1'}));
  await rec('weakRegister', () => Api.register({email:'new@x.test', password:'short', displayName:'N'}));
  await rec('register', () => Api.register({email:'tester@x.test', password:'longenough1', displayName:'  Tester '}));
  await rec('dupRegister', () => Api.register({email:'tester@x.test', password:'longenough1', displayName:'Again'}));
  await rec('cartAfterRegister', () => Api.getCart());
  await rec('saveBuild', () => Api.saveBuild(b.buildId));
  await rec('checkout', () => Api.checkout());
  const orders = await rec('orders', () => Api.listOrders());
  const o = orders[0];
  await rec('order', () => Api.getOrder(o.orderId));
  let o2 = null;
  for (const it of o.items) o2 = await rec('redirect-' + it.name, () => Api.markItemRedirected(o.orderId, it.orderItemId));
  await rec('complete', () => Api.setOrderStatus(o.orderId, 'COMPLETED'));
  await rec('badStatus', () => Api.setOrderStatus(o.orderId, 'PLACED'));

  await rec('publish', () => Api.publishBuild(b.buildId, {title:'My Test Rig', description:'  nice  ', photos:[{photoId:'ph-1', url:'data:image/png;base64,AAAA', sortOrder:0}]}));
  await rec('publishTwice', () => Api.publishBuild(b.buildId, {title:'Again', description:'', photos:[]}));
  const empty = await rec('emptyBuild', () => Api.createBuild({}));
  await rec('publishEmpty', () => Api.publishBuild(empty.buildId, {title:'x', description:'', photos:[]}));
  const posts = await rec('posts', () => Api.listPosts());
  const mine = posts.find(p => p.title === 'My Test Rig');
  await rec('post', () => Api.getPost(mine.postId));
  await rec('copyPost', () => Api.copyPostToCart(posts.find(p => p.title === 'Edit Bay').postId));
  await rec('search', () => Api.search('ryzen'));
  await rec('searchEmpty', () => Api.search('  '));
  await rec('searchBrand', () => Api.search('corsair'));

  await rec('settings', () => Api.updateSettings({darkMode:true, textSize:'LARGE'}));
  await rec('profile', () => Api.updateProfile({displayName:'Tester Two', bio:'hello'}));
  await rec('badEmail', () => Api.updateProfile({email:'nope'}));
  await rec('weakPassword', () => Api.changePassword({currentPassword:'longenough1', newPassword:'short'}));
  await rec('password', () => Api.changePassword({currentPassword:'longenough1', newPassword:'anotherlong1'}));
  await rec('deleteBuild', () => Api.deleteBuild(empty.buildId));
  await rec('logout', () => Api.logout());
  await rec('demoLogin', () => Api.login({email:'demo@takumi.test', password:'takumi-demo'}));
  await rec('logout2', () => Api.logout());
  await rec('testerLogin', () => Api.login({email:'tester@x.test', password:'anotherlong1'}));
  await rec('deleteAccount', () => Api.deleteAccount());
  } catch (e) { out.__crash = String(e.stack).slice(0, 500); }
  return out;
}
"""

ID_KEYS = re.compile(r"(Id|Ids)$")
TS_KEYS = {"updatedAt", "createdAt", "placedAt", "recordedAt", "redirectedAt", "lastCheckedAt"}
UNSTABLE = {"history"}     # price history numbers are a generated series on both sides


def mask(value, key=None):
    if isinstance(value, dict):
        # summary and howItWorks are new fields that only the database-backed prebuilts have
        return {k: mask(v, k) for k, v in value.items() if k not in ("summary", "howItWorks")}
    if isinstance(value, list):
        items = [mask(v, key) for v in value]
        return items
    if value is not None and key:
        if ID_KEYS.search(key) or key == "id":
            return "<id>"
        if key in TS_KEYS:
            return "<ts>"
    return value


def canon(name, value):
    """Sort lists whose order the two back ends define differently."""
    v = mask(value)
    if name in ("cpuParts",):
        v["parts"] = sorted(v["parts"], key=lambda p: p["name"])
    if name in ("prebuilts", "prebuiltsGaming"):
        v = sorted(v, key=lambda p: p["name"])
    if name == "search" or name == "searchBrand":
        v["parts"] = sorted(v["parts"], key=lambda p: p["name"])
        v["brands"] = sorted(v["brands"])
        v["prebuilts"] = sorted(v["prebuilts"], key=lambda p: p["name"])
    if name.startswith("opts-") and isinstance(v, dict) and "options" in v:
        v["options"] = sorted(v["options"], key=lambda o: o["part"]["name"])
    if name == "fanOpts":
        v["options"] = sorted(v["options"], key=lambda o: o["part"]["name"])
    if name == "posts":
        v = sorted(v, key=lambda p: p["title"])
    return v


# Fields the server adds that the prototype never had. history.recorded tells the page whether the chart
# shows prices the sync job recorded (added with live pricing, after the final presentation).
SERVER_ONLY = {"history.recorded"}


def diff(a, b, path, out):
    if len(out) >= 40:
        return
    if type(a) != type(b) and not (isinstance(a, (int, float)) and isinstance(b, (int, float))):
        out.append(f"{path}: prototype {json.dumps(a)[:90]} vs server {json.dumps(b)[:90]}")
    elif isinstance(a, dict):
        for k in sorted(set(a) | set(b)):
            if k not in a and f"{path}.{k}" in SERVER_ONLY:
                continue
            if k not in a:
                out.append(f"{path}.{k}: only on the server ({json.dumps(b[k])[:70]})")
            elif k not in b:
                out.append(f"{path}.{k}: only in the prototype ({json.dumps(a[k])[:70]})")
            else:
                diff(a[k], b[k], f"{path}.{k}", out)
    elif isinstance(a, list):
        if len(a) != len(b):
            out.append(f"{path}: {len(a)} items in the prototype, {len(b)} on the server")
        for i, (x, y) in enumerate(zip(a, b)):
            diff(x, y, f"{path}[{i}]", out)
    elif isinstance(a, (int, float)) and isinstance(b, (int, float)):
        if abs(a - b) > 0.005:
            out.append(f"{path}: prototype {a} vs server {b}")
    elif a != b:
        out.append(f"{path}: prototype {json.dumps(a)[:90]} vs server {json.dumps(b)[:90]}")


async def new_page(browser, url, problems):
    ctx = await browser.new_context(viewport={"width": 1280, "height": 900})
    await ctx.route(re.compile(r"https://fonts\.(googleapis|gstatic)\.com/.*"), lambda r: r.abort())
    page = await ctx.new_page()
    page.on("pageerror", lambda e: problems.append(f"page error: {e}"))
    page.on("console", lambda m: problems.append(f"console {m.type}: {m.text}") if m.type == "error" and "ERR_FAILED" not in m.text and "status of 4" not in m.text else None)
    page.on("response", lambda r: problems.append(f"HTTP {r.status} {r.url}") if r.status >= 400 and "/api/" not in r.url and "favicon" not in r.url else None)
    await page.goto(url)
    await page.wait_for_function("typeof Api !== 'undefined'", timeout=20000)
    await page.wait_for_timeout(1500)
    return ctx, page


HEADLINES = {"Every build starts with the right parts.", "Every great rig begins with the right parts.", "The right parts make the build.",
             "Great builds start with great parts.", "Your next build starts here.", "Parts you trust. Builds that last.", "Start smart. Build strong.",
             "Better parts, better builds.", "From parts to power, we've got you covered.", "Build it right, the first time."}

SETUP = r"""
async () => {
  const by = (x, y) => x.name.localeCompare(y.name);
  await Api.login({email:'demo@takumi.test', password:'takumi-demo'});
  const cpu = (await Api.listParts('cpu')).parts.slice().sort(by)[0];
  let b = await Api.createBuild({mode:'FREE'});
  b = await Api.addBuildPart(b.buildId, {partId:cpu.partId, quantity:1});
  b = await Api.updateBuild(b.buildId, {name:'UI Test Build'});
  await Api.saveBuild(b.buildId);
  const pbs = (await Api.listPrebuilts()).slice().sort(by);
  await Api.addCartBuild(b.buildId);
  await Api.addCartPrebuilt(pbs[0].prebuiltId);
  const order = await Api.checkout();
  await Api.addCartPrebuilt(pbs[1].prebuiltId);
  await Api.addCartBuild(b.buildId);
  const post = (await Api.listPosts()).find(p => p.title === 'Edit Bay');
  return {build:b.buildId, order:order.orderId, post:post.postId, prebuilt:pbs[0].prebuiltId, part:cpu.partId};
}
"""


_DESC = json.loads((Path(__file__).parent / "descriptions.json").read_text(encoding="utf-8"))
ADDED_TEXT = {"View details", "How the parts work together", "What it is", "Every component in this system.",
              "Built into the processor, so no separate graphics card is needed."}
PART_TEXT = set(_DESC["parts"].values()) | {"Built into the processor, so no separate graphics card is needed."}
for _t in _DESC["prebuilts"].values():
    ADDED_TEXT |= {_t["summary"], _t["summary"].split(". ")[0] + ".", _t["howItWorks"]}


async def screen_texts(page):
    ids = await page.evaluate(SETUP)
    base = page.url.split("#")[0]
    routes = ["#/", "#/categories", "#/c/cpu", "#/c/fans", f"#/part/{ids['part']}", "#/search?q=ryzen", "#/prebuilts", f"#/prebuilts/{ids['prebuilt']}",
              "#/showcase", f"#/showcase/{ids['post']}", "#/saved", f"#/build/{ids['build']}", f"#/build/{ids['build']}/review", f"#/build/{ids['build']}/publish",
              "#/cart", "#/orders", f"#/orders/{ids['order']}", "#/profile", "#/help", "#/login"]
    texts = {}
    for route in routes:
        await page.goto(base + route)
        await page.wait_for_timeout(900)
        raw = await page.evaluate("() => document.body.innerText")
        key = route
        for v in ids.values():
            key = key.replace(v, "<id>")
        lines = [re.sub(r"\d+ (min|hr|hrs|h|d) ago", "<ago>", l.strip()) for l in raw.split("\n") if l.strip()]
        lines = [l.replace("Demo account: demo@takumi.test, password takumi-demo.", "Prototype: passwords aren't checked or stored. Try demo@takumi.test.") for l in lines]  # the one deliberate text change
        if key.startswith("#/part/"):   # the price chart is a generated series on both sides, with different numbers
            lines = [l for l in lines if not re.fullmatch(r"\$[\d,]+", l) and not l.startswith("Low $")]
        if key.startswith("#/prebuilts"):   # text the prototype's prebuilt screens do not have (it comes from the database)
            lines = [l for l in lines if l not in ADDED_TEXT]
            lines = [re.sub(r"\t+", "\t", re.sub("|".join(re.escape(t) for t in sorted(PART_TEXT, key=len, reverse=True)), "", l).replace("\tWHAT IT IS", "")).strip("\t ") for l in lines]
            lines = [l for l in lines if l]
        texts[key] = sorted(l for l in lines if l not in HEADLINES)
    return texts


async def main():
    async with async_playwright() as p:
        browser = await p.chromium.launch(executable_path="/usr/bin/google-chrome", args=["--no-sandbox"])
        problems = []
        ctx1, page1 = await new_page(browser, Path(PROTOTYPE).resolve().as_uri(), [])
        mock = await page1.evaluate(SCENARIO)
        await ctx1.close()
        ctx2, page2 = await new_page(browser, SERVER, problems)
        real = await page2.evaluate(SCENARIO)

        failures = 0
        for side, res in (('prototype', mock), ('server', real)):
            if '__crash' in res:
                print(f'SCENARIO CRASHED on {side} after {len(res) - 1} calls: ' + res['__crash'])
                failures += 1
        for name in mock:
            if name not in real:
                print(f"MISSING on server: {name}")
                failures += 1
                continue
            if name in UNSTABLE:
                a, b = mask(mock[name]), mask(real[name])
                a["points"], b["points"] = len(a["points"]), len(b["points"])
                a["current"] = b["current"] = a["low"] = b["low"] = a["high"] = b["high"] = 0
            else:
                a, b = canon(name, mock[name]), canon(name, real[name])
            out = []
            diff(a, b, name, out)
            if out:
                failures += 1
                print(f"DIFFERENT {name}")
                for line in out[:8]:
                    print("    " + line)
        print(f"scenario: {len(mock)} calls compared, {failures} differ")

        # The same screens on both pages, with the same data behind them, compared line by line.
        ctx3, page3 = await new_page(browser, Path(PROTOTYPE).resolve().as_uri(), [])
        mock_screens = await screen_texts(page3)
        await ctx3.close()
        real_screens = await screen_texts(page2)
        for route in mock_screens:
            a, b = mock_screens[route], real_screens.get(route)
            only_mock = [l for l in a if l not in (b or [])]
            only_real = [l for l in (b or []) if l not in a]
            status = "same" if not only_mock and not only_real and len(a) == len(b) else "DIFFERENT"
            print(f"screen {route}: {len(a)} lines, {status}")
            if status != "same":
                failures += 1
                for l in only_mock[:4]:
                    print("    prototype only: " + l[:100])
                for l in only_real[:4]:
                    print("    server only:    " + l[:100])
        for line in problems[:15]:
            print("PROBLEM " + line)
        failures += len(problems)
        await browser.close()
        print("site verification " + ("FAILED" if failures else "passed"))
        sys.exit(1 if failures else 0)


asyncio.run(main())
