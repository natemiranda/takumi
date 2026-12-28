#!/usr/bin/env python3
"""Checks the repositories' SQL against a real PostgreSQL that already has V1 to V5 loaded.

The Java repository code is also run against PostgreSQL by the parity tests (set TAKUMI_DB_URL). This script
checks the SQL on its own: every statement in Sql.java is PREPAREd
(so a wrong column or table name fails), and then a round trip of builds, carts and orders is run by
EXECUTEing those same statements with sample values, inside a transaction that is rolled back.

Usage (from the project root, after compiling to build/classes):
    python3 tools/verify_sql.py build/classes postgresql://postgres@/takumi?host=/tmp&port=54329
The second argument is passed to psql as the connection string.
"""
import subprocess
import sys

classes, conninfo = sys.argv[1], sys.argv[2]

dump = subprocess.run(["java", "-cp", classes, "com.takumi.repo.jdbc.SqlDump"], capture_output=True, text=True, check=True)
stmts = {}
for line in dump.stdout.splitlines():
    if "\t" in line:
        name, sql = line.split("\t", 1)
        stmts[name.lower()] = sql


def numbered(sql):
    out, n = [], 0
    for ch in sql:
        if ch == "?":
            n += 1
            out.append(f"${n}")
        else:
            out.append(ch)
    return "".join(out)


U, U2 = "00000000-0000-4000-8000-0000000000a1", "00000000-0000-4000-8000-0000000000a2"
B, BP1, BP2 = ("00000000-0000-4000-8000-0000000000b%d" % i for i in (1, 2, 3))
C, CI1, CI2 = ("00000000-0000-4000-8000-0000000000c%d" % i for i in (1, 2, 3))
O, OI1, OI2 = ("00000000-0000-4000-8000-0000000000d%d" % i for i in (1, 2, 3))
T0, T1 = "2026-11-16 12:00:00+00", "2026-11-16 12:05:00+00"

script = ["\\set ON_ERROR_STOP on", "\\pset tuples_only on", "BEGIN;"]
for name, sql in stmts.items():
    script.append(f"PREPARE {name} AS {numbered(sql)};")


def check(label, condition_sql):
    script.append(f"SELECT CASE WHEN ({condition_sql}) THEN 'ok: {label}' ELSE (1/(random()*0))::text END;")


script += [
    # Catalog
    "CREATE TEMP TABLE parts_r AS EXECUTE all_parts;",
    "CREATE TEMP TABLE listings_r AS EXECUTE all_listings;",
]
check("124 parts read", "(SELECT count(*) FROM parts_r) = 124")
check("372 listings read", "(SELECT count(*) FROM listings_r) = 372")
check("catalog starts with CPUs",
      "(SELECT part_type FROM (SELECT part_type, row_number() OVER () rn FROM parts_r) x WHERE rn = 1) = 'CPU'")
check("case rows carry form factors", "(SELECT count(*) FROM parts_r WHERE part_type = 'CASE' AND case_form_factors IS NULL) = 0")

script += [
    # Users
    f"EXECUTE upsert_user('{U}', 'verify@takumi.test', 'Demo', NULL, 'bio', 'pbkdf2$1$c2FsdA==$aGFzaA==');",
    f"EXECUTE upsert_user_settings('{U}', 'EXPERIENCED', true, 'LARGE', true, false);",
    f"EXECUTE upsert_user('{U2}', NULL, 'Guest', NULL, '', NULL);",
    f"EXECUTE upsert_user_settings('{U2}', NULL, NULL, 'NORMAL', false, false);",
    f"EXECUTE upsert_user('{U}', 'verify@takumi.test', 'Demo Renamed', 'https://x/a.png', 'bio2', 'pbkdf2$1$c2FsdA==$aGFzaA==');",
    f"CREATE TEMP TABLE u1 AS EXECUTE find_user('{U}');",
    f"CREATE TEMP TABLE u2 AS EXECUTE find_user('{U2}');",
    "CREATE TEMP TABLE cats AS EXECUTE all_categories;",
    "CREATE TEMP TABLE ue AS EXECUTE find_user_by_email('VERIFY@takumi.test');",
]
check("categories read, one per part type", "(SELECT count(*) FROM cats) = 10")
check("find by email ignores case", "(SELECT user_id::text FROM ue) = '%s'" % U)
check("user round trip", "(SELECT display_name || experience_level || text_size || avatar_url || bio FROM u1) = 'Demo RenamedEXPERIENCEDLARGEhttps://x/a.pngbio2'")
check("user settings round trip", "(SELECT dark_mode AND high_contrast AND NOT reduce_motion FROM u1)")
check("password hash stored", "(SELECT password_hash FROM u1) LIKE 'pbkdf2$%'")
check("guest has no email, hash or level", "(SELECT email IS NULL AND password_hash IS NULL AND experience_level IS NULL AND dark_mode IS NULL FROM u2)")

# Pick real parts and listings
script += [
    "CREATE TEMP TABLE pick AS SELECT p.part_id, p.part_type, l.listing_id, l.price, l.product_url, row_number() OVER (ORDER BY p.part_type, p.name) rn "
    "FROM parts p JOIN part_listings l USING (part_id) WHERE l.retailer_id = (SELECT retailer_id FROM retailers ORDER BY name LIMIT 1);",
    "CREATE TEMP TABLE a AS SELECT * FROM pick WHERE part_type = 'CPU' LIMIT 1;",
    "CREATE TEMP TABLE b AS SELECT * FROM pick WHERE part_type = 'GPU' LIMIT 1;",
    "CREATE TEMP TABLE c AS SELECT * FROM pick WHERE part_type = 'MONITOR' LIMIT 1;",
]


for t in ("a", "b", "c"):
    script.append(f"SELECT part_id AS {t}_part, listing_id AS {t}_listing FROM {t} \\gset")


def ex(stmt, *args):
    script.append(f"EXECUTE {stmt}({', '.join(args)});")


# Builds: two parts, two issues, saved twice (second save replaces the rows).
build_args = lambda price, name: [f"'{B}'", f"'{U}'", f"'{name}'", "'DRAFT'", "'FREE'", "2", price, "'MID_RANGE'", "true", f"'{T0}'"]
ex("upsert_build", *build_args("100.50", "First"))
ex("delete_build_parts", f"'{B}'")
ex("delete_build_issues", f"'{B}'")
script.append(f"EXECUTE insert_build_part('{BP1}', '{B}', (SELECT part_id FROM b), (SELECT listing_id FROM b), 1, 'GPU', 0);")
script.append(f"EXECUTE insert_build_part('{BP2}', '{B}', (SELECT part_id FROM a), NULL, 2, 'CPU', 1);")
script.append(f"EXECUTE insert_build_issue('00000000-0000-4000-8000-0000000000e1', '{B}', (SELECT part_id FROM a), (SELECT part_id FROM b), 'SOCKET_MISMATCH', 'BLOCKING', 'second', 1);")
script.append(f"EXECUTE insert_build_issue('00000000-0000-4000-8000-0000000000e2', '{B}', (SELECT part_id FROM b), NULL, 'BOTTLENECK', 'WARNING', 'first', 0);")
script += [
    f"CREATE TEMP TABLE br AS EXECUTE find_build('{B}');",
    f"CREATE TEMP TABLE bps AS EXECUTE find_build_parts('{B}');",
    f"CREATE TEMP TABLE bis AS EXECUTE find_build_issues('{B}');",
    f"CREATE TEMP TABLE bu AS EXECUTE find_builds_by_user('{U}');",
]
check("build row read", "(SELECT name || current_step::text || tier FROM br) = 'First2MID_RANGE'")
check("build parts keep position order", "(SELECT array_agg(slot_label::text) FROM bps) = ARRAY['GPU','CPU']")
check("null listing stays null", "(SELECT count(*) FROM bps WHERE listing_id IS NULL) = 1")
check("issues come back in position order", "(SELECT array_agg(message) FROM bis) = ARRAY['first','second']")
check("conflicting part joined", "(SELECT count(*) FROM bis WHERE conflicting_part_id IS NOT NULL) = 1")
check("find by user", "(SELECT count(*) FROM bu) = 1")

# Second save replaces rows
ex("upsert_build", *build_args("55", "Second"))
ex("delete_build_parts", f"'{B}'")
ex("delete_build_issues", f"'{B}'")
script.append(f"EXECUTE insert_build_part('{BP1}', '{B}', (SELECT part_id FROM c), (SELECT listing_id FROM c), 1, 'Monitor', 0);")
script += [
    f"CREATE TEMP TABLE bps2 AS EXECUTE find_build_parts('{B}');",
    f"CREATE TEMP TABLE bis2 AS EXECUTE find_build_issues('{B}');",
    f"CREATE TEMP TABLE br2 AS EXECUTE find_build('{B}');",
]
check("second save replaced parts and issues", "(SELECT count(*) FROM bps2) = 1 AND (SELECT count(*) FROM bis2) = 0 AND (SELECT name FROM br2) = 'Second'")

# Cart
ex("upsert_cart", f"'{C}'", f"'{U}'", f"'{T0}'")
ex("delete_cart_items", f"'{C}'")
script.append(f"EXECUTE insert_cart_item('{CI1}', '{C}', (SELECT listing_id FROM b), NULL, 2, 0);")
script.append(f"EXECUTE insert_cart_item('{CI2}', '{C}', (SELECT listing_id FROM a), NULL, 1, 1);")
script += [
    f"CREATE TEMP TABLE cr AS EXECUTE find_cart('{U}');",
    f"CREATE TEMP TABLE cis AS EXECUTE find_cart_items('{C}');",
]
check("cart found by user", "(SELECT cart_id::text FROM cr) = '%s'" % C)
check("cart items in position order", "(SELECT array_agg(quantity::int) FROM cis) = ARRAY[2,1]")
ex("upsert_cart", f"'{C}'", f"'{U}'", f"'{T1}'")
ex("delete_cart_items", f"'{C}'")
script.append(f"CREATE TEMP TABLE cis2 AS EXECUTE find_cart_items('{C}');")
check("cart emptied by save", "(SELECT count(*) FROM cis2) = 0")

# Orders
ex("upsert_order", f"'{O}'", f"'{U}'", "'PLACED'", "300.00", f"'{T0}'")
script.append(f"EXECUTE upsert_order_item('{OI1}', '{O}', (SELECT listing_id FROM b), NULL, 199.99, 1, 'https://x/1', NULL, 0);")
script.append(f"EXECUTE upsert_order_item('{OI2}', '{O}', (SELECT listing_id FROM a), NULL, 100.01, 1, 'https://x/2', NULL, 1);")
# a later save tries to change the frozen fields and the status
ex("upsert_order", f"'{O}'", f"'{U}'", "'REDIRECTED'", "999.00", f"'{T1}'")
script.append(f"EXECUTE upsert_order_item('{OI1}', '{O}', (SELECT listing_id FROM b), NULL, 1.00, 9, 'https://changed', '{T1}', 5);")
script += [
    f"CREATE TEMP TABLE orr AS EXECUTE find_order('{O}');",
    f"CREATE TEMP TABLE ors AS EXECUTE find_orders_by_user('{U}');",
    f"CREATE TEMP TABLE ois AS EXECUTE find_order_items('{O}');",
]
check("order status updated", "(SELECT status FROM orr) = 'REDIRECTED'")
check("order total and date frozen", "(SELECT total FROM orr) = 300.00 AND (SELECT placed_at FROM orr) = '%s'::timestamptz" % T0)
check("item price, quantity and url frozen", "(SELECT unit_price = 199.99 AND quantity = 1 AND retailer_url = 'https://x/1' FROM ois WHERE order_item_id = '%s')" % OI1)
check("item redirected_at updates", "(SELECT redirected_at IS NOT NULL FROM ois WHERE order_item_id = '%s') AND (SELECT redirected_at IS NULL FROM ois WHERE order_item_id = '%s')" % (OI1, OI2))
check("order items keep their original position order", "(SELECT array_agg(order_item_id::text) FROM ois) = ARRAY['%s','%s']" % (OI1, OI2))
check("orders by user", "(SELECT count(*) FROM ors) = 1")

# Showcase posts
P1, P2, PH1 = ("00000000-0000-4000-8000-0000000000f%d" % i for i in (2, 3, 4))
script += [
    f"EXECUTE insert_post('{P1}', '{U}', '{B}', 'My post', 'words', '{T0}');",
    f"EXECUTE insert_post_photo('{PH1}', '{P1}', 'https://x/photo.png', 0);",
    f"CREATE TEMP TABLE po AS EXECUTE find_post('{P1}');",
    f"CREATE TEMP TABLE pob AS EXECUTE find_post_by_build('{B}');",
    "CREATE TEMP TABLE poall AS EXECUTE all_posts;",
    f"CREATE TEMP TABLE pophotos AS EXECUTE find_post_photos('{P1}');",
]
check("post round trip", "(SELECT title || description FROM po) = 'My postwords'")
check("post found by build", "(SELECT post_id::text FROM pob) = '%s'" % P1)
check("all posts lists it", "(SELECT count(*) FROM poall WHERE post_id = '%s') = 1" % P1)
check("post photos in order", "(SELECT url FROM pophotos) = 'https://x/photo.png'")

# Deleting a build removes its parts and issues
ex("delete_build", f"'{B}'")
check("delete cascades", "(SELECT count(*) FROM build_parts WHERE build_id = '%s') = 0" % B)
check("deleting a build deletes its post and photos", "(SELECT count(*) FROM showcase_posts WHERE post_id = '%s') + (SELECT count(*) FROM showcase_photos WHERE post_id = '%s') = 0" % (P1, P1))

# Prebuilt PCs: read the seed, then use one in a cart and an order
PB = "00000000-0000-4000-8000-0000000000f1"
script += [
    "CREATE TEMP TABLE pbs AS EXECUTE all_prebuilts;",
    "CREATE TEMP TABLE pbc AS EXECUTE all_prebuilt_components;",
    "CREATE TEMP TABLE pb_pick AS SELECT prebuilt_id FROM pbs ORDER BY name LIMIT 1;",
    "SELECT prebuilt_id AS pb_id FROM pb_pick \\gset",
]
check("8 prebuilts read with their retailer", "(SELECT count(*) FROM pbs WHERE retailer_name IS NOT NULL) = 8")
check("prebuilt components read", "(SELECT count(*) FROM pbc) = 62")
C2, CI3, O2, OI3 = ("00000000-0000-4000-8000-0000000000e%d" % i for i in (5, 6, 7, 8))
script += [
    f"EXECUTE upsert_user('{C2}', 'pb@takumi.test', 'PB', NULL, '', NULL);",
    f"EXECUTE upsert_cart('{CI3}', '{C2}', '{T0}');",
    f"EXECUTE insert_cart_item('{CI3}', '{CI3}', NULL, :'pb_id', 2, 0);",
    f"CREATE TEMP TABLE pbcart AS EXECUTE find_cart_items('{CI3}');",
    f"EXECUTE upsert_order('{O2}', '{C2}', 'PLACED', 2000.00, '{T0}');",
    f"EXECUTE upsert_order_item('{OI3}', '{O2}', NULL, :'pb_id', 1000.00, 2, 'https://x/pb', NULL, 0);",
    f"CREATE TEMP TABLE pbitems AS EXECUTE find_order_items('{O2}');",
]
check("cart item can be a prebuilt", "(SELECT listing_id IS NULL AND prebuilt_id = :'pb_id' AND quantity = 2 FROM pbcart)")
check("order item can be a prebuilt", "(SELECT listing_id IS NULL AND prebuilt_id = :'pb_id' AND unit_price = 1000.00 FROM pbitems)")

# A guest's builds move to the account, and deleting the account takes everything with it
B2 = "00000000-0000-4000-8000-0000000000b9"
script.append(f"EXECUTE upsert_build('{B2}', '{U2}', 'Guest build', 'DRAFT', 'FREE', 1, 0, NULL, false, '{T0}');")
ex("reassign_builds", f"'{U}'", f"'{U2}'")
check("reassign moves builds", "(SELECT user_id::text FROM builds WHERE build_id = '%s') = '%s'" % (B2, U))
ex("delete_user", f"'{U}'")
check("delete user removes builds, cart and orders",
      "(SELECT count(*) FROM builds WHERE user_id = '%s') + (SELECT count(*) FROM carts WHERE user_id = '%s') + (SELECT count(*) FROM orders WHERE user_id = '%s') + (SELECT count(*) FROM user_settings WHERE user_id = '%s') = 0" % (U, U, U, U))
script.append("ROLLBACK;")

import re
# EXECUTE cannot take subqueries, so parts and listings picked above are passed as psql variables.
script = [re.sub(r"\(SELECT (part|listing)_id FROM ([abc])\)", r":'\2_\1'", line) for line in script]
result = subprocess.run(["psql", conninfo, "-v", "ON_ERROR_STOP=1", "-q"], input="\n".join(script), capture_output=True, text=True)
lines = [l.strip() for l in result.stdout.splitlines() if l.strip().startswith("ok:")]
for l in lines:
    print(l)
if result.returncode != 0:
    print(result.stderr.strip())
    sys.exit("SQL verification FAILED")
print(f"SQL verification passed: {len(stmts)} statements prepared, {len(lines)} checks")
