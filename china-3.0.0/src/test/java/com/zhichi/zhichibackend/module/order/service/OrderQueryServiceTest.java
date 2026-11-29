package com.zhichi.zhichibackend.module.order.service;

import com.zhichi.zhichibackend.support.TestMediaResolver;

import com.zhichi.zhichibackend.common.api.PageResult;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.module.order.dto.OrderListQuery;
import com.zhichi.zhichibackend.module.order.mapper.OrderMapper;
import com.zhichi.zhichibackend.module.order.mapper.ShipmentMapper;
import com.zhichi.zhichibackend.module.order.vo.LogisticsVO;
import com.zhichi.zhichibackend.module.order.vo.OrderListVO;
import com.zhichi.zhichibackend.module.order.vo.OrderVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static com.zhichi.zhichibackend.module.order.service.OrderTestSupport.BUYER;
import static com.zhichi.zhichibackend.module.order.service.OrderTestSupport.OTHER;
import static com.zhichi.zhichibackend.module.order.service.OrderTestSupport.SHOP_A;
import static com.zhichi.zhichibackend.module.order.service.OrderTestSupport.SHOP_B;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 订单读侧（P0-1）：列表归属、筛选、分页、详情越权、物流空/有运单。
 *
 * <p>这些用例锁的是"最容易悄悄错"的三件事：
 * <ol>
 *   <li>列表只返回当前身份可见的订单（买家=本人，卖家=本店订单，管理员=全量）；</li>
 *   <li>详情对无关账号返回 404 而不是 403（不泄露订单是否存在）；</li>
 *   <li>未发货订单的物流是 200 + 空数组，不是 501，也不是伪造轨迹。</li>
 * </ol>
 */
class OrderQueryServiceTest {

    private OrderTestSupport.FakeOrderMapper orderMapper;
    private FakeShipmentMapper shipmentMapper;
    private OrderQueryService service;

    @BeforeEach
    void setUp() {
        orderMapper = new OrderTestSupport.FakeOrderMapper();
        shipmentMapper = new FakeShipmentMapper();
        OrderService orderService = new OrderService(
                orderMapper, OrderTestSupport.properties(Duration.ofMinutes(30)),
                OrderTestSupport.phoneCipher(), OrderTestSupport.objectMapper(),
                new OrderExpiryService(orderMapper), TestMediaResolver.create());
        service = new OrderQueryService(orderMapper, shipmentMapper, orderService, TestMediaResolver.create());
    }

    /* ============================================================ 列表 */

    @Test
    @DisplayName("买家列表：只返回本人订单，别人的订单不可见")
    void buyerListOnlyOwnOrders() {
        seedOrder("ZC001", BUYER, "paid", SHOP_A, null, "100.00");
        seedOrder("ZC002", OTHER, "paid", SHOP_A, null, "200.00");

        PageResult<OrderListVO> page = service.list(BUYER, false, query("buyer", null, 1, 20));

        assertThat(page.getTotal()).isEqualTo(1);
        assertThat(page.getList()).extracting(OrderListVO::getOrderNo).containsExactly("ZC001");
    }

    @Test
    @DisplayName("卖家列表：按店铺成员关系返回，买家身份看不到别人买的同一单")
    void sellerListByShopMembership() {
        seedOrder("ZC003", OTHER, "paid", SHOP_A, OTHER, "300.00");

        PageResult<OrderListVO> asSeller = service.list(OTHER, false, query("seller", null, 1, 20));
        PageResult<OrderListVO> asBuyer = service.list(BUYER, false, query("buyer", null, 1, 20));

        assertThat(asSeller.getList()).extracting(OrderListVO::getOrderNo).containsExactly("ZC003");
        assertThat(asBuyer.getTotal()).isZero();
    }

    @Test
    @DisplayName("管理员列表：忽略 as，返回全量")
    void adminListSeesAll() {
        seedOrder("ZC004", BUYER, "paid", SHOP_A, null, "100.00");
        seedOrder("ZC005", OTHER, "shipped", SHOP_B, null, "200.00");

        PageResult<OrderListVO> page = service.list(BUYER, true, query("seller", null, 1, 20));

        assertThat(page.getTotal()).isEqualTo(2);
    }

    @Test
    @DisplayName("状态筛选只接受库值；分页 offset/limit 生效")
    void statusFilterAndPagination() {
        seedOrder("ZC006", BUYER, "paid", SHOP_A, null, "10.00");
        seedOrder("ZC007", BUYER, "shipped", SHOP_A, null, "20.00");
        seedOrder("ZC008", BUYER, "completed", SHOP_A, null, "30.00");

        assertThat(service.list(BUYER, false, query("buyer", "paid", 1, 20)).getTotal()).isEqualTo(1);

        PageResult<OrderListVO> second = service.list(BUYER, false, query("buyer", null, 2, 2));
        assertThat(second.getTotal()).isEqualTo(3);
        assertThat(second.getList()).hasSize(1);
    }

    @Test
    @DisplayName("非法状态别名（done/afterSale）直接 400，后端不做兼容映射")
    void legacyStatusAliasRejected() {
        assertThatThrownBy(() -> query("buyer", "done", 1, 20).getStatus())
                .isInstanceOf(BizException.class);
        assertThatThrownBy(() -> query("buyer", "afterSale", 1, 20))
                .isInstanceOf(BizException.class);
    }

    @Test
    @DisplayName("page_size 超过 50 被截断，page 小于 1 归 1")
    void pageBounds() {
        OrderListQuery q = query("buyer", null, 0, 999);
        assertThat(q.getPage()).isEqualTo(1);
        assertThat(q.getPageSize()).isEqualTo(50);
        assertThat(q.offset()).isZero();
    }

    @Test
    @DisplayName("列表金额取库值，不在读侧重算")
    void listAmountsComeFromDb() {
        seedOrder("ZC009", BUYER, "paid", SHOP_A, null, "123.45");

        OrderListVO vo = service.list(BUYER, false, query("buyer", null, 1, 20)).getList().get(0);

        assertThat(vo.getPayableAmount()).isEqualByComparingTo("123.45");
        assertThat(vo.getItems()).hasSize(1);
        assertThat(vo.getShops()).extracting("shopId").containsExactly(String.valueOf(SHOP_A));
    }

    /* ============================================================ 详情 */

    @Test
    @DisplayName("详情：买家本人可看；无关账号 404；店铺成员可看")
    void detailVisibility() {
        seedOrder("ZC010", BUYER, "paid", SHOP_A, OTHER, "100.00");

        OrderVO asBuyer = service.detail(BUYER, false, "ZC010");
        assertThat(asBuyer.getOrderNo()).isEqualTo("ZC010");
        assertThat(asBuyer.getStatus()).isEqualTo("paid");

        OrderVO asMember = service.detail(OTHER, false, "ZC010");
        assertThat(asMember.getOrderNo()).isEqualTo("ZC010");

        long stranger = 999L;
        assertThatThrownBy(() -> service.detail(stranger, false, "ZC010"))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("订单");

        assertThat(service.detail(stranger, true, "ZC010").getOrderNo()).isEqualTo("ZC010");
    }

    @Test
    @DisplayName("详情：订单不存在 404")
    void detailNotFound() {
        assertThatThrownBy(() -> service.detail(BUYER, false, "NOT_EXIST"))
                .isInstanceOf(BizException.class);
    }

    /* ============================================================ 物流 */

    @Test
    @DisplayName("物流：未发货返回 200 + shipped=false + 空数组，绝不 501")
    void logisticsNotShipped() {
        seedOrder("ZC011", BUYER, "paid", SHOP_A, null, "100.00");

        LogisticsVO vo = service.logistics(BUYER, false, "ZC011");

        assertThat(vo.isShipped()).isFalse();
        assertThat(vo.getShipments()).isEmpty();
        assertThat(vo.getOrderNo()).isEqualTo("ZC011");
    }

    @Test
    @DisplayName("物流：按运单分组返回真实轨迹，不跨运单串行")
    void logisticsGroupedByShipment() {
        long orderId = seedOrder("ZC012", BUYER, "shipped", SHOP_A, null, "100.00");
        long shopOrderId = orderMapper.selectShopOrders(orderId).get(0).getId();

        long s1 = shipmentMapper.add(shopOrderId, SHOP_A, "青瓷小铺", "SF", "SF001", "in_transit");
        long s2 = shipmentMapper.add(shopOrderId, SHOP_A, "青瓷小铺", "JD", "JD002", "created");
        shipmentMapper.addTrack(s1, "picked_up", "已揽收", LocalDateTime.now().minusHours(3));
        shipmentMapper.addTrack(s1, "in_transit", "运输中", LocalDateTime.now().minusHours(1));
        shipmentMapper.addTrack(s2, "created", "已建单", LocalDateTime.now().minusHours(2));

        LogisticsVO vo = service.logistics(BUYER, false, "ZC012");

        assertThat(vo.isShipped()).isTrue();
        assertThat(vo.getShipments()).hasSize(2);
        assertThat(vo.getShipments().get(0).getTracks())
                .extracting("status").containsExactly("picked_up", "in_transit");
        assertThat(vo.getShipments().get(1).getTracks())
                .extracting("status").containsExactly("created");
    }

    /* ============================================================ 夹具 */

    private OrderListQuery query(String as, String status, int page, int pageSize) {
        OrderListQuery q = new OrderListQuery();
        q.setAs(as);
        q.setStatus(status);
        q.setPage(page);
        q.setPageSize(pageSize);
        return q;
    }

    /**
     * 造一单：主单 + 1 个子单 + 1 个商品行；memberId 非空时登记为该店铺成员。
     *
     * @return 主订单 id
     */
    private long seedOrder(String orderNo, long buyerId, String status, long shopId,
                           Long memberId, String payable) {
        BigDecimal amount = new BigDecimal(payable);

        OrderMapper.OrderRow order = new OrderMapper.OrderRow();
        order.setOrderNo(orderNo);
        order.setBuyerUserId(buyerId);
        order.setStatus(status);
        order.setGoodsAmount(amount);
        order.setCouponDiscountAmount(BigDecimal.ZERO);
        order.setShippingFee(BigDecimal.ZERO);
        order.setPayableAmount(amount);
        order.setPaidAmount(BigDecimal.ZERO);
        order.setRefundedAmount(BigDecimal.ZERO);
        order.setItemCount(1);
        order.setBuyerNote("");
        order.setReceiverName("张三");
        order.setReceiverProvince("江西省");
        order.setReceiverCity("景德镇市");
        order.setReceiverDistrict("珠山区");
        order.setReceiverDetail("陶溪川 1 号");
        orderMapper.insertOrder(order);

        OrderMapper.ShopOrderRow shopOrder = new OrderMapper.ShopOrderRow();
        shopOrder.setShopOrderNo("SO" + orderNo);
        shopOrder.setOrderId(order.getId());
        shopOrder.setShopId(shopId);
        shopOrder.setShopName("青瓷小铺");
        shopOrder.setStatus(status);
        shopOrder.setGoodsAmount(amount);
        shopOrder.setDiscountAmount(BigDecimal.ZERO);
        shopOrder.setShippingFee(BigDecimal.ZERO);
        shopOrder.setPayableAmount(amount);
        orderMapper.insertShopOrder(shopOrder);

        OrderMapper.ItemRow item = new OrderMapper.ItemRow();
        item.setShopOrderId(shopOrder.getId());
        item.setProductId(1001L);
        item.setTitleSnapshot("青花盖碗");
        item.setCoverSnapshot("media/cover.jpg");
        item.setShopNameSnapshot("青瓷小铺");
        item.setUnitPrice(amount);
        item.setQuantity(1);
        item.setLineAmount(amount);
        orderMapper.insertOrderItem(item);

        if (memberId != null) {
            orderMapper.orderMembers.computeIfAbsent(order.getId(), k -> new java.util.HashSet<>())
                    .add(memberId);
        }
        return order.getId();
    }

    /** 物流 mapper 的内存替身：只实现读侧。 */
    static class FakeShipmentMapper implements ShipmentMapper {

        private final List<ShipmentRow> shipments = new ArrayList<>();
        private final List<TrackRow> tracks = new ArrayList<>();
        private long seq = 1;

        long add(long shopOrderId, long shopId, String shopName, String carrier,
                 String trackingNo, String status) {
            ShipmentRow row = new ShipmentRow();
            row.setId(seq++);
            row.setShopOrderId(shopOrderId);
            row.setShopId(shopId);
            row.setShopName(shopName);
            row.setCarrierCode(carrier);
            row.setCarrierName(carrier);
            row.setTrackingNo(trackingNo);
            row.setStatus(status);
            row.setShippedAt(LocalDateTime.now());
            shipments.add(row);
            return row.getId();
        }

        void addTrack(long shipmentId, String code, String desc, LocalDateTime at) {
            TrackRow row = new TrackRow();
            row.setId((long) (tracks.size() + 1));
            row.setShipmentId(shipmentId);
            row.setEventCode(code);
            row.setDescription(desc);
            row.setOccurredAt(at);
            tracks.add(row);
        }

        @Override
        public List<ShipmentRow> selectByOrderId(long orderId) {
            // 替身不做 orders→shop_orders 联查：调用方只用一单，直接返回全部
            return shipments;
        }

        @Override
        public List<TrackRow> selectTracksByShipmentIds(List<Long> shipmentIds) {
            return tracks.stream()
                    .filter(t -> shipmentIds.contains(t.getShipmentId()))
                    .sorted((a, b) -> a.getOccurredAt().compareTo(b.getOccurredAt()))
                    .toList();
        }
    }
}
