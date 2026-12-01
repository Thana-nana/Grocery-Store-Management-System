CREATE TABLE IF NOT EXISTS accounts (
    user_id       INT          NOT NULL AUTO_INCREMENT,
    name          VARCHAR(100) NOT NULL,
    username      VARCHAR(50)  NOT NULL,
    phone_number  VARCHAR(20)  NOT NULL,
    password      VARCHAR(255) NOT NULL,          -- stores a password HASH, never plain text
    role          ENUM('CUSTOMER', 'MANAGER', 'DELIVERYMAN', 'ADMIN') NOT NULL,
    address       VARCHAR(255) NULL,              -- Customer only
    staff_id      VARCHAR(20)  NULL,              -- Staff only (Manager, Deliveryman, Admin)
    active        BOOLEAN      NOT NULL DEFAULT TRUE,  -- Staff.isWorking()
    deleted_at    TIMESTAMP NULL DEFAULT NULL,
    identity_reserved TINYINT GENERATED ALWAYS AS (IF(deleted_at IS NULL, 1, NULL)) VIRTUAL,
    PRIMARY KEY (user_id),
    UNIQUE KEY uq_reserved_username (username, identity_reserved),
    UNIQUE KEY uq_reserved_phone_number (phone_number, identity_reserved),
    UNIQUE KEY uq_reserved_staff_id (staff_id, identity_reserved),
    CONSTRAINT chk_users_role_fields CHECK (
        (role = 'CUSTOMER' AND address IS NOT NULL AND staff_id IS NULL)
        OR (role <> 'CUSTOMER' AND staff_id IS NOT NULL)
    )
) ENGINE = InnoDB;

CREATE TABLE IF NOT EXISTS categories (
    category_id    INT          NOT NULL AUTO_INCREMENT,
    category_name  VARCHAR(100) NOT NULL,
    description    VARCHAR(255) NULL,
    PRIMARY KEY (category_id),
    UNIQUE KEY uq_categories_name (category_name)
) ENGINE = InnoDB;

CREATE TABLE IF NOT EXISTS products (
    product_id       INT           NOT NULL AUTO_INCREMENT,
    product_name     VARCHAR(150)  NOT NULL,
    price            DECIMAL(10,2) NOT NULL,
    expiration_date  DATE          NULL,
    category_id      INT           NOT NULL,
    active           BOOLEAN       NOT NULL DEFAULT TRUE,
    low_stock_threshold INT        NOT NULL DEFAULT 10,
    image_data       MEDIUMTEXT    NULL,
    PRIMARY KEY (product_id),
    CONSTRAINT chk_products_low_stock CHECK (low_stock_threshold >= 0),
    KEY idx_products_name (product_name),
    KEY idx_products_expiration (expiration_date),
    CONSTRAINT chk_products_price CHECK (price >= 0),
    CONSTRAINT fk_products_category FOREIGN KEY (category_id)
        REFERENCES categories (category_id)
        ON DELETE RESTRICT ON UPDATE CASCADE
) ENGINE = InnoDB;

CREATE TABLE IF NOT EXISTS inventory_batches (
    batch_id             INT  NOT NULL AUTO_INCREMENT,
    product_id           INT  NOT NULL,
    quantity             INT  NOT NULL DEFAULT 0,
    low_stock_threshold  INT  NOT NULL DEFAULT 10,
    restock_date         DATE NULL,
    expiration_date      DATE NULL,
    received_quantity    INT NULL,
    discarded_at         DATETIME NULL,
    PRIMARY KEY (batch_id),
    KEY idx_batches_product_expiry (product_id, discarded_at, expiration_date, batch_id),
    CONSTRAINT chk_batches_received CHECK (received_quantity IS NULL OR received_quantity >= quantity),
    CONSTRAINT chk_batches_quantity  CHECK (quantity >= 0),
    CONSTRAINT chk_batches_threshold CHECK (low_stock_threshold >= 0),
    CONSTRAINT fk_batches_product FOREIGN KEY (product_id)
        REFERENCES products (product_id)
        ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE = InnoDB;

CREATE TABLE IF NOT EXISTS orders (
    order_id          INT           NOT NULL AUTO_INCREMENT,
    customer_id       INT           NOT NULL,
    order_date        DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    status            ENUM('PENDING', 'BEING_DELIVERED', 'DELIVERED')
                                    NOT NULL DEFAULT 'PENDING',
    total_amount      DECIMAL(12,2) NOT NULL,
    delivery_address  VARCHAR(255)  NOT NULL,
    deliveryman_id    INT           NULL,
    PRIMARY KEY (order_id),
    KEY idx_orders_status (status),
    KEY idx_orders_date (order_date),
    CONSTRAINT chk_orders_total CHECK (total_amount >= 0),
    CONSTRAINT fk_orders_customer FOREIGN KEY (customer_id)
        REFERENCES accounts (user_id)
        ON DELETE RESTRICT ON UPDATE CASCADE,
    CONSTRAINT fk_orders_deliveryman FOREIGN KEY (deliveryman_id)
        REFERENCES accounts (user_id)
        ON DELETE SET NULL ON UPDATE CASCADE
) ENGINE = InnoDB;

CREATE TABLE IF NOT EXISTS order_items (
    order_id    INT           NOT NULL,
    product_id  INT           NOT NULL,
    quantity    INT           NOT NULL,
    unit_price  DECIMAL(10,2) NOT NULL,
    PRIMARY KEY (order_id, product_id),
    CONSTRAINT chk_items_quantity CHECK (quantity > 0),
    CONSTRAINT chk_items_price    CHECK (unit_price >= 0),
    CONSTRAINT fk_items_order FOREIGN KEY (order_id)
        REFERENCES orders (order_id)
        ON DELETE CASCADE ON UPDATE CASCADE,
    CONSTRAINT fk_items_product FOREIGN KEY (product_id)
        REFERENCES products (product_id)
        ON DELETE RESTRICT ON UPDATE CASCADE
) ENGINE = InnoDB;

DELIMITER $$
CREATE TABLE IF NOT EXISTS users (
    user_id INT PRIMARY KEY, FOREIGN KEY (user_id) REFERENCES accounts(user_id) ON DELETE CASCADE,
    name VARCHAR(100) NOT NULL, username VARCHAR(50) NOT NULL,
    phone_number VARCHAR(20) NOT NULL, address VARCHAR(255),
    role VARCHAR(20) NOT NULL CHECK (role = 'CUSTOMER'), active BOOLEAN NOT NULL
) ENGINE=InnoDB$$

CREATE TABLE IF NOT EXISTS staff (
    user_id INT PRIMARY KEY, FOREIGN KEY (user_id) REFERENCES accounts(user_id) ON DELETE CASCADE,
    staff_id VARCHAR(20) NOT NULL, name VARCHAR(100) NOT NULL, username VARCHAR(50) NOT NULL,
    phone_number VARCHAR(20) NOT NULL,
    role VARCHAR(20) NOT NULL CHECK (role IN ('MANAGER','DELIVERYMAN')), active BOOLEAN NOT NULL
) ENGINE=InnoDB$$

CREATE TRIGGER IF NOT EXISTS directory_account_insert AFTER INSERT ON accounts FOR EACH ROW
BEGIN
    IF NEW.deleted_at IS NULL AND NEW.role = 'CUSTOMER' THEN
        INSERT INTO users VALUES (NEW.user_id, NEW.name, NEW.username, NEW.phone_number, NEW.address, NEW.role, NEW.active);
    ELSEIF NEW.deleted_at IS NULL AND NEW.role IN ('MANAGER','DELIVERYMAN') THEN
        INSERT INTO staff VALUES (NEW.user_id, NEW.staff_id, NEW.name, NEW.username, NEW.phone_number, NEW.role, NEW.active);
    END IF;
END$$

CREATE TRIGGER IF NOT EXISTS directory_customer_delete AFTER DELETE ON users FOR EACH ROW
UPDATE accounts SET active = FALSE, deleted_at = CURRENT_TIMESTAMP WHERE user_id = OLD.user_id$$

CREATE TRIGGER IF NOT EXISTS directory_staff_delete AFTER DELETE ON staff FOR EACH ROW
BEGIN
    UPDATE accounts SET active = FALSE, deleted_at = CURRENT_TIMESTAMP WHERE user_id = OLD.user_id;
    UPDATE orders SET deliveryman_id = NULL, status = 'PENDING' WHERE deliveryman_id = OLD.user_id
        AND status IN ('PENDING','BEING_DELIVERED');
END$$

CREATE TRIGGER IF NOT EXISTS directory_customer_edit AFTER UPDATE ON users FOR EACH ROW
BEGIN
    IF NEW.user_id <> OLD.user_id THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Account ID cannot change'; END IF;
    UPDATE accounts SET name = NEW.name, username = NEW.username, phone_number = NEW.phone_number,
        address = NEW.address, active = NEW.active WHERE user_id = OLD.user_id;
END$$

CREATE TRIGGER IF NOT EXISTS directory_staff_edit AFTER UPDATE ON staff FOR EACH ROW
BEGIN
    IF NEW.user_id <> OLD.user_id OR NEW.role <> OLD.role THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Account ID and role cannot change'; END IF;
    IF NOT NEW.active AND EXISTS(SELECT 1 FROM orders WHERE deliveryman_id = OLD.user_id AND status = 'BEING_DELIVERED')
        THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Reassign or finish the active delivery first'; END IF;
    UPDATE accounts SET name = NEW.name, username = NEW.username, phone_number = NEW.phone_number,
        staff_id = NEW.staff_id, active = NEW.active WHERE user_id = OLD.user_id;
END$$

INSERT INTO users
SELECT a.user_id, a.name, a.username, a.phone_number, a.address, a.role, a.active FROM accounts a
WHERE a.deleted_at IS NULL AND a.role = 'CUSTOMER' AND NOT EXISTS (SELECT 1 FROM users u WHERE u.user_id = a.user_id)$$

INSERT INTO staff
SELECT a.user_id, a.staff_id, a.name, a.username, a.phone_number, a.role, a.active FROM accounts a
WHERE a.deleted_at IS NULL AND a.role IN ('MANAGER','DELIVERYMAN') AND NOT EXISTS (SELECT 1 FROM staff s WHERE s.user_id = a.user_id)$$
DELIMITER ;
