"""Makes a copy of the prototype whose listings use the real vendor prices from tools/vendor_prices.json.

Usage:
    python3 -I tools/apply_vendor_prices.py "takumi (15).html" tools/vendor_prices.json build/takumi-priced.html

The original file is not changed. Every other tool (the exporters, build_site.py, verify_site.py) is then
pointed at the priced copy instead of the original, so the recorded test data, the database seed and the
site all agree. Listings without a real price keep the prototype's sample price.
"""
import json
import sys
from pathlib import Path

ANCHOR = "const parts = [], listings = {};"
TIES_ANCHOR = "part.imageUrl = PartArt.imageFor(part);"
# Rounding real prices to whole dollars can leave two stores at the same price. The first one in list order keeps
# the price and later ones go up by a dollar, so every part has one clearly cheapest store (what the prototype's
# own sample prices always had) and "best price" does not depend on how a database orders equal rows.
TIES = """const taken = new Set();
        for (const l of [...part.listings].sort((a, b) => a.price - b.price)) { while (taken.has(l.price)) l.price += 1; taken.add(l.price); }
        """
# Two different parts of one type can also end up with the same cheapest price, and then "cheaper alternative"
# suggestions depend on catalog order, which the database orders differently. Later parts of a tie go up by a dollar.
BEST_ANCHOR = "const byId = Object.fromEntries(parts.map(p => [p.partId, p]));"
BEST = """{ const seen = {};
    for (const p of parts) {
      const bestOf = () => { const open = p.listings.filter(l => l.inStock); return (open.length ? open : p.listings).reduce((a, b) => b.price < a.price ? b : a).price; };
      const set = seen[p.category.slug] = seen[p.category.slug] || new Set();
      while (set.has(bestOf())) p.listings.forEach(l => { l.price += 1; });
      set.add(bestOf());
    } }
    """
OLD = "price:item.price + bump, inStock"
NEW = "price:(VENDOR_PRICES[item.brand + ' ' + item.name + '|' + r.name] ?? item.price + bump), inStock"


def main(src: Path, prices: Path, out: Path) -> None:
    text = src.read_text(encoding="utf-8")
    assert text.count(ANCHOR) == 1 and text.count(OLD) == 1 and text.count(TIES_ANCHOR) == 1 and text.count(BEST_ANCHOR) == 1, "prototype source changed, update this script"
    table = json.loads(prices.read_text(encoding="utf-8"))
    text = text.replace(ANCHOR, "/* Real vendor prices from the group's price check, by 'Brand Part|Store'. */\n    const VENDOR_PRICES = "
                        + json.dumps(table, ensure_ascii=False) + ";\n    " + ANCHOR)
    text = text.replace(OLD, NEW)
    text = text.replace(TIES_ANCHOR, TIES + TIES_ANCHOR)
    text = text.replace(BEST_ANCHOR, BEST + BEST_ANCHOR)
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(text, encoding="utf-8")
    print(f"{len(table)} real prices applied, written to {out}")


if __name__ == "__main__":
    main(Path(sys.argv[1]), Path(sys.argv[2]), Path(sys.argv[3]))
