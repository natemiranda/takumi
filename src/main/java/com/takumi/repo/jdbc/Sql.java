package com.takumi.repo.jdbc;

/**
 * Every SQL statement the repositories run, in one place. Parameters are positional (?). The statements
 * are plain constants so that tools/verify_sql.py can PREPARE and run each one against PostgreSQL
 * without a JDBC driver.
 */
final class Sql {

    private Sql() {
    }

    /** Parts in catalog order: by part type in the order of the PartType enum, then by name. */
    private static final String PART_TYPE_ORDER =
            "array_position(ARRAY['CPU','GPU','MOTHERBOARD','MEMORY','STORAGE','POWER_SUPPLY','CASE','COOLER','FAN','MONITOR'], p.part_type)";

    // ----- Catalog -----

    static final String ALL_CATEGORIES = "SELECT slug, name, beginner_blurb FROM categories";

    static final String ALL_PREBUILTS = """
            SELECT b.prebuilt_id, b.name, b.use_case, b.price, b.product_url, b.summary, b.how_it_works,
                   r.retailer_id, r.name AS retailer_name, r.base_url, r.logo_url
              FROM prebuilt_pcs b
              JOIN retailers r ON r.retailer_id = b.retailer_id
             ORDER BY b.use_case, b.name""";

    static final String ALL_PREBUILT_COMPONENTS = "SELECT prebuilt_id, part_id, quantity FROM prebuilt_components";

    static final String ALL_PARTS = """
            SELECT p.part_id, p.part_type, p.name, br.name AS brand, p.performance_score, p.blurb,
                   cpu.socket AS cpu_socket, cpu.cores, cpu.threads, cpu.tdp_watts AS cpu_tdp, cpu.has_igpu,
                   gpu.vram_gb, gpu.length_mm AS gpu_length, gpu.tdp_watts AS gpu_tdp, gpu.rec_psu_watts,
                   mb.socket AS mb_socket, mb.chipset, mb.form_factor AS mb_form_factor,
                   mb.memory_type AS mb_memory_type, mb.memory_slots, mb.m2_slots,
                   ram.memory_type AS ram_memory_type, ram.speed_mhz, ram.capacity_gb AS ram_gb, ram.module_count,
                   st.storage_type, st.interface AS storage_interface, st.capacity_gb AS storage_gb,
                   psu.wattage, psu.efficiency, psu.form_factor AS psu_form_factor, psu.is_modular,
                   cool.cooler_type, cool.height_mm AS cooler_height, cool.radiator_mm, cool.sockets AS cooler_sockets,
                   cs.max_gpu_mm, cs.max_cooler_mm, cs.form_factors AS case_form_factors
              FROM parts p
              JOIN brands br ON br.brand_id = p.brand_id
              LEFT JOIN cpu_specs cpu ON cpu.part_id = p.part_id
              LEFT JOIN gpu_specs gpu ON gpu.part_id = p.part_id
              LEFT JOIN motherboard_specs mb ON mb.part_id = p.part_id
              LEFT JOIN memory_specs ram ON ram.part_id = p.part_id
              LEFT JOIN storage_specs st ON st.part_id = p.part_id
              LEFT JOIN psu_specs psu ON psu.part_id = p.part_id
              LEFT JOIN cooler_specs cool ON cool.part_id = p.part_id
              LEFT JOIN case_specs cs ON cs.part_id = p.part_id
            """ + " ORDER BY " + PART_TYPE_ORDER + ", p.name";

    static final String ALL_LISTINGS = """
            SELECT l.listing_id, l.part_id, l.price, l.in_stock, l.product_url, l.last_checked_at,
                   r.retailer_id, r.name AS retailer_name, r.base_url, r.logo_url
              FROM part_listings l
              JOIN parts p ON p.part_id = l.part_id
              JOIN retailers r ON r.retailer_id = l.retailer_id
            """ + " ORDER BY " + PART_TYPE_ORDER + ", p.name, r.name";

    static final String UPDATE_LISTING = """
            UPDATE part_listings SET price = ?, in_stock = ?, last_checked_at = ? WHERE listing_id = ?
            """;

    static final String INSERT_PRICE_POINT = """
            INSERT INTO price_history (listing_id, recorded_at, price) VALUES (?, ?, ?)
            ON CONFLICT (listing_id, recorded_at) DO UPDATE SET price = EXCLUDED.price
            """;

    static final String PRICE_HISTORY = """
            SELECT listing_id, recorded_at, price FROM price_history WHERE listing_id = ? ORDER BY recorded_at
            """;

    // ----- Users -----

    private static final String USER_COLUMNS = """
            SELECT u.user_id, u.email, u.display_name, u.avatar_url, u.bio, u.password_hash,
                   s.experience_level, s.dark_mode, s.text_size, s.high_contrast, s.reduce_motion
              FROM users u
              LEFT JOIN user_settings s ON s.user_id = u.user_id
            """;

    static final String FIND_USER = USER_COLUMNS + " WHERE u.user_id = ?";

    static final String FIND_USER_BY_EMAIL = USER_COLUMNS + " WHERE lower(u.email) = lower(?)";

    static final String UPSERT_USER = """
            INSERT INTO users (user_id, email, display_name, avatar_url, bio, password_hash) VALUES (?, ?, ?, ?, ?, ?)
            ON CONFLICT (user_id) DO UPDATE SET email = EXCLUDED.email, display_name = EXCLUDED.display_name,
                avatar_url = EXCLUDED.avatar_url, bio = EXCLUDED.bio, password_hash = EXCLUDED.password_hash""";

    static final String UPSERT_USER_SETTINGS = """
            INSERT INTO user_settings (user_id, experience_level, dark_mode, text_size, high_contrast, reduce_motion)
            VALUES (?, ?, ?, ?, ?, ?)
            ON CONFLICT (user_id) DO UPDATE SET experience_level = EXCLUDED.experience_level,
                dark_mode = EXCLUDED.dark_mode, text_size = EXCLUDED.text_size,
                high_contrast = EXCLUDED.high_contrast, reduce_motion = EXCLUDED.reduce_motion""";

    /** Deleting a user cascades to settings, builds (and their parts, issues and posts), cart and orders. */
    static final String DELETE_USER = "DELETE FROM users WHERE user_id = ?";

    static final String REASSIGN_BUILDS = "UPDATE builds SET user_id = ? WHERE user_id = ?";

    static final String FIND_BUILD = """
            SELECT build_id, user_id, name, status, mode, current_step, total_price, tier, has_bottleneck, updated_at
              FROM builds WHERE build_id = ?""";

    static final String FIND_BUILDS_BY_USER = """
            SELECT build_id, user_id, name, status, mode, current_step, total_price, tier, has_bottleneck, updated_at
              FROM builds WHERE user_id = ? ORDER BY updated_at DESC""";

    static final String FIND_BUILD_PARTS = """
            SELECT build_part_id, part_id, listing_id, quantity, slot_label
              FROM build_parts WHERE build_id = ? ORDER BY position""";

    static final String FIND_BUILD_ISSUES = """
            SELECT i.type, i.severity, i.message,
                   p.part_id, p.name AS part_name, p.part_type,
                   cp.part_id AS conflicting_part_id, cp.name AS conflicting_name, cp.part_type AS conflicting_type
              FROM build_issues i
              JOIN parts p ON p.part_id = i.part_id
              LEFT JOIN parts cp ON cp.part_id = i.conflicting_part_id
             WHERE i.build_id = ?
             ORDER BY i.position""";

    static final String UPSERT_BUILD = """
            INSERT INTO builds (build_id, user_id, name, status, mode, current_step, total_price, tier, has_bottleneck, updated_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT (build_id) DO UPDATE SET name = EXCLUDED.name, status = EXCLUDED.status, mode = EXCLUDED.mode,
                current_step = EXCLUDED.current_step, total_price = EXCLUDED.total_price, tier = EXCLUDED.tier,
                has_bottleneck = EXCLUDED.has_bottleneck, updated_at = EXCLUDED.updated_at""";

    static final String DELETE_BUILD_PARTS = "DELETE FROM build_parts WHERE build_id = ?";

    static final String DELETE_BUILD_ISSUES = "DELETE FROM build_issues WHERE build_id = ?";

    static final String INSERT_BUILD_PART = """
            INSERT INTO build_parts (build_part_id, build_id, part_id, listing_id, quantity, slot_label, position)
            VALUES (?, ?, ?, ?, ?, ?, ?)""";

    static final String INSERT_BUILD_ISSUE = """
            INSERT INTO build_issues (issue_id, build_id, part_id, conflicting_part_id, type, severity, message, position)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?)""";

    static final String DELETE_BUILD = "DELETE FROM builds WHERE build_id = ?";

    // ----- Carts -----

    static final String FIND_CART = "SELECT cart_id, user_id, updated_at FROM carts WHERE user_id = ?";

    static final String FIND_CART_ITEMS = """
            SELECT cart_item_id, listing_id, prebuilt_id, quantity FROM cart_items WHERE cart_id = ? ORDER BY position""";

    static final String UPSERT_CART = """
            INSERT INTO carts (cart_id, user_id, updated_at) VALUES (?, ?, ?)
            ON CONFLICT (cart_id) DO UPDATE SET updated_at = EXCLUDED.updated_at""";

    static final String DELETE_CART_ITEMS = "DELETE FROM cart_items WHERE cart_id = ?";

    static final String INSERT_CART_ITEM = """
            INSERT INTO cart_items (cart_item_id, cart_id, listing_id, prebuilt_id, quantity, position) VALUES (?, ?, ?, ?, ?, ?)""";

    // ----- Orders -----

    static final String FIND_ORDER = "SELECT order_id, user_id, status, total, placed_at FROM orders WHERE order_id = ?";

    static final String FIND_ORDERS_BY_USER = """
            SELECT order_id, user_id, status, total, placed_at FROM orders WHERE user_id = ? ORDER BY placed_at DESC""";

    static final String FIND_ORDER_ITEMS = """
            SELECT order_item_id, listing_id, prebuilt_id, unit_price, quantity, retailer_url, redirected_at
              FROM order_items WHERE order_id = ? ORDER BY position""";

    /** Only the status can change on an existing order. The total and date are fixed at checkout. */
    static final String UPSERT_ORDER = """
            INSERT INTO orders (order_id, user_id, status, total, placed_at) VALUES (?, ?, ?, ?, ?)
            ON CONFLICT (order_id) DO UPDATE SET status = EXCLUDED.status""";

    /** Only redirected_at can change on an existing item. The price and quantity are frozen at checkout. */
    static final String UPSERT_ORDER_ITEM = """
            INSERT INTO order_items (order_item_id, order_id, listing_id, prebuilt_id, unit_price, quantity, retailer_url, redirected_at, position)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT (order_item_id) DO UPDATE SET redirected_at = EXCLUDED.redirected_at""";

    // ----- Showcase -----

    static final String FIND_POST = """
            SELECT post_id, user_id, build_id, title, description, created_at FROM showcase_posts WHERE post_id = ?""";

    static final String FIND_POST_BY_BUILD = """
            SELECT post_id, user_id, build_id, title, description, created_at FROM showcase_posts WHERE build_id = ?""";

    static final String ALL_POSTS = """
            SELECT post_id, user_id, build_id, title, description, created_at
              FROM showcase_posts ORDER BY created_at DESC, post_id""";

    static final String FIND_POST_PHOTOS = "SELECT url FROM showcase_photos WHERE post_id = ? ORDER BY sort_order";

    static final String INSERT_POST = """
            INSERT INTO showcase_posts (post_id, user_id, build_id, title, description, created_at) VALUES (?, ?, ?, ?, ?, ?)""";

    static final String INSERT_POST_PHOTO = """
            INSERT INTO showcase_photos (photo_id, post_id, url, sort_order) VALUES (?, ?, ?, ?)""";
}
