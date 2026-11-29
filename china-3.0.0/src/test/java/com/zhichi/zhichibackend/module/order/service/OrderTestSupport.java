package com.zhichi.zhichibackend.module.order.service;

import com.zhichi.zhichibackend.common.auth.Identity;
import com.zhichi.zhichibackend.common.security.PhoneCipher;
import com.zhichi.zhichibackend.config.OrderProperties;
import com.zhichi.zhichibackend.config.TestGuards;
import com.zhichi.zhichibackend.module.order.mapper.OrderMapper;
import com.zhichi.zhichibackend.module.payment.mapper.PaymentMapper;
import org.springframework.dao.DuplicateKeyException;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 订单/支付单测的共享夹具（W6-4）。
 *
 * <p><b>为什么单独抽出来</b>：订单服务的规则（计价、库存、状态、幂等、券）与支付服务的规则
 * （幂等、超时、归属）共用同一套数据形态；两份内存 mapper 各写一遍，迟早出现
 * "订单测试过了、支付测试因为假数据不同而漏判"。
 *
 * <p><b>内存实现刻意复现的 SQL 语义</b>（不追求的：行锁、隔离级别）：
 * <ul>
 *   <li>{@code decrementStock} 是条件扣减：不足返回 0；</li>
 *   <li>{@code insertOrder} 命中 {@code (buyer, clientRequestId)} 抛 {@link DuplicateKeyException}；</li>
 *   <li>{@code updateStatus} / {@code markPaid} 带源状态谓词：不符返回 0；</li>
 *   <li>{@code insertTransaction} 命中 {@code request_id} 抛 {@link DuplicateKeyException}。</li>
 * </ul>
 */
public final class OrderTestSupport {

    public static final long BUYER = 701L;
    public static final long OTHER = 702L;
    public static final long SHOP_A = 11L;
    public static final long SHOP_B = 12L;
    public static final long PRODUCT_A = 1001L;
    public static final long PRODUCT_B = 1002L;
    public static final long ADDRESS_ID = 9001L;
    public static final long COUPON_ID = 8001L;
    public static final long TEMPLATE_ID = 7001L;

    private OrderTestSupport() {
    }

    public static OrderProperties properties(Duration payExpire) {
        OrderProperties props = new OrderProperties();
        props.setPayExpire(payExpire);
        return props;
    }

    public static ObjectMapper objectMapper() {
        return new ObjectMapper();
    }

    public static PhoneCipher phoneCipher() {
        return new PhoneCipher(TestGuards.guard(TestGuards.auth()));
    }

    public static Identity identity(long userId) {
        return new Identity() {
            @Override
            public long id() {
                return userId;
            }

            @Override
            public String userNo() {
                return "U" + userId;
            }

            @Override
            public List<String> roles() {
                return List.of("customer");
            }

            @Override
            public boolean hasRole(String role) {
                return false;
            }

            @Override
            public String jti() {
                return "jti-" + userId;
            }
        };
    }

    /** 常用下单请求体。 */
    public static Map<String, Object> createBody(String requestId, long productId, int quantity) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("client_request_id", requestId);
        body.put("items", List.of(Map.of("product_id", productId, "quantity", quantity)));
        body.put("address_id", ADDRESS_ID);
        return body;
    }

    /* ============================================================ 订单 mapper */

    public static class FakeOrderMapper implements OrderMapper {

        public final Map<Long, OrderRow> orders = new LinkedHashMap<>();
        public final List<ShopOrderRow> shopOrders = new ArrayList<>();
        public final List<ItemRow> items = new ArrayList<>();
        public final List<StatusLogRow> logs = new ArrayList<>();
        public final Map<Long, ProductRow> products = new HashMap<>();
        public final Map<Long, AddressRow> addresses = new HashMap<>();
        public final Map<Long, CouponRow> coupons = new HashMap<>();
        public final Map<Long, CouponTemplateRow> templates = new HashMap<>();
        public final Set<String> rejectedPolicies = new HashSet<>();
        /** orderId → 该单店铺的成员 userId 集合 */
        public final Map<Long, Set<Long>> orderMembers = new HashMap<>();
        /** 是否在插入订单时抛唯一键冲突（模拟并发同键）。 */
        public boolean throwDuplicateOnInsert = false;

        private long orderSeq = 1;
        private long shopOrderSeq = 1;

        public FakeOrderMapper() {
            ProductRow a = new ProductRow();
            a.setId(PRODUCT_A);
            a.setProductNo("ZC1001");
            a.setShopId(SHOP_A);
            a.setShopName("青瓷小铺");
            a.setTitle("青花盖碗");
            a.setPrice(new BigDecimal("100.00"));
            a.setInventory(5);
            a.setStockMode("spot");
            a.setStatus("on_sale");
            a.setShopStatus("active");
            products.put(PRODUCT_A, a);

            ProductRow b = new ProductRow();
            b.setId(PRODUCT_B);
            b.setProductNo("ZC1002");
            b.setShopId(SHOP_B);
            b.setShopName("汝窑工坊");
            b.setTitle("天青杯");
            b.setPrice(new BigDecimal("50.50"));
            b.setInventory(2);
            b.setStockMode("spot");
            b.setStatus("on_sale");
            b.setShopStatus("active");
            products.put(PRODUCT_B, b);

            AddressRow address = new AddressRow();
            address.setId(ADDRESS_ID);
            address.setUserId(BUYER);
            address.setReceiverName("张三");
            address.setPhoneEncrypted(new byte[]{1, 2, 3});
            address.setProvince("江西省");
            address.setCity("景德镇市");
            address.setDistrict("珠山区");
            address.setDetail("陶溪川 1 号");
            addresses.put(ADDRESS_ID, address);

            CouponRow coupon = new CouponRow();
            coupon.setId(COUPON_ID);
            coupon.setUserId(BUYER);
            coupon.setTemplateId(TEMPLATE_ID);
            coupon.setStatus("unused");
            coupon.setExpiresAt(LocalDateTime.now().plusDays(7));
            coupons.put(COUPON_ID, coupon);

            CouponTemplateRow template = new CouponTemplateRow();
            template.setId(TEMPLATE_ID);
            template.setCouponType("full");
            template.setThresholdAmount(new BigDecimal("100.00"));
            template.setDiscountValue(new BigDecimal("20.00"));
            template.setDiscountUnit("amount_off");
            template.setEnabled(true);
            templates.put(TEMPLATE_ID, template);
        }

        @Override
        public ProductRow selectProduct(long id) {
            return products.get(id);
        }

        @Override
        public ProductRow selectProductForUpdate(long id) {
            return products.get(id);
        }

        @Override
        public int decrementStock(long productId, int quantity) {
            ProductRow product = products.get(productId);
            if (product == null || !"spot".equals(product.getStockMode())
                    || product.getInventory() < quantity) {
                return 0;
            }
            product.setInventory(product.getInventory() - quantity);
            return 1;
        }

        @Override
        public int incrementStock(long productId, int quantity) {
            ProductRow product = products.get(productId);
            if (product == null || !"spot".equals(product.getStockMode())) {
                return 0;
            }
            product.setInventory(product.getInventory() + quantity);
            return 1;
        }

        @Override
        public AddressRow selectAddressOwned(long id, long userId) {
            AddressRow row = addresses.get(id);
            return row != null && row.getUserId() == userId ? row : null;
        }

        @Override
        public CouponRow selectUserCouponForUpdate(long id, long userId) {
            CouponRow row = coupons.get(id);
            return row != null && row.getUserId() == userId ? row : null;
        }

        @Override
        public CouponTemplateRow selectCouponTemplate(long id) {
            return templates.get(id);
        }

        @Override
        public int countRejectedPolicy(long shopId, long templateId) {
            return rejectedPolicies.contains(shopId + ":" + templateId) ? 1 : 0;
        }

        @Override
        public Long selectOrderIdByBuyerRequest(long userId, String clientRequestId) {
            return orders.values().stream()
                    .filter(o -> o.getBuyerUserId() == userId
                            && clientRequestId.equals(o.getClientRequestId()))
                    .map(OrderRow::getId)
                    .findFirst().orElse(null);
        }

        @Override
        public int insertOrder(OrderRow row) {
            if (throwDuplicateOnInsert) {
                throw new DuplicateKeyException("uk_buyer_request");
            }
            boolean dup = orders.values().stream().anyMatch(o ->
                    o.getBuyerUserId().equals(row.getBuyerUserId())
                            && row.getClientRequestId() != null
                            && row.getClientRequestId().equals(o.getClientRequestId()));
            if (dup) {
                throw new DuplicateKeyException("uk_buyer_request");
            }
            row.setId(orderSeq++);
            row.setCreatedAt(LocalDateTime.now());
            orders.put(row.getId(), row);
            return 1;
        }

        @Override
        public int insertShopOrder(ShopOrderRow row) {
            row.setId(shopOrderSeq++);
            row.setCreatedAt(LocalDateTime.now());
            row.setSettleStatus("pending");
            shopOrders.add(row);
            return 1;
        }

        @Override
        public int insertOrderItem(ItemRow row) {
            row.setId((long) (items.size() + 1));
            items.add(row);
            return 1;
        }

        @Override
        public int insertStatusLog(StatusLogRow row) {
            row.setId((long) (logs.size() + 1));
            row.setCreatedAt(LocalDateTime.now());
            logs.add(row);
            return 1;
        }

        @Override
        public int markCouponUsed(long couponId, long userId, long orderId) {
            CouponRow coupon = coupons.get(couponId);
            if (coupon == null || coupon.getUserId() != userId || !"unused".equals(coupon.getStatus())) {
                return 0;
            }
            coupon.setStatus("used");
            return 1;
        }

        @Override
        public int insertCouponRedemption(long couponId, long orderId, BigDecimal discountAmount) {
            return 1;
        }

        @Override
        public int updateStatus(long orderId, String fromStatus, String toStatus,
                                LocalDateTime paidAt, LocalDateTime cancelledAt, LocalDateTime completedAt) {
            OrderRow order = orders.get(orderId);
            if (order == null || !fromStatus.equals(order.getStatus())) {
                return 0;
            }
            order.setStatus(toStatus);
            if (paidAt != null) {
                order.setPaidAt(paidAt);
            }
            if (cancelledAt != null) {
                order.setCancelledAt(cancelledAt);
            }
            if (completedAt != null) {
                order.setCompletedAt(completedAt);
            }
            return 1;
        }

        @Override
        public int markPaid(long orderId, LocalDateTime paidAt, BigDecimal paidAmount) {
            OrderRow order = orders.get(orderId);
            if (order == null || !"unpaid".equals(order.getStatus())) {
                return 0;
            }
            order.setStatus("paid");
            order.setPaidAt(paidAt);
            order.setPaidAmount(paidAmount);
            return 1;
        }

        @Override
        public int updateShopOrderStatus(long orderId, String toStatus,
                                         LocalDateTime shippedAt, LocalDateTime completedAt) {
            for (ShopOrderRow row : shopOrders) {
                if (row.getOrderId() == orderId) {
                    row.setStatus(toStatus);
                    if (shippedAt != null) {
                        row.setShippedAt(shippedAt);
                    }
                    if (completedAt != null) {
                        row.setCompletedAt(completedAt);
                    }
                }
            }
            return 1;
        }

        @Override
        public int updateNoteAndSnapshot(OrderRow row) {
            OrderRow current = orders.get(row.getId());
            if (current == null || !"unpaid".equals(current.getStatus())) {
                return 0;
            }
            current.setBuyerNote(row.getBuyerNote());
            current.setReceiverName(row.getReceiverName());
            current.setReceiverPhone(row.getReceiverPhone());
            current.setReceiverProvince(row.getReceiverProvince());
            current.setReceiverCity(row.getReceiverCity());
            current.setReceiverDistrict(row.getReceiverDistrict());
            current.setReceiverDetail(row.getReceiverDetail());
            return 1;
        }

        @Override
        public OrderRow selectOrderByNo(String orderNo) {
            return orders.values().stream().filter(o -> orderNo.equals(o.getOrderNo()))
                    .findFirst().orElse(null);
        }

        @Override
        public OrderRow selectOrderById(long id) {
            return orders.get(id);
        }

        @Override
        public OrderRow selectOrderForUpdate(String orderNo) {
            return selectOrderByNo(orderNo);
        }

        @Override
        public List<ShopOrderRow> selectShopOrders(long orderId) {
            return shopOrders.stream().filter(r -> r.getOrderId() == orderId).toList();
        }

        @Override
        public List<ItemRow> selectItems(long orderId) {
            List<Long> shopOrderIds = shopOrders.stream()
                    .filter(r -> r.getOrderId() == orderId)
                    .map(ShopOrderRow::getId)
                    .toList();
            return items.stream().filter(i -> shopOrderIds.contains(i.getShopOrderId())).toList();
        }

        @Override
        public List<Long> selectShopIdsOfOrder(long orderId) {
            return shopOrders.stream().filter(r -> r.getOrderId() == orderId)
                    .map(ShopOrderRow::getShopId).toList();
        }

        @Override
        public int countMemberAmongShops(long orderId, long userId) {
            Set<Long> members = orderMembers.getOrDefault(orderId, Set.of());
            return members.contains(userId) ? 1 : 0;
        }

        @Override
        public int revertCoupon(long orderId) {
            int reverted = 0;
            for (CouponRow coupon : coupons.values()) {
                if ("used".equals(coupon.getStatus())) {
                    coupon.setStatus("unused");
                    reverted++;
                }
            }
            return reverted;
        }

        @Override
        public int reverseRedemption(long orderId) {
            return 1;
        }

        @Override
        public List<StatusLogRow> selectStatusLogs(long orderId) {
            return logs.stream().filter(l -> l.getOrderId() == orderId)
                    .sorted(Comparator.comparing(StatusLogRow::getId)).toList();
        }

        /* ---------------- 列表（P0-1 读侧）：与真实 SQL 的过滤/排序口径保持一致 ---------------- */

        @Override
        public List<OrderRow> selectForBuyer(long userId, String status, int offset, int limit) {
            return page(orders.values().stream()
                    .filter(o -> o.getBuyerUserId() != null && o.getBuyerUserId() == userId)
                    .filter(o -> status == null || status.equals(o.getStatus()))
                    .toList(), offset, limit);
        }

        @Override
        public long countForBuyer(long userId, String status) {
            return orders.values().stream()
                    .filter(o -> o.getBuyerUserId() != null && o.getBuyerUserId() == userId)
                    .filter(o -> status == null || status.equals(o.getStatus()))
                    .count();
        }

        @Override
        public List<OrderRow> selectForSeller(long userId, String status, int offset, int limit) {
            return page(orders.values().stream()
                    .filter(o -> isSeller(o.getId(), userId))
                    .filter(o -> status == null || status.equals(o.getStatus()))
                    .toList(), offset, limit);
        }

        @Override
        public long countForSeller(long userId, String status) {
            return orders.values().stream()
                    .filter(o -> isSeller(o.getId(), userId))
                    .filter(o -> status == null || status.equals(o.getStatus()))
                    .count();
        }

        @Override
        public List<OrderRow> selectAll(String status, int offset, int limit) {
            return page(orders.values().stream()
                    .filter(o -> status == null || status.equals(o.getStatus()))
                    .toList(), offset, limit);
        }

        @Override
        public long countAll(String status) {
            return orders.values().stream()
                    .filter(o -> status == null || status.equals(o.getStatus()))
                    .count();
        }

        @Override
        public List<ItemRow> selectItemsByOrderIds(List<Long> orderIds) {
            List<Long> shopOrderIds = shopOrders.stream()
                    .filter(r -> orderIds.contains(r.getOrderId()))
                    .map(ShopOrderRow::getId)
                    .toList();
            List<ItemRow> out = new ArrayList<>();
            for (ItemRow item : items) {
                if (shopOrderIds.contains(item.getShopOrderId())) {
                    // 真实 SQL 通过 JOIN shop_orders 带出 orderId，替身同样补齐
                    shopOrders.stream()
                            .filter(so -> so.getId().equals(item.getShopOrderId()))
                            .findFirst()
                            .ifPresent(so -> item.setOrderId(so.getOrderId()));
                    out.add(item);
                }
            }
            return out;
        }

        @Override
        public List<ShopOrderRow> selectShopOrdersByOrderIds(List<Long> orderIds) {
            return shopOrders.stream().filter(r -> orderIds.contains(r.getOrderId())).toList();
        }

        private boolean isSeller(long orderId, long userId) {
            Set<Long> members = orderMembers.getOrDefault(orderId, Set.of());
            return members.contains(userId);
        }

        /** 与 SQL 的 ORDER BY created_at DESC, id DESC + LIMIT/OFFSET 对齐。 */
        private List<OrderRow> page(List<OrderRow> rows, int offset, int limit) {
            List<OrderRow> sorted = new ArrayList<>(rows);
            sorted.sort(Comparator
                    .comparing(OrderRow::getCreatedAt,
                            Comparator.nullsLast(Comparator.naturalOrder()))
                    .thenComparing(OrderRow::getId)
                    .reversed());
            return sorted.stream().skip(Math.max(0, offset)).limit(Math.max(0, limit)).toList();
        }
    }

    /* ============================================================ 支付 mapper */

    public static class FakePaymentMapper implements PaymentMapper {

        public final List<TransactionRow> rows = new ArrayList<>();
        public boolean throwDuplicateOnInsert = false;
        private long seq = 1;

        @Override
        public TransactionRow selectByRequestId(String requestId) {
            return rows.stream().filter(r -> requestId.equals(r.getRequestId()))
                    .findFirst().orElse(null);
        }

        @Override
        public TransactionRow selectSuccessByOrder(long orderId, String provider) {
            return rows.stream()
                    .filter(r -> r.getOrderId() == orderId
                            && provider.equals(r.getProvider())
                            && "success".equals(r.getStatus()))
                    .findFirst().orElse(null);
        }

        @Override
        public int insertTransaction(TransactionRow row) {
            if (throwDuplicateOnInsert
                    || rows.stream().anyMatch(r -> r.getRequestId().equals(row.getRequestId()))) {
                throw new DuplicateKeyException("uk_request_id");
            }
            row.setId(seq++);
            row.setCreatedAt(LocalDateTime.now());
            rows.add(row);
            return 1;
        }
    }
}
