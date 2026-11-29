package com.zhichi.zhichibackend.module.order.mapper;

import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 订单域读写（W6-4）。
 *
 * <p><b>三条并发约定</b>（缺一条就会写出"超卖 / 双单 / 状态回退"）：
 * <ol>
 *   <li>下单：商品行用 {@link #selectProductForUpdate} 加锁，再 {@link #decrementStock}
 *       条件扣减（{@code inventory >= ?}），0 行即库存不足——不靠"先查后写"；</li>
 *   <li>状态流转：{@link #selectOrderForUpdate} 锁主单，再 {@link #updateStatus}
 *       带 {@code from_status} 谓词，0 行即"状态已被并发改变"→ 409；</li>
 *   <li>幂等：{@code (buyer_user_id, client_request_id)} 唯一键仲裁，
 *       命中后 {@link #selectOrderIdByBuyerRequest} 回查原单（不产生第二单）。</li>
 * </ol>
 *
 * <p><b>金额一律 BigDecimal</b>；{@code order_item.product_snapshot} 是 JSON 列，
 * 由服务层序列化成字符串后按 JSON 写入（{@code CAST(... AS JSON)} 由 MySQL 隐式完成）。
 */
@Mapper
public interface OrderMapper {

    /* ---------------- 下单前置读 ---------------- */

    ProductRow selectProduct(@Param("id") long id);

    /** 扣库存前锁住商品行（同商品的并发下单被串行化）。 */
    ProductRow selectProductForUpdate(@Param("id") long id);

    /**
     * 条件扣减库存（现货模式）。
     *
     * @return 1 = 扣减成功；0 = 库存不足或非现货
     */
    int decrementStock(@Param("productId") long productId, @Param("quantity") int quantity);

    /** 取消/关单回补库存（只对现货模式生效）。 */
    int incrementStock(@Param("productId") long productId, @Param("quantity") int quantity);

    AddressRow selectAddressOwned(@Param("id") long id, @Param("userId") long userId);

    /** 领券行加锁：与 W6-3 的领券共用同一张表，锁顺序固定（先商品后券，避免死锁）。 */
    CouponRow selectUserCouponForUpdate(@Param("id") long id, @Param("userId") long userId);

    CouponTemplateRow selectCouponTemplate(@Param("id") long id);

    /** 店铺对该券的接受设置：accepted=0 的行数（>0 表示本单里有店铺不接受该券）。 */
    int countRejectedPolicy(@Param("shopId") long shopId, @Param("templateId") long templateId);

    /** 幂等回查：同买家同幂等键的订单 id；无则 null。 */
    Long selectOrderIdByBuyerRequest(@Param("userId") long userId,
                                     @Param("clientRequestId") String clientRequestId);

    /* ---------------- 写入 ---------------- */

    int insertOrder(OrderRow row);

    int insertShopOrder(ShopOrderRow row);

    int insertOrderItem(ItemRow row);

    int insertStatusLog(StatusLogRow row);

    int markCouponUsed(@Param("couponId") long couponId,
                       @Param("userId") long userId,
                       @Param("orderId") long orderId);

    int insertCouponRedemption(@Param("couponId") long couponId,
                               @Param("orderId") long orderId,
                               @Param("discountAmount") BigDecimal discountAmount);

    /**
     * 状态流转（带源状态谓词）。
     *
     * @return 1 = 成功；0 = 源状态已变（调用方转 409）
     */
    int updateStatus(@Param("orderId") long orderId,
                     @Param("fromStatus") String fromStatus,
                     @Param("toStatus") String toStatus,
                     @Param("paidAt") LocalDateTime paidAt,
                     @Param("cancelledAt") LocalDateTime cancelledAt,
                     @Param("completedAt") LocalDateTime completedAt);

    /**
     * 标记已支付（<b>只允许支付流程调用</b>）：带 {@code from_status='unpaid'} 谓词，
     * 同时写 {@code paid_at} 与 {@code paid_amount}。
     *
     * @return 1 = 成功；0 = 状态已不是 unpaid（并发被改）
     */
    int markPaid(@Param("orderId") long orderId,
                 @Param("paidAt") LocalDateTime paidAt,
                 @Param("paidAmount") BigDecimal paidAmount);

    /** 子单状态跟随主单（子单不单独判权，只跟随主单的合法边）。 */
    int updateShopOrderStatus(@Param("orderId") long orderId,
                              @Param("toStatus") String toStatus,
                              @Param("shippedAt") LocalDateTime shippedAt,
                              @Param("completedAt") LocalDateTime completedAt);

    /** 改单：只写备注与收货快照（白名单字段），且只允许 unpaid。 */
    int updateNoteAndSnapshot(OrderRow row);

    /* ---------------- 读（返回体组装） ---------------- */

    OrderRow selectOrderByNo(@Param("orderNo") String orderNo);

    /** 按主键读（幂等命中后回查原单用）。 */
    OrderRow selectOrderById(@Param("id") long id);

    /** 状态流转 / 支付前锁主单。 */
    OrderRow selectOrderForUpdate(@Param("orderNo") String orderNo);

    List<ShopOrderRow> selectShopOrders(@Param("orderId") long orderId);

    List<ItemRow> selectItems(@Param("orderId") long orderId);

    /** 订单涉及的店铺 id（判断"是否本店成员"用）。 */
    List<Long> selectShopIdsOfOrder(@Param("orderId") long orderId);

    /**
     * 该用户是否是订单中<b>任一</b>店铺的有效成员（卖家发货的授权依据）。
     *
     * <p>用 COUNT 而不是"先查店铺列表再逐个判"：一次往返、一个谓词，
     * 不存在"查到一半然后漏判"的分支。
     */
    int countMemberAmongShops(@Param("orderId") long orderId, @Param("userId") long userId);

    /**
     * 取消/关单时把券还回用户（{@code used → unused}，清空 {@code used_order_id}）。
     *
     * <p>为什么必须回退：券在下单事务内就被置为 {@code used}（F-04），
     * 若取消时不管，用户会永久失去一张券——这是资金/权益损失，不是"小瑕疵"。
     *
     * @return 受影响行数（0 表示该单没有券或已回退，幂等）
     */
    int revertCoupon(@Param("orderId") long orderId);

    /** 核销记录打回退时间（{@code reversed_at}），与 {@link #revertCoupon} 同时发生。 */
    int reverseRedemption(@Param("orderId") long orderId);

    List<StatusLogRow> selectStatusLogs(@Param("orderId") long orderId);

    /* ---------------- 列表（P0-1 读侧） ---------------- */

    /**
     * 买家订单列表。{@code status} 为 null 时不过滤。
     *
     * <p>只按 {@code buyer_user_id} 过滤，归属判定在 SQL 里完成，
     * 不接受任何来自请求参数的用户 id。
     */
    List<OrderRow> selectForBuyer(@Param("userId") long userId,
                                  @Param("status") String status,
                                  @Param("offset") int offset,
                                  @Param("limit") int limit);

    long countForBuyer(@Param("userId") long userId, @Param("status") String status);

    /**
     * 卖家订单列表：只要订单里有一个子单属于「我是有效成员的店铺」就返回。
     *
     * <p>用 {@code EXISTS} 而不是 JOIN + DISTINCT：一单多店时不会放大行数，
     * 也不会因为 DISTINCT 把分页计数算错。
     */
    List<OrderRow> selectForSeller(@Param("userId") long userId,
                                   @Param("status") String status,
                                   @Param("offset") int offset,
                                   @Param("limit") int limit);

    long countForSeller(@Param("userId") long userId, @Param("status") String status);

    /** 管理员全量列表。 */
    List<OrderRow> selectAll(@Param("status") String status,
                             @Param("offset") int offset,
                             @Param("limit") int limit);

    long countAll(@Param("status") String status);

    /**
     * 批量取订单行（列表用）。
     *
     * <p>列表页不能对每个订单各查一次明细（N+1）；这里一次查回所有行，
     * 由服务层按 {@code orderId} 分组。
     */
    List<ItemRow> selectItemsByOrderIds(@Param("orderIds") List<Long> orderIds);

    /** 批量取子单（列表用）。 */
    List<ShopOrderRow> selectShopOrdersByOrderIds(@Param("orderIds") List<Long> orderIds);

    /* ---------------- 行对象 ---------------- */

    @Data
    class ProductRow {
        private Long id;
        private String productNo;
        private Long shopId;
        private String shopName;
        private String title;
        private BigDecimal price;
        private Integer inventory;
        private String stockMode;
        private String status;
        private String sizeNote;
        private String coverKey;
        private LocalDateTime deletedAt;
        /** 店铺状态：非 active 的店铺不得下单（商品可能仍是在售状态）。 */
        private String shopStatus;
        private LocalDateTime shopDeletedAt;
    }

    @Data
    class AddressRow {
        private Long id;
        private Long userId;
        private String receiverName;
        private byte[] phoneEncrypted;
        private String province;
        private String city;
        private String district;
        private String detail;
    }

    @Data
    class CouponRow {
        private Long id;
        private Long userId;
        private Long templateId;
        private String status;
        private LocalDateTime expiresAt;
    }

    @Data
    class CouponTemplateRow {
        private Long id;
        private String couponType;
        private BigDecimal thresholdAmount;
        private BigDecimal discountValue;
        private String discountUnit;
        private BigDecimal maxDiscountAmount;
        private Boolean enabled;
        private LocalDateTime startsAt;
        private LocalDateTime endsAt;
    }

    @Data
    class OrderRow {
        private Long id;
        private String orderNo;
        private String clientRequestId;
        private Long buyerUserId;
        private String status;
        private BigDecimal goodsAmount;
        private BigDecimal couponDiscountAmount;
        private BigDecimal shippingFee;
        private BigDecimal payableAmount;
        private BigDecimal paidAmount;
        private BigDecimal refundedAmount;
        private Long couponId;
        private Integer itemCount;
        private String buyerNote;
        private String receiverName;
        private byte[] receiverPhone;
        private String receiverProvince;
        private String receiverCity;
        private String receiverDistrict;
        private String receiverDetail;
        private LocalDateTime payExpireAt;
        private LocalDateTime createdAt;
        private LocalDateTime paidAt;
        private LocalDateTime completedAt;
        private LocalDateTime cancelledAt;
    }

    @Data
    class ShopOrderRow {
        private Long id;
        private String shopOrderNo;
        private Long orderId;
        private Long shopId;
        private String shopName;
        private String status;
        private BigDecimal goodsAmount;
        private BigDecimal discountAmount;
        private BigDecimal shippingFee;
        private BigDecimal payableAmount;
        private String settleStatus;
        private LocalDateTime shippedAt;
        private LocalDateTime completedAt;
        private LocalDateTime createdAt;
    }

    @Data
    class ItemRow {
        private Long id;
        private Long shopOrderId;
        /** 列表分组用（selectItemsByOrderIds 才填充；单订单查询时为 null）。 */
        private Long orderId;
        private Long productId;
        private String productNoSnapshot;
        private String titleSnapshot;
        private String coverSnapshot;
        private String shopNameSnapshot;
        private BigDecimal unitPrice;
        private Integer quantity;
        private BigDecimal lineAmount;
        private String productSnapshot;
    }

    @Data
    class StatusLogRow {
        private Long id;
        private Long orderId;
        private Long shopOrderId;
        private String fromStatus;
        private String toStatus;
        private String actorType;
        private Long actorId;
        private String note;
        private LocalDateTime createdAt;
    }
}
