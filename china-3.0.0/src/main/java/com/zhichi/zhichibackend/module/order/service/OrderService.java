package com.zhichi.zhichibackend.module.order.service;

import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.common.security.PhoneCipher;
import com.zhichi.zhichibackend.common.security.PhoneNormalizer;
import com.zhichi.zhichibackend.config.OrderProperties;
import com.zhichi.zhichibackend.module.media.service.MediaUrlResolver;
import com.zhichi.zhichibackend.module.order.dto.OrderCreateInput;
import com.zhichi.zhichibackend.module.order.dto.OrderPatchInput;
import com.zhichi.zhichibackend.module.order.mapper.OrderMapper;
import com.zhichi.zhichibackend.module.order.vo.OrderItemVO;
import com.zhichi.zhichibackend.module.order.vo.OrderStatusLogVO;
import com.zhichi.zhichibackend.module.order.vo.OrderVO;
import com.zhichi.zhichibackend.module.order.vo.ShopOrderVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 订单服务（W6-4）：下单 / 状态流转 / 改单。
 *
 * <p><b>资金边界</b>（逐条对应已批准的规则）：
 * <ul>
 *   <li>金额全部服务端计算（{@link OrderPricing}），请求体没有金额字段，出现即 400；</li>
 *   <li>初始状态恒为 {@code unpaid}（F-05），带 {@code status} 的请求 400（Q-04）；</li>
 *   <li>{@code to=paid} 一律 409（F-06）——支付状态只能由支付流程驱动；</li>
 *   <li>状态矩阵只实现三条边（Q-01）：买家取消 unpaid、店铺成员发货 paid、买家确认 shipped；</li>
 *   <li>券核销在下单事务内（F-04），取消/关单时<b>回退券</b>（否则用户白丢一张券）。</li>
 * </ul>
 *
 * <p><b>并发</b>：
 * <ul>
 *   <li>库存：{@code SELECT ... FOR UPDATE} + 条件扣减（0 行 = 不足），按 product_id 升序加锁防死锁；</li>
 *   <li>状态：主单行锁 + {@code UPDATE ... WHERE status=fromStatus} 谓词，0 行即 409；</li>
 *   <li>幂等：{@code (buyer_user_id, client_request_id)} 唯一键仲裁，命中后回查原单返回 200。</li>
 * </ul>
 *
 * <p><b>超时关单</b>（Q-03）：惰性判定——任何触达该订单的写操作都先检查
 * {@code pay_expire_at}，过期即以 system 身份关闭（状态 cancelled、回补库存、回退券）。
 * 过期订单不得支付、不得发货（由同一处判定统一拦掉）。
 */
@Service
public class OrderService {

    private static final Logger log = LoggerFactory.getLogger(OrderService.class);

    private static final Set<String> STATUSES = com.zhichi.zhichibackend.module.order.OrderStatuses.ALL;

    private static final String ACTOR_BUYER = "buyer";
    private static final String ACTOR_SELLER = "seller";
    private static final String ACTOR_SYSTEM = "system";

    private static final DateTimeFormatter NO_STAMP = DateTimeFormatter.ofPattern("yyMMddHHmmss");

    private final OrderMapper mapper;
    private final OrderProperties properties;
    private final PhoneCipher phoneCipher;
    private final ObjectMapper objectMapper;
    private final OrderExpiryService expiryService;
    private final MediaUrlResolver urlResolver;

    public OrderService(OrderMapper mapper, OrderProperties properties,
                        PhoneCipher phoneCipher, ObjectMapper objectMapper,
                        OrderExpiryService expiryService, MediaUrlResolver urlResolver) {
        this.mapper = mapper;
        this.properties = properties;
        this.phoneCipher = phoneCipher;
        this.objectMapper = objectMapper;
        this.expiryService = expiryService;
        this.urlResolver = urlResolver;
        properties.validate();
    }

    /* ============================================================
     * 1. 下单
     * ============================================================ */

    /**
     * 下单。
     *
     * <p><b>为什么隔离级别是 READ_COMMITTED 而不是默认的 REPEATABLE READ</b>：
     * 幂等的兜底路径是"插入撞唯一键 → 回查原单"。在 RR 下，本事务的一致性快照建立于
     * 第一次读（此时对手尚未提交），撞键后回查<b>看不到对手刚提交的订单</b>，
     * 结果是 rethrow → 500。READ_COMMITTED 让每条语句都读最新已提交版本，
     * 回查与随后的 VO 组装（子单/明细/流水）都能看到原单，才真正实现"重复请求返回原订单"。
     * 实测证据：W6-4 隔离验收的"并发同键"用例（两次都 200、orderNo 相同、只多 1 单）。
     *
     * <p>非幂等路径不受影响：库存扣减是条件 UPDATE，券核销带 {@code status='unused'} 谓词，
     * 主单状态变更有源状态谓词——没有一处依赖 RR 的可重复读或间隙锁。
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public OrderVO create(long buyerId, Map<String, Object> body) {
        OrderCreateInput input = OrderCreateInput.from(body, properties);

        // 幂等预查（快路径）：命中直接返回原单，不产生任何写入
        Long existingId = mapper.selectOrderIdByBuyerRequest(buyerId, input.getClientRequestId());
        if (existingId != null) {
            log.info("下单幂等命中（预查）buyer={} crid={} orderId={}",
                    buyerId, input.getClientRequestId(), existingId);
            return toVO(mapper.selectOrderById(existingId));
        }

        OrderMapper.AddressRow address = mapper.selectAddressOwned(input.getAddressId(), buyerId);
        if (address == null) {
            throw BizException.notFound("收货地址");
        }

        // 商品校验（不锁）：状态/店铺可用性/库存预检；真正的并发保护在扣减时
        List<Line> lines = new ArrayList<>(input.getItems().size());
        BigDecimal goodsAmount = BigDecimal.ZERO;
        for (OrderCreateInput.Line item : input.getItems()) {
            OrderMapper.ProductRow product = mapper.selectProduct(item.productId());
            lines.add(requirePurchasable(product, item.quantity()));
            goodsAmount = goodsAmount.add(product.getPrice()
                    .multiply(BigDecimal.valueOf(item.quantity())));
        }
        goodsAmount = OrderPricing.money(goodsAmount);

        // 券：锁券行 → 校验 → 计价（Q-05：任何一步不满足即整单失败）
        Long couponId = input.getCouponId();
        BigDecimal discount = BigDecimal.ZERO;
        if (couponId != null) {
            OrderMapper.CouponRow coupon = mapper.selectUserCouponForUpdate(couponId, buyerId);
            if (coupon == null) {
                throw BizException.notFound("优惠券");
            }
            OrderMapper.CouponTemplateRow template = requireUsableCoupon(coupon, lines);
            discount = OrderPricing.couponDiscount(template, goodsAmount, LocalDateTime.now());
        }

        BigDecimal shippingFee = BigDecimal.ZERO;
        BigDecimal payable = OrderPricing.payable(goodsAmount, discount, shippingFee);
        LocalDateTime now = LocalDateTime.now();

        OrderMapper.OrderRow order = new OrderMapper.OrderRow();
        order.setOrderNo(nextOrderNo());
        order.setClientRequestId(input.getClientRequestId());
        order.setBuyerUserId(buyerId);
        order.setStatus("unpaid");
        order.setGoodsAmount(goodsAmount);
        order.setCouponDiscountAmount(discount);
        order.setShippingFee(shippingFee);
        order.setPayableAmount(payable);
        order.setPaidAmount(BigDecimal.ZERO);
        order.setCouponId(couponId);
        order.setItemCount(lines.stream().mapToInt(Line::quantity).sum());
        order.setBuyerNote(input.getBuyerNote());
        order.setReceiverName(address.getReceiverName());
        order.setReceiverPhone(address.getPhoneEncrypted());
        order.setReceiverProvince(nullToEmpty(address.getProvince()));
        order.setReceiverCity(nullToEmpty(address.getCity()));
        order.setReceiverDistrict(nullToEmpty(address.getDistrict()));
        order.setReceiverDetail(address.getDetail());
        order.setPayExpireAt(now.plus(properties.getPayExpire()));

        try {
            mapper.insertOrder(order);
        } catch (DuplicateKeyException e) {
            // 并发同键：唯一键仲裁失败方回查原单（返回 200，不报 409，不产生第二单）
            Long winnerId = mapper.selectOrderIdByBuyerRequest(buyerId, input.getClientRequestId());
            if (winnerId == null) {
                throw e;
            }
            log.info("下单幂等命中（唯一键仲裁）buyer={} crid={} orderId={}",
                    buyerId, input.getClientRequestId(), winnerId);
            return toVO(mapper.selectOrderById(winnerId));
        }

        // 库存：先按 product_id 升序取排他锁，再复检 + 条件扣减。
        //
        // 为什么必须"先锁再写":order_item 有 product_id 外键，插入时 InnoDB 会对父行加共享锁；
        // 若先插明细再 UPDATE product 扣库存，两个并发事务会各自持有 S 锁再申请 X 锁，
        // 形成经典的 S→X 升级死锁（已在隔离验收中真实复现并修复：抢最后一件用例）。
        // 加锁顺序固定为 product_id 升序，避免两个事务交叉加锁。
        List<Line> byLockOrder = new ArrayList<>(lines);
        byLockOrder.sort(Comparator.comparingLong(Line::productId));
        for (Line line : byLockOrder) {
            OrderMapper.ProductRow locked = mapper.selectProductForUpdate(line.productId());
            // 预检与加锁之间可能被别人改掉：持锁后必须复检，不能沿用预检结论
            if (locked == null || locked.getDeletedAt() != null) {
                throw BizException.notFound("作品");
            }
            if (!"on_sale".equals(locked.getStatus())) {
                throw new BizException(ErrorCode.CONFLICT, "「" + line.title() + "」已下架，无法购买");
            }
            int lockedInventory = locked.getInventory() == null ? 0 : locked.getInventory();
            if ("spot".equals(locked.getStockMode()) && lockedInventory < line.quantity()) {
                throw new BizException(ErrorCode.CONFLICT,
                        "「" + line.title() + "」库存不足（剩余 " + lockedInventory + " 件）");
            }
            if (mapper.decrementStock(line.productId(), line.quantity()) == 0) {
                throw new BizException(ErrorCode.CONFLICT,
                        "「" + line.title() + "」库存不足，请调整数量后重试");
            }
        }

        // 拆单：按店铺分组，平台级优惠按金额占比分摊
        Map<Long, List<Line>> byShop = new LinkedHashMap<>();
        for (Line line : lines) {
            byShop.computeIfAbsent(line.shopId(), k -> new ArrayList<>()).add(line);
        }
        BigDecimal[] shopGoods = byShop.values().stream()
                .map(group -> group.stream().map(Line::lineAmount)
                        .reduce(BigDecimal.ZERO, BigDecimal::add))
                .toArray(BigDecimal[]::new);
        BigDecimal[] shopDiscounts = OrderPricing.allocate(discount, shopGoods);

        int shopSeq = 1;
        int shopIndex = 0;
        for (Map.Entry<Long, List<Line>> entry : byShop.entrySet()) {
            List<Line> group = entry.getValue();
            OrderMapper.ShopOrderRow shopOrder = new OrderMapper.ShopOrderRow();
            shopOrder.setShopOrderNo(order.getOrderNo() + "-" + shopSeq++);
            shopOrder.setOrderId(order.getId());
            shopOrder.setShopId(entry.getKey());
            shopOrder.setStatus("unpaid");
            shopOrder.setGoodsAmount(OrderPricing.money(shopGoods[shopIndex]));
            shopOrder.setDiscountAmount(shopDiscounts[shopIndex]);
            shopOrder.setShippingFee(BigDecimal.ZERO);
            shopOrder.setPayableAmount(OrderPricing.payable(
                    shopGoods[shopIndex], shopDiscounts[shopIndex], BigDecimal.ZERO));
            mapper.insertShopOrder(shopOrder);
            shopIndex++;

            for (Line line : group) {
                OrderMapper.ItemRow item = new OrderMapper.ItemRow();
                item.setShopOrderId(shopOrder.getId());
                item.setProductId(line.productId());
                item.setProductNoSnapshot(line.productNo());
                item.setTitleSnapshot(line.title());
                item.setCoverSnapshot(line.coverKey());
                item.setShopNameSnapshot(line.shopName());
                item.setUnitPrice(line.unitPrice());
                item.setQuantity(line.quantity());
                item.setLineAmount(line.lineAmount());
                item.setProductSnapshot(snapshotJson(line));
                mapper.insertOrderItem(item);
            }
        }

        if (couponId != null) {
            if (mapper.markCouponUsed(couponId, buyerId, order.getId()) == 0) {
                throw new BizException(ErrorCode.CONFLICT, "该优惠券已被使用");
            }
            mapper.insertCouponRedemption(couponId, order.getId(), discount);
        }

        writeLog(order.getId(), "", "unpaid", ACTOR_BUYER, buyerId, "");

        log.info("下单成功 orderNo={} buyer={} goods={} discount={} payable={} items={} coupon={}",
                order.getOrderNo(), buyerId, goodsAmount, discount, payable,
                order.getItemCount(), couponId);
        return toVO(mapper.selectOrderById(order.getId()));
    }

    /* ============================================================
     * 2. 状态流转
     * ============================================================ */

    @Transactional
    public OrderVO changeStatus(long actorId, boolean admin, String orderNo, Map<String, Object> body) {
        if (body == null || !(body.get("to") instanceof String rawTo)) {
            throw BizException.invalidParam("缺少 to（目标状态）");
        }
        String to = rawTo.trim();
        if (!STATUSES.contains(to)) {
            throw BizException.invalidParam("不支持的目标状态：" + to);
        }
        String note = "";
        if (body.get("note") != null) {
            note = String.valueOf(body.get("note")).trim();
            if (note.length() > 255) {
                throw new BizException(ErrorCode.INVALID_PARAM, "备注不能超过 255 个字符");
            }
        }
        for (String key : body.keySet()) {
            if (!"to".equals(key) && !"note".equals(key)) {
                // 兼容期明确拒绝 status：F-02 不提供双收
                throw BizException.invalidParam("不支持的字段：" + key);
            }
        }

        // 惰性关单：必须在加锁之前、且在独立事务里完成（详见 OrderExpiryService 的类注释）
        OrderMapper.OrderRow snapshot = mapper.selectOrderByNo(orderNo);
        if (snapshot == null) {
            throw BizException.notFound("订单");
        }
        if (expiryService.isExpired(snapshot)) {
            expiryService.closeExpired(orderNo);
        }

        OrderMapper.OrderRow order = mapper.selectOrderForUpdate(orderNo);
        if (order == null) {
            throw BizException.notFound("订单");
        }
        if (expiryService.isExpired(order)) {
            // 竞态窗口：非锁定读时还没过期、加锁时已过期。本次不关单（关单会被本事务回滚），
            // 下一次触达该订单的请求会通过独立事务把它关掉。
            throw expiryService.expiredConflict();
        }

        boolean buyer = order.getBuyerUserId() != null && order.getBuyerUserId() == actorId;
        boolean seller = mapper.countMemberAmongShops(order.getId(), actorId) > 0;

        // F-06：支付状态不可由任何 HTTP 入口变更（含管理员）
        if ("paid".equals(to)) {
            throw new BizException(ErrorCode.CONFLICT, "支付状态只能由支付流程变更，不能通过状态接口设置");
        }

        LocalDateTime now = LocalDateTime.now();
        String actorType;
        LocalDateTime paidAt = null;
        LocalDateTime cancelledAt = null;
        LocalDateTime completedAt = null;
        switch (to) {
            case "cancelled" -> {
                if (!buyer) {
                    throw new BizException(ErrorCode.FORBIDDEN, "只有买家可以取消自己的订单");
                }
                if (!"unpaid".equals(order.getStatus())) {
                    throw new BizException(ErrorCode.CONFLICT, "只有待付款订单可以取消");
                }
                actorType = ACTOR_BUYER;
                cancelledAt = now;
            }
            case "shipped" -> {
                if (!seller) {
                    throw new BizException(ErrorCode.FORBIDDEN, "只有店铺成员可以发货");
                }
                if (!"paid".equals(order.getStatus())) {
                    throw new BizException(ErrorCode.CONFLICT, "只有已付款订单可以发货");
                }
                actorType = ACTOR_SELLER;
            }
            case "completed" -> {
                if (!buyer) {
                    throw new BizException(ErrorCode.FORBIDDEN, "只有买家可以确认收货");
                }
                if (!"shipped".equals(order.getStatus())) {
                    throw new BizException(ErrorCode.CONFLICT, "只有已发货订单可以确认收货");
                }
                actorType = ACTOR_BUYER;
                completedAt = now;
            }
            default -> throw new BizException(ErrorCode.CONFLICT, "当前状态不允许该操作");
        }

        int updated = mapper.updateStatus(order.getId(), order.getStatus(), to,
                paidAt, cancelledAt, completedAt);
        if (updated == 0) {
            // 行锁已持有仍 0 行：只可能是同事务内状态被改（理论上不出现），保守判冲突
            throw new BizException(ErrorCode.CONFLICT, "订单状态已变化，请刷新后重试");
        }

        switch (to) {
            case "cancelled" -> {
                mapper.updateShopOrderStatus(order.getId(), "cancelled", null, null);
                releaseStock(order.getId());
                revertCoupon(order.getId());
            }
            case "shipped" -> mapper.updateShopOrderStatus(order.getId(), "shipped", now, null);
            case "completed" -> mapper.updateShopOrderStatus(order.getId(), "completed", null, now);
            default -> { /* 不可达 */ }
        }
        writeLog(order.getId(), order.getStatus(), to, actorType, actorId, note);

        log.info("订单状态流转 orderNo={} {}→{} actor={}({}) admin={}",
                orderNo, order.getStatus(), to, actorType, actorId, admin);
        return toVO(mapper.selectOrderById(order.getId()));
    }

    /* ============================================================
     * 3. 改单（白名单）
     * ============================================================ */

    @Transactional
    public OrderVO patch(long buyerId, String orderNo, Map<String, Object> body) {
        OrderPatchInput in = OrderPatchInput.from(body);
        OrderMapper.OrderRow snapshot = mapper.selectOrderByNo(orderNo);
        if (snapshot == null || snapshot.getBuyerUserId() == null
                || snapshot.getBuyerUserId() != buyerId) {
            // 他人订单按 404 处理（不确认存在性）
            throw BizException.notFound("订单");
        }
        if (expiryService.isExpired(snapshot)) {
            expiryService.closeExpired(orderNo);
        }
        OrderMapper.OrderRow order = mapper.selectOrderForUpdate(orderNo);
        if (order == null || order.getBuyerUserId() == null || order.getBuyerUserId() != buyerId) {
            throw BizException.notFound("订单");
        }
        if (expiryService.isExpired(order)) {
            throw new BizException(ErrorCode.CONFLICT, "订单已超时关闭，无法修改");
        }
        if (!"unpaid".equals(order.getStatus())) {
            throw new BizException(ErrorCode.CONFLICT, "只有待付款订单可以修改");
        }

        OrderMapper.OrderRow row = new OrderMapper.OrderRow();
        row.setId(order.getId());
        row.setBuyerNote(in.isNotePresent() ? in.getNote() : order.getBuyerNote());
        row.setReceiverName(in.isNamePresent() ? in.getName() : order.getReceiverName());
        row.setReceiverPhone(in.isPhonePresent()
                ? phoneCipher.encrypt(in.getPhone()) : order.getReceiverPhone());
        row.setReceiverProvince(in.isProvincePresent() ? in.getProvince() : order.getReceiverProvince());
        row.setReceiverCity(in.isCityPresent() ? in.getCity() : order.getReceiverCity());
        row.setReceiverDistrict(in.isDistrictPresent() ? in.getDistrict() : order.getReceiverDistrict());
        row.setReceiverDetail(in.isDetailPresent() ? in.getDetail() : order.getReceiverDetail());

        if (mapper.updateNoteAndSnapshot(row) == 0) {
            throw new BizException(ErrorCode.CONFLICT, "订单状态已变化，无法修改");
        }
        log.info("订单改单 orderNo={} buyer={}", orderNo, buyerId);
        return toVO(mapper.selectOrderById(order.getId()));
    }

    /* ============================================================
     * 4. 超时关单（供 PaymentService 复用）
     * ============================================================ */

    /* ============================================================
     * 内部
     * ============================================================ */

    /** 一行商品（已带下单时的价格与店铺信息）。 */
    private record Line(long productId, int quantity, long shopId, String shopName,
                        String productNo, String title, String coverKey, String sizeNote,
                        BigDecimal unitPrice) {
        BigDecimal lineAmount() {
            return OrderPricing.money(unitPrice.multiply(BigDecimal.valueOf(quantity)));
        }
    }

    private Line requirePurchasable(OrderMapper.ProductRow product, int quantity) {
        if (product == null || product.getDeletedAt() != null) {
            throw BizException.notFound("作品");
        }
        if (!"on_sale".equals(product.getStatus())) {
            throw new BizException(ErrorCode.CONFLICT, "「" + product.getTitle() + "」已下架，无法购买");
        }
        if (product.getShopDeletedAt() != null || !"active".equalsIgnoreCase(product.getShopStatus())) {
            throw BizException.notFound("店铺");
        }
        int inventory = product.getInventory() == null ? 0 : product.getInventory();
        if ("spot".equals(product.getStockMode()) && inventory < quantity) {
            throw new BizException(ErrorCode.CONFLICT,
                    "「" + product.getTitle() + "」库存不足（剩余 " + inventory + " 件）");
        }
        return new Line(product.getId(), quantity, product.getShopId(), product.getShopName(),
                product.getProductNo(), product.getTitle(), nullToEmpty(product.getCoverKey()),
                nullToEmpty(product.getSizeNote()), OrderPricing.money(product.getPrice()));
    }

    private OrderMapper.CouponTemplateRow requireUsableCoupon(OrderMapper.CouponRow coupon, List<Line> lines) {
        LocalDateTime now = LocalDateTime.now();
        if (!"unused".equals(coupon.getStatus())) {
            throw new BizException(ErrorCode.CONFLICT, "该券已使用或已失效");
        }
        if (coupon.getExpiresAt() != null && now.isAfter(coupon.getExpiresAt())) {
            throw new BizException(ErrorCode.CONFLICT, "该券已过期");
        }
        OrderMapper.CouponTemplateRow template = mapper.selectCouponTemplate(coupon.getTemplateId());
        if (template == null) {
            throw BizException.notFound("优惠券模板");
        }
        if (!Boolean.TRUE.equals(template.getEnabled())) {
            throw new BizException(ErrorCode.CONFLICT, "该券已下架");
        }
        if (template.getStartsAt() != null && now.isBefore(template.getStartsAt())) {
            throw new BizException(ErrorCode.CONFLICT, "该券尚未开始使用");
        }
        if (template.getEndsAt() != null && now.isAfter(template.getEndsAt())) {
            throw new BizException(ErrorCode.CONFLICT, "该券已过期");
        }
        for (Line line : lines) {
            if (mapper.countRejectedPolicy(line.shopId(), template.getId()) > 0) {
                throw new BizException(ErrorCode.CONFLICT, "本单中的店铺不接受该优惠券");
            }
        }
        return template;
    }

    /** 释放库存（取消/关单）。失败不抛：库存回补失败只会导致少卖，不会超卖。 */
    private void releaseStock(long orderId) {
        for (OrderMapper.ItemRow item : mapper.selectItems(orderId)) {
            if (item.getProductId() != null && item.getQuantity() != null) {
                mapper.incrementStock(item.getProductId(), item.getQuantity());
            }
        }
    }

    /** 券随单回归：used → unused，并给核销记录打回退时间。 */
    private void revertCoupon(long orderId) {
        int reverted = mapper.revertCoupon(orderId);
        if (reverted > 0) {
            mapper.reverseRedemption(orderId);
        }
    }

    private void writeLog(long orderId, String from, String to, String actorType,
                          Long actorId, String note) {
        OrderMapper.StatusLogRow row = new OrderMapper.StatusLogRow();
        row.setOrderId(orderId);
        row.setFromStatus(from == null ? "" : from);
        row.setToStatus(to);
        row.setActorType(actorType);
        row.setActorId(actorId);
        row.setNote(note == null ? "" : note);
        mapper.insertStatusLog(row);
    }

    private String snapshotJson(Line line) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("productNo", line.productNo());
        snapshot.put("title", line.title());
        snapshot.put("shopName", line.shopName());
        snapshot.put("sizeNote", line.sizeNote());
        snapshot.put("unitPrice", line.unitPrice().toPlainString());
        try {
            return objectMapper.writeValueAsString(snapshot);
        } catch (RuntimeException e) {
            // 快照序列化失败不应阻断下单：其余快照字段（标题/单价/店铺名）已经落库
            log.warn("商品快照序列化失败，product_snapshot 留空 reason={}", e.getClass().getSimpleName());
            return null;
        }
    }

    /** 订单号：ZC + yyMMddHHmmss + 4 位随机（≤32 字符，唯一键兜底）。 */
    private String nextOrderNo() {
        return "ZC" + LocalDateTime.now().format(NO_STAMP)
                + String.format("%04d", ThreadLocalRandom.current().nextInt(10000));
    }

    /* ---------------- VO 组装 ---------------- */

    public OrderVO toVO(OrderMapper.OrderRow order) {
        if (order == null) {
            throw BizException.notFound("订单");
        }
        OrderVO vo = new OrderVO();
        vo.setOrderNo(order.getOrderNo());
        vo.setClientRequestId(order.getClientRequestId());
        vo.setStatus(order.getStatus());
        vo.setGoodsAmount(OrderPricing.money(order.getGoodsAmount()));
        vo.setCouponDiscountAmount(OrderPricing.money(order.getCouponDiscountAmount()));
        vo.setShippingFee(OrderPricing.money(order.getShippingFee()));
        vo.setPayableAmount(OrderPricing.money(order.getPayableAmount()));
        vo.setPaidAmount(OrderPricing.money(order.getPaidAmount()));
        vo.setRefundedAmount(OrderPricing.money(order.getRefundedAmount()));
        vo.setCouponId(order.getCouponId() == null ? null : String.valueOf(order.getCouponId()));
        vo.setItemCount(order.getItemCount());
        vo.setBuyerNote(order.getBuyerNote() == null ? "" : order.getBuyerNote());
        vo.setReceiverName(order.getReceiverName() == null ? "" : order.getReceiverName());
        vo.setReceiverPhoneMask(PhoneNormalizer.mask(phoneCipher.decrypt(order.getReceiverPhone())));
        vo.setReceiverProvince(nullToEmpty(order.getReceiverProvince()));
        vo.setReceiverCity(nullToEmpty(order.getReceiverCity()));
        vo.setReceiverDistrict(nullToEmpty(order.getReceiverDistrict()));
        vo.setReceiverDetail(nullToEmpty(order.getReceiverDetail()));
        vo.setPayExpireAt(order.getPayExpireAt());
        vo.setCreatedAt(order.getCreatedAt());
        vo.setPaidAt(order.getPaidAt());
        vo.setCompletedAt(order.getCompletedAt());
        vo.setCancelledAt(order.getCancelledAt());

        List<ShopOrderVO> shops = new ArrayList<>();
        for (OrderMapper.ShopOrderRow row : mapper.selectShopOrders(order.getId())) {
            ShopOrderVO shop = new ShopOrderVO();
            shop.setId(String.valueOf(row.getId()));
            shop.setShopOrderNo(row.getShopOrderNo());
            shop.setShopId(String.valueOf(row.getShopId()));
            shop.setShopName(row.getShopName());
            shop.setStatus(row.getStatus());
            shop.setGoodsAmount(OrderPricing.money(row.getGoodsAmount()));
            shop.setDiscountAmount(OrderPricing.money(row.getDiscountAmount()));
            shop.setShippingFee(OrderPricing.money(row.getShippingFee()));
            shop.setPayableAmount(OrderPricing.money(row.getPayableAmount()));
            shop.setSettleStatus(row.getSettleStatus());
            shop.setShippedAt(row.getShippedAt());
            shop.setCompletedAt(row.getCompletedAt());
            shop.setCreatedAt(row.getCreatedAt());
            shops.add(shop);
        }
        vo.setShops(shops);

        List<OrderItemVO> items = new ArrayList<>();
        for (OrderMapper.ItemRow row : mapper.selectItems(order.getId())) {
            OrderItemVO item = new OrderItemVO();
            item.setId(String.valueOf(row.getId()));
            item.setProductId(row.getProductId() == null ? null : String.valueOf(row.getProductId()));
            item.setProductNo(nullToEmpty(row.getProductNoSnapshot()));
            item.setTitle(nullToEmpty(row.getTitleSnapshot()));
            // 快照里是 objectKey；读侧转 URL，保证下单成功后回显的缩略图可直接渲染
            item.setCover(urlResolver.toUrl(row.getCoverSnapshot()));
            item.setShopName(nullToEmpty(row.getShopNameSnapshot()));
            item.setUnitPrice(OrderPricing.money(row.getUnitPrice()));
            item.setQuantity(row.getQuantity());
            item.setLineAmount(OrderPricing.money(row.getLineAmount()));
            items.add(item);
        }
        vo.setItems(items);

        List<OrderStatusLogVO> logs = new ArrayList<>();
        for (OrderMapper.StatusLogRow row : mapper.selectStatusLogs(order.getId())) {
            OrderStatusLogVO log = new OrderStatusLogVO();
            log.setFromStatus(row.getFromStatus());
            log.setToStatus(row.getToStatus());
            log.setActorType(row.getActorType());
            log.setActorId(row.getActorId() == null ? null : String.valueOf(row.getActorId()));
            log.setNote(row.getNote());
            log.setCreatedAt(row.getCreatedAt());
            logs.add(log);
        }
        vo.setLogs(logs);
        return vo;
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
