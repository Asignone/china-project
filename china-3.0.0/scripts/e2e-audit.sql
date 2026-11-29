-- ============================================================================
--  执瓷 · 验收数据审计（只读）
--
--  用途：查看 `scripts/e2e-chain.mjs` 产生的验收数据规模与状态，
--        为"要不要清理""某单为什么卡住"提供事实依据。
--
--  ★ 本文件**只做 SELECT**，不含任何 DELETE / UPDATE。
--    验收订单是真实业务记录（走的是正式状态机），是否清理由负责人决定；
--    演示用种子数据另有标识（order_no LIKE 'ZCDEMO%'），不要与 E2E 数据混淆。
--
--  用法：
--    mysql ... china < scripts/e2e-audit.sql
-- ============================================================================

SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;

SELECT '=== 1. 验收订单总量（client_request_id 以 e2e- 开头） ===' AS section;
SELECT COUNT(*)                                                  AS e2e_orders,
       SUM(status = 'completed')                                 AS completed,
       SUM(status = 'paid')                                      AS paid,
       SUM(status = 'shipped')                                   AS shipped,
       SUM(status = 'unpaid')                                    AS unpaid,
       SUM(status = 'cancelled')                                 AS cancelled,
       SUM(payable_amount)                                       AS payable_sum
FROM orders
WHERE client_request_id LIKE 'e2e-%';

SELECT '=== 2. 逐单明细（含卡在 paid/shipped 的未闭环单） ===' AS section;
SELECT order_no, client_request_id, status, payable_amount, paid_amount,
       created_at, paid_at, completed_at, buyer_note
FROM orders
WHERE client_request_id LIKE 'e2e-%'
ORDER BY id;

SELECT '=== 3. 未闭环的验收订单（paid / shipped 且超过 1 小时） ===' AS section;
SELECT order_no, status, TIMESTAMPDIFF(MINUTE, created_at, NOW()) AS minutes_ago
FROM orders
WHERE client_request_id LIKE 'e2e-%'
  AND status IN ('paid', 'shipped')
ORDER BY id;

SELECT '=== 4. 验收产生的评价 ===' AS section;
SELECT COUNT(*) AS e2e_reviews
FROM product_review
WHERE content LIKE '[E2E]%';

SELECT '=== 5. 演示种子订单（对照组，不属于 E2E） ===' AS section;
SELECT status, COUNT(*) AS cnt
FROM orders
WHERE order_no LIKE 'ZCDEMO%'
GROUP BY status
ORDER BY FIELD(status, 'unpaid', 'paid', 'shipped', 'completed', 'cancelled', 'refunding', 'closed');

SELECT '=== 6. 两类数据的合计（决定是否清理时的分母） ===' AS section;
SELECT
  (SELECT COUNT(*) FROM orders WHERE client_request_id LIKE 'e2e-%')  AS e2e_orders,
  (SELECT COUNT(*) FROM orders WHERE order_no LIKE 'ZCDEMO%')         AS seed_orders,
  (SELECT COUNT(*) FROM orders)                                       AS all_orders;
