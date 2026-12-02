-- Upgrade an existing grocery_store database. Safe to run again after success.
USE grocery_store;

DROP PROCEDURE IF EXISTS grocery_upgrade_inventory_lots;
DELIMITER $$
CREATE PROCEDURE grocery_upgrade_inventory_lots()
BEGIN
    IF (
        SELECT COUNT(*) FROM information_schema.tables
        WHERE table_schema = DATABASE() AND table_name IN ('products', 'inventory_batches')
    ) <> 2 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Missing products or inventory_batches in grocery_store.';
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = DATABASE() AND table_name = 'products' AND column_name = 'active'
    ) THEN
        ALTER TABLE products ADD COLUMN active BOOLEAN NOT NULL DEFAULT TRUE;
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = DATABASE() AND table_name = 'products' AND column_name = 'low_stock_threshold'
    ) THEN
        ALTER TABLE products ADD COLUMN low_stock_threshold INT NOT NULL DEFAULT 10;
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.table_constraints
        WHERE constraint_schema = DATABASE() AND table_name = 'products'
          AND constraint_name = 'chk_products_low_stock'
    ) THEN
        ALTER TABLE products ADD CONSTRAINT chk_products_low_stock CHECK (low_stock_threshold >= 0);
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = DATABASE() AND table_name = 'inventory_batches' AND column_name = 'expiration_date'
    ) THEN
        ALTER TABLE inventory_batches ADD COLUMN expiration_date DATE NULL;
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = DATABASE() AND table_name = 'inventory_batches' AND column_name = 'received_quantity'
    ) THEN
        ALTER TABLE inventory_batches ADD COLUMN received_quantity INT NULL;
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = DATABASE() AND table_name = 'inventory_batches' AND column_name = 'discarded_at'
    ) THEN
        ALTER TABLE inventory_batches ADD COLUMN discarded_at DATETIME NULL;
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.table_constraints
        WHERE constraint_schema = DATABASE() AND table_name = 'inventory_batches'
          AND constraint_name = 'chk_batches_received'
    ) THEN
        ALTER TABLE inventory_batches ADD CONSTRAINT chk_batches_received
            CHECK (received_quantity IS NULL OR received_quantity >= quantity);
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.statistics
        WHERE table_schema = DATABASE() AND table_name = 'inventory_batches'
          AND index_name = 'idx_batches_product_expiry'
    ) THEN
        ALTER TABLE inventory_batches ADD KEY idx_batches_product_expiry
            (product_id, discarded_at, expiration_date, batch_id);
    END IF;

    -- The legacy unique index is removed last. Its presence also marks an incomplete upgrade.
    IF EXISTS (
        SELECT 1 FROM information_schema.statistics
        WHERE table_schema = DATABASE() AND table_name = 'inventory_batches'
          AND index_name = 'uq_batches_product'
    ) THEN
        UPDATE products p
        JOIN inventory_batches b ON b.product_id = p.product_id
        SET p.low_stock_threshold = b.low_stock_threshold;

        UPDATE inventory_batches b
        JOIN products p ON p.product_id = b.product_id
        SET b.expiration_date = p.expiration_date
        WHERE b.expiration_date IS NULL;

        ALTER TABLE inventory_batches DROP INDEX uq_batches_product;
    END IF;

    SELECT 'Inventory database is ready' AS inventory_status;
END$$
DELIMITER ;
CALL grocery_upgrade_inventory_lots();
DROP PROCEDURE grocery_upgrade_inventory_lots;
