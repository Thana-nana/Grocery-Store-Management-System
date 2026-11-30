-- Optional, repeatable demo data for a fresh local database.
-- Select the initialized database, then run this file manually.
-- This file never creates accounts or writes passwords. The demo orders are added
-- only when the matching seeded customers and deliveryman already exist.

START TRANSACTION;

INSERT INTO categories (category_name, description)
SELECT 'Dairy', 'Milk, cheese and yogurt' WHERE NOT EXISTS
    (SELECT 1 FROM categories WHERE category_name = 'Dairy');
INSERT INTO categories (category_name, description)
SELECT 'Bakery', 'Fresh bread and pastries' WHERE NOT EXISTS
    (SELECT 1 FROM categories WHERE category_name = 'Bakery');
UPDATE categories SET description = 'Fresh bread and pastries'
WHERE category_name = 'Bakery' AND description <> 'Fresh bread and pastries';
INSERT INTO categories (category_name, description)
SELECT 'Fruit & Vegetables', 'Fresh produce' WHERE NOT EXISTS
    (SELECT 1 FROM categories WHERE category_name = 'Fruit & Vegetables');
INSERT INTO categories (category_name, description)
SELECT 'Beverages', 'Juice and water' WHERE NOT EXISTS
    (SELECT 1 FROM categories WHERE category_name = 'Beverages');
INSERT INTO categories (category_name, description)
SELECT 'Pantry', 'Dry and canned goods' WHERE NOT EXISTS
    (SELECT 1 FROM categories WHERE category_name = 'Pantry');

INSERT INTO products (product_name, price, expiration_date, category_id, low_stock_threshold)
SELECT v.product_name, v.price, DATE_ADD(CURRENT_DATE, INTERVAL v.expiry_days DAY), c.category_id, v.threshold
FROM (
    SELECT 'Fresh Milk 1L' product_name, 1.80 price, 4 expiry_days, 10 threshold, 'Dairy' category_name UNION ALL
    SELECT 'Yogurt 4-pack', 2.40, 10, 10, 'Dairy' UNION ALL
    SELECT 'Cheddar Cheese 200g', 3.50, 40, 10, 'Dairy' UNION ALL
    SELECT 'Cream 250ml', 1.90, -2, 10, 'Dairy' UNION ALL
    SELECT 'White Bread', 1.50, 2, 10, 'Bakery' UNION ALL
    SELECT 'Croissant', 1.20, 1, 10, 'Bakery' UNION ALL
    SELECT 'Apples 1kg', 2.90, 9, 10, 'Fruit & Vegetables' UNION ALL
    SELECT 'Bananas 1kg', 1.60, 5, 10, 'Fruit & Vegetables' UNION ALL
    SELECT 'Orange Juice 1L', 2.50, 60, 10, 'Beverages' UNION ALL
    SELECT 'Mineral Water 1.5L', 0.80, 365, 20, 'Beverages' UNION ALL
    SELECT 'Rice 5kg', 8.90, 500, 5, 'Pantry' UNION ALL
    SELECT 'Pasta 500g', 1.40, 400, 10, 'Pantry' UNION ALL
    SELECT 'Canned Tomatoes', 1.10, 700, 10, 'Pantry' UNION ALL
    SELECT 'Sea Salt 500g', 0.90, NULL, 10, 'Pantry'
) v
JOIN categories c ON c.category_name = v.category_name
WHERE NOT EXISTS (SELECT 1 FROM products p WHERE p.product_name = v.product_name);

INSERT INTO inventory_batches (product_id, quantity, low_stock_threshold, restock_date, expiration_date, received_quantity)
SELECT p.product_id, v.quantity, v.threshold,
       IF(v.restock_days IS NULL, NULL, DATE_SUB(CURRENT_DATE, INTERVAL v.restock_days DAY)),
       IF(v.expiry_days IS NULL, NULL, DATE_ADD(CURRENT_DATE, INTERVAL v.expiry_days DAY)),
       v.quantity
FROM (
    SELECT 'Fresh Milk 1L' product_name, 6 quantity, 10 threshold, 3 restock_days, 4 expiry_days UNION ALL
    SELECT 'Yogurt 4-pack', 40, 10, 6, 10 UNION ALL
    SELECT 'Cheddar Cheese 200g', 25, 10, 12, 40 UNION ALL
    SELECT 'Cream 250ml', 8, 10, 15, -2 UNION ALL
    SELECT 'White Bread', 30, 10, 1, 2 UNION ALL
    SELECT 'Croissant', 4, 10, 1, 1 UNION ALL
    SELECT 'Apples 1kg', 50, 10, 5, 9 UNION ALL
    SELECT 'Bananas 1kg', 35, 10, 5, 5 UNION ALL
    SELECT 'Orange Juice 1L', 60, 10, 20, 60 UNION ALL
    SELECT 'Mineral Water 1.5L', 120, 20, 30, 365 UNION ALL
    SELECT 'Rice 5kg', 0, 5, 45, 500 UNION ALL
    SELECT 'Pasta 500g', 80, 10, 25, 400 UNION ALL
    SELECT 'Canned Tomatoes', 70, 10, 25, 700 UNION ALL
    SELECT 'Sea Salt 500g', 45, 10, NULL, NULL
) v
JOIN products p ON p.product_name = v.product_name
WHERE NOT EXISTS (SELECT 1 FROM inventory_batches b WHERE b.product_id = p.product_id AND b.discarded_at IS NULL);

-- Three sample orders, one for each status, shown only when demo accounts exist.
INSERT INTO orders (customer_id, order_date, status, total_amount, delivery_address, deliveryman_id)
SELECT customer.user_id, TIMESTAMP(DATE_SUB(CURRENT_DATE, INTERVAL 3 DAY), '12:00:00'),
       'DELIVERED', 5.10, '12 Example Street, District 1', courier.user_id
FROM accounts customer JOIN accounts courier ON courier.username = 'delivery1' AND courier.role = 'DELIVERYMAN' AND courier.active = TRUE AND courier.deleted_at IS NULL
WHERE customer.username = 'jamie' AND customer.role = 'CUSTOMER' AND customer.active = TRUE AND customer.deleted_at IS NULL
  AND NOT EXISTS (SELECT 1 FROM orders o WHERE o.customer_id = customer.user_id AND o.status = 'DELIVERED'
                  AND o.total_amount = 5.10 AND o.delivery_address = '12 Example Street, District 1'
                  AND o.order_date = TIMESTAMP(DATE_SUB(CURRENT_DATE, INTERVAL 3 DAY), '12:00:00'));

INSERT INTO orders (customer_id, order_date, status, total_amount, delivery_address, deliveryman_id)
SELECT customer.user_id, DATE_SUB(TIMESTAMP(CURRENT_DATE, '00:00:00'), INTERVAL 2 HOUR),
       'PENDING', 8.30, '45 Sample Avenue, District 3', NULL
FROM accounts customer
WHERE customer.username = 'riley' AND customer.role = 'CUSTOMER' AND customer.active = TRUE AND customer.deleted_at IS NULL
  AND NOT EXISTS (SELECT 1 FROM orders o WHERE o.customer_id = customer.user_id AND o.status = 'PENDING'
                  AND o.total_amount = 8.30 AND o.delivery_address = '45 Sample Avenue, District 3'
                  AND o.order_date = DATE_SUB(TIMESTAMP(CURRENT_DATE, '00:00:00'), INTERVAL 2 HOUR));

INSERT INTO orders (customer_id, order_date, status, total_amount, delivery_address, deliveryman_id)
SELECT customer.user_id, TIMESTAMP(DATE_SUB(CURRENT_DATE, INTERVAL 1 DAY), '12:00:00'),
       'BEING_DELIVERED', 6.10, '12 Example Street, District 1', courier.user_id
FROM accounts customer JOIN accounts courier ON courier.username = 'delivery1' AND courier.role = 'DELIVERYMAN' AND courier.active = TRUE AND courier.deleted_at IS NULL
WHERE customer.username = 'jamie' AND customer.role = 'CUSTOMER' AND customer.active = TRUE AND customer.deleted_at IS NULL
  AND NOT EXISTS (SELECT 1 FROM orders o WHERE o.customer_id = customer.user_id AND o.status = 'BEING_DELIVERED'
                  AND o.total_amount = 6.10 AND o.delivery_address = '12 Example Street, District 1');

INSERT INTO order_items (order_id, product_id, quantity, unit_price)
SELECT o.order_id, p.product_id, v.quantity, v.unit_price
FROM (
    SELECT 'jamie' username, 'DELIVERED' status, 5.10 total_amount, '12 Example Street, District 1' address,
           3 day_offset, '12:00:00' order_time, 'Fresh Milk 1L' product_name, 2 quantity, 1.80 unit_price UNION ALL
    SELECT 'jamie', 'DELIVERED', 5.10, '12 Example Street, District 1', 3, '12:00:00', 'White Bread', 1, 1.50 UNION ALL
    SELECT 'riley', 'PENDING', 8.30, '45 Sample Avenue, District 3', 1, '22:00:00', 'Apples 1kg', 2, 2.90 UNION ALL
    SELECT 'riley', 'PENDING', 8.30, '45 Sample Avenue, District 3', 1, '22:00:00', 'Orange Juice 1L', 1, 2.50 UNION ALL
    SELECT 'jamie', 'BEING_DELIVERED', 6.10, '12 Example Street, District 1', 1, '12:00:00', 'Pasta 500g', 2, 1.40 UNION ALL
    SELECT 'jamie', 'BEING_DELIVERED', 6.10, '12 Example Street, District 1', 1, '12:00:00', 'Canned Tomatoes', 3, 1.10
) v
JOIN accounts customer ON customer.username = v.username AND customer.role = 'CUSTOMER' AND customer.active = TRUE AND customer.deleted_at IS NULL
JOIN products p ON p.product_name = v.product_name
JOIN orders o ON o.customer_id = customer.user_id AND o.status = v.status
              AND o.total_amount = v.total_amount AND o.delivery_address = v.address
              AND o.order_date = TIMESTAMP(DATE_SUB(CURRENT_DATE, INTERVAL v.day_offset DAY), v.order_time)
WHERE NOT EXISTS (SELECT 1 FROM order_items oi WHERE oi.order_id = o.order_id AND oi.product_id = p.product_id);

COMMIT;
