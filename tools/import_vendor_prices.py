"""Turns the group's "Vendor Price Check.xlsx" into tools/vendor_prices.json.

Usage:
    python3 -I tools/import_vendor_prices.py "Vendor Price Check.xlsx" tools/vendor_prices.json

A listing gets a real price when the sheet says the part was found at that store (Found? = Yes) and has a
Real price, and its note does not say the match is doubtful (third-party seller, "check before using",
"worth a look", a different model, and so on). Everything else keeps the prototype's sample price.
Prices are rounded to whole dollars: the prototype adds prices in floating point, so cents would make its
totals differ from Java's exact decimals in the last digits. The result is keyed "Brand Part name|Store", the same way the sheet names listings.
"""
import json
import re
import sys
from pathlib import Path

import openpyxl

DOUBTFUL = re.compile(r"third-party|check|worth a look|may be a different|different model|unrelated|instead|possibly", re.I)


def main(xlsx: Path, out: Path) -> None:
    ws = openpyxl.load_workbook(xlsx, data_only=True)["Price check"]
    rows = list(ws.iter_rows(values_only=True))
    head = {name: i for i, name in enumerate(rows[0])}
    prices, skipped, not_found = {}, [], 0
    for r in rows[1:]:
        if r[head["Part"]] is None:
            continue
        key = f"{r[head['Part']]}|{r[head['Store']]}"
        real, note = r[head["Real price"]], r[head["Notes"]] or ""
        if r[head["Found?"]] != "Yes" or not isinstance(real, (int, float)):
            not_found += 1
        elif DOUBTFUL.search(note):
            skipped.append((key, real, note))
        else:
            prices[key] = int(round(float(real)))   # whole dollars, like the rest of the catalog and so sums stay exact
    out.write_text(json.dumps(dict(sorted(prices.items())), indent=1, ensure_ascii=False) + "\n", encoding="utf-8")
    print(f"{len(prices)} real prices, {len(skipped)} found but doubtful (skipped), {not_found} not found")
    for k, v, n in skipped:
        print("  skipped:", k, v, "|", n[:70])


if __name__ == "__main__":
    main(Path(sys.argv[1]), Path(sys.argv[2]))
