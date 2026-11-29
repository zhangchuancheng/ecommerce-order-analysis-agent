-- 两笔同金额订单用于区分按订单去重和按金额去重。7 月数据也覆盖月末边界。
INSERT INTO orders (id, user_id, total_amount, status, order_date) VALUES
(101, 1, 100.00, 'completed', '2025-07-01 00:00:00'),
(102, 2, 100.00, 'completed', '2025-07-02 10:00:00');
-- 同笔订单中的两条 T恤衫明细来自不同单价。
INSERT INTO order_items (order_id, product_id, quantity, unit_price) VALUES
(101, 2, 1, 65.00), (101, 2, 1, 35.00),
(102, 2, 1, 80.00), (102, 5, 1, 20.00);
