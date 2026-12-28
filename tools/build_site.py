#!/usr/bin/env python3
"""Builds site/index.html from the prototype by swapping its mock Api for tools/api_fetch_block.js.

Usage: python3 tools/build_site.py "path/to/takumi (15).html" site/index.html
Rerun it whenever the prototype's screens change. The Api block is replaced from the line that starts the
API section to the end of the `const Api = (() => { ... })();` block.
"""
import sys

src, out = sys.argv[1], sys.argv[2]
lines = open(src, encoding="utf-8").read().split("\n")
start = next(i for i, l in enumerate(lines) if l.startswith("  /* ----- API surface."))
open_i = next(i for i in range(start, len(lines)) if lines[i].startswith("  const Api = (() => {"))
end = next(i for i in range(open_i, len(lines)) if lines[i] == "  })();")
block = open(__file__.rsplit("/", 1)[0] + "/api_fetch_block.js", encoding="utf-8").read().rstrip("\n").split("\n")
result = lines[:start] + block + lines[end + 1:]
text = "\n".join(result)
# Text that is only true of the mock back end. The server checks passwords.
OLD = "Prototype: passwords aren't checked or stored. Try demo@takumi.test."
NEW = "Demo account: demo@takumi.test, password takumi-demo."
assert text.count(OLD) == 1
text = text.replace(OLD, NEW)
# Screen changes that show the database's text on the prebuilt pages. Each target must match exactly once.
PATCHES = [
    ('<h3><a href="#/prebuilts/${p.prebuiltId}">${esc(p.name)}</a></h3>\n      <ul class="part-specs">',
     '<h3><a href="#/prebuilts/${p.prebuiltId}">${esc(p.name)}</a></h3>\n      <p class="part-blurb">${esc(p.summary.split(". ")[0] + ".")}</p>\n      <ul class="part-specs">'),
    ('\n        <button class="part-add-btn" data-act="cart-prebuilt" data-id="${p.prebuiltId}" aria-label="Add ${esc(p.name)} to cart">Add to cart</button>',
     '\n        <a class="btn" style="width:100%;justify-content:center;margin-bottom:.5rem;" href="#/prebuilts/${p.prebuiltId}">View details</a>\n        <button class="part-add-btn" data-act="cart-prebuilt" data-id="${p.prebuiltId}" aria-label="Add ${esc(p.name)} to cart">Add to cart</button>'),
    ('<div class="listing-head"><h2 tabindex="-1">${esc(p.name)}</h2><p>Every component in this system.</p></div>',
     '<div class="listing-head"><h2 tabindex="-1">${esc(p.name)}</h2><p>${esc(p.summary)}</p></div>\n'
     '          <h3 style="font-size:1rem;margin:1.25rem 0 .5rem;">How the parts work together</h3>\n'
     '          <p class="muted" style="line-height:1.6;margin-bottom:1.25rem;">${esc(p.howItWorks)}</p>'),
    ('<thead><tr><th>Component</th><th>Part</th><th class="num">Qty</th></tr></thead>',
     '<thead><tr><th>Component</th><th>Part</th><th>What it is</th><th class="num">Qty</th></tr></thead>'),
    ('${esc(c.part.brand)} ${esc(c.part.name)}</a></td><td class="num">${c.quantity}</td></tr>',
     '${esc(c.part.brand)} ${esc(c.part.name)}</a></td><td class="muted small">${esc(c.part.blurb)}</td><td class="num">${c.quantity}</td></tr>'),
    ('<td class="muted">Integrated graphics</td><td class="num"></td></tr>',
     '<td class="muted">Integrated graphics</td><td class="muted small">Built into the processor, so no separate graphics card is needed.</td><td class="num"></td></tr>'),
    # The price sync button calls the server now, so the handler waits for the answer.
    ("async 'price-sync'(){ toast(Api.tools.runPriceSync() + ' prices changed.'); },",
     "async 'price-sync'(){ try { toast((await Api.tools.runPriceSync()) + ' prices changed.'); } catch (e) { toast(e.message); } },"),
]
for old, new_text in PATCHES:
    assert text.count(old) == 1, "patch target not found exactly once: " + old[:70]
    text = text.replace(old, new_text)
open(out, "w", encoding="utf-8").write(text)
print(f"replaced lines {start + 1} to {end + 1} with {len(block)} lines")
