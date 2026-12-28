-- Checks the schema and seed after V1 and V2 have run. Raises an exception on the first failure.
-- Usage: psql -d takumi -v ON_ERROR_STOP=1 -f tools/verify_schema.sql
-- Everything runs in a transaction that is rolled back, so it leaves no data behind.

BEGIN;

DO $$
DECLARE
    n integer;
BEGIN
    -- 1. Every part has exactly one spec row in the table for its type. Fans and monitors have none.
    SELECT count(*) INTO n FROM parts p
     WHERE (SELECT count(*) FROM (
              SELECT part_id FROM cpu_specs         WHERE p.part_type = 'CPU'          AND part_id = p.part_id UNION ALL
              SELECT part_id FROM motherboard_specs WHERE p.part_type = 'MOTHERBOARD'  AND part_id = p.part_id UNION ALL
              SELECT part_id FROM memory_specs      WHERE p.part_type = 'MEMORY'       AND part_id = p.part_id UNION ALL
              SELECT part_id FROM gpu_specs         WHERE p.part_type = 'GPU'          AND part_id = p.part_id UNION ALL
              SELECT part_id FROM storage_specs     WHERE p.part_type = 'STORAGE'      AND part_id = p.part_id UNION ALL
              SELECT part_id FROM psu_specs         WHERE p.part_type = 'POWER_SUPPLY' AND part_id = p.part_id UNION ALL
              SELECT part_id FROM cooler_specs      WHERE p.part_type = 'COOLER'       AND part_id = p.part_id UNION ALL
              SELECT part_id FROM case_specs        WHERE p.part_type = 'CASE'         AND part_id = p.part_id) s)
           <> CASE WHEN p.part_type IN ('FAN', 'MONITOR') THEN 0 ELSE 1 END;
    IF n <> 0 THEN RAISE EXCEPTION 'check 1 failed: % parts without exactly one matching spec row', n; END IF;

    -- 2. Three listings per part, one per retailer.
    SELECT count(*) INTO n FROM parts p WHERE (SELECT count(*) FROM part_listings l WHERE l.part_id = p.part_id) <> 3;
    IF n <> 0 THEN RAISE EXCEPTION 'check 2 failed: % parts without 3 listings', n; END IF;

    -- 3. Every part type matches its category.
    SELECT count(*) INTO n FROM parts p JOIN categories c USING (category_id)
     WHERE (p.part_type, c.slug) NOT IN (('CPU','cpu'),('GPU','gpu'),('MOTHERBOARD','motherboard'),('MEMORY','ram'),
        ('STORAGE','storage'),('POWER_SUPPLY','psu'),('CASE','case'),('COOLER','cooler'),('FAN','fans'),('MONITOR','monitor'));
    IF n <> 0 THEN RAISE EXCEPTION 'check 3 failed: % parts in the wrong category', n; END IF;
END $$;

-- 4. Rules the database must enforce. Each statement below has to fail.
CREATE FUNCTION pg_temp.expect_fail(label text, stmt text) RETURNS void LANGUAGE plpgsql AS $f$
BEGIN
    BEGIN
        EXECUTE stmt;
    EXCEPTION WHEN others THEN
        RETURN;  -- the database refused it, as it should
    END;
    RAISE EXCEPTION 'check 4 failed: the database accepted "%"', label;
END $f$;

DO $$
DECLARE
    u uuid := gen_random_uuid();
    b uuid := gen_random_uuid();
    c uuid := gen_random_uuid();
    o uuid := gen_random_uuid();
    part uuid;
    listing uuid;
    pb uuid := gen_random_uuid();
    retailer uuid;
BEGIN
    SELECT part_id INTO part FROM parts LIMIT 1;
    SELECT listing_id, retailer_id INTO listing, retailer FROM part_listings WHERE part_id = part LIMIT 1;

    INSERT INTO users (user_id, email, display_name) VALUES (u, 'check@takumi.test', 'Check');
    INSERT INTO builds (build_id, user_id, name, status, mode, current_step) VALUES (b, u, 'b', 'DRAFT', 'GUIDED', 0);
    INSERT INTO carts (cart_id, user_id) VALUES (c, u);
    INSERT INTO orders (order_id, user_id, status, total) VALUES (o, u, 'PLACED', 10);
    INSERT INTO prebuilt_pcs (prebuilt_id, retailer_id, name, use_case, price, product_url, summary, how_it_works) VALUES (pb, retailer, 'p', 'u', 1, 'x', 's', 'h');

    PERFORM pg_temp.expect_fail('guest cannot have a password',
        format($f$INSERT INTO users (display_name, password_hash) VALUES ('g', 'x')$f$));
    PERFORM pg_temp.expect_fail('duplicate email',
        format($f$INSERT INTO users (email, display_name) VALUES ('check@takumi.test', 'dupe')$f$));
    PERFORM pg_temp.expect_fail('build step out of range',
        format($f$INSERT INTO builds (build_id, user_id, name, status, mode, current_step) VALUES (gen_random_uuid(), %L, 'b', 'DRAFT', 'GUIDED', 7)$f$, u));
    PERFORM pg_temp.expect_fail('bad build mode',
        format($f$INSERT INTO builds (build_id, user_id, name, status, mode, current_step) VALUES (gen_random_uuid(), %L, 'b', 'DRAFT', 'WILD', 0)$f$, u));
    PERFORM pg_temp.expect_fail('cart item with no target',
        format($f$INSERT INTO cart_items (cart_item_id, cart_id, quantity, position) VALUES (gen_random_uuid(), %L, 1, 1)$f$, c));
    PERFORM pg_temp.expect_fail('cart item with both targets',
        format($f$INSERT INTO cart_items (cart_item_id, cart_id, listing_id, prebuilt_id, quantity, position) VALUES (gen_random_uuid(), %L, %L, %L, 1, 1)$f$, c, listing, pb));
    PERFORM pg_temp.expect_fail('cart item quantity 0',
        format($f$INSERT INTO cart_items (cart_item_id, cart_id, listing_id, quantity, position) VALUES (gen_random_uuid(), %L, %L, 0, 1)$f$, c, listing));
    PERFORM pg_temp.expect_fail('order item with no target',
        format($f$INSERT INTO order_items (order_item_id, order_id, unit_price, quantity, retailer_url, position) VALUES (gen_random_uuid(), %L, 5, 1, 'x', 0)$f$, o));
    PERFORM pg_temp.expect_fail('bad order status',
        format($f$INSERT INTO orders (order_id, user_id, status, total) VALUES (gen_random_uuid(), %L, 'LOST', 1)$f$, u));
    PERFORM pg_temp.expect_fail('negative price',
        format($f$UPDATE part_listings SET price = -1 WHERE listing_id = %L$f$, listing));
    PERFORM pg_temp.expect_fail('second listing for same part and retailer',
        format($f$INSERT INTO part_listings (listing_id, part_id, retailer_id, price, in_stock, product_url, last_checked_at) VALUES (gen_random_uuid(), %L, %L, 1, true, 'x', now())$f$, part, retailer));
    PERFORM pg_temp.expect_fail('second cart for one user',
        format($f$INSERT INTO carts (cart_id, user_id) VALUES (gen_random_uuid(), %L)$f$, u));
    PERFORM pg_temp.expect_fail('part in a build that does not exist',
        format($f$INSERT INTO build_parts (build_part_id, build_id, part_id, quantity, slot_label, position) VALUES (gen_random_uuid(), gen_random_uuid(), %L, 1, 'CPU', 1)$f$, part));
    PERFORM pg_temp.expect_fail('delete a part that a build uses',
        format($f$WITH bp AS (INSERT INTO build_parts (build_part_id, build_id, part_id, quantity, slot_label, position) VALUES (gen_random_uuid(), %L, %L, 1, 'x', 1) RETURNING part_id) DELETE FROM parts WHERE part_id = (SELECT part_id FROM bp)$f$, b, part));

    -- 5. Deleting a build deletes its parts and issues. Deleting a user deletes their builds, cart and orders.
    INSERT INTO build_parts (build_part_id, build_id, part_id, listing_id, quantity, slot_label, position)
        VALUES (gen_random_uuid(), b, part, listing, 1, 'x', 1);
    INSERT INTO build_issues (issue_id, build_id, part_id, type, severity, message, position)
        VALUES (gen_random_uuid(), b, part, 'BOTTLENECK', 'WARNING', 'm', 0);
    DELETE FROM builds WHERE build_id = b;
    IF EXISTS (SELECT 1 FROM build_parts WHERE build_id = b) OR EXISTS (SELECT 1 FROM build_issues WHERE build_id = b) THEN
        RAISE EXCEPTION 'check 5 failed: build children were not deleted with the build';
    END IF;
    DELETE FROM users WHERE user_id = u;
    IF EXISTS (SELECT 1 FROM carts WHERE cart_id = c) OR EXISTS (SELECT 1 FROM orders WHERE order_id = o) THEN
        RAISE EXCEPTION 'check 5 failed: user children were not deleted with the user';
    END IF;
END $$;

ROLLBACK;
\echo schema checks passed
