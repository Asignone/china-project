-- ============================================================================
--  执瓷 · 唯一数据库初始化脚本
--
--  内容：79 张表结构 + 字典/账号/店铺/作品/平台配置/交易演示数据。
--  用法：由 scripts/db-init.sh 在空库执行；脚本负责建库与备份。
--  特性：CREATE TABLE IF NOT EXISTS + INSERT IGNORE + 自然键判重，可重复执行。
--  结构来源：原分段结构脚本（由运行库导出，旧链路已移出仓库）；本文件已合并全部内容。
-- ============================================================================

-- ============================================================================
--  执瓷 · 初始化结构脚本（db/init.sql）
--
--  ★ 由 scripts/gen-init-schema.mjs 从**当前实际库**导出生成，请勿手改。
--    表数量：79
--    重新生成：见 scripts/db-init.sh「结构变更后如何同步」
--
--  执行特性：
--    · 只用 CREATE TABLE IF NOT EXISTS —— 重复执行安全，不删表、不清数据；
--    · 建表期间关闭外键检查（表按名字母序，被引用表可能尚未创建），结束恢复；
--    · 字符集统一 utf8mb4 / utf8mb4_unicode_ci（与运行库一致）。
-- ============================================================================

SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;
SET FOREIGN_KEY_CHECKS = 0;

CREATE TABLE IF NOT EXISTS `activity_application` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `activity_id` bigint unsigned NOT NULL COMMENT '活动',
  `shop_id` bigint unsigned NOT NULL COMMENT '店铺',
  `status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'pending' COMMENT 'pending 待审 / approved 通过 / rejected 驳回',
  `works_count` int NOT NULL DEFAULT '0' COMMENT '报名作品数',
  `discount` decimal(5,2) NOT NULL DEFAULT '0.00' COMMENT '报名让利',
  `review_note` varchar(512) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  `applied_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `reviewed_at` datetime(3) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_activity_shop` (`activity_id`,`shop_id`),
  KEY `idx_shop` (`shop_id`),
  CONSTRAINT `fk_actapp_activity` FOREIGN KEY (`activity_id`) REFERENCES `operation_activity` (`id`) ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT `fk_actapp_shop` FOREIGN KEY (`shop_id`) REFERENCES `shop` (`id`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=19 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='活动报名';
CREATE TABLE IF NOT EXISTS `activity_result` (
  `activity_id` bigint unsigned NOT NULL COMMENT '活动（一对一）',
  `gmv` decimal(12,2) NOT NULL DEFAULT '0.00' COMMENT '成交额',
  `order_count` int unsigned NOT NULL DEFAULT '0' COMMENT '订单数',
  `buyer_count` int unsigned NOT NULL DEFAULT '0' COMMENT '买家数',
  `note` varchar(512) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  `collected_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`activity_id`),
  CONSTRAINT `fk_actres_activity` FOREIGN KEY (`activity_id`) REFERENCES `operation_activity` (`id`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='活动结果';
CREATE TABLE IF NOT EXISTS `ad_campaign` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `campaign_no` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '计划编号',
  `shop_id` bigint unsigned DEFAULT NULL COMMENT '投放店铺（平台自投为 NULL）',
  `position_id` bigint unsigned NOT NULL COMMENT '广告位',
  `title` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '主标题',
  `subtitle` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '副标题',
  `media_key` varchar(512) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '素材 key（图或视频）',
  `link_type` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'none' COMMENT 'work 作品 / shop 店铺 / page 站内页 / none 不跳转',
  `link_id` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '跳转目标 id',
  `audience_rule` json DEFAULT NULL COMMENT '定向规则（人群、城市、等级）',
  `schedule_type` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'period' COMMENT 'period 固定时段 / daily 每日时段',
  `starts_at` datetime(3) DEFAULT NULL,
  `ends_at` datetime(3) DEFAULT NULL,
  `budget` decimal(12,2) NOT NULL DEFAULT '0.00' COMMENT '总预算',
  `daily_budget` decimal(12,2) NOT NULL DEFAULT '0.00' COMMENT '日预算',
  `bid_amount` decimal(12,2) NOT NULL DEFAULT '0.00' COMMENT '出价',
  `weight` int NOT NULL DEFAULT '0' COMMENT '权重（大者优先）',
  `status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'draft' COMMENT 'draft 草稿 / reviewing 待审 / online 投放中 / paused 暂停 / ended 已结束',
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_campaign_no` (`campaign_no`),
  KEY `idx_position_status` (`position_id`,`status`),
  KEY `idx_shop` (`shop_id`),
  KEY `idx_time` (`starts_at`,`ends_at`),
  CONSTRAINT `fk_camp_position` FOREIGN KEY (`position_id`) REFERENCES `ad_position` (`id`) ON DELETE RESTRICT ON UPDATE CASCADE,
  CONSTRAINT `fk_camp_shop` FOREIGN KEY (`shop_id`) REFERENCES `shop` (`id`) ON DELETE SET NULL ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='广告/推荐投放计划';
CREATE TABLE IF NOT EXISTS `ad_event` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `campaign_id` bigint unsigned DEFAULT NULL COMMENT '投放计划',
  `keyword_bid_id` bigint unsigned DEFAULT NULL COMMENT '关键词',
  `event_type` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'impression 曝光 / click 点击 / conversion 转化',
  `user_id` bigint unsigned DEFAULT NULL COMMENT '触达用户（未登录为 NULL）',
  `occurred_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `cost_amount` decimal(12,2) NOT NULL DEFAULT '0.00' COMMENT '本次消耗',
  `request_id` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '事件幂等键',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_request_id` (`request_id`),
  KEY `idx_campaign_time` (`campaign_id`,`occurred_at`),
  KEY `idx_keyword_time` (`keyword_bid_id`,`occurred_at`),
  KEY `fk_ev_user` (`user_id`),
  CONSTRAINT `fk_ev_campaign` FOREIGN KEY (`campaign_id`) REFERENCES `ad_campaign` (`id`) ON DELETE SET NULL ON UPDATE CASCADE,
  CONSTRAINT `fk_ev_keyword` FOREIGN KEY (`keyword_bid_id`) REFERENCES `keyword_bid` (`id`) ON DELETE SET NULL ON UPDATE CASCADE,
  CONSTRAINT `fk_ev_user` FOREIGN KEY (`user_id`) REFERENCES `user_account` (`id`) ON DELETE SET NULL ON UPDATE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=58 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='广告事件明细';
CREATE TABLE IF NOT EXISTS `ad_position` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `position_code` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '位置编码：home_hero 首页首屏 / home_rec 首页推荐 / market_top 市集顶部',
  `name` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '位置名称',
  `slot_count` int NOT NULL DEFAULT '1' COMMENT '可投放坑位数',
  `pricing_model` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'cpm' COMMENT 'cpm 千次曝光 / cpc 点击 / cpt 包时段',
  `enabled` tinyint(1) NOT NULL DEFAULT '1',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_position_code` (`position_code`)
) ENGINE=InnoDB AUTO_INCREMENT=4 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='广告位';
CREATE TABLE IF NOT EXISTS `ad_stats_daily` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `campaign_id` bigint unsigned DEFAULT NULL COMMENT '投放计划',
  `keyword_bid_id` bigint unsigned DEFAULT NULL COMMENT '关键词',
  `stat_date` date NOT NULL COMMENT '统计日',
  `impressions` int unsigned NOT NULL DEFAULT '0' COMMENT '曝光数',
  `clicks` int unsigned NOT NULL DEFAULT '0' COMMENT '点击数',
  `spend` decimal(12,2) NOT NULL DEFAULT '0.00' COMMENT '消耗',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_campaign_date` (`campaign_id`,`stat_date`),
  UNIQUE KEY `uk_keyword_date` (`keyword_bid_id`,`stat_date`),
  CONSTRAINT `fk_stat_campaign` FOREIGN KEY (`campaign_id`) REFERENCES `ad_campaign` (`id`) ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT `fk_stat_keyword` FOREIGN KEY (`keyword_bid_id`) REFERENCES `keyword_bid` (`id`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='广告日汇总';
CREATE TABLE IF NOT EXISTS `admin_operation_log` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `actor_user_id` bigint unsigned NOT NULL COMMENT '操作人账号',
  `action` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '动作码：application.decide / artisan.grant / admin.step_up …',
  `target_type` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '对象类型',
  `target_id` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '对象标识（优先业务编号）',
  `before_json` json DEFAULT NULL COMMENT '变更前快照（已脱敏）',
  `after_json` json DEFAULT NULL COMMENT '变更后快照（已脱敏）',
  `ip` varchar(45) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  `ua` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  KEY `idx_actor_created` (`actor_user_id`,`created_at`),
  KEY `idx_target` (`target_type`,`target_id`),
  KEY `idx_action_created` (`action`,`created_at`),
  CONSTRAINT `fk_aop_actor` FOREIGN KEY (`actor_user_id`) REFERENCES `user_account` (`id`) ON DELETE RESTRICT ON UPDATE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=292 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='后台操作审计';
CREATE TABLE IF NOT EXISTS `admin_step_up_session` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `user_id` bigint unsigned NOT NULL COMMENT '管理员账号',
  `jti` char(36) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'JWT jti（一会话一值）',
  `verified_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `expires_at` datetime(3) NOT NULL COMMENT '到期（默认 30 分钟）',
  `revoked_at` datetime(3) DEFAULT NULL,
  `revoke_reason` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT 'logout / disabled / role_revoked',
  `ip` varchar(45) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  `ua` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_user_jti` (`user_id`,`jti`),
  KEY `idx_expires` (`expires_at`),
  KEY `idx_user` (`user_id`),
  CONSTRAINT `fk_ass_user` FOREIGN KEY (`user_id`) REFERENCES `user_account` (`id`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=71 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='管理员二次验证会话';
CREATE TABLE IF NOT EXISTS `aftersale_evidence` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `aftersale_id` bigint unsigned NOT NULL COMMENT '售后单',
  `submitter_user_id` bigint unsigned DEFAULT NULL COMMENT '提交人（买家/商家/平台）',
  `object_key` varchar(512) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '图片或视频 key',
  `media_type` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'image' COMMENT 'image / video',
  `note` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  KEY `idx_aftersale` (`aftersale_id`),
  KEY `fk_aevi_user` (`submitter_user_id`),
  CONSTRAINT `fk_aevi_aftersale` FOREIGN KEY (`aftersale_id`) REFERENCES `aftersale_request` (`id`) ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT `fk_aevi_user` FOREIGN KEY (`submitter_user_id`) REFERENCES `user_account` (`id`) ON DELETE SET NULL ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='售后凭证';
CREATE TABLE IF NOT EXISTS `aftersale_item` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `aftersale_id` bigint unsigned NOT NULL COMMENT '售后单',
  `order_item_id` bigint unsigned NOT NULL COMMENT '订单商品行',
  `quantity` int unsigned NOT NULL DEFAULT '1' COMMENT '涉及数量',
  `requested_amount` decimal(12,2) NOT NULL DEFAULT '0.00' COMMENT '该行申请金额',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_aftersale_item` (`aftersale_id`,`order_item_id`),
  KEY `idx_order_item` (`order_item_id`),
  CONSTRAINT `fk_aitem_aftersale` FOREIGN KEY (`aftersale_id`) REFERENCES `aftersale_request` (`id`) ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT `fk_aitem_orderitem` FOREIGN KEY (`order_item_id`) REFERENCES `order_item` (`id`) ON DELETE RESTRICT ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='售后明细';
CREATE TABLE IF NOT EXISTS `aftersale_request` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `aftersale_no` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '售后单号（AS 开头）',
  `order_id` bigint unsigned NOT NULL COMMENT '主订单',
  `shop_order_id` bigint unsigned NOT NULL COMMENT '子订单',
  `applicant_user_id` bigint unsigned NOT NULL COMMENT '申请人（买家）',
  `type` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'refundOnly 仅退款 / returnRefund 退货退款 / exchange 换货',
  `reason_code` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '原因编码',
  `description` varchar(512) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '问题描述',
  `requested_amount` decimal(12,2) NOT NULL DEFAULT '0.00' COMMENT '申请退款金额',
  `approved_amount` decimal(12,2) DEFAULT NULL COMMENT '核定退款金额',
  `status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'pending' COMMENT 'pending 待商家处理 / agreed 已同意 / inspecting 验货中 / refunding 退款中 / done 完成 / rejected 驳回 / closed 关闭',
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `resolved_at` datetime(3) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_aftersale_no` (`aftersale_no`),
  KEY `idx_order_status` (`order_id`,`status`),
  KEY `idx_shop_order` (`shop_order_id`),
  KEY `idx_applicant` (`applicant_user_id`),
  CONSTRAINT `fk_as_order` FOREIGN KEY (`order_id`) REFERENCES `orders` (`id`) ON DELETE RESTRICT ON UPDATE CASCADE,
  CONSTRAINT `fk_as_sorder` FOREIGN KEY (`shop_order_id`) REFERENCES `shop_orders` (`id`) ON DELETE RESTRICT ON UPDATE CASCADE,
  CONSTRAINT `fk_as_user` FOREIGN KEY (`applicant_user_id`) REFERENCES `user_account` (`id`) ON DELETE RESTRICT ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='售后申请';
CREATE TABLE IF NOT EXISTS `aftersale_status_log` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `aftersale_id` bigint unsigned NOT NULL COMMENT '售后单',
  `actor_user_id` bigint unsigned DEFAULT NULL COMMENT '操作人',
  `from_status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  `to_status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  `note` varchar(512) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  KEY `idx_aftersale_created` (`aftersale_id`,`created_at`),
  KEY `fk_aslog_actor` (`actor_user_id`),
  CONSTRAINT `fk_aslog_actor` FOREIGN KEY (`actor_user_id`) REFERENCES `user_account` (`id`) ON DELETE SET NULL ON UPDATE CASCADE,
  CONSTRAINT `fk_aslog_aftersale` FOREIGN KEY (`aftersale_id`) REFERENCES `aftersale_request` (`id`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='售后状态流水';
CREATE TABLE IF NOT EXISTS `announcement_read` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `announcement_id` bigint unsigned NOT NULL COMMENT '公告',
  `user_id` bigint unsigned NOT NULL COMMENT '用户',
  `read_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_ann_user` (`announcement_id`,`user_id`),
  KEY `idx_user_read` (`user_id`,`read_at`),
  CONSTRAINT `fk_read_ann` FOREIGN KEY (`announcement_id`) REFERENCES `platform_announcement` (`id`) ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT `fk_read_user` FOREIGN KEY (`user_id`) REFERENCES `user_account` (`id`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='公告已读';
CREATE TABLE IF NOT EXISTS `catalog_category` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '内部主键',
  `category_code` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '类目编码，全局唯一（如 tea / teapot / jingdezhen）',
  `parent_id` bigint unsigned DEFAULT NULL COMMENT '上级类目，顶级为 NULL',
  `category_type` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'scene 场景 / vessel 器形 / craft 装饰工艺 / craft_sub 工艺细分 / region 产区',
  `name` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '类目名称',
  `sort_no` int NOT NULL DEFAULT '0' COMMENT '排序值，越小越前',
  `enabled` tinyint(1) NOT NULL DEFAULT '1' COMMENT '是否启用：1 启用 0 停用',
  `description` varchar(512) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '类目说明（前台展示 / 审核标准）',
  `icon` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '表意图标（emoji 或图标码）',
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_category_code` (`category_code`),
  KEY `idx_type_parent_sort` (`category_type`,`parent_id`,`sort_no`),
  KEY `fk_category_parent` (`parent_id`),
  CONSTRAINT `fk_category_parent` FOREIGN KEY (`parent_id`) REFERENCES `catalog_category` (`id`) ON DELETE RESTRICT ON UPDATE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=407 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='类目字典（场景/器形/工艺/工艺细分/产区）';
CREATE TABLE IF NOT EXISTS `catalog_tag` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '内部主键',
  `name` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '标签名',
  `tag_group` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '标签分组：craft 工艺 / material 材质 / selling 卖点 / other',
  `enabled` tinyint(1) NOT NULL DEFAULT '1' COMMENT '是否启用',
  `is_hot` tinyint(1) NOT NULL DEFAULT '0' COMMENT '是否热词（前台优先展示）',
  `sort_no` int NOT NULL DEFAULT '0' COMMENT '排序值',
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_name_group` (`name`,`tag_group`),
  KEY `idx_hot_sort` (`is_hot`,`sort_no`)
) ENGINE=InnoDB AUTO_INCREMENT=52 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='标签字典';
CREATE TABLE IF NOT EXISTS `conversation` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `conversation_type` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'consult' COMMENT 'consult 咨询 / order 订单 / system 系统通知',
  `shop_id` bigint unsigned DEFAULT NULL COMMENT '关联店铺',
  `order_id` bigint unsigned DEFAULT NULL COMMENT '关联订单',
  `title` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '会话标题（列表展示）',
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  KEY `idx_shop_updated` (`shop_id`,`updated_at`),
  KEY `idx_order` (`order_id`),
  CONSTRAINT `fk_conv_order` FOREIGN KEY (`order_id`) REFERENCES `orders` (`id`) ON DELETE SET NULL ON UPDATE CASCADE,
  CONSTRAINT `fk_conv_shop` FOREIGN KEY (`shop_id`) REFERENCES `shop` (`id`) ON DELETE SET NULL ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='会话';
CREATE TABLE IF NOT EXISTS `conversation_member` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `conversation_id` bigint unsigned NOT NULL COMMENT '会话',
  `user_id` bigint unsigned NOT NULL COMMENT '成员',
  `member_role` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'buyer' COMMENT 'buyer 买家 / seller 商家 / system 系统',
  `last_read_at` datetime(3) DEFAULT NULL COMMENT '最后已读时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_conv_user` (`conversation_id`,`user_id`),
  KEY `idx_user` (`user_id`),
  CONSTRAINT `fk_cmember_conv` FOREIGN KEY (`conversation_id`) REFERENCES `conversation` (`id`) ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT `fk_cmember_user` FOREIGN KEY (`user_id`) REFERENCES `user_account` (`id`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='会话成员';
CREATE TABLE IF NOT EXISTS `coupon_redemption` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `user_coupon_id` bigint unsigned NOT NULL COMMENT '我的券',
  `order_id` bigint unsigned NOT NULL COMMENT '核销订单',
  `discount_amount` decimal(12,2) NOT NULL DEFAULT '0.00' COMMENT '实际减免金额',
  `redeemed_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `reversed_at` datetime(3) DEFAULT NULL COMMENT '回退时间（订单取消/退款）',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_user_coupon_order` (`user_coupon_id`,`order_id`),
  KEY `idx_order` (`order_id`),
  CONSTRAINT `fk_redeem_order` FOREIGN KEY (`order_id`) REFERENCES `orders` (`id`) ON DELETE RESTRICT ON UPDATE CASCADE,
  CONSTRAINT `fk_redeem_ucoupon` FOREIGN KEY (`user_coupon_id`) REFERENCES `user_coupon` (`id`) ON DELETE RESTRICT ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='优惠券核销记录';
CREATE TABLE IF NOT EXISTS `coupon_template` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `coupon_code` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '券模板编号（CP 开头）',
  `name` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '券名称',
  `coupon_type` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'full 满减 / discount 折扣 / free 无门槛',
  `threshold_amount` decimal(12,2) NOT NULL DEFAULT '0.00' COMMENT '使用门槛（元），0 表示无门槛',
  `discount_value` decimal(12,4) NOT NULL DEFAULT '0.0000' COMMENT '减免值，单位见 discount_unit',
  `discount_unit` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'amount_off' COMMENT 'amount_off 元 / rate_bp 万分比',
  `max_discount_amount` decimal(12,2) DEFAULT NULL COMMENT '折扣券最高减免封顶（元），NULL 不封顶',
  `total_quantity` int NOT NULL DEFAULT '0' COMMENT '发行总量，0 表示不限量',
  `per_user_limit` int NOT NULL DEFAULT '1' COMMENT '单人限领张数',
  `claimed_count` int unsigned NOT NULL DEFAULT '0' COMMENT '已领取数（可重建汇总）',
  `used_count` int unsigned NOT NULL DEFAULT '0' COMMENT '已核销数（可重建汇总）',
  `note` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '券说明（前台展示）',
  `starts_at` datetime(3) DEFAULT NULL COMMENT '生效开始时间',
  `ends_at` datetime(3) DEFAULT NULL COMMENT '生效结束时间',
  `enabled` tinyint(1) NOT NULL DEFAULT '1' COMMENT '是否启用（上下架）',
  `created_by` bigint unsigned DEFAULT NULL COMMENT '创建人（管理员）',
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_coupon_code` (`coupon_code`),
  KEY `idx_enabled_time` (`enabled`,`starts_at`,`ends_at`),
  KEY `fk_tpl_creator` (`created_by`),
  CONSTRAINT `fk_tpl_creator` FOREIGN KEY (`created_by`) REFERENCES `user_account` (`id`) ON DELETE SET NULL ON UPDATE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=4 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='优惠券模板';
CREATE TABLE IF NOT EXISTS `coupon_template_scope` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `coupon_template_id` bigint unsigned NOT NULL COMMENT '券模板',
  `scope_type` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'scene 场景 / craft 工艺 / craft_sub 工艺细分 / product 指定作品',
  `scope_ref_id` bigint unsigned NOT NULL COMMENT '对应的类目 id 或作品 id',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_tpl_scope` (`coupon_template_id`,`scope_type`,`scope_ref_id`),
  CONSTRAINT `fk_scope_tpl` FOREIGN KEY (`coupon_template_id`) REFERENCES `coupon_template` (`id`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=2 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='券模板适用范围';
CREATE TABLE IF NOT EXISTS `dispute_case` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `dispute_no` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '纠纷编号',
  `aftersale_id` bigint unsigned NOT NULL COMMENT '售后单（一对一）',
  `order_id` bigint unsigned NOT NULL COMMENT '主订单',
  `shop_id` bigint unsigned NOT NULL COMMENT '店铺',
  `status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'reviewing' COMMENT 'reviewing 审核中 / evidence 举证中 / resolved 已裁决 / closed 已关闭',
  `reason_code` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '纠纷原因',
  `buyer_claim` varchar(512) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '买家主张',
  `seller_reply` varchar(512) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '商家答辩',
  `verdict_code` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '裁决结果：refund_buyer 支持买家 / support_seller 支持商家 / partial 部分支持',
  `refund_amount` decimal(12,2) NOT NULL DEFAULT '0.00' COMMENT '裁决退款金额',
  `verdict_note` varchar(512) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '裁决说明',
  `escalated_at` datetime(3) DEFAULT NULL COMMENT '升级仲裁时间',
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `resolved_at` datetime(3) DEFAULT NULL,
  `closed_at` datetime(3) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_dispute_no` (`dispute_no`),
  UNIQUE KEY `uk_aftersale` (`aftersale_id`),
  KEY `idx_status_created` (`status`,`created_at`),
  KEY `idx_shop` (`shop_id`),
  KEY `fk_dispute_order` (`order_id`),
  CONSTRAINT `fk_dispute_aftersale` FOREIGN KEY (`aftersale_id`) REFERENCES `aftersale_request` (`id`) ON DELETE RESTRICT ON UPDATE CASCADE,
  CONSTRAINT `fk_dispute_order` FOREIGN KEY (`order_id`) REFERENCES `orders` (`id`) ON DELETE RESTRICT ON UPDATE CASCADE,
  CONSTRAINT `fk_dispute_shop` FOREIGN KEY (`shop_id`) REFERENCES `shop` (`id`) ON DELETE RESTRICT ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='纠纷案件';
CREATE TABLE IF NOT EXISTS `dispute_evidence` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `dispute_id` bigint unsigned NOT NULL COMMENT '纠纷',
  `submitter_user_id` bigint unsigned DEFAULT NULL COMMENT '提交人（NULL 表示平台）',
  `object_key` varchar(512) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '证据文件 key',
  `evidence_type` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'image' COMMENT 'image / video / document',
  `note` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  KEY `idx_dispute` (`dispute_id`),
  KEY `fk_devi_user` (`submitter_user_id`),
  CONSTRAINT `fk_devi_dispute` FOREIGN KEY (`dispute_id`) REFERENCES `dispute_case` (`id`) ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT `fk_devi_user` FOREIGN KEY (`submitter_user_id`) REFERENCES `user_account` (`id`) ON DELETE SET NULL ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='纠纷证据';
CREATE TABLE IF NOT EXISTS `dispute_note` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `dispute_id` bigint unsigned NOT NULL COMMENT '纠纷',
  `actor_user_id` bigint unsigned DEFAULT NULL COMMENT '记录人',
  `tag` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'note' COMMENT 'note 备注 / phone 电话沟通 / offline 线下核实',
  `content` varchar(1024) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  KEY `idx_dispute_created` (`dispute_id`,`created_at`),
  KEY `fk_dnote_actor` (`actor_user_id`),
  CONSTRAINT `fk_dnote_actor` FOREIGN KEY (`actor_user_id`) REFERENCES `user_account` (`id`) ON DELETE SET NULL ON UPDATE CASCADE,
  CONSTRAINT `fk_dnote_dispute` FOREIGN KEY (`dispute_id`) REFERENCES `dispute_case` (`id`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='仲裁备注';
CREATE TABLE IF NOT EXISTS `dispute_timeline` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `dispute_id` bigint unsigned NOT NULL COMMENT '纠纷',
  `actor_user_id` bigint unsigned DEFAULT NULL COMMENT '操作人',
  `event_code` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'submitted / escalated / evidence_added / verdict / closed',
  `content` varchar(512) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  KEY `idx_dispute_created` (`dispute_id`,`created_at`),
  KEY `fk_dtime_actor` (`actor_user_id`),
  CONSTRAINT `fk_dtime_actor` FOREIGN KEY (`actor_user_id`) REFERENCES `user_account` (`id`) ON DELETE SET NULL ON UPDATE CASCADE,
  CONSTRAINT `fk_dtime_dispute` FOREIGN KEY (`dispute_id`) REFERENCES `dispute_case` (`id`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='纠纷时间轴';
CREATE TABLE IF NOT EXISTS `keyword_bid` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `shop_id` bigint unsigned NOT NULL COMMENT '店铺',
  `keyword` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '关键词',
  `match_type` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'exact' COMMENT 'exact 精确 / phrase 短语 / broad 广泛',
  `bid_amount` decimal(12,2) NOT NULL DEFAULT '0.00' COMMENT '出价',
  `quality_score` int NOT NULL DEFAULT '0' COMMENT '质量分 0-100',
  `region_code` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '限定产区',
  `daily_budget` decimal(12,2) NOT NULL DEFAULT '0.00' COMMENT '日预算',
  `landing_type` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'product' COMMENT 'product / shop',
  `landing_id` bigint unsigned DEFAULT NULL COMMENT '落地页目标 id',
  `status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'enabled' COMMENT 'enabled / paused / ended',
  `starts_at` datetime(3) DEFAULT NULL,
  `ends_at` datetime(3) DEFAULT NULL,
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  KEY `idx_keyword_status` (`keyword`,`status`),
  KEY `idx_shop` (`shop_id`),
  CONSTRAINT `fk_kw_shop` FOREIGN KEY (`shop_id`) REFERENCES `shop` (`id`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='关键词竞价';
CREATE TABLE IF NOT EXISTS `media_object` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `object_key` varchar(512) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '相对 key（如 shops/1/202611/xxx.jpg），不含域名与绝对路径',
  `owner_user_id` bigint unsigned NOT NULL COMMENT '上传者账号（删除/绑定的归属依据）',
  `scope` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'avatar 用户头像 / shop 店铺素材 / product 作品素材 / review 评价图',
  `shop_id` bigint unsigned DEFAULT NULL COMMENT 'scope=shop/product 时的归属店铺；其它为 NULL',
  `content_type` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '服务端按文件头判定的 MIME，不信任客户端声明',
  `size_bytes` int unsigned NOT NULL COMMENT '字节数（服务端实测）',
  `original_name` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '原始文件名（仅排障展示，不参与路径拼接）',
  `storage` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'local' COMMENT 'local 本地磁盘 / oss 预留（当前只有 local）',
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `deleted_at` datetime(3) DEFAULT NULL COMMENT '软删除时间；文件本体同时删除',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_object_key` (`object_key`),
  KEY `idx_owner_created` (`owner_user_id`,`created_at`),
  KEY `idx_shop_created` (`shop_id`,`created_at`),
  KEY `idx_scope_created` (`scope`,`created_at`),
  CONSTRAINT `fk_media_owner` FOREIGN KEY (`owner_user_id`) REFERENCES `user_account` (`id`) ON DELETE RESTRICT ON UPDATE CASCADE,
  CONSTRAINT `fk_media_shop` FOREIGN KEY (`shop_id`) REFERENCES `shop` (`id`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=19 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='媒体对象元数据（本地存储）';
CREATE TABLE IF NOT EXISTS `message` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `conversation_id` bigint unsigned NOT NULL COMMENT '会话',
  `sender_user_id` bigint unsigned DEFAULT NULL COMMENT '发送人（系统消息为 NULL）',
  `message_type` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'text' COMMENT 'text 文本 / image 图片 / video 视频 / system 系统',
  `content` varchar(2048) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '文本内容',
  `media_key` varchar(512) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '图片/视频 key',
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `recalled_at` datetime(3) DEFAULT NULL COMMENT '撤回时间',
  PRIMARY KEY (`id`),
  KEY `idx_conv_created` (`conversation_id`,`created_at`),
  KEY `idx_sender` (`sender_user_id`),
  CONSTRAINT `fk_msg_conv` FOREIGN KEY (`conversation_id`) REFERENCES `conversation` (`id`) ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT `fk_msg_sender` FOREIGN KEY (`sender_user_id`) REFERENCES `user_account` (`id`) ON DELETE SET NULL ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='会话消息';
CREATE TABLE IF NOT EXISTS `operation_activity` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `activity_no` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '活动编号',
  `title` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '活动标题',
  `activity_type` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'discount' COMMENT 'discount 折扣 / new_arrival 上新 / festival 节庆 / live 直播',
  `description` text COLLATE utf8mb4_unicode_ci,
  `banner_key` varchar(512) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '活动横幅 key',
  `starts_at` datetime(3) DEFAULT NULL,
  `ends_at` datetime(3) DEFAULT NULL,
  `status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'draft' COMMENT 'draft / enrolling 报名中 / online 进行中 / ended 已结束',
  `slots` int NOT NULL DEFAULT '0' COMMENT '可报名商家数',
  `min_discount` decimal(5,2) NOT NULL DEFAULT '0.00' COMMENT '最低让利（如 0.90 表示 9 折）',
  `created_by` bigint unsigned DEFAULT NULL,
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_activity_no` (`activity_no`),
  KEY `idx_status_time` (`status`,`starts_at`,`ends_at`),
  KEY `fk_act_creator` (`created_by`),
  CONSTRAINT `fk_act_creator` FOREIGN KEY (`created_by`) REFERENCES `user_account` (`id`) ON DELETE SET NULL ON UPDATE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=12 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='运营活动';
CREATE TABLE IF NOT EXISTS `order_item` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `shop_order_id` bigint unsigned NOT NULL COMMENT '所属子订单',
  `product_id` bigint unsigned DEFAULT NULL COMMENT '作品 id（作品被硬删时置空，快照仍在）',
  `product_no_snapshot` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '作品编号快照',
  `title_snapshot` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '标题快照',
  `cover_snapshot` varchar(512) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '封面快照',
  `shop_name_snapshot` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '店铺名快照',
  `unit_price` decimal(12,2) NOT NULL DEFAULT '0.00' COMMENT '成交单价',
  `quantity` int unsigned NOT NULL DEFAULT '1' COMMENT '数量',
  `line_amount` decimal(12,2) NOT NULL DEFAULT '0.00' COMMENT '行小计 = 单价 × 数量',
  `product_snapshot` json DEFAULT NULL COMMENT '商品完整快照（材质/规格/工艺等）',
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  KEY `idx_shop_order` (`shop_order_id`),
  KEY `idx_product` (`product_id`),
  CONSTRAINT `fk_item_product` FOREIGN KEY (`product_id`) REFERENCES `product` (`id`) ON DELETE SET NULL ON UPDATE CASCADE,
  CONSTRAINT `fk_item_sorder` FOREIGN KEY (`shop_order_id`) REFERENCES `shop_orders` (`id`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='订单商品行（含快照）';
CREATE TABLE IF NOT EXISTS `order_risk_flag` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `order_id` bigint unsigned NOT NULL COMMENT '订单',
  `flag_code` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '标签编码：big_amount 大额 / repeat_addr 地址重复 / abnormal_logistics 物流异常',
  `source` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'auto' COMMENT 'auto 自动 / manual 人工',
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `cleared_at` datetime(3) DEFAULT NULL COMMENT '解除时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_order_flag` (`order_id`,`flag_code`),
  CONSTRAINT `fk_flag_order` FOREIGN KEY (`order_id`) REFERENCES `orders` (`id`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='订单风控标签';
CREATE TABLE IF NOT EXISTS `order_risk_record` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `order_id` bigint unsigned NOT NULL COMMENT '订单（一单一条）',
  `risk_level` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'low' COMMENT 'low / medium / high',
  `manual_note` varchar(512) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '人工备注',
  `handled_by` bigint unsigned DEFAULT NULL COMMENT '处理人',
  `handled_at` datetime(3) DEFAULT NULL,
  `updated_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_order` (`order_id`),
  KEY `fk_risk_handler` (`handled_by`),
  CONSTRAINT `fk_risk_handler` FOREIGN KEY (`handled_by`) REFERENCES `user_account` (`id`) ON DELETE SET NULL ON UPDATE CASCADE,
  CONSTRAINT `fk_risk_order` FOREIGN KEY (`order_id`) REFERENCES `orders` (`id`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='订单风控记录';
CREATE TABLE IF NOT EXISTS `order_status_log` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `order_id` bigint unsigned NOT NULL COMMENT '主订单',
  `shop_order_id` bigint unsigned DEFAULT NULL COMMENT '子订单（子单状态变化时填写）',
  `from_status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  `to_status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  `actor_type` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'system' COMMENT 'buyer / seller / admin / system',
  `actor_id` bigint unsigned DEFAULT NULL COMMENT '操作人（system 为 NULL）',
  `note` varchar(512) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  KEY `idx_order_created` (`order_id`,`created_at`),
  KEY `idx_shop_order` (`shop_order_id`),
  CONSTRAINT `fk_olog_order` FOREIGN KEY (`order_id`) REFERENCES `orders` (`id`) ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT `fk_olog_sorder` FOREIGN KEY (`shop_order_id`) REFERENCES `shop_orders` (`id`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='订单状态流水';
CREATE TABLE IF NOT EXISTS `orders` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `order_no` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '订单号（ZC 开头）',
  `client_request_id` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '下单幂等键（客户端生成，同一买家内唯一；NULL 表示无幂等要求）',
  `buyer_user_id` bigint unsigned NOT NULL COMMENT '买家账号',
  `status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'unpaid' COMMENT 'unpaid 待付款 / paid 待发货 / shipped 待收货 / completed 已完成 / cancelled 已取消 / refunding 退款中 / closed 已关闭',
  `goods_amount` decimal(12,2) NOT NULL DEFAULT '0.00' COMMENT '商品总额',
  `coupon_discount_amount` decimal(12,2) NOT NULL DEFAULT '0.00' COMMENT '优惠券减免',
  `shipping_fee` decimal(12,2) NOT NULL DEFAULT '0.00' COMMENT '运费',
  `payable_amount` decimal(12,2) NOT NULL DEFAULT '0.00' COMMENT '应付金额 = 商品总额 - 减免 + 运费',
  `paid_amount` decimal(12,2) NOT NULL DEFAULT '0.00' COMMENT '实付金额',
  `refunded_amount` decimal(12,2) NOT NULL DEFAULT '0.00' COMMENT '已退款金额',
  `coupon_id` bigint unsigned DEFAULT NULL COMMENT '使用的我的券（user_coupon.id），外键见脚本末尾',
  `item_count` int unsigned NOT NULL DEFAULT '0' COMMENT '商品总件数（可重建汇总）',
  `buyer_note` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '买家留言',
  `receiver_name` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '收货人（下单快照）',
  `receiver_phone` varbinary(256) DEFAULT NULL COMMENT '收货电话密文（下单快照）',
  `receiver_province` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '省（下单快照）',
  `receiver_city` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '市（下单快照）',
  `receiver_district` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '区（下单快照）',
  `receiver_detail` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '详细地址（下单快照）',
  `pay_expire_at` datetime(3) DEFAULT NULL COMMENT '支付超时时间',
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `paid_at` datetime(3) DEFAULT NULL,
  `completed_at` datetime(3) DEFAULT NULL,
  `cancelled_at` datetime(3) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_order_no` (`order_no`),
  UNIQUE KEY `uk_buyer_request` (`buyer_user_id`,`client_request_id`),
  KEY `idx_buyer_created` (`buyer_user_id`,`created_at`),
  KEY `idx_status_created` (`status`,`created_at`),
  KEY `idx_coupon` (`coupon_id`),
  CONSTRAINT `fk_orders_buyer` FOREIGN KEY (`buyer_user_id`) REFERENCES `user_account` (`id`) ON DELETE RESTRICT ON UPDATE CASCADE,
  CONSTRAINT `fk_orders_coupon` FOREIGN KEY (`coupon_id`) REFERENCES `user_coupon` (`id`) ON DELETE SET NULL ON UPDATE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=2 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='平台主订单';
CREATE TABLE IF NOT EXISTS `payment_transaction` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `order_id` bigint unsigned NOT NULL COMMENT '主订单',
  `provider` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'wechat 微信支付 / mock 演示',
  `provider_transaction_no` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '第三方交易号',
  `amount` decimal(12,2) NOT NULL DEFAULT '0.00' COMMENT '支付金额',
  `status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'pending' COMMENT 'pending 待支付 / success 成功 / failed 失败 / closed 已关闭',
  `request_id` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '请求幂等键',
  `paid_at` datetime(3) DEFAULT NULL,
  `raw_response` json DEFAULT NULL COMMENT '回调原文（排障用）',
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_request_id` (`request_id`),
  UNIQUE KEY `uk_provider_txn` (`provider_transaction_no`),
  KEY `idx_order` (`order_id`),
  CONSTRAINT `fk_pay_order` FOREIGN KEY (`order_id`) REFERENCES `orders` (`id`) ON DELETE RESTRICT ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='支付交易';
CREATE TABLE IF NOT EXISTS `platform_announcement` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `title` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '标题',
  `content` mediumtext COLLATE utf8mb4_unicode_ci COMMENT '正文',
  `type` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'notice' COMMENT 'notice 通知 / rule 规则 / activity 活动 / maintenance 维护',
  `audience_scope` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'all' COMMENT 'all 全部 / customer 顾客 / artisan 匠人',
  `is_top` tinyint(1) NOT NULL DEFAULT '0' COMMENT '是否置顶',
  `status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'draft' COMMENT 'draft 草稿 / scheduled 定时 / published 已发布 / withdrawn 已撤回',
  `scheduled_at` datetime(3) DEFAULT NULL COMMENT '定时发布时间',
  `published_at` datetime(3) DEFAULT NULL,
  `withdrawn_at` datetime(3) DEFAULT NULL,
  `created_by` bigint unsigned DEFAULT NULL,
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  KEY `idx_status_scheduled` (`status`,`scheduled_at`),
  KEY `idx_audience_top` (`audience_scope`,`is_top`),
  KEY `fk_ann_creator` (`created_by`),
  CONSTRAINT `fk_ann_creator` FOREIGN KEY (`created_by`) REFERENCES `user_account` (`id`) ON DELETE SET NULL ON UPDATE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=9 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='平台公告';
CREATE TABLE IF NOT EXISTS `platform_ledger_entry` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `entry_no` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '流水号',
  `account_type` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'platform' COMMENT 'platform 平台 / shop 店铺 / ad 广告',
  `direction` varchar(8) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'in 收入 / out 支出',
  `amount` decimal(12,2) NOT NULL DEFAULT '0.00' COMMENT '金额',
  `source_type` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'order / refund / settlement / ad / cert',
  `source_id` bigint unsigned DEFAULT NULL COMMENT '来源单据 id',
  `occurred_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_entry_no` (`entry_no`),
  KEY `idx_account_time` (`account_type`,`occurred_at`),
  KEY `idx_source` (`source_type`,`source_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='平台资金流水';
CREATE TABLE IF NOT EXISTS `platform_setting` (
  `setting_key` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '参数键（如 ship_limit / big_amount）',
  `setting_value` json NOT NULL COMMENT '参数值（统一 JSON 承载类型）',
  `value_type` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'string' COMMENT 'string / number / boolean / json',
  `group_code` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'general' COMMENT '分组：trade 交易 / risk 风控 / notice 通知',
  `updated_by` bigint unsigned DEFAULT NULL COMMENT '最后修改人',
  `updated_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`setting_key`),
  KEY `idx_group` (`group_code`),
  KEY `fk_setting_user` (`updated_by`),
  CONSTRAINT `fk_setting_user` FOREIGN KEY (`updated_by`) REFERENCES `user_account` (`id`) ON DELETE SET NULL ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='平台参数';
CREATE TABLE IF NOT EXISTS `platform_setting_audit` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `setting_key` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '参数键',
  `old_value` json DEFAULT NULL COMMENT '变更前',
  `new_value` json DEFAULT NULL COMMENT '变更后',
  `actor_user_id` bigint unsigned DEFAULT NULL COMMENT '操作人',
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  KEY `idx_key_created` (`setting_key`,`created_at`),
  KEY `fk_setaudit_user` (`actor_user_id`),
  CONSTRAINT `fk_setaudit_user` FOREIGN KEY (`actor_user_id`) REFERENCES `user_account` (`id`) ON DELETE SET NULL ON UPDATE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=5 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='平台参数变更审计';
CREATE TABLE IF NOT EXISTS `product` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '内部主键',
  `product_no` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '对外作品编号',
  `shop_id` bigint unsigned NOT NULL COMMENT '所属店铺',
  `title` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '作品标题',
  `description` text COLLATE utf8mb4_unicode_ci COMMENT '作品描述',
  `scene_id` bigint unsigned NOT NULL COMMENT '使用场景（category_type=scene）',
  `craft_id` bigint unsigned NOT NULL COMMENT '装饰工艺（category_type=craft）',
  `craft_sub_id` bigint unsigned DEFAULT NULL COMMENT '工艺细分（category_type=craft_sub）',
  `region_id` bigint unsigned DEFAULT NULL COMMENT '产区窑口（category_type=region）',
  `price` decimal(12,2) NOT NULL COMMENT '一口价（元）',
  `original_price` decimal(12,2) DEFAULT NULL COMMENT '划线价（元）',
  `theme_color_from` char(7) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '卡片渐变色-起（#RRGGBB）',
  `theme_color_to` char(7) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '卡片渐变色-止（#RRGGBB）',
  `stock_mode` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'spot' COMMENT 'spot 现货 / custom 定制',
  `inventory` int NOT NULL DEFAULT '0' COMMENT '库存（现货模式有效）',
  `sales_count` int unsigned NOT NULL DEFAULT '0' COMMENT '已售件数（可重建汇总）',
  `status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'draft' COMMENT 'draft 草稿 / pending 待审 / on_sale 在售 / off_shelf 下架 / rejected 驳回',
  `size_note` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '规格备注（商家自填）',
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  `published_at` datetime(3) DEFAULT NULL COMMENT '上架时间',
  `deleted_at` datetime(3) DEFAULT NULL COMMENT '软删除时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_product_no` (`product_no`),
  KEY `idx_shop_status_created` (`shop_id`,`status`,`created_at`),
  KEY `idx_scene_craft_status` (`scene_id`,`craft_id`,`status`),
  KEY `idx_status_published` (`status`,`published_at`),
  KEY `idx_region` (`region_id`),
  KEY `fk_product_craft` (`craft_id`),
  KEY `fk_product_craftsub` (`craft_sub_id`),
  CONSTRAINT `fk_product_craft` FOREIGN KEY (`craft_id`) REFERENCES `catalog_category` (`id`) ON DELETE RESTRICT ON UPDATE CASCADE,
  CONSTRAINT `fk_product_craftsub` FOREIGN KEY (`craft_sub_id`) REFERENCES `catalog_category` (`id`) ON DELETE SET NULL ON UPDATE CASCADE,
  CONSTRAINT `fk_product_region` FOREIGN KEY (`region_id`) REFERENCES `catalog_category` (`id`) ON DELETE SET NULL ON UPDATE CASCADE,
  CONSTRAINT `fk_product_scene` FOREIGN KEY (`scene_id`) REFERENCES `catalog_category` (`id`) ON DELETE RESTRICT ON UPDATE CASCADE,
  CONSTRAINT `fk_product_shop` FOREIGN KEY (`shop_id`) REFERENCES `shop` (`id`) ON DELETE RESTRICT ON UPDATE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=1051 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='作品';
CREATE TABLE IF NOT EXISTS `product_attribute` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `product_id` bigint unsigned NOT NULL COMMENT '作品',
  `attribute_group` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '属性组：material 材质 / firing 烧成 / surface 釉面 / spec 规格',
  `attribute_name` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '属性名（如 烧成方式）',
  `attribute_value` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '属性值（如 柴窑）',
  `sort_no` int NOT NULL DEFAULT '0',
  PRIMARY KEY (`id`),
  KEY `idx_product_group_sort` (`product_id`,`attribute_group`,`sort_no`),
  CONSTRAINT `fk_pattr_product` FOREIGN KEY (`product_id`) REFERENCES `product` (`id`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=201 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='作品规格属性';
CREATE TABLE IF NOT EXISTS `product_media` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `product_id` bigint unsigned NOT NULL COMMENT '作品',
  `media_type` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'image 图 / video 视频',
  `media_role` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'gallery' COMMENT 'cover 封面 / gallery 画廊 / video 作品视频 / intro 介绍图',
  `object_key` varchar(512) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '对象存储 key 或 URL',
  `poster_key` varchar(512) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '视频封面 key',
  `duration_seconds` smallint unsigned NOT NULL DEFAULT '0' COMMENT '视频时长（秒），作品视频限制 10 秒',
  `sort_no` int NOT NULL DEFAULT '0' COMMENT '排序值',
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  KEY `idx_product_role_sort` (`product_id`,`media_role`,`sort_no`),
  CONSTRAINT `fk_pmedia_product` FOREIGN KEY (`product_id`) REFERENCES `product` (`id`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=44 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='作品媒体';
CREATE TABLE IF NOT EXISTS `product_review` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `order_item_id` bigint unsigned NOT NULL COMMENT '订单商品行（唯一）',
  `product_id` bigint unsigned NOT NULL COMMENT '作品',
  `shop_id` bigint unsigned NOT NULL COMMENT '店铺',
  `user_id` bigint unsigned NOT NULL COMMENT '评价人',
  `stars` tinyint unsigned NOT NULL DEFAULT '5' COMMENT '星级 1-5',
  `content` varchar(1024) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '评价内容',
  `is_anonymous` tinyint(1) NOT NULL DEFAULT '1' COMMENT '是否匿名',
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_order_item` (`order_item_id`),
  KEY `idx_product_created` (`product_id`,`created_at`),
  KEY `idx_shop` (`shop_id`),
  KEY `idx_user` (`user_id`),
  CONSTRAINT `fk_rev_orderitem` FOREIGN KEY (`order_item_id`) REFERENCES `order_item` (`id`) ON DELETE RESTRICT ON UPDATE CASCADE,
  CONSTRAINT `fk_rev_product` FOREIGN KEY (`product_id`) REFERENCES `product` (`id`) ON DELETE RESTRICT ON UPDATE CASCADE,
  CONSTRAINT `fk_rev_shop` FOREIGN KEY (`shop_id`) REFERENCES `shop` (`id`) ON DELETE RESTRICT ON UPDATE CASCADE,
  CONSTRAINT `fk_rev_user` FOREIGN KEY (`user_id`) REFERENCES `user_account` (`id`) ON DELETE RESTRICT ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='作品评价';
CREATE TABLE IF NOT EXISTS `product_review_status_log` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `product_id` bigint unsigned NOT NULL COMMENT '作品',
  `actor_user_id` bigint unsigned DEFAULT NULL COMMENT '操作人',
  `from_status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  `to_status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  `note` varchar(512) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  KEY `idx_product_created` (`product_id`,`created_at`),
  KEY `fk_preview_actor` (`actor_user_id`),
  CONSTRAINT `fk_preview_actor` FOREIGN KEY (`actor_user_id`) REFERENCES `user_account` (`id`) ON DELETE SET NULL ON UPDATE CASCADE,
  CONSTRAINT `fk_preview_product` FOREIGN KEY (`product_id`) REFERENCES `product` (`id`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=73 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='作品审核流水';
CREATE TABLE IF NOT EXISTS `product_tag` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `product_id` bigint unsigned NOT NULL COMMENT '作品',
  `tag_id` bigint unsigned NOT NULL COMMENT '标签',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_product_tag` (`product_id`,`tag_id`),
  KEY `idx_tag` (`tag_id`),
  CONSTRAINT `fk_pt_product` FOREIGN KEY (`product_id`) REFERENCES `product` (`id`) ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT `fk_pt_tag` FOREIGN KEY (`tag_id`) REFERENCES `catalog_tag` (`id`) ON DELETE RESTRICT ON UPDATE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=61 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='作品标签';
CREATE TABLE IF NOT EXISTS `product_trace` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `trace_code` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '溯源码（一物一码，对外可扫码查询）',
  `product_id` bigint unsigned NOT NULL COMMENT '作品',
  `batch_no` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '批次号（运营补录）',
  `kiln_no` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '窑次/窑位（运营补录）',
  `fired_at` datetime(3) DEFAULT NULL COMMENT '出窑时间（运营补录）',
  `origin_region_id` bigint unsigned DEFAULT NULL COMMENT '产区（catalog_category.category_type=region）',
  `certificate_no` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '证书编号',
  `certificate_issuer` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '出具机构',
  `report_url` varchar(512) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '检测报告地址',
  `cert_status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'pending' COMMENT 'pending 待出具 / issued 已出具 / void 作废',
  `summary` varchar(512) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '溯源摘要（前台展示）',
  `status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'active' COMMENT 'active 有效 / revoked 已撤销',
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_trace_code` (`trace_code`),
  UNIQUE KEY `uk_trace_product` (`product_id`),
  KEY `idx_trace_region` (`origin_region_id`),
  KEY `idx_trace_status` (`status`),
  CONSTRAINT `fk_trace_product` FOREIGN KEY (`product_id`) REFERENCES `product` (`id`) ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT `fk_trace_region` FOREIGN KEY (`origin_region_id`) REFERENCES `catalog_category` (`id`) ON DELETE SET NULL ON UPDATE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=23 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='作品溯源主体（一物一码）';
CREATE TABLE IF NOT EXISTS `product_trace_node` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `trace_id` bigint unsigned NOT NULL COMMENT '溯源主体',
  `node_type` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'material 选料 / shape 成型 / paint 装饰 / glaze 施釉 / fire 烧成 / qc 验收 / cert 出证',
  `node_name` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '节点名称',
  `description` varchar(512) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '节点说明',
  `operator` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '操作方（匠人/平台）',
  `occurred_at` datetime(3) DEFAULT NULL COMMENT '发生时间（未知留空，不编造）',
  `media_key` varchar(512) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '节点影像 key',
  `sort_no` int NOT NULL DEFAULT '0' COMMENT '排序值',
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_trace_node` (`trace_id`,`node_type`),
  KEY `idx_trace_sort` (`trace_id`,`sort_no`),
  CONSTRAINT `fk_tnode_trace` FOREIGN KEY (`trace_id`) REFERENCES `product_trace` (`id`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=145 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='作品溯源节点';
CREATE TABLE IF NOT EXISTS `product_vessel` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `product_id` bigint unsigned NOT NULL COMMENT '作品',
  `category_id` bigint unsigned NOT NULL COMMENT '器形（category_type=vessel）',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_product_vessel` (`product_id`,`category_id`),
  KEY `idx_vessel` (`category_id`),
  CONSTRAINT `fk_pv_category` FOREIGN KEY (`category_id`) REFERENCES `catalog_category` (`id`) ON DELETE RESTRICT ON UPDATE CASCADE,
  CONSTRAINT `fk_pv_product` FOREIGN KEY (`product_id`) REFERENCES `product` (`id`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=29 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='作品器形';
CREATE TABLE IF NOT EXISTS `refund_transaction` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `order_id` bigint unsigned NOT NULL COMMENT '主订单',
  `shop_order_id` bigint unsigned DEFAULT NULL COMMENT '子订单',
  `aftersale_id` bigint unsigned DEFAULT NULL COMMENT '关联售后单（建售后表后加外键见末尾）',
  `provider_refund_no` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '第三方退款单号',
  `amount` decimal(12,2) NOT NULL DEFAULT '0.00' COMMENT '退款金额',
  `status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'pending' COMMENT 'pending 处理中 / success 成功 / failed 失败',
  `reason` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '退款原因',
  `refunded_at` datetime(3) DEFAULT NULL,
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_provider_refund` (`provider_refund_no`),
  KEY `idx_order` (`order_id`),
  KEY `idx_shop_order` (`shop_order_id`),
  KEY `fk_refund_aftersale` (`aftersale_id`),
  CONSTRAINT `fk_refund_aftersale` FOREIGN KEY (`aftersale_id`) REFERENCES `aftersale_request` (`id`) ON DELETE SET NULL ON UPDATE CASCADE,
  CONSTRAINT `fk_refund_order` FOREIGN KEY (`order_id`) REFERENCES `orders` (`id`) ON DELETE RESTRICT ON UPDATE CASCADE,
  CONSTRAINT `fk_refund_sorder` FOREIGN KEY (`shop_order_id`) REFERENCES `shop_orders` (`id`) ON DELETE SET NULL ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='退款交易';
CREATE TABLE IF NOT EXISTS `review_followup` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `review_id` bigint unsigned NOT NULL COMMENT '原评价',
  `user_id` bigint unsigned NOT NULL COMMENT '追评人',
  `content` varchar(1024) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  KEY `idx_review_created` (`review_id`,`created_at`),
  KEY `fk_followup_user` (`user_id`),
  CONSTRAINT `fk_followup_review` FOREIGN KEY (`review_id`) REFERENCES `product_review` (`id`) ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT `fk_followup_user` FOREIGN KEY (`user_id`) REFERENCES `user_account` (`id`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='评价追评';
CREATE TABLE IF NOT EXISTS `review_media` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `review_id` bigint unsigned NOT NULL COMMENT '评价',
  `object_key` varchar(512) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '图片 key',
  `sort_no` int NOT NULL DEFAULT '0',
  PRIMARY KEY (`id`),
  KEY `idx_review_sort` (`review_id`,`sort_no`),
  CONSTRAINT `fk_rmedia_review` FOREIGN KEY (`review_id`) REFERENCES `product_review` (`id`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='评价图片';
CREATE TABLE IF NOT EXISTS `review_tag` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `review_id` bigint unsigned NOT NULL COMMENT '评价',
  `tag_name` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '标签名（自由文本）',
  `sort_no` int NOT NULL DEFAULT '0' COMMENT '排序值',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_review_tag` (`review_id`,`tag_name`),
  KEY `idx_tag_name` (`tag_name`),
  CONSTRAINT `fk_rtag_review` FOREIGN KEY (`review_id`) REFERENCES `product_review` (`id`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='评价标签';
CREATE TABLE IF NOT EXISTS `revoked_token` (
  `jti` char(36) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'JWT jti（与 admin_step_up_session.jti 同格式）',
  `user_id` bigint unsigned NOT NULL COMMENT '所属账号，便于按人审计与批量处置',
  `expires_at` datetime(3) NOT NULL COMMENT 'token 自身到期时间：到期后本行即可清理',
  `reason` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT 'logout / disabled / role_revoked / password_reset / device_lost',
  `revoked_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `revoked_by` bigint unsigned DEFAULT NULL COMMENT '管理员代吊销时的操作人；用户自助登出为 NULL',
  PRIMARY KEY (`jti`),
  KEY `idx_expires` (`expires_at`),
  KEY `idx_user_revoked` (`user_id`,`revoked_at`),
  CONSTRAINT `fk_rt_user` FOREIGN KEY (`user_id`) REFERENCES `user_account` (`id`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='已吊销的 JWT（jti 黑名单）；过期行由运维脚本清理';
CREATE TABLE IF NOT EXISTS `shipment` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `shop_order_id` bigint unsigned NOT NULL COMMENT '子订单',
  `carrier_code` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '承运商编码（SF/JD/ZTO…）',
  `carrier_name` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '承运商名称',
  `tracking_no` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '运单号',
  `status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'created' COMMENT 'created 已建单 / in_transit 运输中 / signed 已签收 / abnormal 异常',
  `shipped_at` datetime(3) DEFAULT NULL,
  `signed_at` datetime(3) DEFAULT NULL,
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  KEY `idx_shop_order` (`shop_order_id`),
  KEY `idx_carrier_tracking` (`carrier_code`,`tracking_no`),
  CONSTRAINT `fk_ship_order` FOREIGN KEY (`shop_order_id`) REFERENCES `shop_orders` (`id`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='发货单';
CREATE TABLE IF NOT EXISTS `shipment_track` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `shipment_id` bigint unsigned NOT NULL COMMENT '发货单',
  `event_code` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '节点编码：picked_up / in_transit / delivering / signed',
  `description` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '节点描述',
  `occurred_at` datetime(3) NOT NULL COMMENT '发生时间',
  `raw_payload` json DEFAULT NULL COMMENT '承运商原始报文',
  PRIMARY KEY (`id`),
  KEY `idx_shipment_time` (`shipment_id`,`occurred_at`),
  CONSTRAINT `fk_track_shipment` FOREIGN KEY (`shipment_id`) REFERENCES `shipment` (`id`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='物流轨迹';
CREATE TABLE IF NOT EXISTS `shop` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '内部主键',
  `shop_no` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '对外店铺编号（S 开头）',
  `name` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '店铺名称',
  `entity_type` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'personal' COMMENT 'personal 个人匠人 / company 公司品牌',
  `intro` text COLLATE utf8mb4_unicode_ci COMMENT '店铺简介',
  `owner_user_id` bigint unsigned NOT NULL COMMENT '店主账号',
  `status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'pending' COMMENT 'pending 待审核 / active 正常 / suspended 暂停 / closed 已关闭',
  `is_test` tinyint(1) NOT NULL DEFAULT '0' COMMENT '测试店铺：1=开发测试店，不进公共展示与统计',
  `level_code` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'cert' COMMENT 'cert 认证 / premium 优选 / master 大师',
  `city` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '所在城市（如 江西·景德镇）',
  `region_id` bigint unsigned DEFAULT NULL COMMENT '所属产区（catalog_category.category_type=region）',
  `founded_year` smallint unsigned DEFAULT NULL COMMENT '创立年份',
  `years_in_business` smallint unsigned DEFAULT NULL COMMENT '从业年限（年）',
  `good_rate` decimal(5,2) DEFAULT NULL COMMENT '好评率（%），最终应由评价聚合回写',
  `fans_count` int unsigned NOT NULL DEFAULT '0' COMMENT '粉丝数（可重建汇总）',
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  `deleted_at` datetime(3) DEFAULT NULL COMMENT '软删除时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_shop_no` (`shop_no`),
  KEY `idx_owner` (`owner_user_id`),
  KEY `idx_status_level` (`status`,`level_code`),
  KEY `idx_region` (`region_id`),
  KEY `idx_shop_test` (`is_test`),
  CONSTRAINT `fk_shop_owner` FOREIGN KEY (`owner_user_id`) REFERENCES `user_account` (`id`) ON DELETE RESTRICT ON UPDATE CASCADE,
  CONSTRAINT `fk_shop_region` FOREIGN KEY (`region_id`) REFERENCES `catalog_category` (`id`) ON DELETE SET NULL ON UPDATE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=22 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='店铺';
CREATE TABLE IF NOT EXISTS `shop_application` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '内部主键',
  `apply_no` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '申请单号（SQ 开头）',
  `applicant_user_id` bigint unsigned NOT NULL COMMENT '申请人账号',
  `entity_type` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'personal' COMMENT 'personal / company',
  `shop_name` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '拟用店铺名称',
  `contact_name` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '联系人',
  `contact_phone` varbinary(256) NOT NULL COMMENT '联系电话密文',
  `license_no` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '营业执照号（企业主体必填）',
  `intro` text COLLATE utf8mb4_unicode_ci COMMENT '店铺简介',
  `status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'pending' COMMENT 'pending 待审 / approved 通过 / rejected 驳回 / withdrawn 撤回',
  `submitted_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `decided_at` datetime(3) DEFAULT NULL COMMENT '审核完成时间',
  `reviewer_user_id` bigint unsigned DEFAULT NULL COMMENT '审核人',
  `review_note` varchar(512) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '审核意见',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_apply_no` (`apply_no`),
  KEY `idx_applicant` (`applicant_user_id`),
  KEY `idx_status_submitted` (`status`,`submitted_at`),
  KEY `fk_apply_reviewer` (`reviewer_user_id`),
  CONSTRAINT `fk_apply_reviewer` FOREIGN KEY (`reviewer_user_id`) REFERENCES `user_account` (`id`) ON DELETE SET NULL ON UPDATE CASCADE,
  CONSTRAINT `fk_apply_user` FOREIGN KEY (`applicant_user_id`) REFERENCES `user_account` (`id`) ON DELETE RESTRICT ON UPDATE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=31 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='店铺入驻申请';
CREATE TABLE IF NOT EXISTS `shop_application_scene` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '内部主键',
  `application_id` bigint unsigned NOT NULL COMMENT '入驻申请',
  `scene_category_id` bigint unsigned NOT NULL COMMENT '场景类目',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_apply_scene` (`application_id`,`scene_category_id`),
  KEY `idx_scene` (`scene_category_id`),
  CONSTRAINT `fk_applyscene_apply` FOREIGN KEY (`application_id`) REFERENCES `shop_application` (`id`) ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT `fk_applyscene_scene` FOREIGN KEY (`scene_category_id`) REFERENCES `catalog_category` (`id`) ON DELETE RESTRICT ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='入驻申请主营场景';
CREATE TABLE IF NOT EXISTS `shop_audit_log` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '内部主键',
  `shop_id` bigint unsigned NOT NULL COMMENT '店铺',
  `actor_user_id` bigint unsigned DEFAULT NULL COMMENT '操作人（系统动作为 NULL）',
  `action` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'approve 通过 / reject 驳回 / suspend 暂停 / resume 恢复 / annual_review 年审',
  `from_status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '原状态',
  `to_status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '新状态',
  `note` varchar(512) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '说明',
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  KEY `idx_shop_created` (`shop_id`,`created_at`),
  KEY `fk_shoplog_actor` (`actor_user_id`),
  CONSTRAINT `fk_shoplog_actor` FOREIGN KEY (`actor_user_id`) REFERENCES `user_account` (`id`) ON DELETE SET NULL ON UPDATE CASCADE,
  CONSTRAINT `fk_shoplog_shop` FOREIGN KEY (`shop_id`) REFERENCES `shop` (`id`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=7 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='店铺审核流水';
CREATE TABLE IF NOT EXISTS `shop_coupon_policy` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `shop_id` bigint unsigned NOT NULL COMMENT '店铺',
  `coupon_template_id` bigint unsigned NOT NULL COMMENT '券模板',
  `accepted` tinyint(1) NOT NULL DEFAULT '1' COMMENT '是否接受该券：1 接受 0 拒绝',
  `min_threshold` decimal(12,2) NOT NULL DEFAULT '0.00' COMMENT '本店最低使用门槛（元）',
  `note` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '备注',
  `updated_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_shop_tpl` (`shop_id`,`coupon_template_id`),
  KEY `idx_tpl` (`coupon_template_id`),
  CONSTRAINT `fk_policy_shop` FOREIGN KEY (`shop_id`) REFERENCES `shop` (`id`) ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT `fk_policy_tpl` FOREIGN KEY (`coupon_template_id`) REFERENCES `coupon_template` (`id`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='店铺优惠券接受设置';
CREATE TABLE IF NOT EXISTS `shop_coupon_policy_scope` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `policy_id` bigint unsigned NOT NULL COMMENT '店铺券策略',
  `scope_type` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'scene / craft / craft_sub / product',
  `scope_ref_id` bigint unsigned NOT NULL COMMENT '对应 id',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_policy_scope` (`policy_id`,`scope_type`,`scope_ref_id`),
  CONSTRAINT `fk_pscope_policy` FOREIGN KEY (`policy_id`) REFERENCES `shop_coupon_policy` (`id`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='店铺券策略限定范围';
CREATE TABLE IF NOT EXISTS `shop_credit_ledger` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `shop_id` bigint unsigned NOT NULL COMMENT '店铺',
  `source_type` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'dispute 仲裁 / violation 违规 / review 评价 / manual 人工',
  `source_id` bigint unsigned DEFAULT NULL COMMENT '来源单据 id',
  `delta` int NOT NULL DEFAULT '0' COMMENT '分值变化（可负）',
  `balance_after` int NOT NULL DEFAULT '100' COMMENT '变化后余额',
  `note` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  KEY `idx_shop_created` (`shop_id`,`created_at`),
  CONSTRAINT `fk_credit_shop` FOREIGN KEY (`shop_id`) REFERENCES `shop` (`id`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='店铺信用分流水';
CREATE TABLE IF NOT EXISTS `shop_member` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '内部主键',
  `shop_id` bigint unsigned NOT NULL COMMENT '店铺',
  `user_id` bigint unsigned NOT NULL COMMENT '账号',
  `member_role` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'staff' COMMENT 'owner 店主 / staff 员工 / customer_service 客服',
  `status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'active' COMMENT 'active / removed',
  `joined_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_shop_user` (`shop_id`,`user_id`),
  KEY `idx_user` (`user_id`),
  CONSTRAINT `fk_member_shop` FOREIGN KEY (`shop_id`) REFERENCES `shop` (`id`) ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT `fk_member_user` FOREIGN KEY (`user_id`) REFERENCES `user_account` (`id`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=20 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='店铺成员';
CREATE TABLE IF NOT EXISTS `shop_orders` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `shop_order_no` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '子订单号',
  `order_id` bigint unsigned NOT NULL COMMENT '所属主订单',
  `shop_id` bigint unsigned NOT NULL COMMENT '店铺',
  `status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'paid' COMMENT 'paid 待发货 / shipped 已发货 / completed 已完成 / refunding 退款中 / closed 已关闭',
  `goods_amount` decimal(12,2) NOT NULL DEFAULT '0.00' COMMENT '商品金额',
  `discount_amount` decimal(12,2) NOT NULL DEFAULT '0.00' COMMENT '分摊优惠',
  `shipping_fee` decimal(12,2) NOT NULL DEFAULT '0.00' COMMENT '运费',
  `payable_amount` decimal(12,2) NOT NULL DEFAULT '0.00' COMMENT '本店应付',
  `settle_status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'pending' COMMENT 'pending 待结算 / settled 已结算',
  `shipped_at` datetime(3) DEFAULT NULL,
  `completed_at` datetime(3) DEFAULT NULL,
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_shop_order_no` (`shop_order_no`),
  KEY `idx_order` (`order_id`),
  KEY `idx_shop_status_created` (`shop_id`,`status`,`created_at`),
  CONSTRAINT `fk_sorder_order` FOREIGN KEY (`order_id`) REFERENCES `orders` (`id`) ON DELETE RESTRICT ON UPDATE CASCADE,
  CONSTRAINT `fk_sorder_shop` FOREIGN KEY (`shop_id`) REFERENCES `shop` (`id`) ON DELETE RESTRICT ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='店铺子订单';
CREATE TABLE IF NOT EXISTS `shop_profile_media` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '内部主键',
  `shop_id` bigint unsigned NOT NULL COMMENT '店铺',
  `media_type` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'avatar 头像 / cover 封面 / video 短视频 / intro 介绍图',
  `object_key` varchar(512) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '对象存储 key 或 URL',
  `poster_key` varchar(512) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '视频封面 key',
  `duration_seconds` smallint unsigned NOT NULL DEFAULT '0' COMMENT '视频时长（秒），店铺短视频限制 15 秒',
  `sort_no` int NOT NULL DEFAULT '0' COMMENT '排序值',
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  KEY `idx_shop_type_sort` (`shop_id`,`media_type`,`sort_no`),
  CONSTRAINT `fk_shopmedia_shop` FOREIGN KEY (`shop_id`) REFERENCES `shop` (`id`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=17 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='店铺形象素材';
CREATE TABLE IF NOT EXISTS `shop_qualification_document` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '内部主键',
  `shop_id` bigint unsigned NOT NULL COMMENT '店铺',
  `document_type` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'license 营业执照 / artisan_cert 匠人认证 / trademark 商标 / other',
  `object_key` varchar(512) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '对象存储 key（不存小程序临时路径）',
  `document_no` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '证件编号',
  `valid_until` date DEFAULT NULL COMMENT '有效期至（NULL 表示长期）',
  `review_status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'pending' COMMENT 'pending / passed / rejected',
  `reviewed_by` bigint unsigned DEFAULT NULL COMMENT '审核人',
  `reviewed_at` datetime(3) DEFAULT NULL,
  `review_note` varchar(512) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  KEY `idx_shop_type` (`shop_id`,`document_type`),
  KEY `idx_valid_until` (`valid_until`),
  KEY `fk_qual_reviewer` (`reviewed_by`),
  CONSTRAINT `fk_qual_reviewer` FOREIGN KEY (`reviewed_by`) REFERENCES `user_account` (`id`) ON DELETE SET NULL ON UPDATE CASCADE,
  CONSTRAINT `fk_qual_shop` FOREIGN KEY (`shop_id`) REFERENCES `shop` (`id`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='店铺资质文件';
CREATE TABLE IF NOT EXISTS `shop_settlement` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `settlement_no` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '结算单号',
  `shop_id` bigint unsigned NOT NULL COMMENT '店铺',
  `period_start` date NOT NULL COMMENT '账期开始',
  `period_end` date NOT NULL COMMENT '账期结束',
  `gross_amount` decimal(12,2) NOT NULL DEFAULT '0.00' COMMENT '成交总额',
  `commission_amount` decimal(12,2) NOT NULL DEFAULT '0.00' COMMENT '平台佣金',
  `refund_amount` decimal(12,2) NOT NULL DEFAULT '0.00' COMMENT '退款金额',
  `payable_amount` decimal(12,2) NOT NULL DEFAULT '0.00' COMMENT '应打款金额',
  `status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'pending' COMMENT 'pending 待结算 / paid 已打款 / closed 已关闭',
  `paid_at` datetime(3) DEFAULT NULL,
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_settlement_no` (`settlement_no`),
  UNIQUE KEY `uk_shop_period` (`shop_id`,`period_start`,`period_end`),
  KEY `idx_status` (`status`),
  CONSTRAINT `fk_settle_shop` FOREIGN KEY (`shop_id`) REFERENCES `shop` (`id`) ON DELETE RESTRICT ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='店铺结算单';
CREATE TABLE IF NOT EXISTS `shop_settlement_item` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `settlement_id` bigint unsigned NOT NULL COMMENT '结算单',
  `order_id` bigint unsigned NOT NULL COMMENT '主订单',
  `shop_order_id` bigint unsigned NOT NULL COMMENT '子订单',
  `amount` decimal(12,2) NOT NULL DEFAULT '0.00' COMMENT '本单成交额',
  `commission_amount` decimal(12,2) NOT NULL DEFAULT '0.00' COMMENT '本单佣金',
  `refund_amount` decimal(12,2) NOT NULL DEFAULT '0.00' COMMENT '本单退款',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_settlement_order` (`settlement_id`,`shop_order_id`),
  KEY `idx_order` (`order_id`),
  KEY `fk_settleitem_sorder` (`shop_order_id`),
  CONSTRAINT `fk_settleitem_order` FOREIGN KEY (`order_id`) REFERENCES `orders` (`id`) ON DELETE RESTRICT ON UPDATE CASCADE,
  CONSTRAINT `fk_settleitem_settle` FOREIGN KEY (`settlement_id`) REFERENCES `shop_settlement` (`id`) ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT `fk_settleitem_sorder` FOREIGN KEY (`shop_order_id`) REFERENCES `shop_orders` (`id`) ON DELETE RESTRICT ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='结算明细';
CREATE TABLE IF NOT EXISTS `user_account` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '内部主键',
  `user_no` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '对外用户编号（U 开头）',
  `nickname` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '昵称',
  `avatar_url` varchar(512) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '头像地址（对象存储 URL）',
  `status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'active' COMMENT 'active 正常 / disabled 禁用 / deleted 已注销',
  `is_test` tinyint(1) NOT NULL DEFAULT '0' COMMENT '测试账号：1=仅开发环境，不参与正式统计',
  `last_login_at` datetime(3) DEFAULT NULL COMMENT '最近登录时间',
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  `deleted_at` datetime(3) DEFAULT NULL COMMENT '软删除时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_user_no` (`user_no`),
  KEY `idx_status_created` (`status`,`created_at`),
  KEY `idx_user_test` (`is_test`)
) ENGINE=InnoDB AUTO_INCREMENT=121 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户账号';
CREATE TABLE IF NOT EXISTS `user_address` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '内部主键',
  `user_id` bigint unsigned NOT NULL COMMENT '所属账号',
  `receiver_name` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '收货人',
  `phone_encrypted` varbinary(256) NOT NULL COMMENT '手机号密文',
  `province` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  `city` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  `district` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  `detail` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '详细地址',
  `is_default` tinyint(1) NOT NULL DEFAULT '0' COMMENT '是否默认地址',
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  `deleted_at` datetime(3) DEFAULT NULL COMMENT '软删除时间',
  PRIMARY KEY (`id`),
  KEY `idx_user_default` (`user_id`,`is_default`),
  CONSTRAINT `fk_address_user` FOREIGN KEY (`user_id`) REFERENCES `user_account` (`id`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=14 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户收货地址';
CREATE TABLE IF NOT EXISTS `user_browse_history` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `user_id` bigint unsigned NOT NULL COMMENT '用户',
  `product_id` bigint unsigned NOT NULL COMMENT '作品',
  `viewed_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '浏览时间',
  PRIMARY KEY (`id`),
  KEY `idx_user_viewed` (`user_id`,`viewed_at`),
  KEY `idx_product` (`product_id`),
  CONSTRAINT `fk_hist_product` FOREIGN KEY (`product_id`) REFERENCES `product` (`id`) ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT `fk_hist_user` FOREIGN KEY (`user_id`) REFERENCES `user_account` (`id`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=7 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='浏览足迹';
CREATE TABLE IF NOT EXISTS `user_cart` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `user_id` bigint unsigned NOT NULL COMMENT '用户（唯一）',
  `updated_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_user` (`user_id`),
  CONSTRAINT `fk_cart_user` FOREIGN KEY (`user_id`) REFERENCES `user_account` (`id`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=2 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='购物车';
CREATE TABLE IF NOT EXISTS `user_cart_item` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `cart_id` bigint unsigned NOT NULL COMMENT '购物车',
  `product_id` bigint unsigned NOT NULL COMMENT '作品',
  `quantity` int unsigned NOT NULL DEFAULT '1' COMMENT '数量',
  `selected` tinyint(1) NOT NULL DEFAULT '1' COMMENT '是否勾选',
  `updated_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_cart_product` (`cart_id`,`product_id`),
  KEY `idx_product` (`product_id`),
  CONSTRAINT `fk_citem_cart` FOREIGN KEY (`cart_id`) REFERENCES `user_cart` (`id`) ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT `fk_citem_product` FOREIGN KEY (`product_id`) REFERENCES `product` (`id`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=13 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='购物车行';
CREATE TABLE IF NOT EXISTS `user_coupon` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `coupon_no` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '券实例编号（UC 开头）',
  `user_id` bigint unsigned NOT NULL COMMENT '持有人',
  `coupon_template_id` bigint unsigned NOT NULL COMMENT '券模板',
  `status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'unused' COMMENT 'unused 未使用 / used 已使用 / expired 已过期',
  `claimed_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '领取时间',
  `used_at` datetime(3) DEFAULT NULL COMMENT '核销时间',
  `used_order_id` bigint unsigned DEFAULT NULL COMMENT '核销订单，外键见脚本末尾',
  `expires_at` datetime(3) DEFAULT NULL COMMENT '过期时间（冗余自模板，便于索引）',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_coupon_no` (`coupon_no`),
  KEY `idx_user_status_expires` (`user_id`,`status`,`expires_at`),
  KEY `idx_template` (`coupon_template_id`),
  KEY `idx_used_order` (`used_order_id`),
  CONSTRAINT `fk_ucoupon_tpl` FOREIGN KEY (`coupon_template_id`) REFERENCES `coupon_template` (`id`) ON DELETE RESTRICT ON UPDATE CASCADE,
  CONSTRAINT `fk_ucoupon_used_order` FOREIGN KEY (`used_order_id`) REFERENCES `orders` (`id`) ON DELETE SET NULL ON UPDATE CASCADE,
  CONSTRAINT `fk_ucoupon_user` FOREIGN KEY (`user_id`) REFERENCES `user_account` (`id`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户已领优惠券';
CREATE TABLE IF NOT EXISTS `user_favorite` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `user_id` bigint unsigned NOT NULL COMMENT '用户',
  `target_type` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'product 作品 / shop 店铺',
  `target_id` bigint unsigned NOT NULL COMMENT '目标 id（按 target_type 解释）',
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_user_target` (`user_id`,`target_type`,`target_id`),
  KEY `idx_target` (`target_type`,`target_id`),
  CONSTRAINT `fk_fav_user` FOREIGN KEY (`user_id`) REFERENCES `user_account` (`id`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=27 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户收藏';
CREATE TABLE IF NOT EXISTS `user_identity` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '内部主键',
  `user_id` bigint unsigned NOT NULL COMMENT '所属账号',
  `provider` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'wechat 微信 / phone 手机号 / apple 等',
  `identity_key_hash` char(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '标识哈希（SHA-256 hex），用于唯一查询',
  `encrypted_value` varbinary(512) DEFAULT NULL COMMENT '标识密文（可解密回显，如手机号掩码）',
  `verified_at` datetime(3) DEFAULT NULL COMMENT '验证通过时间',
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_provider_key` (`provider`,`identity_key_hash`),
  KEY `idx_user_provider` (`user_id`,`provider`),
  CONSTRAINT `fk_identity_user` FOREIGN KEY (`user_id`) REFERENCES `user_account` (`id`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=24 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='登录标识（openid/手机号等）';
CREATE TABLE IF NOT EXISTS `user_no_seq` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '序列值',
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=100005 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='对外用户编号序列';
CREATE TABLE IF NOT EXISTS `user_privacy_setting` (
  `user_id` bigint unsigned NOT NULL COMMENT '账号主键（一对一）',
  `personalized_recommendation` tinyint(1) NOT NULL DEFAULT '1' COMMENT '个性化推荐',
  `collection_visible` tinyint(1) NOT NULL DEFAULT '0' COMMENT '收藏对陌生人可见',
  `history_enabled` tinyint(1) NOT NULL DEFAULT '1' COMMENT '是否记录浏览足迹',
  `personalized_ads` tinyint(1) NOT NULL DEFAULT '0' COMMENT '个性化广告',
  `updated_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`user_id`),
  CONSTRAINT `fk_privacy_user` FOREIGN KEY (`user_id`) REFERENCES `user_account` (`id`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户隐私设置';
CREATE TABLE IF NOT EXISTS `user_profile` (
  `user_id` bigint unsigned NOT NULL COMMENT '账号主键（一对一）',
  `gender` varchar(8) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '保密' COMMENT '男 / 女 / 保密',
  `province` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  `city` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  `district` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  `birthday` date DEFAULT NULL COMMENT '生日',
  `bio` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '个性签名',
  `updated_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`user_id`),
  CONSTRAINT `fk_profile_user` FOREIGN KEY (`user_id`) REFERENCES `user_account` (`id`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户资料';
CREATE TABLE IF NOT EXISTS `user_role` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '内部主键',
  `user_id` bigint unsigned NOT NULL COMMENT '账号',
  `role_code` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'customer 顾客 / artisan 匠人 / admin 管理员',
  `granted_by` bigint unsigned DEFAULT NULL COMMENT '授予人（管理员审批时为管理员账号）',
  `granted_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_user_role` (`user_id`,`role_code`),
  KEY `idx_role` (`role_code`),
  KEY `fk_role_grantor` (`granted_by`),
  CONSTRAINT `fk_role_grantor` FOREIGN KEY (`granted_by`) REFERENCES `user_account` (`id`) ON DELETE SET NULL ON UPDATE CASCADE,
  CONSTRAINT `fk_role_user` FOREIGN KEY (`user_id`) REFERENCES `user_account` (`id`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=28 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户角色（顾客/匠人/管理员）';

SET FOREIGN_KEY_CHECKS = 1;

-- ============================================================================
--  执瓷 · 字典种子（场景 / 工艺 / 标签 / 广告位）
--
--  作品展示与筛选所依赖的字典数据；缺了它首页筛选、发布作品的场景/工艺选项都是空的。
--
--  执行特性：
--    · 全部为 INSERT IGNORE + 显式列名：重复执行安全，已存在的主键直接跳过，
--      **不 UPDATE、不 DELETE**，不覆盖任何现有业务数据；
--    · 依赖 db/init.sql 已执行（表必须存在）；
--    · 幂等前提是"主键相同"：本脚本记录的是执瓷本地标准数据集的自增 id，
--      从空库初始化时完全一致；对已有数据的库执行只会补缺，不会改旧行。
--
--  数据量：
--   · catalog_category：67 行
--   · catalog_tag：51 行
--   · ad_position：3 行
-- ============================================================================

SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;
SET FOREIGN_KEY_CHECKS = 0;

INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (1,'tea',NULL,'scene','茶事雅集',1,1,'主人杯 · 盖碗 · 茶壶','🍵','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (2,'dining',NULL,'scene','酒食之器',2,1,'分酒器 · 温酒壶 · 餐具','🍶','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (3,'study',NULL,'scene','文房清供',3,1,'笔洗 · 香插 · 花器','🖌️','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (4,'space',NULL,'scene','空间陈设',4,1,'大花瓶 · 瓷板画 · 摆件','🏠','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (5,'wear',NULL,'scene','随身佩戴',5,1,'项链 · 手串 · 耳饰','📿','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (101,'vessel_tea_1',1,'vessel','主人杯',1,1,'','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (102,'vessel_tea_2',1,'vessel','盖碗',2,1,'','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (103,'vessel_tea_3',1,'vessel','茶壶',3,1,'','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (104,'vessel_tea_4',1,'vessel','公道杯',4,1,'','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (105,'vessel_tea_5',1,'vessel','茶宠',5,1,'','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (106,'vessel_tea_6',1,'vessel','干泡台',6,1,'','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (107,'vessel_dining_1',2,'vessel','分酒器',1,1,'','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (108,'vessel_dining_2',2,'vessel','温酒壶',2,1,'','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (109,'vessel_dining_3',2,'vessel','餐具套装',3,1,'','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (110,'vessel_dining_4',2,'vessel','大汤碗',4,1,'','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (111,'vessel_dining_5',2,'vessel','调味罐',5,1,'','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (112,'vessel_study_1',3,'vessel','笔洗',1,1,'','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (113,'vessel_study_2',3,'vessel','笔筒',2,1,'','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (114,'vessel_study_3',3,'vessel','水盂',3,1,'','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (115,'vessel_study_4',3,'vessel','砚台',4,1,'','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (116,'vessel_study_5',3,'vessel','香插',5,1,'','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (117,'vessel_study_6',3,'vessel','花器',6,1,'','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (118,'vessel_space_1',4,'vessel','大花瓶',1,1,'','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (119,'vessel_space_2',4,'vessel','瓷板画',2,1,'','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (120,'vessel_space_3',4,'vessel','雕塑摆件',3,1,'','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (121,'vessel_space_4',4,'vessel','艺术壁挂',4,1,'','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (122,'vessel_space_5',4,'vessel','落地大缸',5,1,'','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (123,'vessel_wear_1',5,'vessel','陶瓷项链',1,1,'','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (124,'vessel_wear_2',5,'vessel','手串',2,1,'','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (125,'vessel_wear_3',5,'vessel','耳饰',3,1,'','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (126,'vessel_wear_4',5,'vessel','衣扣',4,1,'','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (127,'vessel_wear_5',5,'vessel','皮带扣',5,1,'','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (201,'underglaze',NULL,'craft','釉下彩绘',1,1,'重点鉴定是否手绘（区分贴花纸），需上传\"绘制过程快放视频\"','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (202,'overglaze',NULL,'craft','釉上彩绘',2,1,'鉴定笔触层次，需放大看\"堆料\"厚度，杜绝喷墨打印','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (203,'glaze',NULL,'craft','颜色釉',3,1,'入窑一色出窑万彩，认证配釉秘方与窑位（气窑/柴窑）','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (204,'carve',NULL,'craft','雕刻与堆塑',4,1,'鉴定刀痕与手工捏塑指纹，机器雕刻过于规整','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (205,'paint',NULL,'craft','陶瓷装饰画',5,1,'直接关联国画功底，认证作者美术背景','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (206,'body',NULL,'craft','素胎与化妆土',6,1,'强调不施釉的粗糙手感，鉴定胎土原矿质感','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (301,'craft_sub_underglaze_1',201,'craft_sub','青花',1,1,'','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (302,'craft_sub_underglaze_2',201,'craft_sub','釉里红',2,1,'','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (303,'craft_sub_underglaze_3',201,'craft_sub','青花釉里红',3,1,'','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (304,'craft_sub_overglaze_1',202,'craft_sub','新彩',1,1,'','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (305,'craft_sub_overglaze_2',202,'craft_sub','粉彩',2,1,'','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (306,'craft_sub_overglaze_3',202,'craft_sub','珐琅彩',3,1,'','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (307,'craft_sub_overglaze_4',202,'craft_sub','墨彩',4,1,'','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (308,'craft_sub_glaze_1',203,'craft_sub','祭红',1,1,'','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (309,'craft_sub_glaze_2',203,'craft_sub','郎红',2,1,'','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (310,'craft_sub_glaze_3',203,'craft_sub','汝窑天青',3,1,'','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (311,'craft_sub_glaze_4',203,'craft_sub','茶叶末',4,1,'','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (312,'craft_sub_glaze_5',203,'craft_sub','钧窑窑变',5,1,'','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (313,'craft_sub_carve_1',204,'craft_sub','浮雕',1,1,'','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (314,'craft_sub_carve_2',204,'craft_sub','镂空',2,1,'','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (315,'craft_sub_carve_3',204,'craft_sub','半刀泥',3,1,'','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (316,'craft_sub_carve_4',204,'craft_sub','堆雕',4,1,'','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (317,'craft_sub_carve_5',204,'craft_sub','捏花',5,1,'','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (318,'craft_sub_paint_1',205,'craft_sub','新彩瓷板画',1,1,'','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (319,'craft_sub_paint_2',205,'craft_sub','古彩壁画',2,1,'','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (320,'craft_sub_body_1',206,'craft_sub','绞胎',1,1,'','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (321,'craft_sub_body_2',206,'craft_sub','剔花',2,1,'','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (322,'craft_sub_body_3',206,'craft_sub','黑陶',3,1,'','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (323,'craft_sub_body_4',206,'craft_sub','白陶',4,1,'','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (401,'jingdezhen',NULL,'region','景德镇窑',1,1,'白如玉、明如镜、薄如纸、声如磬｜青花 · 粉彩 · 颜色釉','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (402,'longquan',NULL,'region','龙泉窑',2,1,'青瓷（梅子青 · 粉青）/ 哥窑开片｜青瓷 · 金丝铁线','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (403,'dehua',NULL,'region','德化窑',3,1,'猪油白 · 象牙白｜白瓷 · 佛像 · 瓷花','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (404,'yixing',NULL,'region','宜兴窑',4,1,'紫砂（陶）｜紫砂 · 特殊圈层','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (405,'junru',NULL,'region','钧窑/汝窑',5,1,'窑变 · 天青釉｜北方窑口','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_category` (`id`, `category_code`, `parent_id`, `category_type`, `name`, `sort_no`, `enabled`, `description`, `icon`, `created_at`, `updated_at`) VALUES (406,'jianyang',NULL,'region','建阳窑',6,1,'铁系结晶釉 · 兔毫/曜变｜建盏 · 斗茶器','','2026-11-11 11:20:13.382','2026-11-11 11:20:13.382');
INSERT IGNORE INTO `catalog_tag` (`id`, `name`, `tag_group`, `enabled`, `is_hot`, `sort_no`, `created_at`) VALUES (1,'柴烧','selling',1,1,1,'2026-11-11 11:20:13.384');
INSERT IGNORE INTO `catalog_tag` (`id`, `name`, `tag_group`, `enabled`, `is_hot`, `sort_no`, `created_at`) VALUES (2,'天青釉','selling',1,1,2,'2026-11-11 11:20:13.384');
INSERT IGNORE INTO `catalog_tag` (`id`, `name`, `tag_group`, `enabled`, `is_hot`, `sort_no`, `created_at`) VALUES (3,'现货','selling',1,1,3,'2026-11-11 11:20:13.384');
INSERT IGNORE INTO `catalog_tag` (`id`, `name`, `tag_group`, `enabled`, `is_hot`, `sort_no`, `created_at`) VALUES (4,'粉彩','selling',1,1,4,'2026-11-11 11:20:13.384');
INSERT IGNORE INTO `catalog_tag` (`id`, `name`, `tag_group`, `enabled`, `is_hot`, `sort_no`, `created_at`) VALUES (5,'手绘','selling',1,1,5,'2026-11-11 11:20:13.384');
INSERT IGNORE INTO `catalog_tag` (`id`, `name`, `tag_group`, `enabled`, `is_hot`, `sort_no`, `created_at`) VALUES (6,'大师监制','selling',1,1,6,'2026-11-11 11:20:13.384');
INSERT IGNORE INTO `catalog_tag` (`id`, `name`, `tag_group`, `enabled`, `is_hot`, `sort_no`, `created_at`) VALUES (7,'青花','selling',1,0,7,'2026-11-11 11:20:13.384');
INSERT IGNORE INTO `catalog_tag` (`id`, `name`, `tag_group`, `enabled`, `is_hot`, `sort_no`, `created_at`) VALUES (8,'缠枝莲','selling',1,0,8,'2026-11-11 11:20:13.384');
INSERT IGNORE INTO `catalog_tag` (`id`, `name`, `tag_group`, `enabled`, `is_hot`, `sort_no`, `created_at`) VALUES (9,'郎窑红','selling',1,0,9,'2026-11-11 11:20:13.384');
INSERT IGNORE INTO `catalog_tag` (`id`, `name`, `tag_group`, `enabled`, `is_hot`, `sort_no`, `created_at`) VALUES (10,'孤品','selling',1,0,10,'2026-11-11 11:20:13.384');
INSERT IGNORE INTO `catalog_tag` (`id`, `name`, `tag_group`, `enabled`, `is_hot`, `sort_no`, `created_at`) VALUES (11,'陈设','selling',1,0,11,'2026-11-11 11:20:13.384');
INSERT IGNORE INTO `catalog_tag` (`id`, `name`, `tag_group`, `enabled`, `is_hot`, `sort_no`, `created_at`) VALUES (12,'影青','selling',1,0,12,'2026-11-11 11:20:13.384');
INSERT IGNORE INTO `catalog_tag` (`id`, `name`, `tag_group`, `enabled`, `is_hot`, `sort_no`, `created_at`) VALUES (13,'梅子青','selling',1,0,13,'2026-11-11 11:20:13.384');
INSERT IGNORE INTO `catalog_tag` (`id`, `name`, `tag_group`, `enabled`, `is_hot`, `sort_no`, `created_at`) VALUES (14,'建盏','selling',1,0,14,'2026-11-11 11:20:13.384');
INSERT IGNORE INTO `catalog_tag` (`id`, `name`, `tag_group`, `enabled`, `is_hot`, `sort_no`, `created_at`) VALUES (15,'兔毫','selling',1,0,15,'2026-11-11 11:20:13.384');
INSERT IGNORE INTO `catalog_tag` (`id`, `name`, `tag_group`, `enabled`, `is_hot`, `sort_no`, `created_at`) VALUES (16,'窑变','selling',1,0,16,'2026-11-11 11:20:13.384');
INSERT IGNORE INTO `catalog_tag` (`id`, `name`, `tag_group`, `enabled`, `is_hot`, `sort_no`, `created_at`) VALUES (17,'月白釉','selling',1,0,17,'2026-11-11 11:20:13.384');
INSERT IGNORE INTO `catalog_tag` (`id`, `name`, `tag_group`, `enabled`, `is_hot`, `sort_no`, `created_at`) VALUES (18,'海棠口','selling',1,0,18,'2026-11-11 11:20:13.384');
INSERT IGNORE INTO `catalog_tag` (`id`, `name`, `tag_group`, `enabled`, `is_hot`, `sort_no`, `created_at`) VALUES (19,'粗陶','selling',1,0,19,'2026-11-11 11:20:13.384');
INSERT IGNORE INTO `catalog_tag` (`id`, `name`, `tag_group`, `enabled`, `is_hot`, `sort_no`, `created_at`) VALUES (20,'早餐杯','selling',1,0,20,'2026-11-11 11:20:13.384');
INSERT IGNORE INTO `catalog_tag` (`id`, `name`, `tag_group`, `enabled`, `is_hot`, `sort_no`, `created_at`) VALUES (21,'豇豆红','selling',1,0,21,'2026-11-11 11:20:13.384');
INSERT IGNORE INTO `catalog_tag` (`id`, `name`, `tag_group`, `enabled`, `is_hot`, `sort_no`, `created_at`) VALUES (22,'石榴尊','selling',1,0,22,'2026-11-11 11:20:13.384');
INSERT IGNORE INTO `catalog_tag` (`id`, `name`, `tag_group`, `enabled`, `is_hot`, `sort_no`, `created_at`) VALUES (23,'收藏','selling',1,0,23,'2026-11-11 11:20:13.384');
INSERT IGNORE INTO `catalog_tag` (`id`, `name`, `tag_group`, `enabled`, `is_hot`, `sort_no`, `created_at`) VALUES (24,'曜变','selling',1,0,24,'2026-11-11 11:20:13.384');
INSERT IGNORE INTO `catalog_tag` (`id`, `name`, `tag_group`, `enabled`, `is_hot`, `sort_no`, `created_at`) VALUES (25,'茶人','selling',1,0,25,'2026-11-11 11:20:13.384');
INSERT IGNORE INTO `catalog_tag` (`id`, `name`, `tag_group`, `enabled`, `is_hot`, `sort_no`, `created_at`) VALUES (26,'汝窑','selling',1,0,26,'2026-11-11 11:20:13.384');
INSERT IGNORE INTO `catalog_tag` (`id`, `name`, `tag_group`, `enabled`, `is_hot`, `sort_no`, `created_at`) VALUES (27,'天青','selling',1,0,27,'2026-11-11 11:20:13.384');
INSERT IGNORE INTO `catalog_tag` (`id`, `name`, `tag_group`, `enabled`, `is_hot`, `sort_no`, `created_at`) VALUES (28,'香灰胎','selling',1,0,28,'2026-11-11 11:20:13.384');
INSERT IGNORE INTO `catalog_tag` (`id`, `name`, `tag_group`, `enabled`, `is_hot`, `sort_no`, `created_at`) VALUES (29,'青白瓷','selling',1,0,29,'2026-11-11 11:20:13.384');
INSERT IGNORE INTO `catalog_tag` (`id`, `name`, `tag_group`, `enabled`, `is_hot`, `sort_no`, `created_at`) VALUES (30,'婴戏','selling',1,0,30,'2026-11-11 11:20:13.384');
INSERT IGNORE INTO `catalog_tag` (`id`, `name`, `tag_group`, `enabled`, `is_hot`, `sort_no`, `created_at`) VALUES (31,'分酒器','selling',1,0,31,'2026-11-11 11:20:13.384');
INSERT IGNORE INTO `catalog_tag` (`id`, `name`, `tag_group`, `enabled`, `is_hot`, `sort_no`, `created_at`) VALUES (32,'无铅釉料','selling',1,0,32,'2026-11-11 11:20:13.384');
INSERT IGNORE INTO `catalog_tag` (`id`, `name`, `tag_group`, `enabled`, `is_hot`, `sort_no`, `created_at`) VALUES (33,'龙泉青瓷','selling',1,0,33,'2026-11-11 11:20:13.384');
INSERT IGNORE INTO `catalog_tag` (`id`, `name`, `tag_group`, `enabled`, `is_hot`, `sort_no`, `created_at`) VALUES (34,'粉青','selling',1,0,34,'2026-11-11 11:20:13.384');
INSERT IGNORE INTO `catalog_tag` (`id`, `name`, `tag_group`, `enabled`, `is_hot`, `sort_no`, `created_at`) VALUES (35,'文房','selling',1,0,35,'2026-11-11 11:20:13.384');
INSERT IGNORE INTO `catalog_tag` (`id`, `name`, `tag_group`, `enabled`, `is_hot`, `sort_no`, `created_at`) VALUES (36,'瓷板画','selling',1,0,36,'2026-11-11 11:20:13.384');
INSERT IGNORE INTO `catalog_tag` (`id`, `name`, `tag_group`, `enabled`, `is_hot`, `sort_no`, `created_at`) VALUES (37,'新彩','selling',1,0,37,'2026-11-11 11:20:13.384');
INSERT IGNORE INTO `catalog_tag` (`id`, `name`, `tag_group`, `enabled`, `is_hot`, `sort_no`, `created_at`) VALUES (38,'大师手绘','selling',1,0,38,'2026-11-11 11:20:13.384');
INSERT IGNORE INTO `catalog_tag` (`id`, `name`, `tag_group`, `enabled`, `is_hot`, `sort_no`, `created_at`) VALUES (39,'德化白瓷','selling',1,0,39,'2026-11-11 11:20:13.384');
INSERT IGNORE INTO `catalog_tag` (`id`, `name`, `tag_group`, `enabled`, `is_hot`, `sort_no`, `created_at`) VALUES (40,'瓷花','selling',1,0,40,'2026-11-11 11:20:13.384');
INSERT IGNORE INTO `catalog_tag` (`id`, `name`, `tag_group`, `enabled`, `is_hot`, `sort_no`, `created_at`) VALUES (41,'轻量化','selling',1,0,41,'2026-11-11 11:20:13.384');
INSERT IGNORE INTO `catalog_tag` (`id`, `name`, `tag_group`, `enabled`, `is_hot`, `sort_no`, `created_at`) VALUES (42,'哥窑','selling',1,0,42,'2026-11-11 11:20:13.384');
INSERT IGNORE INTO `catalog_tag` (`id`, `name`, `tag_group`, `enabled`, `is_hot`, `sort_no`, `created_at`) VALUES (43,'金丝铁线','selling',1,0,43,'2026-11-11 11:20:13.384');
INSERT IGNORE INTO `catalog_tag` (`id`, `name`, `tag_group`, `enabled`, `is_hot`, `sort_no`, `created_at`) VALUES (44,'玄关陈设','selling',1,0,44,'2026-11-11 11:20:13.384');
INSERT IGNORE INTO `catalog_tag` (`id`, `name`, `tag_group`, `enabled`, `is_hot`, `sort_no`, `created_at`) VALUES (45,'祭红','selling',1,0,45,'2026-11-11 11:20:13.384');
INSERT IGNORE INTO `catalog_tag` (`id`, `name`, `tag_group`, `enabled`, `is_hot`, `sort_no`, `created_at`) VALUES (46,'香插','selling',1,0,46,'2026-11-11 11:20:13.384');
INSERT IGNORE INTO `catalog_tag` (`id`, `name`, `tag_group`, `enabled`, `is_hot`, `sort_no`, `created_at`) VALUES (47,'紫砂','selling',1,0,47,'2026-11-11 11:20:13.384');
INSERT IGNORE INTO `catalog_tag` (`id`, `name`, `tag_group`, `enabled`, `is_hot`, `sort_no`, `created_at`) VALUES (48,'石瓢','selling',1,0,48,'2026-11-11 11:20:13.384');
INSERT IGNORE INTO `catalog_tag` (`id`, `name`, `tag_group`, `enabled`, `is_hot`, `sort_no`, `created_at`) VALUES (49,'原矿泥','selling',1,0,49,'2026-11-11 11:20:13.384');
INSERT IGNORE INTO `catalog_tag` (`id`, `name`, `tag_group`, `enabled`, `is_hot`, `sort_no`, `created_at`) VALUES (50,'釉里红','selling',1,0,50,'2026-11-11 11:20:13.384');
INSERT IGNORE INTO `catalog_tag` (`id`, `name`, `tag_group`, `enabled`, `is_hot`, `sort_no`, `created_at`) VALUES (51,'手串','selling',1,0,51,'2026-11-11 11:20:13.384');
INSERT IGNORE INTO `ad_position` (`id`, `position_code`, `name`, `slot_count`, `pricing_model`, `enabled`) VALUES (1,'home_hero','首页首屏 Hero',3,'cpt',1);
INSERT IGNORE INTO `ad_position` (`id`, `position_code`, `name`, `slot_count`, `pricing_model`, `enabled`) VALUES (2,'home_rec','首页本期推荐',8,'cpm',1);
INSERT IGNORE INTO `ad_position` (`id`, `position_code`, `name`, `slot_count`, `pricing_model`, `enabled`) VALUES (3,'market_top','市集顶部横幅',1,'cpt',1);

SET FOREIGN_KEY_CHECKS = 1;

-- ============================================================================
--  执瓷 · 账号与身份种子（顾客 / 匠人 / 管理员）
--
--  测试账号与登录身份。手机号身份只存 HMAC 哈希与密文，明文号码见下表
--  （同时是后端 DEV_LOGIN_WHITELIST 的取值）：
--     13800000001 → T100001 顾客
--     13800000002 → T100004 顾客
--     13800000003 → T100003 管理员（兼顾客）
--     13800000004 → T100002 匠人（S-DEV-01 店主，兼顾客）
--  哈希与密文由本地 PII_PEPPER / PHONE_ENCRYPTION_KEY_V1 生成：换密钥后需重跑
--  PhoneHasher（src/main/java/com/zhichi/zhichibackend/common/security/PhoneHasher.java） 重建 user_identity，否则这些号码无法登录。
--
--  执行特性：
--    · 全部为 INSERT IGNORE + 显式列名：重复执行安全，已存在的主键直接跳过，
--      **不 UPDATE、不 DELETE**，不覆盖任何现有业务数据；
--    · 依赖 db/init.sql 已执行（表必须存在）；
--    · 幂等前提是"主键相同"：本脚本记录的是执瓷本地标准数据集的自增 id，
--      从空库初始化时完全一致；对已有数据的库执行只会补缺，不会改旧行。
--
--  数据量：
--   · user_account：23 行
--   · user_identity：23 行
--   · user_role：25 行
--   · user_profile：23 行
--   · user_privacy_setting：23 行
--   · user_no_seq：4 行
--   · user_address：13 行
-- ============================================================================

SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;
SET FOREIGN_KEY_CHECKS = 0;

INSERT IGNORE INTO `user_account` (`id`, `user_no`, `nickname`, `avatar_url`, `status`, `is_test`, `last_login_at`, `created_at`, `updated_at`, `deleted_at`) VALUES (1,'U-SEED-PHONE','青瓷客','','active',0,NULL,'2026-08-12 09:00:00.000','2026-08-12 09:00:00.000',NULL);
INSERT IGNORE INTO `user_account` (`id`, `user_no`, `nickname`, `avatar_url`, `status`, `is_test`, `last_login_at`, `created_at`, `updated_at`, `deleted_at`) VALUES (2,'U-SEED-WX','窑火不熄','','active',0,NULL,'2026-08-20 14:30:00.000','2026-11-11 17:08:44.036',NULL);
INSERT IGNORE INTO `user_account` (`id`, `user_no`, `nickname`, `avatar_url`, `status`, `is_test`, `last_login_at`, `created_at`, `updated_at`, `deleted_at`) VALUES (3,'A_ADMIN_0001','执瓷平台运营','','active',0,NULL,'2026-07-01 09:00:00.000','2026-07-01 09:00:00.000',NULL);
INSERT IGNORE INTO `user_account` (`id`, `user_no`, `nickname`, `avatar_url`, `status`, `is_test`, `last_login_at`, `created_at`, `updated_at`, `deleted_at`) VALUES (101,'U-101','章景泰','','active',0,NULL,'2026-06-01 09:00:00.000','2026-06-01 09:00:00.000',NULL);
INSERT IGNORE INTO `user_account` (`id`, `user_no`, `nickname`, `avatar_url`, `status`, `is_test`, `last_login_at`, `created_at`, `updated_at`, `deleted_at`) VALUES (102,'U-102','程素云','','active',0,NULL,'2026-06-01 09:00:00.000','2026-06-01 09:00:00.000',NULL);
INSERT IGNORE INTO `user_account` (`id`, `user_no`, `nickname`, `avatar_url`, `status`, `is_test`, `last_login_at`, `created_at`, `updated_at`, `deleted_at`) VALUES (103,'U-103','江远山','','active',0,NULL,'2026-06-01 09:00:00.000','2026-06-01 09:00:00.000',NULL);
INSERT IGNORE INTO `user_account` (`id`, `user_no`, `nickname`, `avatar_url`, `status`, `is_test`, `last_login_at`, `created_at`, `updated_at`, `deleted_at`) VALUES (104,'U-104','何守正','','active',0,NULL,'2026-06-01 09:00:00.000','2026-06-01 09:00:00.000',NULL);
INSERT IGNORE INTO `user_account` (`id`, `user_no`, `nickname`, `avatar_url`, `status`, `is_test`, `last_login_at`, `created_at`, `updated_at`, `deleted_at`) VALUES (105,'U-105','苏晚晴','','active',0,NULL,'2026-06-01 09:00:00.000','2026-06-01 09:00:00.000',NULL);
INSERT IGNORE INTO `user_account` (`id`, `user_no`, `nickname`, `avatar_url`, `status`, `is_test`, `last_login_at`, `created_at`, `updated_at`, `deleted_at`) VALUES (106,'U-106','郑其航','','active',0,NULL,'2026-06-01 09:00:00.000','2026-06-01 09:00:00.000',NULL);
INSERT IGNORE INTO `user_account` (`id`, `user_no`, `nickname`, `avatar_url`, `status`, `is_test`, `last_login_at`, `created_at`, `updated_at`, `deleted_at`) VALUES (107,'U-107','林若云','','active',0,NULL,'2026-06-01 09:00:00.000','2026-06-01 09:00:00.000',NULL);
INSERT IGNORE INTO `user_account` (`id`, `user_no`, `nickname`, `avatar_url`, `status`, `is_test`, `last_login_at`, `created_at`, `updated_at`, `deleted_at`) VALUES (108,'U-108','温小满','','active',0,NULL,'2026-06-01 09:00:00.000','2026-06-01 09:00:00.000',NULL);
INSERT IGNORE INTO `user_account` (`id`, `user_no`, `nickname`, `avatar_url`, `status`, `is_test`, `last_login_at`, `created_at`, `updated_at`, `deleted_at`) VALUES (109,'U-109','沈砚秋','','active',0,NULL,'2026-06-01 09:00:00.000','2026-06-01 09:00:00.000',NULL);
INSERT IGNORE INTO `user_account` (`id`, `user_no`, `nickname`, `avatar_url`, `status`, `is_test`, `last_login_at`, `created_at`, `updated_at`, `deleted_at`) VALUES (110,'U-110','顾承钧','','active',0,NULL,'2026-06-01 09:00:00.000','2026-06-01 09:00:00.000',NULL);
INSERT IGNORE INTO `user_account` (`id`, `user_no`, `nickname`, `avatar_url`, `status`, `is_test`, `last_login_at`, `created_at`, `updated_at`, `deleted_at`) VALUES (111,'U-111','赵明堂','','active',0,NULL,'2026-06-01 09:00:00.000','2026-06-01 09:00:00.000',NULL);
INSERT IGNORE INTO `user_account` (`id`, `user_no`, `nickname`, `avatar_url`, `status`, `is_test`, `last_login_at`, `created_at`, `updated_at`, `deleted_at`) VALUES (112,'U-112','孟迟','','active',0,NULL,'2026-06-01 09:00:00.000','2026-06-01 09:00:00.000',NULL);
INSERT IGNORE INTO `user_account` (`id`, `user_no`, `nickname`, `avatar_url`, `status`, `is_test`, `last_login_at`, `created_at`, `updated_at`, `deleted_at`) VALUES (113,'U-113','叶知秋','','active',0,NULL,'2026-06-01 09:00:00.000','2026-06-01 09:00:00.000',NULL);
INSERT IGNORE INTO `user_account` (`id`, `user_no`, `nickname`, `avatar_url`, `status`, `is_test`, `last_login_at`, `created_at`, `updated_at`, `deleted_at`) VALUES (114,'U-114','陆云舟','','active',0,NULL,'2026-06-01 09:00:00.000','2026-06-01 09:00:00.000',NULL);
INSERT IGNORE INTO `user_account` (`id`, `user_no`, `nickname`, `avatar_url`, `status`, `is_test`, `last_login_at`, `created_at`, `updated_at`, `deleted_at`) VALUES (115,'U-115','许清和','','active',0,NULL,'2026-06-01 09:00:00.000','2026-06-01 09:00:00.000',NULL);
INSERT IGNORE INTO `user_account` (`id`, `user_no`, `nickname`, `avatar_url`, `status`, `is_test`, `last_login_at`, `created_at`, `updated_at`, `deleted_at`) VALUES (116,'U-116','范仲陶','','active',0,NULL,'2026-06-01 09:00:00.000','2026-06-01 09:00:00.000',NULL);
INSERT IGNORE INTO `user_account` (`id`, `user_no`, `nickname`, `avatar_url`, `status`, `is_test`, `last_login_at`, `created_at`, `updated_at`, `deleted_at`) VALUES (117,'T100001','人工验收用户','','active',1,'2026-11-16 23:17:09.782','2026-11-12 09:14:03.069','2026-11-16 23:17:09.782',NULL);
INSERT IGNORE INTO `user_account` (`id`, `user_no`, `nickname`, `avatar_url`, `status`, `is_test`, `last_login_at`, `created_at`, `updated_at`, `deleted_at`) VALUES (118,'T100002','执瓷用户','','active',1,'2026-11-13 15:50:11.007','2026-11-12 09:15:25.317','2026-11-13 15:50:11.007',NULL);
INSERT IGNORE INTO `user_account` (`id`, `user_no`, `nickname`, `avatar_url`, `status`, `is_test`, `last_login_at`, `created_at`, `updated_at`, `deleted_at`) VALUES (119,'T100003','执瓷用户','','active',1,'2026-11-15 16:04:44.854','2026-11-12 09:15:29.103','2026-11-15 16:04:44.854',NULL);
INSERT IGNORE INTO `user_account` (`id`, `user_no`, `nickname`, `avatar_url`, `status`, `is_test`, `last_login_at`, `created_at`, `updated_at`, `deleted_at`) VALUES (120,'T100004','执瓷用户','','active',1,'2026-11-15 16:04:44.831','2026-11-12 09:29:18.094','2026-11-15 16:04:44.831',NULL);
INSERT IGNORE INTO `user_identity` (`id`, `user_id`, `provider`, `identity_key_hash`, `encrypted_value`, `verified_at`, `created_at`) VALUES (1,1,'phone','b1c4769e3ad14f68ea1a96b73bbe5a83d90792f044828c5daf9d908b0738b177',NULL,'2026-09-11 10:00:00.000','2026-11-11 11:20:13.386');
INSERT IGNORE INTO `user_identity` (`id`, `user_id`, `provider`, `identity_key_hash`, `encrypted_value`, `verified_at`, `created_at`) VALUES (2,2,'wechat','e4e1e49a1e162181f71207de6f358a51c7bc3e15636816e3ee5f8f31cef24515',NULL,'2026-09-11 10:00:00.000','2026-11-11 11:20:13.386');
INSERT IGNORE INTO `user_identity` (`id`, `user_id`, `provider`, `identity_key_hash`, `encrypted_value`, `verified_at`, `created_at`) VALUES (3,3,'phone','76b3bc961ab030f63500d07b0904b200b28c01e47bc8e59e979885634dfa0a4c',NULL,'2026-09-11 10:00:00.000','2026-11-11 11:20:13.386');
INSERT IGNORE INTO `user_identity` (`id`, `user_id`, `provider`, `identity_key_hash`, `encrypted_value`, `verified_at`, `created_at`) VALUES (4,101,'wechat','d678671d592cd84a310248aea8b3131ef4d9c896a00d022f0bccdeb03663e090',NULL,'2026-09-11 10:00:00.000','2026-11-11 11:20:13.386');
INSERT IGNORE INTO `user_identity` (`id`, `user_id`, `provider`, `identity_key_hash`, `encrypted_value`, `verified_at`, `created_at`) VALUES (5,102,'wechat','ccfd1da86c9a333c1e45ab175a70e42c5f68702b6535900a9134c899692ac50d',NULL,'2026-09-11 10:00:00.000','2026-11-11 11:20:13.386');
INSERT IGNORE INTO `user_identity` (`id`, `user_id`, `provider`, `identity_key_hash`, `encrypted_value`, `verified_at`, `created_at`) VALUES (6,103,'wechat','6ede7413403360bf2ad076b782081d3cadb3e0844a0e204c90fa76de422ee541',NULL,'2026-09-11 10:00:00.000','2026-11-11 11:20:13.386');
INSERT IGNORE INTO `user_identity` (`id`, `user_id`, `provider`, `identity_key_hash`, `encrypted_value`, `verified_at`, `created_at`) VALUES (7,104,'wechat','7aeb4ae0293173ccb7d5bb9ea9330c1aeafdefcb3c7072dbd77fef7c0667580e',NULL,'2026-09-11 10:00:00.000','2026-11-11 11:20:13.386');
INSERT IGNORE INTO `user_identity` (`id`, `user_id`, `provider`, `identity_key_hash`, `encrypted_value`, `verified_at`, `created_at`) VALUES (8,105,'wechat','bc6e8b07126789e3cce99326849d256b3f259a3c2a53c8d3d32318f647463ba3',NULL,'2026-09-11 10:00:00.000','2026-11-11 11:20:13.386');
INSERT IGNORE INTO `user_identity` (`id`, `user_id`, `provider`, `identity_key_hash`, `encrypted_value`, `verified_at`, `created_at`) VALUES (9,106,'wechat','45b4a4c5973397cc24fb5778a19e37afdda6d5fd09e12fe430bfc5acf1dc6c06',NULL,'2026-09-11 10:00:00.000','2026-11-11 11:20:13.386');
INSERT IGNORE INTO `user_identity` (`id`, `user_id`, `provider`, `identity_key_hash`, `encrypted_value`, `verified_at`, `created_at`) VALUES (10,107,'wechat','4aa4ac963623bb078b8dd8148588ae8bb7f89dc6635896901f35f5ef772ffd2c',NULL,'2026-09-11 10:00:00.000','2026-11-11 11:20:13.386');
INSERT IGNORE INTO `user_identity` (`id`, `user_id`, `provider`, `identity_key_hash`, `encrypted_value`, `verified_at`, `created_at`) VALUES (11,108,'wechat','0a39d6bb7751f1cb2a11aa7f8001132f6b0621e3b8191d6c194387d4cd8c5bd2',NULL,'2026-09-11 10:00:00.000','2026-11-11 11:20:13.386');
INSERT IGNORE INTO `user_identity` (`id`, `user_id`, `provider`, `identity_key_hash`, `encrypted_value`, `verified_at`, `created_at`) VALUES (12,109,'wechat','df400817f2f2f63cceccddfa5d103f4d6cde34b1c33d120326819e80cc8c91c7',NULL,'2026-09-11 10:00:00.000','2026-11-11 11:20:13.386');
INSERT IGNORE INTO `user_identity` (`id`, `user_id`, `provider`, `identity_key_hash`, `encrypted_value`, `verified_at`, `created_at`) VALUES (13,110,'wechat','2dc34d8ab7287ef0a9cf6cb79c7d5a6836332785e3ddb9a8b4bf948821e4878c',NULL,'2026-09-11 10:00:00.000','2026-11-11 11:20:13.386');
INSERT IGNORE INTO `user_identity` (`id`, `user_id`, `provider`, `identity_key_hash`, `encrypted_value`, `verified_at`, `created_at`) VALUES (14,111,'wechat','6458fc33159d5aa0df9089ccb487ffaddb7a17d1fe9efa950b51f8b02a6f51f8',NULL,'2026-09-11 10:00:00.000','2026-11-11 11:20:13.386');
INSERT IGNORE INTO `user_identity` (`id`, `user_id`, `provider`, `identity_key_hash`, `encrypted_value`, `verified_at`, `created_at`) VALUES (15,112,'wechat','4d27d32d816b1280b595dfe42c1485b2c79293e8b8376c5694e7eeb862df75a3',NULL,'2026-09-11 10:00:00.000','2026-11-11 11:20:13.386');
INSERT IGNORE INTO `user_identity` (`id`, `user_id`, `provider`, `identity_key_hash`, `encrypted_value`, `verified_at`, `created_at`) VALUES (16,113,'wechat','2cc9dd8d8562eb8b96ddc66cef165a08ebc8e83232bcd3ccce5f3354dd7d4517',NULL,'2026-09-11 10:00:00.000','2026-11-11 11:20:13.386');
INSERT IGNORE INTO `user_identity` (`id`, `user_id`, `provider`, `identity_key_hash`, `encrypted_value`, `verified_at`, `created_at`) VALUES (17,114,'wechat','4731f89a734cdfb74cda2206cf1298b492068c21860ab029d7429ce489b650eb',NULL,'2026-09-11 10:00:00.000','2026-11-11 11:20:13.386');
INSERT IGNORE INTO `user_identity` (`id`, `user_id`, `provider`, `identity_key_hash`, `encrypted_value`, `verified_at`, `created_at`) VALUES (18,115,'wechat','fe3655ce3715709160ad0f66851adfcf004260fcdfb0741534c6da73fb909279',NULL,'2026-09-11 10:00:00.000','2026-11-11 11:20:13.386');
INSERT IGNORE INTO `user_identity` (`id`, `user_id`, `provider`, `identity_key_hash`, `encrypted_value`, `verified_at`, `created_at`) VALUES (19,116,'wechat','8a97a19f9477d41a6b350a99498e7c5b7a77341c6604059e1aac5cd398c664ad',NULL,'2026-09-11 10:00:00.000','2026-11-11 11:20:13.386');
INSERT IGNORE INTO `user_identity` (`id`, `user_id`, `provider`, `identity_key_hash`, `encrypted_value`, `verified_at`, `created_at`) VALUES (20,117,'phone','58c33b6154862be4cc411a3022c6548045aba725f0e631bd7d8a704fb25f64fc',_binary '���@;�GEw���ԣ\r*��Vn�\0\�,[=\�Q\�^�\��\�','2026-11-12 09:14:03.076','2026-11-12 09:14:03.076');
INSERT IGNORE INTO `user_identity` (`id`, `user_id`, `provider`, `identity_key_hash`, `encrypted_value`, `verified_at`, `created_at`) VALUES (21,118,'phone','085241d4e8214c96ce99cc790e29309fc2783601b38fdae34ea4f58c78fd67d2',_binary 'J>�\�\�J�\�\�鲐��\�u\�\Z\'�\n\�ꠡ�\��5\�N/7','2026-11-12 09:15:25.325','2026-11-12 09:15:25.325');
INSERT IGNORE INTO `user_identity` (`id`, `user_id`, `provider`, `identity_key_hash`, `encrypted_value`, `verified_at`, `created_at`) VALUES (22,119,'phone','3a54986f504a36d57d84a6e7cfc40523668d4021291f90ae4701adb6e57ebcea',_binary '��\�kM�^,��^%\�dZ\�\�\"I\��\��=����\Zb\�6\�d','2026-11-12 09:15:29.105','2026-11-12 09:15:29.105');
INSERT IGNORE INTO `user_identity` (`id`, `user_id`, `provider`, `identity_key_hash`, `encrypted_value`, `verified_at`, `created_at`) VALUES (23,120,'phone','c5be7abd85d5879fbdd2f45bad23e63b91c238dfda1bb35400c6b711dc086438',_binary '\',0Y��k�c\�?6 	Uݣ�\�]5�A�rQ�m�T�','2026-11-12 09:29:18.099','2026-11-12 09:29:18.099');
INSERT IGNORE INTO `user_role` (`id`, `user_id`, `role_code`, `granted_by`, `granted_at`) VALUES (1,1,'customer',NULL,'2026-09-11 10:00:00.000');
INSERT IGNORE INTO `user_role` (`id`, `user_id`, `role_code`, `granted_by`, `granted_at`) VALUES (2,2,'customer',NULL,'2026-09-11 10:00:00.000');
INSERT IGNORE INTO `user_role` (`id`, `user_id`, `role_code`, `granted_by`, `granted_at`) VALUES (3,3,'admin',NULL,'2026-09-11 10:00:00.000');
INSERT IGNORE INTO `user_role` (`id`, `user_id`, `role_code`, `granted_by`, `granted_at`) VALUES (4,101,'artisan',NULL,'2026-09-11 10:00:00.000');
INSERT IGNORE INTO `user_role` (`id`, `user_id`, `role_code`, `granted_by`, `granted_at`) VALUES (5,102,'artisan',NULL,'2026-09-11 10:00:00.000');
INSERT IGNORE INTO `user_role` (`id`, `user_id`, `role_code`, `granted_by`, `granted_at`) VALUES (6,103,'artisan',NULL,'2026-09-11 10:00:00.000');
INSERT IGNORE INTO `user_role` (`id`, `user_id`, `role_code`, `granted_by`, `granted_at`) VALUES (7,104,'artisan',NULL,'2026-09-11 10:00:00.000');
INSERT IGNORE INTO `user_role` (`id`, `user_id`, `role_code`, `granted_by`, `granted_at`) VALUES (8,105,'artisan',NULL,'2026-09-11 10:00:00.000');
INSERT IGNORE INTO `user_role` (`id`, `user_id`, `role_code`, `granted_by`, `granted_at`) VALUES (9,106,'artisan',NULL,'2026-09-11 10:00:00.000');
INSERT IGNORE INTO `user_role` (`id`, `user_id`, `role_code`, `granted_by`, `granted_at`) VALUES (10,107,'artisan',NULL,'2026-09-11 10:00:00.000');
INSERT IGNORE INTO `user_role` (`id`, `user_id`, `role_code`, `granted_by`, `granted_at`) VALUES (11,108,'artisan',NULL,'2026-09-11 10:00:00.000');
INSERT IGNORE INTO `user_role` (`id`, `user_id`, `role_code`, `granted_by`, `granted_at`) VALUES (12,109,'artisan',NULL,'2026-09-11 10:00:00.000');
INSERT IGNORE INTO `user_role` (`id`, `user_id`, `role_code`, `granted_by`, `granted_at`) VALUES (13,110,'artisan',NULL,'2026-09-11 10:00:00.000');
INSERT IGNORE INTO `user_role` (`id`, `user_id`, `role_code`, `granted_by`, `granted_at`) VALUES (14,111,'artisan',NULL,'2026-09-11 10:00:00.000');
INSERT IGNORE INTO `user_role` (`id`, `user_id`, `role_code`, `granted_by`, `granted_at`) VALUES (15,112,'artisan',NULL,'2026-09-11 10:00:00.000');
INSERT IGNORE INTO `user_role` (`id`, `user_id`, `role_code`, `granted_by`, `granted_at`) VALUES (16,113,'artisan',NULL,'2026-09-11 10:00:00.000');
INSERT IGNORE INTO `user_role` (`id`, `user_id`, `role_code`, `granted_by`, `granted_at`) VALUES (17,114,'artisan',NULL,'2026-09-11 10:00:00.000');
INSERT IGNORE INTO `user_role` (`id`, `user_id`, `role_code`, `granted_by`, `granted_at`) VALUES (18,115,'artisan',NULL,'2026-09-11 10:00:00.000');
INSERT IGNORE INTO `user_role` (`id`, `user_id`, `role_code`, `granted_by`, `granted_at`) VALUES (19,116,'artisan',NULL,'2026-09-11 10:00:00.000');
INSERT IGNORE INTO `user_role` (`id`, `user_id`, `role_code`, `granted_by`, `granted_at`) VALUES (20,117,'customer',NULL,'2026-11-12 09:14:03.078');
INSERT IGNORE INTO `user_role` (`id`, `user_id`, `role_code`, `granted_by`, `granted_at`) VALUES (21,118,'customer',NULL,'2026-11-12 09:15:25.327');
INSERT IGNORE INTO `user_role` (`id`, `user_id`, `role_code`, `granted_by`, `granted_at`) VALUES (22,119,'customer',NULL,'2026-11-12 09:15:29.106');
INSERT IGNORE INTO `user_role` (`id`, `user_id`, `role_code`, `granted_by`, `granted_at`) VALUES (23,118,'artisan',NULL,'2026-11-12 09:15:35.906');
INSERT IGNORE INTO `user_role` (`id`, `user_id`, `role_code`, `granted_by`, `granted_at`) VALUES (24,119,'admin',NULL,'2026-11-12 09:15:35.906');
INSERT IGNORE INTO `user_role` (`id`, `user_id`, `role_code`, `granted_by`, `granted_at`) VALUES (25,120,'customer',NULL,'2026-11-12 09:29:18.101');
INSERT IGNORE INTO `user_profile` (`user_id`, `gender`, `province`, `city`, `district`, `birthday`, `bio`, `updated_at`) VALUES (1,'保密','江西','景德镇','',NULL,'','2026-11-11 11:20:13.387');
INSERT IGNORE INTO `user_profile` (`user_id`, `gender`, `province`, `city`, `district`, `birthday`, `bio`, `updated_at`) VALUES (2,'保密','浙江','杭州','',NULL,'','2026-11-11 11:20:13.387');
INSERT IGNORE INTO `user_profile` (`user_id`, `gender`, `province`, `city`, `district`, `birthday`, `bio`, `updated_at`) VALUES (3,'保密','江西','景德镇','',NULL,'','2026-11-11 11:20:13.387');
INSERT IGNORE INTO `user_profile` (`user_id`, `gender`, `province`, `city`, `district`, `birthday`, `bio`, `updated_at`) VALUES (101,'保密','江西','景德镇','',NULL,'','2026-11-11 11:20:13.387');
INSERT IGNORE INTO `user_profile` (`user_id`, `gender`, `province`, `city`, `district`, `birthday`, `bio`, `updated_at`) VALUES (102,'保密','江西','景德镇','',NULL,'','2026-11-11 11:20:13.387');
INSERT IGNORE INTO `user_profile` (`user_id`, `gender`, `province`, `city`, `district`, `birthday`, `bio`, `updated_at`) VALUES (103,'保密','江西','景德镇','',NULL,'','2026-11-11 11:20:13.387');
INSERT IGNORE INTO `user_profile` (`user_id`, `gender`, `province`, `city`, `district`, `birthday`, `bio`, `updated_at`) VALUES (104,'保密','江西','景德镇','',NULL,'','2026-11-11 11:20:13.387');
INSERT IGNORE INTO `user_profile` (`user_id`, `gender`, `province`, `city`, `district`, `birthday`, `bio`, `updated_at`) VALUES (105,'保密','浙江','龙泉','',NULL,'','2026-11-11 11:20:13.387');
INSERT IGNORE INTO `user_profile` (`user_id`, `gender`, `province`, `city`, `district`, `birthday`, `bio`, `updated_at`) VALUES (106,'保密','福建','建阳','',NULL,'','2026-11-11 11:20:13.387');
INSERT IGNORE INTO `user_profile` (`user_id`, `gender`, `province`, `city`, `district`, `birthday`, `bio`, `updated_at`) VALUES (107,'保密','江西','景德镇','',NULL,'','2026-11-11 11:20:13.387');
INSERT IGNORE INTO `user_profile` (`user_id`, `gender`, `province`, `city`, `district`, `birthday`, `bio`, `updated_at`) VALUES (108,'保密','江西','景德镇','',NULL,'','2026-11-11 11:20:13.387');
INSERT IGNORE INTO `user_profile` (`user_id`, `gender`, `province`, `city`, `district`, `birthday`, `bio`, `updated_at`) VALUES (109,'保密','江西','景德镇','',NULL,'','2026-11-11 11:20:13.387');
INSERT IGNORE INTO `user_profile` (`user_id`, `gender`, `province`, `city`, `district`, `birthday`, `bio`, `updated_at`) VALUES (110,'保密','福建','建阳','',NULL,'','2026-11-11 11:20:13.387');
INSERT IGNORE INTO `user_profile` (`user_id`, `gender`, `province`, `city`, `district`, `birthday`, `bio`, `updated_at`) VALUES (111,'保密','河南','汝州','',NULL,'','2026-11-11 11:20:13.387');
INSERT IGNORE INTO `user_profile` (`user_id`, `gender`, `province`, `city`, `district`, `birthday`, `bio`, `updated_at`) VALUES (112,'保密','江西','景德镇','',NULL,'','2026-11-11 11:20:13.387');
INSERT IGNORE INTO `user_profile` (`user_id`, `gender`, `province`, `city`, `district`, `birthday`, `bio`, `updated_at`) VALUES (113,'保密','浙江','龙泉','',NULL,'','2026-11-11 11:20:13.387');
INSERT IGNORE INTO `user_profile` (`user_id`, `gender`, `province`, `city`, `district`, `birthday`, `bio`, `updated_at`) VALUES (114,'保密','江西','景德镇','',NULL,'','2026-11-11 11:20:13.387');
INSERT IGNORE INTO `user_profile` (`user_id`, `gender`, `province`, `city`, `district`, `birthday`, `bio`, `updated_at`) VALUES (115,'保密','福建','德化','',NULL,'','2026-11-11 11:20:13.387');
INSERT IGNORE INTO `user_profile` (`user_id`, `gender`, `province`, `city`, `district`, `birthday`, `bio`, `updated_at`) VALUES (116,'保密','江苏','宜兴','',NULL,'','2026-11-11 11:20:13.387');
INSERT IGNORE INTO `user_profile` (`user_id`, `gender`, `province`, `city`, `district`, `birthday`, `bio`, `updated_at`) VALUES (117,'保密','','','',NULL,'','2026-11-12 10:28:43.051');
INSERT IGNORE INTO `user_profile` (`user_id`, `gender`, `province`, `city`, `district`, `birthday`, `bio`, `updated_at`) VALUES (118,'保密','','','',NULL,'','2026-11-12 09:15:25.329');
INSERT IGNORE INTO `user_profile` (`user_id`, `gender`, `province`, `city`, `district`, `birthday`, `bio`, `updated_at`) VALUES (119,'保密','','','',NULL,'','2026-11-12 09:15:29.108');
INSERT IGNORE INTO `user_profile` (`user_id`, `gender`, `province`, `city`, `district`, `birthday`, `bio`, `updated_at`) VALUES (120,'保密','','','',NULL,'','2026-11-12 10:28:35.638');
INSERT IGNORE INTO `user_privacy_setting` (`user_id`, `personalized_recommendation`, `collection_visible`, `history_enabled`, `personalized_ads`, `updated_at`) VALUES (1,1,0,1,0,'2026-11-11 11:20:13.388');
INSERT IGNORE INTO `user_privacy_setting` (`user_id`, `personalized_recommendation`, `collection_visible`, `history_enabled`, `personalized_ads`, `updated_at`) VALUES (2,1,0,1,0,'2026-11-11 11:20:13.388');
INSERT IGNORE INTO `user_privacy_setting` (`user_id`, `personalized_recommendation`, `collection_visible`, `history_enabled`, `personalized_ads`, `updated_at`) VALUES (3,1,0,1,0,'2026-11-11 11:20:13.388');
INSERT IGNORE INTO `user_privacy_setting` (`user_id`, `personalized_recommendation`, `collection_visible`, `history_enabled`, `personalized_ads`, `updated_at`) VALUES (101,1,0,1,0,'2026-11-11 11:20:13.388');
INSERT IGNORE INTO `user_privacy_setting` (`user_id`, `personalized_recommendation`, `collection_visible`, `history_enabled`, `personalized_ads`, `updated_at`) VALUES (102,1,0,1,0,'2026-11-11 11:20:13.388');
INSERT IGNORE INTO `user_privacy_setting` (`user_id`, `personalized_recommendation`, `collection_visible`, `history_enabled`, `personalized_ads`, `updated_at`) VALUES (103,1,0,1,0,'2026-11-11 11:20:13.388');
INSERT IGNORE INTO `user_privacy_setting` (`user_id`, `personalized_recommendation`, `collection_visible`, `history_enabled`, `personalized_ads`, `updated_at`) VALUES (104,1,0,1,0,'2026-11-11 11:20:13.388');
INSERT IGNORE INTO `user_privacy_setting` (`user_id`, `personalized_recommendation`, `collection_visible`, `history_enabled`, `personalized_ads`, `updated_at`) VALUES (105,1,0,1,0,'2026-11-11 11:20:13.388');
INSERT IGNORE INTO `user_privacy_setting` (`user_id`, `personalized_recommendation`, `collection_visible`, `history_enabled`, `personalized_ads`, `updated_at`) VALUES (106,1,0,1,0,'2026-11-11 11:20:13.388');
INSERT IGNORE INTO `user_privacy_setting` (`user_id`, `personalized_recommendation`, `collection_visible`, `history_enabled`, `personalized_ads`, `updated_at`) VALUES (107,1,0,1,0,'2026-11-11 11:20:13.388');
INSERT IGNORE INTO `user_privacy_setting` (`user_id`, `personalized_recommendation`, `collection_visible`, `history_enabled`, `personalized_ads`, `updated_at`) VALUES (108,1,0,1,0,'2026-11-11 11:20:13.388');
INSERT IGNORE INTO `user_privacy_setting` (`user_id`, `personalized_recommendation`, `collection_visible`, `history_enabled`, `personalized_ads`, `updated_at`) VALUES (109,1,0,1,0,'2026-11-11 11:20:13.388');
INSERT IGNORE INTO `user_privacy_setting` (`user_id`, `personalized_recommendation`, `collection_visible`, `history_enabled`, `personalized_ads`, `updated_at`) VALUES (110,1,0,1,0,'2026-11-11 11:20:13.388');
INSERT IGNORE INTO `user_privacy_setting` (`user_id`, `personalized_recommendation`, `collection_visible`, `history_enabled`, `personalized_ads`, `updated_at`) VALUES (111,1,0,1,0,'2026-11-11 11:20:13.388');
INSERT IGNORE INTO `user_privacy_setting` (`user_id`, `personalized_recommendation`, `collection_visible`, `history_enabled`, `personalized_ads`, `updated_at`) VALUES (112,1,0,1,0,'2026-11-11 11:20:13.388');
INSERT IGNORE INTO `user_privacy_setting` (`user_id`, `personalized_recommendation`, `collection_visible`, `history_enabled`, `personalized_ads`, `updated_at`) VALUES (113,1,0,1,0,'2026-11-11 11:20:13.388');
INSERT IGNORE INTO `user_privacy_setting` (`user_id`, `personalized_recommendation`, `collection_visible`, `history_enabled`, `personalized_ads`, `updated_at`) VALUES (114,1,0,1,0,'2026-11-11 11:20:13.388');
INSERT IGNORE INTO `user_privacy_setting` (`user_id`, `personalized_recommendation`, `collection_visible`, `history_enabled`, `personalized_ads`, `updated_at`) VALUES (115,1,0,1,0,'2026-11-11 11:20:13.388');
INSERT IGNORE INTO `user_privacy_setting` (`user_id`, `personalized_recommendation`, `collection_visible`, `history_enabled`, `personalized_ads`, `updated_at`) VALUES (116,1,0,1,0,'2026-11-11 11:20:13.388');
INSERT IGNORE INTO `user_privacy_setting` (`user_id`, `personalized_recommendation`, `collection_visible`, `history_enabled`, `personalized_ads`, `updated_at`) VALUES (117,1,0,1,0,'2026-11-12 09:14:03.084');
INSERT IGNORE INTO `user_privacy_setting` (`user_id`, `personalized_recommendation`, `collection_visible`, `history_enabled`, `personalized_ads`, `updated_at`) VALUES (118,1,0,1,0,'2026-11-12 09:15:25.331');
INSERT IGNORE INTO `user_privacy_setting` (`user_id`, `personalized_recommendation`, `collection_visible`, `history_enabled`, `personalized_ads`, `updated_at`) VALUES (119,1,0,1,0,'2026-11-12 09:15:29.110');
INSERT IGNORE INTO `user_privacy_setting` (`user_id`, `personalized_recommendation`, `collection_visible`, `history_enabled`, `personalized_ads`, `updated_at`) VALUES (120,1,0,1,0,'2026-11-12 09:29:18.104');
INSERT IGNORE INTO `user_no_seq` (`id`, `created_at`) VALUES (100001,'2026-11-12 09:14:03.052');
INSERT IGNORE INTO `user_no_seq` (`id`, `created_at`) VALUES (100002,'2026-11-12 09:15:25.302');
INSERT IGNORE INTO `user_no_seq` (`id`, `created_at`) VALUES (100003,'2026-11-12 09:15:29.097');
INSERT IGNORE INTO `user_no_seq` (`id`, `created_at`) VALUES (100004,'2026-11-12 09:29:18.085');
INSERT IGNORE INTO `user_address` (`id`, `user_id`, `receiver_name`, `phone_encrypted`, `province`, `city`, `district`, `detail`, `is_default`, `created_at`, `updated_at`, `deleted_at`) VALUES (1,117,'张三',_binary '�{y��O�V;\n�)OӔ\�\�\�!ແ�d$\Z\�\����\�g{\�','江西省','景德镇市','珠山区','新厂路 1 号',0,'2026-11-13 13:38:41.847','2026-11-13 13:39:44.694','2026-11-13 13:39:44.694');
INSERT IGNORE INTO `user_address` (`id`, `user_id`, `receiver_name`, `phone_encrypted`, `province`, `city`, `district`, `detail`, `is_default`, `created_at`, `updated_at`, `deleted_at`) VALUES (2,117,'李四',_binary 'cM~3�����y\�\�?ܜ\�,\�q#�C�0\�C�Ή$�\�`8��9','江西省','景德镇市','昌江区','陶溪川 2 号',0,'2026-11-13 13:38:42.013','2026-11-13 13:39:44.673','2026-11-13 13:39:44.673');
INSERT IGNORE INTO `user_address` (`id`, `user_id`, `receiver_name`, `phone_encrypted`, `province`, `city`, `district`, `detail`, `is_default`, `created_at`, `updated_at`, `deleted_at`) VALUES (3,117,'隔离用例A1',_binary '4/6\�褘���\Z\rB_H\�?�����m\�@l\�3\��V$\�|�\�','江西省','景德镇市','珠山区','新厂路 1 号',0,'2026-11-13 13:39:44.830','2026-11-13 13:39:44.948','2026-11-13 13:39:44.948');
INSERT IGNORE INTO `user_address` (`id`, `user_id`, `receiver_name`, `phone_encrypted`, `province`, `city`, `district`, `detail`, `is_default`, `created_at`, `updated_at`, `deleted_at`) VALUES (4,117,'隔离用例A2改',_binary '\�3�\��\�\�s\�%\0 \��\�\�O��\�9��>L\�U\\\�\�M\�:\r','江西省','景德镇市','昌江区','陶溪川 2 号',0,'2026-11-13 13:39:44.858','2026-11-13 13:39:45.524','2026-11-13 13:39:45.524');
INSERT IGNORE INTO `user_address` (`id`, `user_id`, `receiver_name`, `phone_encrypted`, `province`, `city`, `district`, `detail`, `is_default`, `created_at`, `updated_at`, `deleted_at`) VALUES (5,117,'隔离用例A1',_binary '\�)\�\�$�^pW�l\�\�\�:X\�BxB=�$OIٳ�҈�ع�','江西省','景德镇市','珠山区','新厂路 1 号',0,'2026-11-13 13:43:38.318','2026-11-13 13:43:38.392','2026-11-13 13:43:38.392');
INSERT IGNORE INTO `user_address` (`id`, `user_id`, `receiver_name`, `phone_encrypted`, `province`, `city`, `district`, `detail`, `is_default`, `created_at`, `updated_at`, `deleted_at`) VALUES (6,117,'隔离用例A2改',_binary '!�\�P�\�}\�S9@t���S�N�\�$S��+\�\�kf�\0�\�','江西省','景德镇市','昌江区','陶溪川 2 号',0,'2026-11-13 13:43:38.343','2026-11-13 13:43:38.741','2026-11-13 13:43:38.741');
INSERT IGNORE INTO `user_address` (`id`, `user_id`, `receiver_name`, `phone_encrypted`, `province`, `city`, `district`, `detail`, `is_default`, `created_at`, `updated_at`, `deleted_at`) VALUES (7,117,'隔离用例A1',_binary 'j�4{=\�Z\�Dl�Iy\�VC����\�ى�(޵�|��¦Nb�','江西省','景德镇市','珠山区','新厂路 1 号',0,'2026-11-13 13:43:58.130','2026-11-13 13:43:58.180','2026-11-13 13:43:58.180');
INSERT IGNORE INTO `user_address` (`id`, `user_id`, `receiver_name`, `phone_encrypted`, `province`, `city`, `district`, `detail`, `is_default`, `created_at`, `updated_at`, `deleted_at`) VALUES (8,117,'隔离用例A2改',_binary '�-��\�\�M\�:\�l��~��\"��|.\�?�Մ\�\"&U6@��c��\�\�','江西省','景德镇市','昌江区','陶溪川 2 号',0,'2026-11-13 13:43:58.142','2026-11-13 13:43:58.444','2026-11-13 13:43:58.444');
INSERT IGNORE INTO `user_address` (`id`, `user_id`, `receiver_name`, `phone_encrypted`, `province`, `city`, `district`, `detail`, `is_default`, `created_at`, `updated_at`, `deleted_at`) VALUES (9,117,'隔离用例A1',_binary '\�s�(��g\�6>�^�.r\�\�\�E\�Ǔ��ԢP6:�)�\���r','江西省','景德镇市','珠山区','新厂路 1 号',0,'2026-11-13 13:44:18.029','2026-11-13 13:44:18.084','2026-11-13 13:44:18.084');
INSERT IGNORE INTO `user_address` (`id`, `user_id`, `receiver_name`, `phone_encrypted`, `province`, `city`, `district`, `detail`, `is_default`, `created_at`, `updated_at`, `deleted_at`) VALUES (10,117,'隔离用例A2改',_binary '� ��1^f�E\�nT6]ۉ\�\�ډ���\�m��\�+X�6B','江西省','景德镇市','昌江区','陶溪川 2 号',0,'2026-11-13 13:44:18.041','2026-11-13 13:44:18.320','2026-11-13 13:44:18.320');
INSERT IGNORE INTO `user_address` (`id`, `user_id`, `receiver_name`, `phone_encrypted`, `province`, `city`, `district`, `detail`, `is_default`, `created_at`, `updated_at`, `deleted_at`) VALUES (11,117,'隔离用例A1',_binary 'ȑ��\�yoɥ\�&\�\�x�-�\�o?<�L�\��H�\�I\�U\\','江西省','景德镇市','珠山区','新厂路 1 号',0,'2026-11-13 13:48:01.306','2026-11-13 13:48:01.348','2026-11-13 13:48:01.348');
INSERT IGNORE INTO `user_address` (`id`, `user_id`, `receiver_name`, `phone_encrypted`, `province`, `city`, `district`, `detail`, `is_default`, `created_at`, `updated_at`, `deleted_at`) VALUES (12,117,'隔离用例A2改',_binary 'ėA�̦�\�cyTxY��\����\�\�M\�T��\�\�\0\0FP','江西省','景德镇市','昌江区','陶溪川 2 号',0,'2026-11-13 13:48:01.316','2026-11-13 13:48:01.570','2026-11-13 13:48:01.570');
INSERT IGNORE INTO `user_address` (`id`, `user_id`, `receiver_name`, `phone_encrypted`, `province`, `city`, `district`, `detail`, `is_default`, `created_at`, `updated_at`, `deleted_at`) VALUES (13,117,'王三',_binary 'S\�\�\�\�.ꍞ��ܸB\�pS�\�\�~�!�gJ	\�h�\�H�','北京市','北京市','东城区','东城一号',1,'2026-11-16 23:18:28.927','2026-11-16 23:18:28.927',NULL);

SET FOREIGN_KEY_CHECKS = 1;

-- ============================================================================
--  执瓷 · 供给侧种子（店铺 / 作品 / 图片 / 属性 / 溯源）
--
--  18 家店铺、22 件在售作品、作品图片与属性、一物一码溯源节点。订单、评价、售后都以这里的作品与店铺为事实来源。
--
--  执行特性：
--    · 全部为 INSERT IGNORE + 显式列名：重复执行安全，已存在的主键直接跳过，
--      **不 UPDATE、不 DELETE**，不覆盖任何现有业务数据；
--    · 依赖 db/init.sql 已执行（表必须存在）；
--    · 幂等前提是"主键相同"：本脚本记录的是执瓷本地标准数据集的自增 id，
--      从空库初始化时完全一致；对已有数据的库执行只会补缺，不会改旧行。
--
--  数据量：
--   · media_object：18 行
--   · shop：18 行
--   · shop_member：17 行
--   · shop_profile_media：16 行
--   · product：48 行
--   · product_media：41 行
--   · product_attribute：200 行
--   · product_tag：60 行
--   · product_vessel：28 行
--   · product_trace：20 行
--   · product_trace_node：100 行
-- ============================================================================

SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;
SET FOREIGN_KEY_CHECKS = 0;

INSERT IGNORE INTO `media_object` (`id`, `object_key`, `owner_user_id`, `scope`, `shop_id`, `content_type`, `size_bytes`, `original_name`, `storage`, `created_at`, `deleted_at`) VALUES (1,'shops/19/products/202611/cbc506bee76e4357b8a9ce4c96faeb3b.jpg',118,'product',19,'image/jpeg',512,'p2-test.jpg','local','2026-11-13 14:44:29.739',NULL);
INSERT IGNORE INTO `media_object` (`id`, `object_key`, `owner_user_id`, `scope`, `shop_id`, `content_type`, `size_bytes`, `original_name`, `storage`, `created_at`, `deleted_at`) VALUES (2,'shops/19/products/202611/a9ad127d944f4633b232240f06acd61d.jpg',118,'product',19,'image/jpeg',512,'p2-test.jpg','local','2026-11-13 14:58:41.773',NULL);
INSERT IGNORE INTO `media_object` (`id`, `object_key`, `owner_user_id`, `scope`, `shop_id`, `content_type`, `size_bytes`, `original_name`, `storage`, `created_at`, `deleted_at`) VALUES (3,'shops/19/products/202611/c6d113f368424b7295e36176a50f577e.jpg',118,'product',19,'image/jpeg',511,'p3.jpg','local','2026-11-13 15:41:37.143',NULL);
INSERT IGNORE INTO `media_object` (`id`, `object_key`, `owner_user_id`, `scope`, `shop_id`, `content_type`, `size_bytes`, `original_name`, `storage`, `created_at`, `deleted_at`) VALUES (4,'shops/19/products/202611/d36cf7e618294c139b729e1443137dfb.jpg',118,'product',19,'image/jpeg',512,'p3.jpg','local','2026-11-13 15:43:50.002',NULL);
INSERT IGNORE INTO `media_object` (`id`, `object_key`, `owner_user_id`, `scope`, `shop_id`, `content_type`, `size_bytes`, `original_name`, `storage`, `created_at`, `deleted_at`) VALUES (5,'shops/19/products/202611/1013127b98e94e68beec7d0e62cfb59f.jpg',118,'product',19,'image/jpeg',512,'p3.jpg','local','2026-11-13 15:43:50.144',NULL);
INSERT IGNORE INTO `media_object` (`id`, `object_key`, `owner_user_id`, `scope`, `shop_id`, `content_type`, `size_bytes`, `original_name`, `storage`, `created_at`, `deleted_at`) VALUES (6,'shops/19/products/202611/58cdc580e92a41bdbca3d39ddbe4f160.jpg',118,'product',19,'image/jpeg',512,'p3.jpg','local','2026-11-13 15:43:50.287',NULL);
INSERT IGNORE INTO `media_object` (`id`, `object_key`, `owner_user_id`, `scope`, `shop_id`, `content_type`, `size_bytes`, `original_name`, `storage`, `created_at`, `deleted_at`) VALUES (7,'shops/19/products/202611/9b5b2f17a0714dc6b24bfae214a3943a.jpg',118,'product',19,'image/jpeg',512,'p3.jpg','local','2026-11-13 15:48:05.694',NULL);
INSERT IGNORE INTO `media_object` (`id`, `object_key`, `owner_user_id`, `scope`, `shop_id`, `content_type`, `size_bytes`, `original_name`, `storage`, `created_at`, `deleted_at`) VALUES (8,'shops/19/products/202611/3b2c1dce3ba94458bef3e05cba8740c4.jpg',118,'product',19,'image/jpeg',512,'p3.jpg','local','2026-11-13 15:48:05.816',NULL);
INSERT IGNORE INTO `media_object` (`id`, `object_key`, `owner_user_id`, `scope`, `shop_id`, `content_type`, `size_bytes`, `original_name`, `storage`, `created_at`, `deleted_at`) VALUES (9,'shops/19/products/202611/84d2e40a70a94b489fc1ea0f8629ac47.jpg',118,'product',19,'image/jpeg',512,'p3.jpg','local','2026-11-13 15:48:05.941',NULL);
INSERT IGNORE INTO `media_object` (`id`, `object_key`, `owner_user_id`, `scope`, `shop_id`, `content_type`, `size_bytes`, `original_name`, `storage`, `created_at`, `deleted_at`) VALUES (10,'shops/19/products/202611/21754ce00ebc4956b3a9f357a75f0bc3.jpg',118,'product',19,'image/jpeg',512,'p3.jpg','local','2026-11-13 15:48:39.490',NULL);
INSERT IGNORE INTO `media_object` (`id`, `object_key`, `owner_user_id`, `scope`, `shop_id`, `content_type`, `size_bytes`, `original_name`, `storage`, `created_at`, `deleted_at`) VALUES (11,'shops/19/products/202611/09754cdbdaee445c8674a282a0fbb35f.jpg',118,'product',19,'image/jpeg',512,'p3.jpg','local','2026-11-13 15:48:39.601',NULL);
INSERT IGNORE INTO `media_object` (`id`, `object_key`, `owner_user_id`, `scope`, `shop_id`, `content_type`, `size_bytes`, `original_name`, `storage`, `created_at`, `deleted_at`) VALUES (12,'shops/19/products/202611/e62eb0daae4c4141b7e3b687bb70d8d6.jpg',118,'product',19,'image/jpeg',512,'p3.jpg','local','2026-11-13 15:48:39.727',NULL);
INSERT IGNORE INTO `media_object` (`id`, `object_key`, `owner_user_id`, `scope`, `shop_id`, `content_type`, `size_bytes`, `original_name`, `storage`, `created_at`, `deleted_at`) VALUES (13,'shops/19/products/202611/a221e3c97f4641e5ac9e43d46ee386c9.jpg',118,'product',19,'image/jpeg',512,'p3.jpg','local','2026-11-13 15:49:40.736',NULL);
INSERT IGNORE INTO `media_object` (`id`, `object_key`, `owner_user_id`, `scope`, `shop_id`, `content_type`, `size_bytes`, `original_name`, `storage`, `created_at`, `deleted_at`) VALUES (14,'shops/19/products/202611/f5409c51209a4a1ea817e77144489a94.jpg',118,'product',19,'image/jpeg',512,'p3.jpg','local','2026-11-13 15:49:40.847',NULL);
INSERT IGNORE INTO `media_object` (`id`, `object_key`, `owner_user_id`, `scope`, `shop_id`, `content_type`, `size_bytes`, `original_name`, `storage`, `created_at`, `deleted_at`) VALUES (15,'shops/19/products/202611/7938c0e10153426ca71ac0343024f773.jpg',118,'product',19,'image/jpeg',512,'p3.jpg','local','2026-11-13 15:49:40.959',NULL);
INSERT IGNORE INTO `media_object` (`id`, `object_key`, `owner_user_id`, `scope`, `shop_id`, `content_type`, `size_bytes`, `original_name`, `storage`, `created_at`, `deleted_at`) VALUES (16,'shops/19/products/202611/15aa05230d9142479523dabeaf91c905.jpg',118,'product',19,'image/jpeg',512,'p3.jpg','local','2026-11-13 16:03:54.443',NULL);
INSERT IGNORE INTO `media_object` (`id`, `object_key`, `owner_user_id`, `scope`, `shop_id`, `content_type`, `size_bytes`, `original_name`, `storage`, `created_at`, `deleted_at`) VALUES (17,'shops/19/products/202611/eb505db8ccdc475eafbe0687b3214fac.jpg',118,'product',19,'image/jpeg',512,'p3.jpg','local','2026-11-13 16:03:54.565',NULL);
INSERT IGNORE INTO `media_object` (`id`, `object_key`, `owner_user_id`, `scope`, `shop_id`, `content_type`, `size_bytes`, `original_name`, `storage`, `created_at`, `deleted_at`) VALUES (18,'shops/19/products/202611/c1503b43486040b785e0816c5d2f7508.jpg',118,'product',19,'image/jpeg',512,'p3.jpg','local','2026-11-13 16:03:54.672',NULL);
INSERT IGNORE INTO `shop` (`id`, `shop_no`, `name`, `entity_type`, `intro`, `owner_user_id`, `status`, `is_test`, `level_code`, `city`, `region_id`, `founded_year`, `years_in_business`, `good_rate`, `fans_count`, `created_at`, `updated_at`, `deleted_at`) VALUES (1,'S1','景泰天青窑','personal','三代柴窑世家，专攻天青釉与汝窑系。窑口坐落景德镇三宝村，坚持一窑一色、不做复烧，每只杯盏开片皆自然天成。',101,'active',0,'master','江西·景德镇',401,2019,24,99.20,12860,'2026-09-11 10:00:00.000','2026-11-11 12:08:44.532',NULL);
INSERT IGNORE INTO `shop` (`id`, `shop_no`, `name`, `entity_type`, `intro`, `owner_user_id`, `status`, `is_test`, `level_code`, `city`, `region_id`, `founded_year`, `years_in_business`, `good_rate`, `fans_count`, `created_at`, `updated_at`, `deleted_at`) VALUES (2,'S2','素云粉彩工作室','personal','省级陶瓷艺术大师，从业三十一年，工笔粉彩一脉。荷塘、仕女、花鸟皆有代表作，坚持纯手绘不用贴花。',102,'active',0,'master','江西·景德镇',401,2017,31,99.80,20530,'2026-09-11 10:00:00.000','2026-11-11 12:08:44.532',NULL);
INSERT IGNORE INTO `shop` (`id`, `shop_no`, `name`, `entity_type`, `intro`, `owner_user_id`, `status`, `is_test`, `level_code`, `city`, `region_id`, `founded_year`, `years_in_business`, `good_rate`, `fans_count`, `created_at`, `updated_at`, `deleted_at`) VALUES (3,'S3','远山青花堂','personal','专做传统青花，苏麻离青发色。缠枝莲、海水江崖纹为看家题材，独立拉坯绘制，尺寸克重皆可定制。',103,'active',0,'premium','江西·景德镇',401,2020,12,98.50,8760,'2026-09-11 10:00:00.000','2026-11-11 12:08:44.532',NULL);
INSERT IGNORE INTO `shop` (`id`, `shop_no`, `name`, `entity_type`, `intro`, `owner_user_id`, `status`, `is_test`, `level_code`, `city`, `region_id`, `founded_year`, `years_in_business`, `good_rate`, `fans_count`, `created_at`, `updated_at`, `deleted_at`) VALUES (4,'S4','守正颜色釉馆','personal','四十年窑火生涯，主攻铜红釉系——郎窑红、祭红、豇豆红。窑变孤品居多，一器一价，支持视频验货。',104,'active',0,'master','江西·景德镇',401,2015,40,100.00,34200,'2026-09-11 10:00:00.000','2026-11-11 12:08:44.532',NULL);
INSERT IGNORE INTO `shop` (`id`, `shop_no`, `name`, `entity_type`, `intro`, `owner_user_id`, `status`, `is_test`, `level_code`, `city`, `region_id`, `founded_year`, `years_in_business`, `good_rate`, `fans_count`, `created_at`, `updated_at`, `deleted_at`) VALUES (5,'S5','晚晴小筑','personal','景漂青年匠人，影青与釉里红爱好者。器型轻巧现代，适配年轻人的日常茶席，价格亲民。',105,'active',0,'cert','浙江·龙泉',402,2022,6,97.20,5240,'2026-09-11 10:00:00.000','2026-11-11 12:08:44.532',NULL);
INSERT IGNORE INTO `shop` (`id`, `shop_no`, `name`, `entity_type`, `intro`, `owner_user_id`, `status`, `is_test`, `level_code`, `city`, `region_id`, `founded_year`, `years_in_business`, `good_rate`, `fans_count`, `created_at`, `updated_at`, `deleted_at`) VALUES (6,'S6','其航建盏坊','personal','福建建阳水吉本地窑口，铁系结晶釉专研。兔毫、油滴、鹧鸪斑皆有稳定品格，斗茶器标准器。',106,'active',0,'master','福建·建阳',406,2018,27,99.50,15680,'2026-09-11 10:00:00.000','2026-11-11 12:08:44.532',NULL);
INSERT IGNORE INTO `shop` (`id`, `shop_no`, `name`, `entity_type`, `intro`, `owner_user_id`, `status`, `is_test`, `level_code`, `city`, `region_id`, `founded_year`, `years_in_business`, `good_rate`, `fans_count`, `created_at`, `updated_at`, `deleted_at`) VALUES (7,'S7','若云器物','personal','偏爱月白与海棠，做温润舒展的花器与茶器。主张\"器物要留一点呼吸感\"，器型不做满。',107,'active',0,'premium','江西·景德镇',401,2019,10,98.00,9640,'2026-09-11 10:00:00.000','2026-11-11 12:08:44.532',NULL);
INSERT IGNORE INTO `shop` (`id`, `shop_no`, `name`, `entity_type`, `intro`, `owner_user_id`, `status`, `is_test`, `level_code`, `city`, `region_id`, `founded_year`, `years_in_business`, `good_rate`, `fans_count`, `created_at`, `updated_at`, `deleted_at`) VALUES (8,'S8','小满粗陶','personal','粗陶与化妆土路线，保留手捏起伏与颗粒手感。早餐杯碟成套，是很多家庭的日常口粮器。',108,'active',0,'cert','江西·景德镇',401,2021,5,96.80,6890,'2026-09-11 10:00:00.000','2026-11-11 12:08:44.532',NULL);
INSERT IGNORE INTO `shop` (`id`, `shop_no`, `name`, `entity_type`, `intro`, `owner_user_id`, `status`, `is_test`, `level_code`, `city`, `region_id`, `founded_year`, `years_in_business`, `good_rate`, `fans_count`, `created_at`, `updated_at`, `deleted_at`) VALUES (9,'S9','砚秋珍藏瓷','personal','三十五年功力，豇豆红、石榴尊等传统吉祥器型见长。作品多入藏家序列，支持溯源与证书。',109,'active',0,'master','江西·景德镇',401,2014,35,99.90,41200,'2026-09-11 10:00:00.000','2026-11-11 12:08:44.532',NULL);
INSERT IGNORE INTO `shop` (`id`, `shop_no`, `name`, `entity_type`, `intro`, `owner_user_id`, `status`, `is_test`, `level_code`, `city`, `region_id`, `founded_year`, `years_in_business`, `good_rate`, `fans_count`, `created_at`, `updated_at`, `deleted_at`) VALUES (10,'S10','承钧曜变工作室','personal','专研曜变与油滴，窑变成瓷率极低。每盏附窑位记录与显微照片，可视频看茶变。',110,'active',0,'premium','福建·建阳',406,2017,16,98.80,18740,'2026-09-11 10:00:00.000','2026-11-11 12:08:44.532',NULL);
INSERT IGNORE INTO `shop` (`id`, `shop_no`, `name`, `entity_type`, `intro`, `owner_user_id`, `status`, `is_test`, `level_code`, `city`, `region_id`, `founded_year`, `years_in_business`, `good_rate`, `fans_count`, `created_at`, `updated_at`, `deleted_at`) VALUES (11,'S11','明堂汝窑','personal','汝州本地窑口，以玛瑙入釉，天青釉温润内敛。香灰胎、蝉翼纹为标准特征，主攻食器与陈设。',111,'active',0,'master','河南·汝州',405,2016,33,99.60,26310,'2026-09-11 10:00:00.000','2026-11-11 12:08:44.532',NULL);
INSERT IGNORE INTO `shop` (`id`, `shop_no`, `name`, `entity_type`, `intro`, `owner_user_id`, `status`, `is_test`, `level_code`, `city`, `region_id`, `founded_year`, `years_in_business`, `good_rate`, `fans_count`, `created_at`, `updated_at`, `deleted_at`) VALUES (12,'S12','孟迟雕塑工作室','personal','主攻青白瓷堆雕与吉祥造像，童子、瑞兽系列憨态可掬。适合案头陈设与节庆礼赠。',112,'active',0,'cert','江西·景德镇',401,2020,8,97.50,7320,'2026-09-11 10:00:00.000','2026-11-11 12:08:44.532',NULL);
INSERT IGNORE INTO `shop` (`id`, `shop_no`, `name`, `entity_type`, `intro`, `owner_user_id`, `status`, `is_test`, `level_code`, `city`, `region_id`, `founded_year`, `years_in_business`, `good_rate`, `fans_count`, `created_at`, `updated_at`, `deleted_at`) VALUES (13,'S13','知秋青瓷','personal','龙泉青瓷新一代匠人，粉青、梅子青与哥窑开片兼修。刻花水波与金丝铁线为招牌。',113,'active',0,'premium','浙江·龙泉',402,2018,14,98.60,11290,'2026-09-11 10:00:00.000','2026-11-11 12:08:44.532',NULL);
INSERT IGNORE INTO `shop` (`id`, `shop_no`, `name`, `entity_type`, `intro`, `owner_user_id`, `status`, `is_test`, `level_code`, `city`, `region_id`, `founded_year`, `years_in_business`, `good_rate`, `fans_count`, `created_at`, `updated_at`, `deleted_at`) VALUES (14,'S14','云舟瓷画馆','personal','国画功底出身，以瓷为纸做新彩青绿山水瓷板画。可定制尺寸与题材，含装裱与挂装指导。',114,'active',0,'master','江西·景德镇',401,2016,29,99.70,22780,'2026-09-11 10:00:00.000','2026-11-11 12:08:44.532',NULL);
INSERT IGNORE INTO `shop` (`id`, `shop_no`, `name`, `entity_type`, `intro`, `owner_user_id`, `status`, `is_test`, `level_code`, `city`, `region_id`, `founded_year`, `years_in_business`, `good_rate`, `fans_count`, `created_at`, `updated_at`, `deleted_at`) VALUES (15,'S15','清和瓷花','personal','德化白瓷捏花专研，做 jewelry 级轻量瓷饰。瓷花、项链、耳饰成系列，日常佩戴无负担。',115,'active',0,'cert','福建·德化',403,2019,7,97.80,14860,'2026-09-11 10:00:00.000','2026-11-11 12:08:44.532',NULL);
INSERT IGNORE INTO `shop` (`id`, `shop_no`, `name`, `entity_type`, `intro`, `owner_user_id`, `status`, `is_test`, `level_code`, `city`, `region_id`, `founded_year`, `years_in_business`, `good_rate`, `fans_count`, `created_at`, `updated_at`, `deleted_at`) VALUES (16,'S16','仲陶紫砂','personal','宜兴原矿紫泥全手工，素面无饰见功底。石瓢、仿古、西施等经典器型，泡养日久自成包浆。',116,'active',0,'master','江苏·宜兴',404,2015,38,99.80,29840,'2026-09-11 10:00:00.000','2026-11-11 12:08:44.532',NULL);
INSERT IGNORE INTO `shop` (`id`, `shop_no`, `name`, `entity_type`, `intro`, `owner_user_id`, `status`, `is_test`, `level_code`, `city`, `region_id`, `founded_year`, `years_in_business`, `good_rate`, `fans_count`, `created_at`, `updated_at`, `deleted_at`) VALUES (19,'S-DEV-01','执瓷测试店','personal','x',118,'active',1,'master','江西·景德镇',401,2020,6,NULL,0,'2026-11-12 10:53:46.138','2026-11-14 15:09:04.415',NULL);
INSERT IGNORE INTO `shop` (`id`, `shop_no`, `name`, `entity_type`, `intro`, `owner_user_id`, `status`, `is_test`, `level_code`, `city`, `region_id`, `founded_year`, `years_in_business`, `good_rate`, `fans_count`, `created_at`, `updated_at`, `deleted_at`) VALUES (21,'S000021','权限用例测试店','personal',NULL,117,'active',0,'cert','',NULL,NULL,NULL,NULL,0,'2026-11-12 16:42:35.949','2026-11-12 16:44:48.930','2026-11-12 16:44:48.930');
INSERT IGNORE INTO `shop_member` (`id`, `shop_id`, `user_id`, `member_role`, `status`, `joined_at`) VALUES (1,1,101,'owner','active','2026-09-11 10:00:00.000');
INSERT IGNORE INTO `shop_member` (`id`, `shop_id`, `user_id`, `member_role`, `status`, `joined_at`) VALUES (2,2,102,'owner','active','2026-09-11 10:00:00.000');
INSERT IGNORE INTO `shop_member` (`id`, `shop_id`, `user_id`, `member_role`, `status`, `joined_at`) VALUES (3,3,103,'owner','active','2026-09-11 10:00:00.000');
INSERT IGNORE INTO `shop_member` (`id`, `shop_id`, `user_id`, `member_role`, `status`, `joined_at`) VALUES (4,4,104,'owner','active','2026-09-11 10:00:00.000');
INSERT IGNORE INTO `shop_member` (`id`, `shop_id`, `user_id`, `member_role`, `status`, `joined_at`) VALUES (5,5,105,'owner','active','2026-09-11 10:00:00.000');
INSERT IGNORE INTO `shop_member` (`id`, `shop_id`, `user_id`, `member_role`, `status`, `joined_at`) VALUES (6,6,106,'owner','active','2026-09-11 10:00:00.000');
INSERT IGNORE INTO `shop_member` (`id`, `shop_id`, `user_id`, `member_role`, `status`, `joined_at`) VALUES (7,7,107,'owner','active','2026-09-11 10:00:00.000');
INSERT IGNORE INTO `shop_member` (`id`, `shop_id`, `user_id`, `member_role`, `status`, `joined_at`) VALUES (8,8,108,'owner','active','2026-09-11 10:00:00.000');
INSERT IGNORE INTO `shop_member` (`id`, `shop_id`, `user_id`, `member_role`, `status`, `joined_at`) VALUES (9,9,109,'owner','active','2026-09-11 10:00:00.000');
INSERT IGNORE INTO `shop_member` (`id`, `shop_id`, `user_id`, `member_role`, `status`, `joined_at`) VALUES (10,10,110,'owner','active','2026-09-11 10:00:00.000');
INSERT IGNORE INTO `shop_member` (`id`, `shop_id`, `user_id`, `member_role`, `status`, `joined_at`) VALUES (11,11,111,'owner','active','2026-09-11 10:00:00.000');
INSERT IGNORE INTO `shop_member` (`id`, `shop_id`, `user_id`, `member_role`, `status`, `joined_at`) VALUES (12,12,112,'owner','active','2026-09-11 10:00:00.000');
INSERT IGNORE INTO `shop_member` (`id`, `shop_id`, `user_id`, `member_role`, `status`, `joined_at`) VALUES (13,13,113,'owner','active','2026-09-11 10:00:00.000');
INSERT IGNORE INTO `shop_member` (`id`, `shop_id`, `user_id`, `member_role`, `status`, `joined_at`) VALUES (14,14,114,'owner','active','2026-09-11 10:00:00.000');
INSERT IGNORE INTO `shop_member` (`id`, `shop_id`, `user_id`, `member_role`, `status`, `joined_at`) VALUES (15,15,115,'owner','active','2026-09-11 10:00:00.000');
INSERT IGNORE INTO `shop_member` (`id`, `shop_id`, `user_id`, `member_role`, `status`, `joined_at`) VALUES (16,16,116,'owner','active','2026-09-11 10:00:00.000');
INSERT IGNORE INTO `shop_member` (`id`, `shop_id`, `user_id`, `member_role`, `status`, `joined_at`) VALUES (17,19,118,'owner','active','2026-11-12 10:53:46.139');
INSERT IGNORE INTO `shop_profile_media` (`id`, `shop_id`, `media_type`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (1,1,'cover','https://images.unsplash.com/photo-1610701596007-11502861dcfa?w=800&q=60','',0,0,'2026-11-11 11:20:13.390');
INSERT IGNORE INTO `shop_profile_media` (`id`, `shop_id`, `media_type`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (2,2,'cover','https://images.unsplash.com/photo-1578749556568-bc2c40e68b61?w=800&q=60','',0,0,'2026-11-11 11:20:13.390');
INSERT IGNORE INTO `shop_profile_media` (`id`, `shop_id`, `media_type`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (3,3,'cover','https://images.unsplash.com/photo-1610992015732-2449b76344bc?w=800&q=60','',0,0,'2026-11-11 11:20:13.390');
INSERT IGNORE INTO `shop_profile_media` (`id`, `shop_id`, `media_type`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (4,4,'cover','https://images.unsplash.com/photo-1523800503107-5bc3ba2a6f81?w=800&q=60','',0,0,'2026-11-11 11:20:13.390');
INSERT IGNORE INTO `shop_profile_media` (`id`, `shop_id`, `media_type`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (5,5,'cover','https://images.unsplash.com/photo-1611545368553-1a6a10a7a5c6?w=800&q=60','',0,0,'2026-11-11 11:20:13.390');
INSERT IGNORE INTO `shop_profile_media` (`id`, `shop_id`, `media_type`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (6,6,'cover','https://images.unsplash.com/photo-1600585154340-be6161a56a0c?w=800&q=60','',0,0,'2026-11-11 11:20:13.390');
INSERT IGNORE INTO `shop_profile_media` (`id`, `shop_id`, `media_type`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (7,7,'cover','https://images.unsplash.com/photo-1567620905732-2d1ec7ab7445?w=800&q=60','',0,0,'2026-11-11 11:20:13.390');
INSERT IGNORE INTO `shop_profile_media` (`id`, `shop_id`, `media_type`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (8,8,'cover','https://images.unsplash.com/photo-1495474472287-4d71bcdd2085?w=800&q=60','',0,0,'2026-11-11 11:20:13.390');
INSERT IGNORE INTO `shop_profile_media` (`id`, `shop_id`, `media_type`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (9,9,'cover','https://images.unsplash.com/photo-1616486338812-3dadae4b4ace?w=800&q=60','',0,0,'2026-11-11 11:20:13.390');
INSERT IGNORE INTO `shop_profile_media` (`id`, `shop_id`, `media_type`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (10,10,'cover','https://images.unsplash.com/photo-1600585152220-90363fe7e115?w=800&q=60','',0,0,'2026-11-11 11:20:13.390');
INSERT IGNORE INTO `shop_profile_media` (`id`, `shop_id`, `media_type`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (11,11,'cover','https://images.unsplash.com/photo-1577223625816-7546f13df25d?w=800&q=60','',0,0,'2026-11-11 11:20:13.390');
INSERT IGNORE INTO `shop_profile_media` (`id`, `shop_id`, `media_type`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (12,12,'cover','https://images.unsplash.com/photo-1580301762395-203c3c24cc33?w=800&q=60','',0,0,'2026-11-11 11:20:13.390');
INSERT IGNORE INTO `shop_profile_media` (`id`, `shop_id`, `media_type`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (13,13,'cover','https://images.unsplash.com/photo-1611545368553-1a6a10a7a5c6?w=800&q=60','',0,0,'2026-11-11 11:20:13.390');
INSERT IGNORE INTO `shop_profile_media` (`id`, `shop_id`, `media_type`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (14,14,'cover','https://images.unsplash.com/photo-1577223625816-7546f13df25d?w=800&q=60','',0,0,'2026-11-11 11:20:13.390');
INSERT IGNORE INTO `shop_profile_media` (`id`, `shop_id`, `media_type`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (15,15,'cover','https://images.unsplash.com/photo-1580301762395-203c3c24cc33?w=800&q=60','',0,0,'2026-11-11 11:20:13.390');
INSERT IGNORE INTO `shop_profile_media` (`id`, `shop_id`, `media_type`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (16,16,'cover','https://images.unsplash.com/photo-1495474472287-4d71bcdd2085?w=800&q=60','',0,0,'2026-11-11 11:20:13.390');
INSERT IGNORE INTO `product` (`id`, `product_no`, `shop_id`, `title`, `description`, `scene_id`, `craft_id`, `craft_sub_id`, `region_id`, `price`, `original_price`, `theme_color_from`, `theme_color_to`, `stock_mode`, `inventory`, `sales_count`, `status`, `size_note`, `created_at`, `updated_at`, `published_at`, `deleted_at`) VALUES (1001,'P1001',1,'天青釉柴烧主人杯','柴烧三日方得一窑，天青釉色如雨后初晴。章景泰大师以古法柴窑烧制，杯身开片自然天成，每只皆为孤品。',1,203,310,401,368.00,428.00,'#7C9BB0','#A8C3D4','spot',5,0,'on_sale','口径8cm 高5.5cm','2026-09-11 10:00:00.000','2026-09-11 10:00:00.000','2026-09-11 10:00:00.000',NULL);
INSERT IGNORE INTO `product` (`id`, `product_no`, `shop_id`, `title`, `description`, `scene_id`, `craft_id`, `craft_sub_id`, `region_id`, `price`, `original_price`, `theme_color_from`, `theme_color_to`, `stock_mode`, `inventory`, `sales_count`, `status`, `size_note`, `created_at`, `updated_at`, `published_at`, `deleted_at`) VALUES (1002,'P1002',2,'粉彩荷塘手绘盖碗','工笔粉彩手绘荷塘，一笔一色皆出自程素云老师之手。薄胎透光，盖碗冲泡三才和合。',1,202,305,401,520.00,620.00,'#E7A9A9','#F3C9C1','custom',0,0,'on_sale','盖碗150ml','2026-09-11 10:00:00.000','2026-09-11 10:00:00.000','2026-09-11 10:00:00.000',NULL);
INSERT IGNORE INTO `product` (`id`, `product_no`, `shop_id`, `title`, `description`, `scene_id`, `craft_id`, `craft_sub_id`, `region_id`, `price`, `original_price`, `theme_color_from`, `theme_color_to`, `stock_mode`, `inventory`, `sales_count`, `status`, `size_note`, `created_at`, `updated_at`, `published_at`, `deleted_at`) VALUES (1003,'P1003',3,'青花缠枝莲纹三才杯','正统苏麻离青发色，缠枝莲构图疏朗。江远山匠人独立拉坯绘制，传统青花雅致耐品。',1,201,301,401,268.00,318.00,'#3E5A7A','#6E8BB0','spot',5,0,'on_sale','盖碗130ml','2026-09-11 10:00:00.000','2026-09-11 10:00:00.000','2026-09-11 10:00:00.000',NULL);
INSERT IGNORE INTO `product` (`id`, `product_no`, `shop_id`, `title`, `description`, `scene_id`, `craft_id`, `craft_sub_id`, `region_id`, `price`, `original_price`, `theme_color_from`, `theme_color_to`, `stock_mode`, `inventory`, `sales_count`, `status`, `size_note`, `created_at`, `updated_at`, `published_at`, `deleted_at`) VALUES (1004,'P1004',4,'郎窑红釉玉壶春瓶','郎窑红号称\"脱口垂足郎不流\"，釉色凝重如血。何守正师傅珍藏窑变孤品，玉壶春瓶温润端庄。',4,203,309,401,1280.00,1580.00,'#8C1F1F','#C0392B','spot',5,0,'on_sale','高28cm','2026-09-11 10:00:00.000','2026-09-11 10:00:00.000','2026-09-11 10:00:00.000',NULL);
INSERT IGNORE INTO `product` (`id`, `product_no`, `shop_id`, `title`, `description`, `scene_id`, `craft_id`, `craft_sub_id`, `region_id`, `price`, `original_price`, `theme_color_from`, `theme_color_to`, `stock_mode`, `inventory`, `sales_count`, `status`, `size_note`, `created_at`, `updated_at`, `published_at`, `deleted_at`) VALUES (1005,'P1005',5,'影青梅子青釉茶则','梅子青釉色似青梅初熟，器型简洁素雅。日常茶席的一抹清亮，手作温度触手可及。',1,203,NULL,402,128.00,158.00,'#9BB29A','#C4D2BC','spot',5,0,'on_sale','长16cm','2026-09-11 10:00:00.000','2026-09-11 10:00:00.000','2026-09-11 10:00:00.000',NULL);
INSERT IGNORE INTO `product` (`id`, `product_no`, `shop_id`, `title`, `description`, `scene_id`, `craft_id`, `craft_sub_id`, `region_id`, `price`, `original_price`, `theme_color_from`, `theme_color_to`, `stock_mode`, `inventory`, `sales_count`, `status`, `size_note`, `created_at`, `updated_at`, `published_at`, `deleted_at`) VALUES (1006,'P1006',6,'兔毫建盏束口盏','铁系结晶釉窑变兔毫，丝纹如兔毫纤长。胎体厚重，盏沿微敛，是斗茶的标准器。',1,203,NULL,406,460.00,560.00,'#4A3628','#7A5A3A','spot',5,0,'on_sale','口径9cm','2026-09-11 10:00:00.000','2026-09-11 10:00:00.000','2026-09-11 10:00:00.000',NULL);
INSERT IGNORE INTO `product` (`id`, `product_no`, `shop_id`, `title`, `description`, `scene_id`, `craft_id`, `craft_sub_id`, `region_id`, `price`, `original_price`, `theme_color_from`, `theme_color_to`, `stock_mode`, `inventory`, `sales_count`, `status`, `size_note`, `created_at`, `updated_at`, `published_at`, `deleted_at`) VALUES (1007,'P1007',7,'月白釉海棠花器','海棠式花口，月白釉温柔似月光。斜插一枝花便是一室清雅，造型舒展不落俗套。',3,203,NULL,401,388.00,458.00,'#AEBFD0','#D7E1E8','spot',5,0,'on_sale','高12cm 口径10cm','2026-09-11 10:00:00.000','2026-09-11 10:00:00.000','2026-09-11 10:00:00.000',NULL);
INSERT IGNORE INTO `product` (`id`, `product_no`, `shop_id`, `title`, `description`, `scene_id`, `craft_id`, `craft_sub_id`, `region_id`, `price`, `original_price`, `theme_color_from`, `theme_color_to`, `stock_mode`, `inventory`, `sales_count`, `status`, `size_note`, `created_at`, `updated_at`, `published_at`, `deleted_at`) VALUES (1008,'P1008',8,'粗陶手作早餐杯碟组','粗陶质地温润厚实，保留手捏的轻微起伏。杯碟成套，开启有仪式感的一天。',2,206,NULL,401,188.00,228.00,'#B98A6E','#D8B49A','spot',5,0,'on_sale','杯250ml 碟17cm','2026-09-11 10:00:00.000','2026-09-11 10:00:00.000','2026-09-11 10:00:00.000',NULL);
INSERT IGNORE INTO `product` (`id`, `product_no`, `shop_id`, `title`, `description`, `scene_id`, `craft_id`, `craft_sub_id`, `region_id`, `price`, `original_price`, `theme_color_from`, `theme_color_to`, `stock_mode`, `inventory`, `sales_count`, `status`, `size_note`, `created_at`, `updated_at`, `published_at`, `deleted_at`) VALUES (1009,'P1009',9,'豇豆红釉石榴尊','豇豆红釉娇艳而含蓄，窑口难仿。石榴尊寓意多子多福，为重要节庆与馈赠雅器。',4,203,308,401,2180.00,2680.00,'#A04A3A','#C87B6A','custom',0,0,'on_sale','高18cm','2026-09-11 10:00:00.000','2026-09-11 10:00:00.000','2026-09-11 10:00:00.000',NULL);
INSERT IGNORE INTO `product` (`id`, `product_no`, `shop_id`, `title`, `description`, `scene_id`, `craft_id`, `craft_sub_id`, `region_id`, `price`, `original_price`, `theme_color_from`, `theme_color_to`, `stock_mode`, `inventory`, `sales_count`, `status`, `size_note`, `created_at`, `updated_at`, `published_at`, `deleted_at`) VALUES (1010,'P1010',10,'天目曜变茶盏','釉面光斑如夜空中之曜目，转动见彩。曜变成瓷率极低，此盏为顾承钧近年稀见作品。',1,203,NULL,406,1560.00,1860.00,'#2E2A3A','#5A4A6E','spot',5,0,'on_sale','口径8.5cm','2026-09-11 10:00:00.000','2026-09-11 10:00:00.000','2026-09-11 10:00:00.000',NULL);
INSERT IGNORE INTO `product` (`id`, `product_no`, `shop_id`, `title`, `description`, `scene_id`, `craft_id`, `craft_sub_id`, `region_id`, `price`, `original_price`, `theme_color_from`, `theme_color_to`, `stock_mode`, `inventory`, `sales_count`, `status`, `size_note`, `created_at`, `updated_at`, `published_at`, `deleted_at`) VALUES (1011,'P1011',11,'汝窑天青釉莲花碗','以玛瑙入釉，天青釉色温润内敛，蝉翼纹自然天成。莲花碗形出淤泥而不染之姿。',2,203,310,405,698.00,828.00,'#9FB5C9','#C6D2DC','custom',0,0,'on_sale','口径16cm','2026-09-11 10:00:00.000','2026-09-11 10:00:00.000','2026-09-11 10:00:00.000',NULL);
INSERT IGNORE INTO `product` (`id`, `product_no`, `shop_id`, `title`, `description`, `scene_id`, `craft_id`, `craft_sub_id`, `region_id`, `price`, `original_price`, `theme_color_from`, `theme_color_to`, `stock_mode`, `inventory`, `sales_count`, `status`, `size_note`, `created_at`, `updated_at`, `published_at`, `deleted_at`) VALUES (1012,'P1012',12,'青白瓷婴戏童子摆件','童子抱鱼造型憨态可掬，青白瓷透亮润泽。吉祥寓意年年有余，为案头妙趣之作。',4,204,316,401,320.00,388.00,'#BFCFC4','#DDE6DE','spot',5,0,'on_sale','高10cm','2026-09-11 10:00:00.000','2026-09-11 10:00:00.000','2026-09-11 10:00:00.000',NULL);
INSERT IGNORE INTO `product` (`id`, `product_no`, `shop_id`, `title`, `description`, `scene_id`, `craft_id`, `craft_sub_id`, `region_id`, `price`, `original_price`, `theme_color_from`, `theme_color_to`, `stock_mode`, `inventory`, `sales_count`, `status`, `size_note`, `created_at`, `updated_at`, `published_at`, `deleted_at`) VALUES (1013,'P1013',3,'青花缠枝分酒器温酒壶套装','一套一壶二分酒，宴客温酒皆宜。釉料无铅安全，手工青花缠枝，酒席上的体面之器。',2,201,301,401,468.00,568.00,'#41618A','#7C9CC0','spot',5,0,'on_sale','壶220ml 杯35ml','2026-09-11 10:00:00.000','2026-09-11 10:00:00.000','2026-09-11 10:00:00.000',NULL);
INSERT IGNORE INTO `product` (`id`, `product_no`, `shop_id`, `title`, `description`, `scene_id`, `craft_id`, `craft_sub_id`, `region_id`, `price`, `original_price`, `theme_color_from`, `theme_color_to`, `stock_mode`, `inventory`, `sales_count`, `status`, `size_note`, `created_at`, `updated_at`, `published_at`, `deleted_at`) VALUES (1014,'P1014',13,'龙泉粉青釉笔洗','粉青釉厚润如凝脂，器壁刻水波暗纹。洗笔之余亦是一方案头清供。',3,203,NULL,402,356.00,428.00,'#9DBFAE','#C9DED0','spot',5,0,'on_sale','口径13cm','2026-09-11 10:00:00.000','2026-09-11 10:00:00.000','2026-09-11 10:00:00.000',NULL);
INSERT IGNORE INTO `product` (`id`, `product_no`, `shop_id`, `title`, `description`, `scene_id`, `craft_id`, `craft_sub_id`, `region_id`, `price`, `original_price`, `theme_color_from`, `theme_color_to`, `stock_mode`, `inventory`, `sales_count`, `status`, `size_note`, `created_at`, `updated_at`, `published_at`, `deleted_at`) VALUES (1015,'P1015',14,'新彩山水瓷板画「远岫」','以瓷为纸，新彩绘青绿远岫。陆云舟兼具国画功底，一笔一皴皆是山水气韵。',4,205,318,401,3680.00,4280.00,'#5E6B7A','#93A3B2','spot',5,0,'on_sale','60×40cm','2026-09-11 10:00:00.000','2026-09-11 10:00:00.000','2026-09-11 10:00:00.000',NULL);
INSERT IGNORE INTO `product` (`id`, `product_no`, `shop_id`, `title`, `description`, `scene_id`, `craft_id`, `craft_sub_id`, `region_id`, `price`, `original_price`, `theme_color_from`, `theme_color_to`, `stock_mode`, `inventory`, `sales_count`, `status`, `size_note`, `created_at`, `updated_at`, `published_at`, `deleted_at`) VALUES (1016,'P1016',15,'德化白瓷瓷花耳饰','象牙白瓷手捏成一朵瓷花，轻若无物。jewelry 级精细手工，日常佩戴亦不觉负担。',5,204,317,403,168.00,208.00,'#EDE6DA','#FBF6EE','spot',5,0,'on_sale','长2.6cm','2026-09-11 10:00:00.000','2026-09-11 10:00:00.000','2026-09-11 10:00:00.000',NULL);
INSERT IGNORE INTO `product` (`id`, `product_no`, `shop_id`, `title`, `description`, `scene_id`, `craft_id`, `craft_sub_id`, `region_id`, `price`, `original_price`, `theme_color_from`, `theme_color_to`, `stock_mode`, `inventory`, `sales_count`, `status`, `size_note`, `created_at`, `updated_at`, `published_at`, `deleted_at`) VALUES (1017,'P1017',13,'哥窑金丝铁线大瓶','开片金丝铁线交织如网，粗粝与温润同体。高挑器型适配玄关与客厅落地陈设。',4,203,NULL,402,2880.00,3380.00,'#8E8B7A','#BAB5A0','spot',5,0,'on_sale','高46cm','2026-09-11 10:00:00.000','2026-09-11 10:00:00.000','2026-09-11 10:00:00.000',NULL);
INSERT IGNORE INTO `product` (`id`, `product_no`, `shop_id`, `title`, `description`, `scene_id`, `craft_id`, `craft_sub_id`, `region_id`, `price`, `original_price`, `theme_color_from`, `theme_color_to`, `stock_mode`, `inventory`, `sales_count`, `status`, `size_note`, `created_at`, `updated_at`, `published_at`, `deleted_at`) VALUES (1018,'P1018',8,'祭红釉莲瓣香插','祭红釉色沉静，莲瓣托座承一炷线香。燃香时釉面映光，是书房里的一点静气。',3,203,308,401,198.00,248.00,'#9C2B2B','#C85A4A','spot',5,0,'on_sale','口径5cm','2026-09-11 10:00:00.000','2026-09-11 10:00:00.000','2026-09-11 10:00:00.000',NULL);
INSERT IGNORE INTO `product` (`id`, `product_no`, `shop_id`, `title`, `description`, `scene_id`, `craft_id`, `craft_sub_id`, `region_id`, `price`, `original_price`, `theme_color_from`, `theme_color_to`, `stock_mode`, `inventory`, `sales_count`, `status`, `size_note`, `created_at`, `updated_at`, `published_at`, `deleted_at`) VALUES (1019,'P1019',16,'宜兴紫砂素面石瓢壶','原矿紫泥全手工，素面无饰更见功底。石瓢壶出水爽利，泡养日久自有温润包浆。',1,206,NULL,404,1580.00,1880.00,'#6B4A38','#9C7256','spot',5,0,'on_sale','容量200ml','2026-09-11 10:00:00.000','2026-09-11 10:00:00.000','2026-09-11 10:00:00.000',NULL);
INSERT IGNORE INTO `product` (`id`, `product_no`, `shop_id`, `title`, `description`, `scene_id`, `craft_id`, `craft_sub_id`, `region_id`, `price`, `original_price`, `theme_color_from`, `theme_color_to`, `stock_mode`, `inventory`, `sales_count`, `status`, `size_note`, `created_at`, `updated_at`, `published_at`, `deleted_at`) VALUES (1020,'P1020',5,'青花釉里红陶瓷手串','青花与釉里红同器而烧，红蓝相映成趣。瓷珠轻巧贴合腕间，是\"景漂\"设计款的小心机。',5,201,303,401,268.00,328.00,'#3E5A7A','#A8503F','spot',5,0,'on_sale','珠径8mm','2026-09-11 10:00:00.000','2026-09-11 10:00:00.000','2026-09-11 10:00:00.000',NULL);
INSERT IGNORE INTO `product` (`id`, `product_no`, `shop_id`, `title`, `description`, `scene_id`, `craft_id`, `craft_sub_id`, `region_id`, `price`, `original_price`, `theme_color_from`, `theme_color_to`, `stock_mode`, `inventory`, `sales_count`, `status`, `size_note`, `created_at`, `updated_at`, `published_at`, `deleted_at`) VALUES (1023,'T-P0001',19,'测试作品 · 天青盖碗','P1 验收用测试商品（is_test 店铺作品），用于验证商品详情、评价与溯源的开发直访开关。',1,203,NULL,401,980.00,1280.00,'#9DB4A8','#6E8B7B','spot',20,0,'on_sale','口径 9.5cm · 高 6.2cm','2026-11-12 10:53:46.140','2026-11-12 10:53:46.140','2026-11-12 10:53:46.140',NULL);
INSERT IGNORE INTO `product` (`id`, `product_no`, `shop_id`, `title`, `description`, `scene_id`, `craft_id`, `craft_sub_id`, `region_id`, `price`, `original_price`, `theme_color_from`, `theme_color_to`, `stock_mode`, `inventory`, `sales_count`, `status`, `size_note`, `created_at`, `updated_at`, `published_at`, `deleted_at`) VALUES (1024,'T-P0002',19,'测试作品 · 青花文房笔洗','P1 验收用测试商品（is_test 店铺作品），用于验证商品列表恒排除与分页口径。',3,201,NULL,401,1560.00,1980.00,'#DCE6F0','#7C93A8','spot',8,0,'on_sale','口径 14cm · 高 4.5cm','2026-11-12 10:53:46.140','2026-11-12 10:53:46.140','2026-11-12 10:53:46.140',NULL);
INSERT IGNORE INTO `product` (`id`, `product_no`, `shop_id`, `title`, `description`, `scene_id`, `craft_id`, `craft_sub_id`, `region_id`, `price`, `original_price`, `theme_color_from`, `theme_color_to`, `stock_mode`, `inventory`, `sales_count`, `status`, `size_note`, `created_at`, `updated_at`, `published_at`, `deleted_at`) VALUES (1025,'P1025',19,'P2巡检天青杯','',1,203,NULL,401,368.00,NULL,'','','spot',3,0,'pending','','2026-11-13 14:44:29.389','2026-11-13 14:44:46.195',NULL,'2026-11-13 14:44:46.195');
INSERT IGNORE INTO `product` (`id`, `product_no`, `shop_id`, `title`, `description`, `scene_id`, `craft_id`, `craft_sub_id`, `region_id`, `price`, `original_price`, `theme_color_from`, `theme_color_to`, `stock_mode`, `inventory`, `sales_count`, `status`, `size_note`, `created_at`, `updated_at`, `published_at`, `deleted_at`) VALUES (1026,'P1026',19,'P2巡检天青杯','',1,203,NULL,401,368.00,NULL,'','','spot',3,0,'pending','','2026-11-13 14:58:41.475','2026-11-13 14:58:42.342',NULL,'2026-11-13 14:58:42.342');
INSERT IGNORE INTO `product` (`id`, `product_no`, `shop_id`, `title`, `description`, `scene_id`, `craft_id`, `craft_sub_id`, `region_id`, `price`, `original_price`, `theme_color_from`, `theme_color_to`, `stock_mode`, `inventory`, `sales_count`, `status`, `size_note`, `created_at`, `updated_at`, `published_at`, `deleted_at`) VALUES (1027,'P1027',19,'P3巡检·青花缠枝莲纹瓶','',1,203,NULL,401,1280.00,NULL,'','','spot',2,0,'on_sale','','2026-11-13 15:41:42.844','2026-11-13 15:43:45.191','2026-11-13 15:41:52.974','2026-11-13 15:43:45.191');
INSERT IGNORE INTO `product` (`id`, `product_no`, `shop_id`, `title`, `description`, `scene_id`, `craft_id`, `craft_sub_id`, `region_id`, `price`, `original_price`, `theme_color_from`, `theme_color_to`, `stock_mode`, `inventory`, `sales_count`, `status`, `size_note`, `created_at`, `updated_at`, `published_at`, `deleted_at`) VALUES (1028,'P1028',19,'P3巡检·驳回用例瓶','',1,203,NULL,401,880.00,NULL,'','','spot',1,0,'pending','','2026-11-13 15:42:17.783','2026-11-13 15:43:45.191',NULL,'2026-11-13 15:43:45.191');
INSERT IGNORE INTO `product` (`id`, `product_no`, `shop_id`, `title`, `description`, `scene_id`, `craft_id`, `craft_sub_id`, `region_id`, `price`, `original_price`, `theme_color_from`, `theme_color_to`, `stock_mode`, `inventory`, `sales_count`, `status`, `size_note`, `created_at`, `updated_at`, `published_at`, `deleted_at`) VALUES (1029,'P1029',19,'P3巡检·并发用例瓶','',1,203,NULL,401,660.00,NULL,'','','spot',1,0,'on_sale','','2026-11-13 15:42:35.211','2026-11-13 15:43:45.191','2026-11-13 15:42:36.375','2026-11-13 15:43:45.191');
INSERT IGNORE INTO `product` (`id`, `product_no`, `shop_id`, `title`, `description`, `scene_id`, `craft_id`, `craft_sub_id`, `region_id`, `price`, `original_price`, `theme_color_from`, `theme_color_to`, `stock_mode`, `inventory`, `sales_count`, `status`, `size_note`, `created_at`, `updated_at`, `published_at`, `deleted_at`) VALUES (1030,'P1030',19,'P3巡检·并发用例瓶B','',1,203,NULL,401,660.00,NULL,'','','spot',1,0,'on_sale','','2026-11-13 15:42:50.247','2026-11-13 15:43:45.191','2026-11-13 15:42:51.410','2026-11-13 15:43:45.191');
INSERT IGNORE INTO `product` (`id`, `product_no`, `shop_id`, `title`, `description`, `scene_id`, `craft_id`, `craft_sub_id`, `region_id`, `price`, `original_price`, `theme_color_from`, `theme_color_to`, `stock_mode`, `inventory`, `sales_count`, `status`, `size_note`, `created_at`, `updated_at`, `published_at`, `deleted_at`) VALUES (1031,'P1031',19,'P3巡检·通过用例','',1,203,NULL,401,1280.00,NULL,'','','spot',2,0,'on_sale','','2026-11-13 15:43:49.917','2026-11-13 15:43:51.039','2026-11-13 15:43:50.557','2026-11-13 15:43:51.039');
INSERT IGNORE INTO `product` (`id`, `product_no`, `shop_id`, `title`, `description`, `scene_id`, `craft_id`, `craft_sub_id`, `region_id`, `price`, `original_price`, `theme_color_from`, `theme_color_to`, `stock_mode`, `inventory`, `sales_count`, `status`, `size_note`, `created_at`, `updated_at`, `published_at`, `deleted_at`) VALUES (1032,'P1032',19,'P3巡检·驳回用例','',1,203,NULL,401,1280.00,NULL,'','','spot',2,0,'pending','','2026-11-13 15:43:50.070','2026-11-13 15:43:51.039',NULL,'2026-11-13 15:43:51.039');
INSERT IGNORE INTO `product` (`id`, `product_no`, `shop_id`, `title`, `description`, `scene_id`, `craft_id`, `craft_sub_id`, `region_id`, `price`, `original_price`, `theme_color_from`, `theme_color_to`, `stock_mode`, `inventory`, `sales_count`, `status`, `size_note`, `created_at`, `updated_at`, `published_at`, `deleted_at`) VALUES (1033,'P1033',19,'P3巡检·并发用例','',1,203,NULL,401,1280.00,NULL,'','','spot',2,0,'on_sale','','2026-11-13 15:43:50.205','2026-11-13 15:43:51.039','2026-11-13 15:43:50.695','2026-11-13 15:43:51.039');
INSERT IGNORE INTO `product` (`id`, `product_no`, `shop_id`, `title`, `description`, `scene_id`, `craft_id`, `craft_sub_id`, `region_id`, `price`, `original_price`, `theme_color_from`, `theme_color_to`, `stock_mode`, `inventory`, `sales_count`, `status`, `size_note`, `created_at`, `updated_at`, `published_at`, `deleted_at`) VALUES (1034,'P1034',19,'P3巡检·草稿用例','',1,203,NULL,NULL,99.00,NULL,'','','spot',0,0,'draft','','2026-11-13 15:43:50.652','2026-11-13 15:43:51.039',NULL,'2026-11-13 15:43:51.039');
INSERT IGNORE INTO `product` (`id`, `product_no`, `shop_id`, `title`, `description`, `scene_id`, `craft_id`, `craft_sub_id`, `region_id`, `price`, `original_price`, `theme_color_from`, `theme_color_to`, `stock_mode`, `inventory`, `sales_count`, `status`, `size_note`, `created_at`, `updated_at`, `published_at`, `deleted_at`) VALUES (1035,'P1035',19,'P3巡检·通过用例','',1,203,NULL,401,1280.00,NULL,'','','spot',2,0,'on_sale','','2026-11-13 15:48:05.616','2026-11-13 15:48:06.648','2026-11-13 15:48:06.174','2026-11-13 15:48:06.648');
INSERT IGNORE INTO `product` (`id`, `product_no`, `shop_id`, `title`, `description`, `scene_id`, `craft_id`, `craft_sub_id`, `region_id`, `price`, `original_price`, `theme_color_from`, `theme_color_to`, `stock_mode`, `inventory`, `sales_count`, `status`, `size_note`, `created_at`, `updated_at`, `published_at`, `deleted_at`) VALUES (1036,'P1036',19,'P3巡检·驳回用例','',1,203,NULL,401,1280.00,NULL,'','','spot',2,0,'pending','','2026-11-13 15:48:05.749','2026-11-13 15:48:06.648',NULL,'2026-11-13 15:48:06.648');
INSERT IGNORE INTO `product` (`id`, `product_no`, `shop_id`, `title`, `description`, `scene_id`, `craft_id`, `craft_sub_id`, `region_id`, `price`, `original_price`, `theme_color_from`, `theme_color_to`, `stock_mode`, `inventory`, `sales_count`, `status`, `size_note`, `created_at`, `updated_at`, `published_at`, `deleted_at`) VALUES (1037,'P1037',19,'P3巡检·并发用例','',1,203,NULL,401,1280.00,NULL,'','','spot',2,0,'on_sale','','2026-11-13 15:48:05.875','2026-11-13 15:48:06.648','2026-11-13 15:48:06.298','2026-11-13 15:48:06.648');
INSERT IGNORE INTO `product` (`id`, `product_no`, `shop_id`, `title`, `description`, `scene_id`, `craft_id`, `craft_sub_id`, `region_id`, `price`, `original_price`, `theme_color_from`, `theme_color_to`, `stock_mode`, `inventory`, `sales_count`, `status`, `size_note`, `created_at`, `updated_at`, `published_at`, `deleted_at`) VALUES (1038,'P1038',19,'P3巡检·草稿用例','',1,203,NULL,NULL,99.00,NULL,'','','spot',0,0,'draft','','2026-11-13 15:48:06.262','2026-11-13 15:48:06.648',NULL,'2026-11-13 15:48:06.648');
INSERT IGNORE INTO `product` (`id`, `product_no`, `shop_id`, `title`, `description`, `scene_id`, `craft_id`, `craft_sub_id`, `region_id`, `price`, `original_price`, `theme_color_from`, `theme_color_to`, `stock_mode`, `inventory`, `sales_count`, `status`, `size_note`, `created_at`, `updated_at`, `published_at`, `deleted_at`) VALUES (1039,'P1039',19,'P3巡检·通过用例','',1,203,NULL,401,1280.00,NULL,'','','spot',2,0,'on_sale','','2026-11-13 15:48:39.426','2026-11-13 15:48:40.402','2026-11-13 15:48:39.945','2026-11-13 15:48:40.402');
INSERT IGNORE INTO `product` (`id`, `product_no`, `shop_id`, `title`, `description`, `scene_id`, `craft_id`, `craft_sub_id`, `region_id`, `price`, `original_price`, `theme_color_from`, `theme_color_to`, `stock_mode`, `inventory`, `sales_count`, `status`, `size_note`, `created_at`, `updated_at`, `published_at`, `deleted_at`) VALUES (1040,'P1040',19,'P3巡检·驳回用例','',1,203,NULL,401,1280.00,NULL,'','','spot',2,0,'pending','','2026-11-13 15:48:39.539','2026-11-13 15:48:40.402',NULL,'2026-11-13 15:48:40.402');
INSERT IGNORE INTO `product` (`id`, `product_no`, `shop_id`, `title`, `description`, `scene_id`, `craft_id`, `craft_sub_id`, `region_id`, `price`, `original_price`, `theme_color_from`, `theme_color_to`, `stock_mode`, `inventory`, `sales_count`, `status`, `size_note`, `created_at`, `updated_at`, `published_at`, `deleted_at`) VALUES (1041,'P1041',19,'P3巡检·并发用例','',1,203,NULL,401,1280.00,NULL,'','','spot',2,0,'on_sale','','2026-11-13 15:48:39.655','2026-11-13 15:48:40.402','2026-11-13 15:48:40.058','2026-11-13 15:48:40.402');
INSERT IGNORE INTO `product` (`id`, `product_no`, `shop_id`, `title`, `description`, `scene_id`, `craft_id`, `craft_sub_id`, `region_id`, `price`, `original_price`, `theme_color_from`, `theme_color_to`, `stock_mode`, `inventory`, `sales_count`, `status`, `size_note`, `created_at`, `updated_at`, `published_at`, `deleted_at`) VALUES (1042,'P1042',19,'P3巡检·草稿用例','',1,203,NULL,NULL,99.00,NULL,'','','spot',0,0,'draft','','2026-11-13 15:48:40.024','2026-11-13 15:48:40.402',NULL,'2026-11-13 15:48:40.402');
INSERT IGNORE INTO `product` (`id`, `product_no`, `shop_id`, `title`, `description`, `scene_id`, `craft_id`, `craft_sub_id`, `region_id`, `price`, `original_price`, `theme_color_from`, `theme_color_to`, `stock_mode`, `inventory`, `sales_count`, `status`, `size_note`, `created_at`, `updated_at`, `published_at`, `deleted_at`) VALUES (1043,'P1043',19,'P3巡检·通过用例','',1,203,NULL,401,1280.00,NULL,'','','spot',2,0,'on_sale','','2026-11-13 15:49:40.674','2026-11-13 15:49:41.651','2026-11-13 15:49:41.181','2026-11-13 15:49:41.651');
INSERT IGNORE INTO `product` (`id`, `product_no`, `shop_id`, `title`, `description`, `scene_id`, `craft_id`, `craft_sub_id`, `region_id`, `price`, `original_price`, `theme_color_from`, `theme_color_to`, `stock_mode`, `inventory`, `sales_count`, `status`, `size_note`, `created_at`, `updated_at`, `published_at`, `deleted_at`) VALUES (1044,'P1044',19,'P3巡检·驳回用例','',1,203,NULL,401,1280.00,NULL,'','','spot',2,0,'pending','','2026-11-13 15:49:40.786','2026-11-13 15:49:41.651',NULL,'2026-11-13 15:49:41.651');
INSERT IGNORE INTO `product` (`id`, `product_no`, `shop_id`, `title`, `description`, `scene_id`, `craft_id`, `craft_sub_id`, `region_id`, `price`, `original_price`, `theme_color_from`, `theme_color_to`, `stock_mode`, `inventory`, `sales_count`, `status`, `size_note`, `created_at`, `updated_at`, `published_at`, `deleted_at`) VALUES (1045,'P1045',19,'P3巡检·并发用例','',1,203,NULL,401,1280.00,NULL,'','','spot',2,0,'on_sale','','2026-11-13 15:49:40.898','2026-11-13 15:49:41.651','2026-11-13 15:49:41.308','2026-11-13 15:49:41.651');
INSERT IGNORE INTO `product` (`id`, `product_no`, `shop_id`, `title`, `description`, `scene_id`, `craft_id`, `craft_sub_id`, `region_id`, `price`, `original_price`, `theme_color_from`, `theme_color_to`, `stock_mode`, `inventory`, `sales_count`, `status`, `size_note`, `created_at`, `updated_at`, `published_at`, `deleted_at`) VALUES (1046,'P1046',19,'P3巡检·草稿用例','',1,203,NULL,NULL,99.00,NULL,'','','spot',0,0,'draft','','2026-11-13 15:49:41.274','2026-11-13 15:49:41.651',NULL,'2026-11-13 15:49:41.651');
INSERT IGNORE INTO `product` (`id`, `product_no`, `shop_id`, `title`, `description`, `scene_id`, `craft_id`, `craft_sub_id`, `region_id`, `price`, `original_price`, `theme_color_from`, `theme_color_to`, `stock_mode`, `inventory`, `sales_count`, `status`, `size_note`, `created_at`, `updated_at`, `published_at`, `deleted_at`) VALUES (1047,'P1047',19,'P3巡检·通过用例','',1,203,NULL,401,1280.00,NULL,'','','spot',2,0,'on_sale','','2026-11-13 16:03:54.345','2026-11-13 16:03:55.327','2026-11-13 16:03:54.871','2026-11-13 16:03:55.327');
INSERT IGNORE INTO `product` (`id`, `product_no`, `shop_id`, `title`, `description`, `scene_id`, `craft_id`, `craft_sub_id`, `region_id`, `price`, `original_price`, `theme_color_from`, `theme_color_to`, `stock_mode`, `inventory`, `sales_count`, `status`, `size_note`, `created_at`, `updated_at`, `published_at`, `deleted_at`) VALUES (1048,'P1048',19,'P3巡检·驳回用例','',1,203,NULL,401,1280.00,NULL,'','','spot',2,0,'pending','','2026-11-13 16:03:54.499','2026-11-13 16:03:55.327',NULL,'2026-11-13 16:03:55.327');
INSERT IGNORE INTO `product` (`id`, `product_no`, `shop_id`, `title`, `description`, `scene_id`, `craft_id`, `craft_sub_id`, `region_id`, `price`, `original_price`, `theme_color_from`, `theme_color_to`, `stock_mode`, `inventory`, `sales_count`, `status`, `size_note`, `created_at`, `updated_at`, `published_at`, `deleted_at`) VALUES (1049,'P1049',19,'P3巡检·并发用例','',1,203,NULL,401,1280.00,NULL,'','','spot',2,0,'on_sale','','2026-11-13 16:03:54.613','2026-11-13 16:03:55.327','2026-11-13 16:03:54.982','2026-11-13 16:03:55.327');
INSERT IGNORE INTO `product` (`id`, `product_no`, `shop_id`, `title`, `description`, `scene_id`, `craft_id`, `craft_sub_id`, `region_id`, `price`, `original_price`, `theme_color_from`, `theme_color_to`, `stock_mode`, `inventory`, `sales_count`, `status`, `size_note`, `created_at`, `updated_at`, `published_at`, `deleted_at`) VALUES (1050,'P1050',19,'P3巡检·草稿用例','',1,203,NULL,NULL,99.00,NULL,'','','spot',0,0,'draft','','2026-11-13 16:03:54.949','2026-11-13 16:03:55.327',NULL,'2026-11-13 16:03:55.327');
INSERT IGNORE INTO `product_media` (`id`, `product_id`, `media_type`, `media_role`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (1,1001,'image','cover','https://images.unsplash.com/photo-1610701596007-11502861dcfa?w=800&q=60','',0,0,'2026-11-11 11:20:13.391');
INSERT IGNORE INTO `product_media` (`id`, `product_id`, `media_type`, `media_role`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (2,1002,'image','cover','https://images.unsplash.com/photo-1578749556568-bc2c40e68b61?w=800&q=60','',0,0,'2026-11-11 11:20:13.391');
INSERT IGNORE INTO `product_media` (`id`, `product_id`, `media_type`, `media_role`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (3,1003,'image','cover','https://images.unsplash.com/photo-1610992015732-2449b76344bc?w=800&q=60','',0,0,'2026-11-11 11:20:13.391');
INSERT IGNORE INTO `product_media` (`id`, `product_id`, `media_type`, `media_role`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (4,1004,'image','cover','https://images.unsplash.com/photo-1523800503107-5bc3ba2a6f81?w=800&q=60','',0,0,'2026-11-11 11:20:13.391');
INSERT IGNORE INTO `product_media` (`id`, `product_id`, `media_type`, `media_role`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (5,1005,'image','cover','https://images.unsplash.com/photo-1611545368553-1a6a10a7a5c6?w=800&q=60','',0,0,'2026-11-11 11:20:13.391');
INSERT IGNORE INTO `product_media` (`id`, `product_id`, `media_type`, `media_role`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (6,1006,'image','cover','https://images.unsplash.com/photo-1600585154340-be6161a56a0c?w=800&q=60','',0,0,'2026-11-11 11:20:13.391');
INSERT IGNORE INTO `product_media` (`id`, `product_id`, `media_type`, `media_role`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (7,1007,'image','cover','https://images.unsplash.com/photo-1567620905732-2d1ec7ab7445?w=800&q=60','',0,0,'2026-11-11 11:20:13.391');
INSERT IGNORE INTO `product_media` (`id`, `product_id`, `media_type`, `media_role`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (8,1008,'image','cover','https://images.unsplash.com/photo-1495474472287-4d71bcdd2085?w=800&q=60','',0,0,'2026-11-11 11:20:13.391');
INSERT IGNORE INTO `product_media` (`id`, `product_id`, `media_type`, `media_role`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (9,1009,'image','cover','https://images.unsplash.com/photo-1616486338812-3dadae4b4ace?w=800&q=60','',0,0,'2026-11-11 11:20:13.391');
INSERT IGNORE INTO `product_media` (`id`, `product_id`, `media_type`, `media_role`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (10,1010,'image','cover','https://images.unsplash.com/photo-1600585152220-90363fe7e115?w=800&q=60','',0,0,'2026-11-11 11:20:13.391');
INSERT IGNORE INTO `product_media` (`id`, `product_id`, `media_type`, `media_role`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (11,1011,'image','cover','https://images.unsplash.com/photo-1577223625816-7546f13df25d?w=800&q=60','',0,0,'2026-11-11 11:20:13.391');
INSERT IGNORE INTO `product_media` (`id`, `product_id`, `media_type`, `media_role`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (12,1012,'image','cover','https://images.unsplash.com/photo-1580301762395-203c3c24cc33?w=800&q=60','',0,0,'2026-11-11 11:20:13.391');
INSERT IGNORE INTO `product_media` (`id`, `product_id`, `media_type`, `media_role`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (13,1013,'image','cover','https://images.unsplash.com/photo-1610992015732-2449b76344bc?w=800&q=60','',0,0,'2026-11-11 11:20:13.391');
INSERT IGNORE INTO `product_media` (`id`, `product_id`, `media_type`, `media_role`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (14,1014,'image','cover','https://images.unsplash.com/photo-1611545368553-1a6a10a7a5c6?w=800&q=60','',0,0,'2026-11-11 11:20:13.391');
INSERT IGNORE INTO `product_media` (`id`, `product_id`, `media_type`, `media_role`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (15,1015,'image','cover','https://images.unsplash.com/photo-1577223625816-7546f13df25d?w=800&q=60','',0,0,'2026-11-11 11:20:13.391');
INSERT IGNORE INTO `product_media` (`id`, `product_id`, `media_type`, `media_role`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (16,1016,'image','cover','https://images.unsplash.com/photo-1580301762395-203c3c24cc33?w=800&q=60','',0,0,'2026-11-11 11:20:13.391');
INSERT IGNORE INTO `product_media` (`id`, `product_id`, `media_type`, `media_role`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (17,1017,'image','cover','https://images.unsplash.com/photo-1523800503107-5bc3ba2a6f81?w=800&q=60','',0,0,'2026-11-11 11:20:13.391');
INSERT IGNORE INTO `product_media` (`id`, `product_id`, `media_type`, `media_role`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (18,1018,'image','cover','https://images.unsplash.com/photo-1610701596007-11502861dcfa?w=800&q=60','',0,0,'2026-11-11 11:20:13.391');
INSERT IGNORE INTO `product_media` (`id`, `product_id`, `media_type`, `media_role`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (19,1019,'image','cover','https://images.unsplash.com/photo-1495474472287-4d71bcdd2085?w=800&q=60','',0,0,'2026-11-11 11:20:13.391');
INSERT IGNORE INTO `product_media` (`id`, `product_id`, `media_type`, `media_role`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (20,1020,'image','cover','https://images.unsplash.com/photo-1616486338812-3dadae4b4ace?w=800&q=60','',0,0,'2026-11-11 11:20:13.391');
INSERT IGNORE INTO `product_media` (`id`, `product_id`, `media_type`, `media_role`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (22,1025,'image','gallery','shops/19/products/202611/cbc506bee76e4357b8a9ce4c96faeb3b.jpg','',0,0,'2026-11-13 14:44:29.955');
INSERT IGNORE INTO `product_media` (`id`, `product_id`, `media_type`, `media_role`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (24,1026,'image','gallery','shops/19/products/202611/a9ad127d944f4633b232240f06acd61d.jpg','',0,0,'2026-11-13 14:58:42.006');
INSERT IGNORE INTO `product_media` (`id`, `product_id`, `media_type`, `media_role`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (25,1027,'image','cover','shops/19/products/202611/c6d113f368424b7295e36176a50f577e.jpg','',0,0,'2026-11-13 15:41:44.168');
INSERT IGNORE INTO `product_media` (`id`, `product_id`, `media_type`, `media_role`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (26,1028,'image','cover','shops/19/products/202611/c6d113f368424b7295e36176a50f577e.jpg','',0,0,'2026-11-13 15:42:18.634');
INSERT IGNORE INTO `product_media` (`id`, `product_id`, `media_type`, `media_role`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (27,1029,'image','cover','shops/19/products/202611/c6d113f368424b7295e36176a50f577e.jpg','',0,0,'2026-11-13 15:42:36.108');
INSERT IGNORE INTO `product_media` (`id`, `product_id`, `media_type`, `media_role`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (28,1030,'image','cover','shops/19/products/202611/c6d113f368424b7295e36176a50f577e.jpg','',0,0,'2026-11-13 15:42:51.132');
INSERT IGNORE INTO `product_media` (`id`, `product_id`, `media_type`, `media_role`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (29,1031,'image','cover','shops/19/products/202611/d36cf7e618294c139b729e1443137dfb.jpg','',0,0,'2026-11-13 15:43:50.023');
INSERT IGNORE INTO `product_media` (`id`, `product_id`, `media_type`, `media_role`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (30,1032,'image','cover','shops/19/products/202611/1013127b98e94e68beec7d0e62cfb59f.jpg','',0,0,'2026-11-13 15:43:50.163');
INSERT IGNORE INTO `product_media` (`id`, `product_id`, `media_type`, `media_role`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (31,1033,'image','cover','shops/19/products/202611/58cdc580e92a41bdbca3d39ddbe4f160.jpg','',0,0,'2026-11-13 15:43:50.306');
INSERT IGNORE INTO `product_media` (`id`, `product_id`, `media_type`, `media_role`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (32,1035,'image','cover','shops/19/products/202611/9b5b2f17a0714dc6b24bfae214a3943a.jpg','',0,0,'2026-11-13 15:48:05.712');
INSERT IGNORE INTO `product_media` (`id`, `product_id`, `media_type`, `media_role`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (33,1036,'image','cover','shops/19/products/202611/3b2c1dce3ba94458bef3e05cba8740c4.jpg','',0,0,'2026-11-13 15:48:05.835');
INSERT IGNORE INTO `product_media` (`id`, `product_id`, `media_type`, `media_role`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (34,1037,'image','cover','shops/19/products/202611/84d2e40a70a94b489fc1ea0f8629ac47.jpg','',0,0,'2026-11-13 15:48:05.958');
INSERT IGNORE INTO `product_media` (`id`, `product_id`, `media_type`, `media_role`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (35,1039,'image','cover','shops/19/products/202611/21754ce00ebc4956b3a9f357a75f0bc3.jpg','',0,0,'2026-11-13 15:48:39.507');
INSERT IGNORE INTO `product_media` (`id`, `product_id`, `media_type`, `media_role`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (36,1040,'image','cover','shops/19/products/202611/09754cdbdaee445c8674a282a0fbb35f.jpg','',0,0,'2026-11-13 15:48:39.618');
INSERT IGNORE INTO `product_media` (`id`, `product_id`, `media_type`, `media_role`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (37,1041,'image','cover','shops/19/products/202611/e62eb0daae4c4141b7e3b687bb70d8d6.jpg','',0,0,'2026-11-13 15:48:39.742');
INSERT IGNORE INTO `product_media` (`id`, `product_id`, `media_type`, `media_role`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (38,1043,'image','cover','shops/19/products/202611/a221e3c97f4641e5ac9e43d46ee386c9.jpg','',0,0,'2026-11-13 15:49:40.752');
INSERT IGNORE INTO `product_media` (`id`, `product_id`, `media_type`, `media_role`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (39,1044,'image','cover','shops/19/products/202611/f5409c51209a4a1ea817e77144489a94.jpg','',0,0,'2026-11-13 15:49:40.863');
INSERT IGNORE INTO `product_media` (`id`, `product_id`, `media_type`, `media_role`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (40,1045,'image','cover','shops/19/products/202611/7938c0e10153426ca71ac0343024f773.jpg','',0,0,'2026-11-13 15:49:40.975');
INSERT IGNORE INTO `product_media` (`id`, `product_id`, `media_type`, `media_role`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (41,1047,'image','cover','shops/19/products/202611/15aa05230d9142479523dabeaf91c905.jpg','',0,0,'2026-11-13 16:03:54.465');
INSERT IGNORE INTO `product_media` (`id`, `product_id`, `media_type`, `media_role`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (42,1048,'image','cover','shops/19/products/202611/eb505db8ccdc475eafbe0687b3214fac.jpg','',0,0,'2026-11-13 16:03:54.581');
INSERT IGNORE INTO `product_media` (`id`, `product_id`, `media_type`, `media_role`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`) VALUES (43,1049,'image','cover','shops/19/products/202611/c1503b43486040b785e0816c5d2f7508.jpg','',0,0,'2026-11-13 16:03:54.688');
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (1,1001,'spec','材质','高白泥',1);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (2,1001,'spec','工艺','柴烧·还原焰',2);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (3,1001,'spec','尺寸','口径8cm 高5.5cm',3);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (4,1001,'spec','烧成','1300℃还原烧',4);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (5,1001,'spec','年份','2025',5);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (6,1001,'spec','现货','是',6);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (7,1001,'material','胎质','硬质瓷',1);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (8,1001,'material','烧成方式','柴窑',2);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (9,1001,'material','釉面质感','哑光',3);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (10,1001,'material','色釉成分','原矿',4);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (11,1002,'spec','材质','高白泥薄胎',1);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (12,1002,'spec','工艺','粉彩手绘',2);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (13,1002,'spec','尺寸','盖碗150ml',3);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (14,1002,'spec','烧成','1320℃',4);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (15,1002,'spec','年份','2025',5);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (16,1002,'spec','现货','否',6);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (17,1002,'material','胎质','硬质瓷',1);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (18,1002,'material','烧成方式','气窑',2);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (19,1002,'material','釉面质感','亮光',3);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (20,1002,'material','色釉成分','原矿',4);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (21,1003,'spec','材质','仿古泥',1);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (22,1003,'spec','工艺','青花手绘',2);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (23,1003,'spec','尺寸','盖碗130ml',3);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (24,1003,'spec','烧成','1300℃',4);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (25,1003,'spec','年份','2024',5);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (26,1003,'spec','现货','是',6);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (27,1003,'material','胎质','硬质瓷',1);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (28,1003,'material','烧成方式','气窑',2);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (29,1003,'material','釉面质感','亮光',3);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (30,1003,'material','色釉成分','原矿',4);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (31,1004,'spec','材质','紫金土',1);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (32,1004,'spec','工艺','郎窑红·铜红釉',2);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (33,1004,'spec','尺寸','高28cm',3);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (34,1004,'spec','烧成','1290℃还原焰',4);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (35,1004,'spec','年份','2023',5);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (36,1004,'spec','现货','是',6);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (37,1004,'material','胎质','硬质瓷',1);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (38,1004,'material','烧成方式','柴窑',2);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (39,1004,'material','釉面质感','亮光',3);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (40,1004,'material','色釉成分','原矿',4);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (41,1005,'spec','材质','中白泥',1);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (42,1005,'spec','工艺','青釉',2);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (43,1005,'spec','尺寸','长16cm',3);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (44,1005,'spec','烧成','1290℃',4);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (45,1005,'spec','年份','2025',5);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (46,1005,'spec','现货','是',6);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (47,1005,'material','胎质','硬质瓷',1);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (48,1005,'material','烧成方式','气窑',2);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (49,1005,'material','釉面质感','哑光',3);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (50,1005,'material','色釉成分','原矿',4);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (51,1006,'spec','材质','建阳水吉泥',1);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (52,1006,'spec','工艺','柴窑·兔毫',2);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (53,1006,'spec','尺寸','口径9cm',3);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (54,1006,'spec','烧成','1300℃',4);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (55,1006,'spec','年份','2024',5);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (56,1006,'spec','现货','是',6);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (57,1006,'material','胎质','中温炻器',1);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (58,1006,'material','烧成方式','柴窑',2);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (59,1006,'material','釉面质感','结晶釉',3);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (60,1006,'material','色釉成分','原矿',4);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (61,1007,'spec','材质','高白泥',1);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (62,1007,'spec','工艺','月白釉·手工成型',2);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (63,1007,'spec','尺寸','高12cm 口径10cm',3);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (64,1007,'spec','烧成','1300℃',4);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (65,1007,'spec','年份','2025',5);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (66,1007,'spec','现货','是',6);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (67,1007,'material','胎质','硬质瓷',1);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (68,1007,'material','烧成方式','气窑',2);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (69,1007,'material','釉面质感','哑光',3);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (70,1007,'material','色釉成分','原矿',4);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (71,1008,'spec','材质','粗陶',1);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (72,1008,'spec','工艺','手捏·化妆土',2);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (73,1008,'spec','尺寸','杯250ml 碟17cm',3);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (74,1008,'spec','烧成','1180℃',4);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (75,1008,'spec','年份','2025',5);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (76,1008,'spec','现货','是',6);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (77,1008,'material','胎质','低温陶器',1);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (78,1008,'material','烧成方式','电窑',2);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (79,1008,'material','釉面质感','无光釉',3);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (80,1008,'material','色釉成分','原矿',4);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (81,1009,'spec','材质','细白瓷',1);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (82,1009,'spec','工艺','铜红釉·豇豆红',2);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (83,1009,'spec','尺寸','高18cm',3);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (84,1009,'spec','烧成','1280℃',4);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (85,1009,'spec','年份','2023',5);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (86,1009,'spec','现货','否',6);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (87,1009,'material','胎质','硬质瓷',1);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (88,1009,'material','烧成方式','气窑',2);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (89,1009,'material','釉面质感','亮光',3);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (90,1009,'material','色釉成分','原矿',4);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (91,1010,'spec','材质','建窑泥',1);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (92,1010,'spec','工艺','曜变·还原烧',2);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (93,1010,'spec','尺寸','口径8.5cm',3);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (94,1010,'spec','烧成','1300℃',4);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (95,1010,'spec','年份','2024',5);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (96,1010,'spec','现货','是',6);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (97,1010,'material','胎质','中温炻器',1);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (98,1010,'material','烧成方式','柴窑',2);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (99,1010,'material','釉面质感','结晶釉',3);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (100,1010,'material','色釉成分','原矿',4);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (101,1011,'spec','材质','香灰胎',1);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (102,1011,'spec','工艺','汝窑·玛瑙釉',2);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (103,1011,'spec','尺寸','口径16cm',3);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (104,1011,'spec','烧成','1260℃',4);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (105,1011,'spec','年份','2024',5);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (106,1011,'spec','现货','否',6);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (107,1011,'material','胎质','硬质瓷',1);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (108,1011,'material','烧成方式','气窑',2);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (109,1011,'material','釉面质感','无光釉',3);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (110,1011,'material','色釉成分','原矿',4);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (111,1012,'spec','材质','影青瓷',1);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (112,1012,'spec','工艺','模印·堆塑',2);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (113,1012,'spec','尺寸','高10cm',3);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (114,1012,'spec','烧成','1300℃',4);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (115,1012,'spec','年份','2025',5);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (116,1012,'spec','现货','是',6);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (117,1012,'material','胎质','硬质瓷',1);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (118,1012,'material','烧成方式','气窑',2);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (119,1012,'material','釉面质感','亮光',3);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (120,1012,'material','色釉成分','原矿',4);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (121,1013,'spec','材质','高白泥',1);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (122,1013,'spec','工艺','青花手绘',2);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (123,1013,'spec','尺寸','壶220ml 杯35ml',3);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (124,1013,'spec','烧成','1300℃',4);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (125,1013,'spec','年份','2025',5);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (126,1013,'spec','现货','是',6);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (127,1013,'material','胎质','硬质瓷',1);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (128,1013,'material','烧成方式','气窑',2);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (129,1013,'material','釉面质感','亮光',3);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (130,1013,'material','色釉成分','原矿',4);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (131,1014,'spec','材质','龙泉瓷土',1);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (132,1014,'spec','工艺','粉青釉·刻花',2);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (133,1014,'spec','尺寸','口径13cm',3);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (134,1014,'spec','烧成','1300℃',4);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (135,1014,'spec','年份','2024',5);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (136,1014,'spec','现货','是',6);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (137,1014,'material','胎质','硬质瓷',1);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (138,1014,'material','烧成方式','气窑',2);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (139,1014,'material','釉面质感','哑光',3);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (140,1014,'material','色釉成分','原矿',4);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (141,1015,'spec','材质','瓷板',1);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (142,1015,'spec','工艺','新彩手绘',2);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (143,1015,'spec','尺寸','60×40cm',3);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (144,1015,'spec','烧成','780℃烤花',4);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (145,1015,'spec','年份','2024',5);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (146,1015,'spec','现货','是',6);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (147,1015,'material','胎质','硬质瓷',1);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (148,1015,'material','烧成方式','电窑',2);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (149,1015,'material','釉面质感','亮光',3);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (150,1015,'material','色釉成分','原矿',4);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (151,1016,'spec','材质','德化高岭土',1);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (152,1016,'spec','工艺','手捏瓷花·925银针',2);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (153,1016,'spec','尺寸','长2.6cm',3);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (154,1016,'spec','烧成','1280℃',4);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (155,1016,'spec','年份','2025',5);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (156,1016,'spec','现货','是',6);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (157,1016,'material','胎质','硬质瓷',1);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (158,1016,'material','烧成方式','电窑',2);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (159,1016,'material','釉面质感','亮光',3);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (160,1016,'material','色釉成分','原矿',4);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (161,1017,'spec','材质','龙泉瓷土',1);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (162,1017,'spec','工艺','哥窑·自然开片',2);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (163,1017,'spec','尺寸','高46cm',3);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (164,1017,'spec','烧成','1300℃',4);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (165,1017,'spec','年份','2023',5);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (166,1017,'spec','现货','是',6);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (167,1017,'material','胎质','硬质瓷',1);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (168,1017,'material','烧成方式','气窑',2);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (169,1017,'material','釉面质感','无光釉',3);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (170,1017,'material','色釉成分','原矿',4);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (171,1018,'spec','材质','高白泥',1);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (172,1018,'spec','工艺','祭红釉·铜红',2);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (173,1018,'spec','尺寸','口径5cm',3);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (174,1018,'spec','烧成','1290℃',4);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (175,1018,'spec','年份','2025',5);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (176,1018,'spec','现货','是',6);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (177,1018,'material','胎质','硬质瓷',1);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (178,1018,'material','烧成方式','气窑',2);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (179,1018,'material','釉面质感','亮光',3);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (180,1018,'material','色釉成分','原矿',4);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (181,1019,'spec','材质','原矿紫泥',1);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (182,1019,'spec','工艺','全手工·素胎',2);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (183,1019,'spec','尺寸','容量200ml',3);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (184,1019,'spec','烧成','1180℃',4);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (185,1019,'spec','年份','2024',5);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (186,1019,'spec','现货','是',6);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (187,1019,'material','胎质','低温陶器',1);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (188,1019,'material','烧成方式','电窑',2);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (189,1019,'material','釉面质感','无光釉',3);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (190,1019,'material','色釉成分','原矿',4);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (191,1020,'spec','材质','高白泥',1);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (192,1020,'spec','工艺','青花釉里红·手工穿珠',2);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (193,1020,'spec','尺寸','珠径8mm',3);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (194,1020,'spec','烧成','1300℃',4);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (195,1020,'spec','年份','2025',5);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (196,1020,'spec','现货','是',6);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (197,1020,'material','胎质','硬质瓷',1);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (198,1020,'material','烧成方式','气窑',2);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (199,1020,'material','釉面质感','亮光',3);
INSERT IGNORE INTO `product_attribute` (`id`, `product_id`, `attribute_group`, `attribute_name`, `attribute_value`, `sort_no`) VALUES (200,1020,'material','色釉成分','原矿',4);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (1,1001,1);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (2,1001,2);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (3,1001,3);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (4,1002,4);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (5,1002,5);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (6,1002,6);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (9,1003,3);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (7,1003,7);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (8,1003,8);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (10,1004,9);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (11,1004,10);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (12,1004,11);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (15,1005,3);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (13,1005,12);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (14,1005,13);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (16,1006,14);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (17,1006,15);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (18,1006,16);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (21,1007,3);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (19,1007,17);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (20,1007,18);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (24,1008,3);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (22,1008,19);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (23,1008,20);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (25,1009,21);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (26,1009,22);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (27,1009,23);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (29,1010,10);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (28,1010,24);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (30,1010,25);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (31,1011,26);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (32,1011,27);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (33,1011,28);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (36,1012,3);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (34,1012,29);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (35,1012,30);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (37,1013,7);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (38,1013,31);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (39,1013,32);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (40,1014,33);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (41,1014,34);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (42,1014,35);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (43,1015,36);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (44,1015,37);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (45,1015,38);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (46,1016,39);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (47,1016,40);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (48,1016,41);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (49,1017,42);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (50,1017,43);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (51,1017,44);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (54,1018,3);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (52,1018,45);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (53,1018,46);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (55,1019,47);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (56,1019,48);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (57,1019,49);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (60,1020,41);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (58,1020,50);
INSERT IGNORE INTO `product_tag` (`id`, `product_id`, `tag_id`) VALUES (59,1020,51);
INSERT IGNORE INTO `product_vessel` (`id`, `product_id`, `category_id`) VALUES (1,1001,101);
INSERT IGNORE INTO `product_vessel` (`id`, `product_id`, `category_id`) VALUES (2,1001,102);
INSERT IGNORE INTO `product_vessel` (`id`, `product_id`, `category_id`) VALUES (3,1002,102);
INSERT IGNORE INTO `product_vessel` (`id`, `product_id`, `category_id`) VALUES (4,1003,102);
INSERT IGNORE INTO `product_vessel` (`id`, `product_id`, `category_id`) VALUES (5,1004,118);
INSERT IGNORE INTO `product_vessel` (`id`, `product_id`, `category_id`) VALUES (6,1005,106);
INSERT IGNORE INTO `product_vessel` (`id`, `product_id`, `category_id`) VALUES (7,1006,101);
INSERT IGNORE INTO `product_vessel` (`id`, `product_id`, `category_id`) VALUES (8,1006,105);
INSERT IGNORE INTO `product_vessel` (`id`, `product_id`, `category_id`) VALUES (9,1007,117);
INSERT IGNORE INTO `product_vessel` (`id`, `product_id`, `category_id`) VALUES (10,1008,109);
INSERT IGNORE INTO `product_vessel` (`id`, `product_id`, `category_id`) VALUES (11,1009,120);
INSERT IGNORE INTO `product_vessel` (`id`, `product_id`, `category_id`) VALUES (12,1010,101);
INSERT IGNORE INTO `product_vessel` (`id`, `product_id`, `category_id`) VALUES (13,1011,110);
INSERT IGNORE INTO `product_vessel` (`id`, `product_id`, `category_id`) VALUES (14,1012,120);
INSERT IGNORE INTO `product_vessel` (`id`, `product_id`, `category_id`) VALUES (15,1013,107);
INSERT IGNORE INTO `product_vessel` (`id`, `product_id`, `category_id`) VALUES (16,1013,108);
INSERT IGNORE INTO `product_vessel` (`id`, `product_id`, `category_id`) VALUES (17,1014,112);
INSERT IGNORE INTO `product_vessel` (`id`, `product_id`, `category_id`) VALUES (18,1014,114);
INSERT IGNORE INTO `product_vessel` (`id`, `product_id`, `category_id`) VALUES (19,1015,119);
INSERT IGNORE INTO `product_vessel` (`id`, `product_id`, `category_id`) VALUES (20,1015,121);
INSERT IGNORE INTO `product_vessel` (`id`, `product_id`, `category_id`) VALUES (22,1016,123);
INSERT IGNORE INTO `product_vessel` (`id`, `product_id`, `category_id`) VALUES (21,1016,125);
INSERT IGNORE INTO `product_vessel` (`id`, `product_id`, `category_id`) VALUES (23,1017,118);
INSERT IGNORE INTO `product_vessel` (`id`, `product_id`, `category_id`) VALUES (24,1017,122);
INSERT IGNORE INTO `product_vessel` (`id`, `product_id`, `category_id`) VALUES (25,1018,116);
INSERT IGNORE INTO `product_vessel` (`id`, `product_id`, `category_id`) VALUES (26,1019,103);
INSERT IGNORE INTO `product_vessel` (`id`, `product_id`, `category_id`) VALUES (28,1020,123);
INSERT IGNORE INTO `product_vessel` (`id`, `product_id`, `category_id`) VALUES (27,1020,124);
INSERT IGNORE INTO `product_trace` (`id`, `trace_code`, `product_id`, `batch_no`, `kiln_no`, `fired_at`, `origin_region_id`, `certificate_no`, `certificate_issuer`, `report_url`, `cert_status`, `summary`, `status`, `created_at`, `updated_at`) VALUES (1,'ZCP1001',1001,'','',NULL,401,'','','','pending','天青釉柴烧主人杯｜一物一码，可查器形、材质、装饰工艺与烧成方式','active','2026-11-11 12:08:44.565','2026-11-11 12:08:44.565');
INSERT IGNORE INTO `product_trace` (`id`, `trace_code`, `product_id`, `batch_no`, `kiln_no`, `fired_at`, `origin_region_id`, `certificate_no`, `certificate_issuer`, `report_url`, `cert_status`, `summary`, `status`, `created_at`, `updated_at`) VALUES (2,'ZCP1002',1002,'','',NULL,401,'','','','pending','粉彩荷塘手绘盖碗｜一物一码，可查器形、材质、装饰工艺与烧成方式','active','2026-11-11 12:08:44.565','2026-11-11 12:08:44.565');
INSERT IGNORE INTO `product_trace` (`id`, `trace_code`, `product_id`, `batch_no`, `kiln_no`, `fired_at`, `origin_region_id`, `certificate_no`, `certificate_issuer`, `report_url`, `cert_status`, `summary`, `status`, `created_at`, `updated_at`) VALUES (3,'ZCP1003',1003,'','',NULL,401,'','','','pending','青花缠枝莲纹三才杯｜一物一码，可查器形、材质、装饰工艺与烧成方式','active','2026-11-11 12:08:44.565','2026-11-11 12:08:44.565');
INSERT IGNORE INTO `product_trace` (`id`, `trace_code`, `product_id`, `batch_no`, `kiln_no`, `fired_at`, `origin_region_id`, `certificate_no`, `certificate_issuer`, `report_url`, `cert_status`, `summary`, `status`, `created_at`, `updated_at`) VALUES (4,'ZCP1004',1004,'','',NULL,401,'','','','pending','郎窑红釉玉壶春瓶｜一物一码，可查器形、材质、装饰工艺与烧成方式','active','2026-11-11 12:08:44.565','2026-11-11 12:08:44.565');
INSERT IGNORE INTO `product_trace` (`id`, `trace_code`, `product_id`, `batch_no`, `kiln_no`, `fired_at`, `origin_region_id`, `certificate_no`, `certificate_issuer`, `report_url`, `cert_status`, `summary`, `status`, `created_at`, `updated_at`) VALUES (5,'ZCP1005',1005,'','',NULL,402,'','','','pending','影青梅子青釉茶则｜一物一码，可查器形、材质、装饰工艺与烧成方式','active','2026-11-11 12:08:44.565','2026-11-11 12:08:44.565');
INSERT IGNORE INTO `product_trace` (`id`, `trace_code`, `product_id`, `batch_no`, `kiln_no`, `fired_at`, `origin_region_id`, `certificate_no`, `certificate_issuer`, `report_url`, `cert_status`, `summary`, `status`, `created_at`, `updated_at`) VALUES (6,'ZCP1006',1006,'','',NULL,406,'','','','pending','兔毫建盏束口盏｜一物一码，可查器形、材质、装饰工艺与烧成方式','active','2026-11-11 12:08:44.565','2026-11-11 12:08:44.565');
INSERT IGNORE INTO `product_trace` (`id`, `trace_code`, `product_id`, `batch_no`, `kiln_no`, `fired_at`, `origin_region_id`, `certificate_no`, `certificate_issuer`, `report_url`, `cert_status`, `summary`, `status`, `created_at`, `updated_at`) VALUES (7,'ZCP1007',1007,'','',NULL,401,'','','','pending','月白釉海棠花器｜一物一码，可查器形、材质、装饰工艺与烧成方式','active','2026-11-11 12:08:44.565','2026-11-11 12:08:44.565');
INSERT IGNORE INTO `product_trace` (`id`, `trace_code`, `product_id`, `batch_no`, `kiln_no`, `fired_at`, `origin_region_id`, `certificate_no`, `certificate_issuer`, `report_url`, `cert_status`, `summary`, `status`, `created_at`, `updated_at`) VALUES (8,'ZCP1008',1008,'','',NULL,401,'','','','pending','粗陶手作早餐杯碟组｜一物一码，可查器形、材质、装饰工艺与烧成方式','active','2026-11-11 12:08:44.565','2026-11-11 12:08:44.565');
INSERT IGNORE INTO `product_trace` (`id`, `trace_code`, `product_id`, `batch_no`, `kiln_no`, `fired_at`, `origin_region_id`, `certificate_no`, `certificate_issuer`, `report_url`, `cert_status`, `summary`, `status`, `created_at`, `updated_at`) VALUES (9,'ZCP1009',1009,'','',NULL,401,'','','','pending','豇豆红釉石榴尊｜一物一码，可查器形、材质、装饰工艺与烧成方式','active','2026-11-11 12:08:44.565','2026-11-11 12:08:44.565');
INSERT IGNORE INTO `product_trace` (`id`, `trace_code`, `product_id`, `batch_no`, `kiln_no`, `fired_at`, `origin_region_id`, `certificate_no`, `certificate_issuer`, `report_url`, `cert_status`, `summary`, `status`, `created_at`, `updated_at`) VALUES (10,'ZCP1010',1010,'','',NULL,406,'','','','pending','天目曜变茶盏｜一物一码，可查器形、材质、装饰工艺与烧成方式','active','2026-11-11 12:08:44.565','2026-11-11 12:08:44.565');
INSERT IGNORE INTO `product_trace` (`id`, `trace_code`, `product_id`, `batch_no`, `kiln_no`, `fired_at`, `origin_region_id`, `certificate_no`, `certificate_issuer`, `report_url`, `cert_status`, `summary`, `status`, `created_at`, `updated_at`) VALUES (11,'ZCP1011',1011,'','',NULL,405,'','','','pending','汝窑天青釉莲花碗｜一物一码，可查器形、材质、装饰工艺与烧成方式','active','2026-11-11 12:08:44.565','2026-11-11 12:08:44.565');
INSERT IGNORE INTO `product_trace` (`id`, `trace_code`, `product_id`, `batch_no`, `kiln_no`, `fired_at`, `origin_region_id`, `certificate_no`, `certificate_issuer`, `report_url`, `cert_status`, `summary`, `status`, `created_at`, `updated_at`) VALUES (12,'ZCP1012',1012,'','',NULL,401,'','','','pending','青白瓷婴戏童子摆件｜一物一码，可查器形、材质、装饰工艺与烧成方式','active','2026-11-11 12:08:44.565','2026-11-11 12:08:44.565');
INSERT IGNORE INTO `product_trace` (`id`, `trace_code`, `product_id`, `batch_no`, `kiln_no`, `fired_at`, `origin_region_id`, `certificate_no`, `certificate_issuer`, `report_url`, `cert_status`, `summary`, `status`, `created_at`, `updated_at`) VALUES (13,'ZCP1013',1013,'','',NULL,401,'','','','pending','青花缠枝分酒器温酒壶套装｜一物一码，可查器形、材质、装饰工艺与烧成方式','active','2026-11-11 12:08:44.565','2026-11-11 12:08:44.565');
INSERT IGNORE INTO `product_trace` (`id`, `trace_code`, `product_id`, `batch_no`, `kiln_no`, `fired_at`, `origin_region_id`, `certificate_no`, `certificate_issuer`, `report_url`, `cert_status`, `summary`, `status`, `created_at`, `updated_at`) VALUES (14,'ZCP1014',1014,'','',NULL,402,'','','','pending','龙泉粉青釉笔洗｜一物一码，可查器形、材质、装饰工艺与烧成方式','active','2026-11-11 12:08:44.565','2026-11-11 12:08:44.565');
INSERT IGNORE INTO `product_trace` (`id`, `trace_code`, `product_id`, `batch_no`, `kiln_no`, `fired_at`, `origin_region_id`, `certificate_no`, `certificate_issuer`, `report_url`, `cert_status`, `summary`, `status`, `created_at`, `updated_at`) VALUES (15,'ZCP1015',1015,'','',NULL,401,'','','','pending','新彩山水瓷板画「远岫」｜一物一码，可查器形、材质、装饰工艺与烧成方式','active','2026-11-11 12:08:44.565','2026-11-11 12:08:44.565');
INSERT IGNORE INTO `product_trace` (`id`, `trace_code`, `product_id`, `batch_no`, `kiln_no`, `fired_at`, `origin_region_id`, `certificate_no`, `certificate_issuer`, `report_url`, `cert_status`, `summary`, `status`, `created_at`, `updated_at`) VALUES (16,'ZCP1016',1016,'','',NULL,403,'','','','pending','德化白瓷瓷花耳饰｜一物一码，可查器形、材质、装饰工艺与烧成方式','active','2026-11-11 12:08:44.565','2026-11-11 12:08:44.565');
INSERT IGNORE INTO `product_trace` (`id`, `trace_code`, `product_id`, `batch_no`, `kiln_no`, `fired_at`, `origin_region_id`, `certificate_no`, `certificate_issuer`, `report_url`, `cert_status`, `summary`, `status`, `created_at`, `updated_at`) VALUES (17,'ZCP1017',1017,'','',NULL,402,'','','','pending','哥窑金丝铁线大瓶｜一物一码，可查器形、材质、装饰工艺与烧成方式','active','2026-11-11 12:08:44.565','2026-11-11 12:08:44.565');
INSERT IGNORE INTO `product_trace` (`id`, `trace_code`, `product_id`, `batch_no`, `kiln_no`, `fired_at`, `origin_region_id`, `certificate_no`, `certificate_issuer`, `report_url`, `cert_status`, `summary`, `status`, `created_at`, `updated_at`) VALUES (18,'ZCP1018',1018,'','',NULL,401,'','','','pending','祭红釉莲瓣香插｜一物一码，可查器形、材质、装饰工艺与烧成方式','active','2026-11-11 12:08:44.565','2026-11-11 12:08:44.565');
INSERT IGNORE INTO `product_trace` (`id`, `trace_code`, `product_id`, `batch_no`, `kiln_no`, `fired_at`, `origin_region_id`, `certificate_no`, `certificate_issuer`, `report_url`, `cert_status`, `summary`, `status`, `created_at`, `updated_at`) VALUES (19,'ZCP1019',1019,'','',NULL,404,'','','','pending','宜兴紫砂素面石瓢壶｜一物一码，可查器形、材质、装饰工艺与烧成方式','active','2026-11-11 12:08:44.565','2026-11-11 12:08:44.565');
INSERT IGNORE INTO `product_trace` (`id`, `trace_code`, `product_id`, `batch_no`, `kiln_no`, `fired_at`, `origin_region_id`, `certificate_no`, `certificate_issuer`, `report_url`, `cert_status`, `summary`, `status`, `created_at`, `updated_at`) VALUES (20,'ZCP1020',1020,'','',NULL,401,'','','','pending','青花釉里红陶瓷手串｜一物一码，可查器形、材质、装饰工艺与烧成方式','active','2026-11-11 12:08:44.565','2026-11-11 12:08:44.565');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (1,1,'material','选料','胎质：硬质瓷 · 色釉：原矿','章景泰',NULL,'',10,'2026-11-11 12:08:44.567');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (2,2,'material','选料','胎质：硬质瓷 · 色釉：原矿','程素云',NULL,'',10,'2026-11-11 12:08:44.567');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (3,3,'material','选料','胎质：硬质瓷 · 色釉：原矿','江远山',NULL,'',10,'2026-11-11 12:08:44.567');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (4,13,'material','选料','胎质：硬质瓷 · 色釉：原矿','江远山',NULL,'',10,'2026-11-11 12:08:44.567');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (5,4,'material','选料','胎质：硬质瓷 · 色釉：原矿','何守正',NULL,'',10,'2026-11-11 12:08:44.567');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (6,5,'material','选料','胎质：硬质瓷 · 色釉：原矿','苏晚晴',NULL,'',10,'2026-11-11 12:08:44.567');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (7,20,'material','选料','胎质：硬质瓷 · 色釉：原矿','苏晚晴',NULL,'',10,'2026-11-11 12:08:44.567');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (8,6,'material','选料','胎质：中温炻器 · 色釉：原矿','郑其航',NULL,'',10,'2026-11-11 12:08:44.567');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (9,7,'material','选料','胎质：硬质瓷 · 色釉：原矿','林若云',NULL,'',10,'2026-11-11 12:08:44.567');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (10,8,'material','选料','胎质：低温陶器 · 色釉：原矿','温小满',NULL,'',10,'2026-11-11 12:08:44.567');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (11,18,'material','选料','胎质：硬质瓷 · 色釉：原矿','温小满',NULL,'',10,'2026-11-11 12:08:44.567');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (12,9,'material','选料','胎质：硬质瓷 · 色釉：原矿','沈砚秋',NULL,'',10,'2026-11-11 12:08:44.567');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (13,10,'material','选料','胎质：中温炻器 · 色釉：原矿','顾承钧',NULL,'',10,'2026-11-11 12:08:44.567');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (14,11,'material','选料','胎质：硬质瓷 · 色釉：原矿','赵明堂',NULL,'',10,'2026-11-11 12:08:44.567');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (15,12,'material','选料','胎质：硬质瓷 · 色釉：原矿','孟迟',NULL,'',10,'2026-11-11 12:08:44.567');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (16,14,'material','选料','胎质：硬质瓷 · 色釉：原矿','叶知秋',NULL,'',10,'2026-11-11 12:08:44.567');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (17,17,'material','选料','胎质：硬质瓷 · 色釉：原矿','叶知秋',NULL,'',10,'2026-11-11 12:08:44.567');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (18,15,'material','选料','胎质：硬质瓷 · 色釉：原矿','陆云舟',NULL,'',10,'2026-11-11 12:08:44.567');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (19,16,'material','选料','胎质：硬质瓷 · 色釉：原矿','许清和',NULL,'',10,'2026-11-11 12:08:44.567');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (20,19,'material','选料','胎质：低温陶器 · 色釉：原矿','范仲陶',NULL,'',10,'2026-11-11 12:08:44.567');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (32,1,'shape','成型','手工成型 · 主人杯 · 盖碗','章景泰',NULL,'',20,'2026-11-11 12:08:44.568');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (33,2,'shape','成型','手工成型 · 盖碗','程素云',NULL,'',20,'2026-11-11 12:08:44.568');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (34,3,'shape','成型','手工成型 · 盖碗','江远山',NULL,'',20,'2026-11-11 12:08:44.568');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (35,13,'shape','成型','手工成型 · 分酒器 · 温酒壶','江远山',NULL,'',20,'2026-11-11 12:08:44.568');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (36,4,'shape','成型','手工成型 · 大花瓶','何守正',NULL,'',20,'2026-11-11 12:08:44.568');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (37,5,'shape','成型','手工成型 · 干泡台','苏晚晴',NULL,'',20,'2026-11-11 12:08:44.568');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (38,20,'shape','成型','手工成型 · 陶瓷项链 · 手串','苏晚晴',NULL,'',20,'2026-11-11 12:08:44.568');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (39,6,'shape','成型','手工成型 · 主人杯 · 茶宠','郑其航',NULL,'',20,'2026-11-11 12:08:44.568');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (40,7,'shape','成型','手工成型 · 花器','林若云',NULL,'',20,'2026-11-11 12:08:44.568');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (41,8,'shape','成型','手工成型 · 餐具套装','温小满',NULL,'',20,'2026-11-11 12:08:44.568');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (42,18,'shape','成型','手工成型 · 香插','温小满',NULL,'',20,'2026-11-11 12:08:44.568');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (43,9,'shape','成型','手工成型 · 雕塑摆件','沈砚秋',NULL,'',20,'2026-11-11 12:08:44.568');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (44,10,'shape','成型','手工成型 · 主人杯','顾承钧',NULL,'',20,'2026-11-11 12:08:44.568');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (45,11,'shape','成型','手工成型 · 大汤碗','赵明堂',NULL,'',20,'2026-11-11 12:08:44.568');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (46,12,'shape','成型','手工成型 · 雕塑摆件','孟迟',NULL,'',20,'2026-11-11 12:08:44.568');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (47,14,'shape','成型','手工成型 · 笔洗 · 水盂','叶知秋',NULL,'',20,'2026-11-11 12:08:44.568');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (48,17,'shape','成型','手工成型 · 大花瓶 · 落地大缸','叶知秋',NULL,'',20,'2026-11-11 12:08:44.568');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (49,15,'shape','成型','手工成型 · 瓷板画 · 艺术壁挂','陆云舟',NULL,'',20,'2026-11-11 12:08:44.568');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (50,16,'shape','成型','手工成型 · 陶瓷项链 · 耳饰','许清和',NULL,'',20,'2026-11-11 12:08:44.568');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (51,19,'shape','成型','手工成型 · 茶壶','范仲陶',NULL,'',20,'2026-11-11 12:08:44.568');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (63,1,'paint','装饰','颜色釉 · 汝窑天青','章景泰',NULL,'',30,'2026-11-11 12:08:44.571');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (64,2,'paint','装饰','釉上彩绘 · 粉彩','程素云',NULL,'',30,'2026-11-11 12:08:44.571');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (65,3,'paint','装饰','釉下彩绘 · 青花','江远山',NULL,'',30,'2026-11-11 12:08:44.571');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (66,13,'paint','装饰','釉下彩绘 · 青花','江远山',NULL,'',30,'2026-11-11 12:08:44.571');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (67,4,'paint','装饰','颜色釉 · 郎红','何守正',NULL,'',30,'2026-11-11 12:08:44.571');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (68,5,'paint','装饰','颜色釉','苏晚晴',NULL,'',30,'2026-11-11 12:08:44.571');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (69,20,'paint','装饰','釉下彩绘 · 青花釉里红','苏晚晴',NULL,'',30,'2026-11-11 12:08:44.571');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (70,6,'paint','装饰','颜色釉','郑其航',NULL,'',30,'2026-11-11 12:08:44.571');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (71,7,'paint','装饰','颜色釉','林若云',NULL,'',30,'2026-11-11 12:08:44.571');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (72,8,'paint','装饰','素胎与化妆土','温小满',NULL,'',30,'2026-11-11 12:08:44.571');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (73,18,'paint','装饰','颜色釉 · 祭红','温小满',NULL,'',30,'2026-11-11 12:08:44.571');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (74,9,'paint','装饰','颜色釉 · 祭红','沈砚秋',NULL,'',30,'2026-11-11 12:08:44.571');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (75,10,'paint','装饰','颜色釉','顾承钧',NULL,'',30,'2026-11-11 12:08:44.571');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (76,11,'paint','装饰','颜色釉 · 汝窑天青','赵明堂',NULL,'',30,'2026-11-11 12:08:44.571');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (77,12,'paint','装饰','雕刻与堆塑 · 堆雕','孟迟',NULL,'',30,'2026-11-11 12:08:44.571');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (78,14,'paint','装饰','颜色釉','叶知秋',NULL,'',30,'2026-11-11 12:08:44.571');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (79,17,'paint','装饰','颜色釉','叶知秋',NULL,'',30,'2026-11-11 12:08:44.571');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (80,15,'paint','装饰','陶瓷装饰画 · 新彩瓷板画','陆云舟',NULL,'',30,'2026-11-11 12:08:44.571');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (81,16,'paint','装饰','雕刻与堆塑 · 捏花','许清和',NULL,'',30,'2026-11-11 12:08:44.571');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (82,19,'paint','装饰','素胎与化妆土','范仲陶',NULL,'',30,'2026-11-11 12:08:44.571');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (94,1,'fire','烧成','柴窑 · 1300℃还原烧','章景泰',NULL,'',40,'2026-11-11 12:08:44.572');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (95,2,'fire','烧成','气窑 · 1320℃','程素云',NULL,'',40,'2026-11-11 12:08:44.572');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (96,3,'fire','烧成','气窑 · 1300℃','江远山',NULL,'',40,'2026-11-11 12:08:44.572');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (97,13,'fire','烧成','气窑 · 1300℃','江远山',NULL,'',40,'2026-11-11 12:08:44.572');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (98,4,'fire','烧成','柴窑 · 1290℃还原焰','何守正',NULL,'',40,'2026-11-11 12:08:44.572');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (99,5,'fire','烧成','气窑 · 1290℃','苏晚晴',NULL,'',40,'2026-11-11 12:08:44.572');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (100,20,'fire','烧成','气窑 · 1300℃','苏晚晴',NULL,'',40,'2026-11-11 12:08:44.572');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (101,6,'fire','烧成','柴窑 · 1300℃','郑其航',NULL,'',40,'2026-11-11 12:08:44.572');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (102,7,'fire','烧成','气窑 · 1300℃','林若云',NULL,'',40,'2026-11-11 12:08:44.572');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (103,8,'fire','烧成','电窑 · 1180℃','温小满',NULL,'',40,'2026-11-11 12:08:44.572');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (104,18,'fire','烧成','气窑 · 1290℃','温小满',NULL,'',40,'2026-11-11 12:08:44.572');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (105,9,'fire','烧成','气窑 · 1280℃','沈砚秋',NULL,'',40,'2026-11-11 12:08:44.572');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (106,10,'fire','烧成','柴窑 · 1300℃','顾承钧',NULL,'',40,'2026-11-11 12:08:44.572');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (107,11,'fire','烧成','气窑 · 1260℃','赵明堂',NULL,'',40,'2026-11-11 12:08:44.572');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (108,12,'fire','烧成','气窑 · 1300℃','孟迟',NULL,'',40,'2026-11-11 12:08:44.572');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (109,14,'fire','烧成','气窑 · 1300℃','叶知秋',NULL,'',40,'2026-11-11 12:08:44.572');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (110,17,'fire','烧成','气窑 · 1300℃','叶知秋',NULL,'',40,'2026-11-11 12:08:44.572');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (111,15,'fire','烧成','电窑 · 780℃烤花','陆云舟',NULL,'',40,'2026-11-11 12:08:44.572');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (112,16,'fire','烧成','电窑 · 1280℃','许清和',NULL,'',40,'2026-11-11 12:08:44.572');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (113,19,'fire','烧成','电窑 · 1180℃','范仲陶',NULL,'',40,'2026-11-11 12:08:44.572');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (125,1,'qc','入库验收','平台入库登记，核对器型、釉色、规格与现货库存','执瓷平台','2026-09-11 10:00:00.000','',50,'2026-11-11 12:08:44.575');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (126,2,'qc','入库验收','平台入库登记，核对器型、釉色、规格与现货库存','执瓷平台','2026-09-11 10:00:00.000','',50,'2026-11-11 12:08:44.575');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (127,3,'qc','入库验收','平台入库登记，核对器型、釉色、规格与现货库存','执瓷平台','2026-09-11 10:00:00.000','',50,'2026-11-11 12:08:44.575');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (128,4,'qc','入库验收','平台入库登记，核对器型、釉色、规格与现货库存','执瓷平台','2026-09-11 10:00:00.000','',50,'2026-11-11 12:08:44.575');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (129,5,'qc','入库验收','平台入库登记，核对器型、釉色、规格与现货库存','执瓷平台','2026-09-11 10:00:00.000','',50,'2026-11-11 12:08:44.575');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (130,6,'qc','入库验收','平台入库登记，核对器型、釉色、规格与现货库存','执瓷平台','2026-09-11 10:00:00.000','',50,'2026-11-11 12:08:44.575');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (131,7,'qc','入库验收','平台入库登记，核对器型、釉色、规格与现货库存','执瓷平台','2026-09-11 10:00:00.000','',50,'2026-11-11 12:08:44.575');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (132,8,'qc','入库验收','平台入库登记，核对器型、釉色、规格与现货库存','执瓷平台','2026-09-11 10:00:00.000','',50,'2026-11-11 12:08:44.575');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (133,9,'qc','入库验收','平台入库登记，核对器型、釉色、规格与现货库存','执瓷平台','2026-09-11 10:00:00.000','',50,'2026-11-11 12:08:44.575');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (134,10,'qc','入库验收','平台入库登记，核对器型、釉色、规格与现货库存','执瓷平台','2026-09-11 10:00:00.000','',50,'2026-11-11 12:08:44.575');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (135,11,'qc','入库验收','平台入库登记，核对器型、釉色、规格与现货库存','执瓷平台','2026-09-11 10:00:00.000','',50,'2026-11-11 12:08:44.575');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (136,12,'qc','入库验收','平台入库登记，核对器型、釉色、规格与现货库存','执瓷平台','2026-09-11 10:00:00.000','',50,'2026-11-11 12:08:44.575');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (137,13,'qc','入库验收','平台入库登记，核对器型、釉色、规格与现货库存','执瓷平台','2026-09-11 10:00:00.000','',50,'2026-11-11 12:08:44.575');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (138,14,'qc','入库验收','平台入库登记，核对器型、釉色、规格与现货库存','执瓷平台','2026-09-11 10:00:00.000','',50,'2026-11-11 12:08:44.575');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (139,15,'qc','入库验收','平台入库登记，核对器型、釉色、规格与现货库存','执瓷平台','2026-09-11 10:00:00.000','',50,'2026-11-11 12:08:44.575');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (140,16,'qc','入库验收','平台入库登记，核对器型、釉色、规格与现货库存','执瓷平台','2026-09-11 10:00:00.000','',50,'2026-11-11 12:08:44.575');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (141,17,'qc','入库验收','平台入库登记，核对器型、釉色、规格与现货库存','执瓷平台','2026-09-11 10:00:00.000','',50,'2026-11-11 12:08:44.575');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (142,18,'qc','入库验收','平台入库登记，核对器型、釉色、规格与现货库存','执瓷平台','2026-09-11 10:00:00.000','',50,'2026-11-11 12:08:44.575');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (143,19,'qc','入库验收','平台入库登记，核对器型、釉色、规格与现货库存','执瓷平台','2026-09-11 10:00:00.000','',50,'2026-11-11 12:08:44.575');
INSERT IGNORE INTO `product_trace_node` (`id`, `trace_id`, `node_type`, `node_name`, `description`, `operator`, `occurred_at`, `media_key`, `sort_no`, `created_at`) VALUES (144,20,'qc','入库验收','平台入库登记，核对器型、釉色、规格与现货库存','执瓷平台','2026-09-11 10:00:00.000','',50,'2026-11-11 12:08:44.575');
-- ---------------------------------------------------------------------------
-- 手工补充：测试作品封面（S-DEV-01 · T-P0001 / T-P0002）
-- 原数据只有作品行、没有 product_media，订单明细与足迹的 cover 会是空串。
-- 按 product_no 解析 id，重复执行由 INSERT IGNORE + 固定 id 兜底。
-- ---------------------------------------------------------------------------
INSERT IGNORE INTO `product_media` (`id`, `product_id`, `media_type`, `media_role`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`)
SELECT 9001, p.id, 'image', 'cover', 'https://images.unsplash.com/photo-1578749556568-bc2c40e68b61?w=800&q=60', '', 0, 0, NOW()
FROM `product` p WHERE p.`product_no` = 'T-P0001';

INSERT IGNORE INTO `product_media` (`id`, `product_id`, `media_type`, `media_role`, `object_key`, `poster_key`, `duration_seconds`, `sort_no`, `created_at`)
SELECT 9002, p.id, 'image', 'cover', 'https://images.unsplash.com/photo-1495474472287-4d71bcdd2085?w=800&q=60', '', 0, 0, NOW()
FROM `product` p WHERE p.`product_no` = 'T-P0002';

-- 说明：S-DEV-01 的 is_test 在 30 里保持 1（原值），**不在这里翻转**。
-- 「让演示店在 C 端可见」是独立的一步（db/init.sql），
-- 只有本地演示初始化才执行；生产初始化不跑它，测试店就保持不可见（fail-safe）。


SET FOREIGN_KEY_CHECKS = 1;

-- ============================================================================
--  执瓷 · 平台设置与券模板种子
--
--  平台参数（运费、售后时限等）与可领取的优惠券模板；管理端设置页与顾客领券页直接读这两张表。
--
--  执行特性：
--    · 全部为 INSERT IGNORE + 显式列名：重复执行安全，已存在的主键直接跳过，
--      **不 UPDATE、不 DELETE**，不覆盖任何现有业务数据；
--    · 依赖 db/init.sql 已执行（表必须存在）；
--    · 幂等前提是"主键相同"：本脚本记录的是执瓷本地标准数据集的自增 id，
--      从空库初始化时完全一致；对已有数据的库执行只会补缺，不会改旧行。
--
--  数据量：
--   · platform_setting：4 行
--   · coupon_template：3 行
-- ============================================================================

SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;
SET FOREIGN_KEY_CHECKS = 0;

INSERT IGNORE INTO `platform_setting` (`setting_key`, `setting_value`, `value_type`, `group_code`, `updated_by`, `updated_at`) VALUES ('aftersale_auto_agree_hours','48','number','trade',3,'2026-09-11 10:00:00.000');
INSERT IGNORE INTO `platform_setting` (`setting_key`, `setting_value`, `value_type`, `group_code`, `updated_by`, `updated_at`) VALUES ('big_amount','3000','number','risk',3,'2026-09-11 10:00:00.000');
INSERT IGNORE INTO `platform_setting` (`setting_key`, `setting_value`, `value_type`, `group_code`, `updated_by`, `updated_at`) VALUES ('platform_fee_rate','0.06','number','trade',3,'2026-09-11 10:00:00.000');
INSERT IGNORE INTO `platform_setting` (`setting_key`, `setting_value`, `value_type`, `group_code`, `updated_by`, `updated_at`) VALUES ('ship_limit','48','number','trade',119,'2026-11-13 14:32:47.262');
INSERT IGNORE INTO `coupon_template` (`id`, `coupon_code`, `name`, `coupon_type`, `threshold_amount`, `discount_value`, `discount_unit`, `max_discount_amount`, `total_quantity`, `per_user_limit`, `claimed_count`, `used_count`, `note`, `starts_at`, `ends_at`, `enabled`, `created_by`, `created_at`, `updated_at`) VALUES (1,'CP-SEED-100','新人首单立减 30','full',99.00,30.0000,'amount_off',NULL,0,1,1,0,'首次下单可用，平台发放','2026-01-01 00:00:00.000','2026-12-31 23:59:59.000',1,3,'2026-09-11 10:00:00.000','2026-11-11 11:20:13.398');
INSERT IGNORE INTO `coupon_template` (`id`, `coupon_code`, `name`, `coupon_type`, `threshold_amount`, `discount_value`, `discount_unit`, `max_discount_amount`, `total_quantity`, `per_user_limit`, `claimed_count`, `used_count`, `note`, `starts_at`, `ends_at`, `enabled`, `created_by`, `created_at`, `updated_at`) VALUES (2,'CP-SEED-200','景德镇手作 9 折','discount',200.00,9000.0000,'rate_bp',NULL,500,1,36,12,'景德镇茶器专场','2026-01-01 00:00:00.000','2026-12-31 23:59:59.000',1,3,'2026-09-11 10:00:00.000','2026-11-11 11:20:13.398');
INSERT IGNORE INTO `coupon_template` (`id`, `coupon_code`, `name`, `coupon_type`, `threshold_amount`, `discount_value`, `discount_unit`, `max_discount_amount`, `total_quantity`, `per_user_limit`, `claimed_count`, `used_count`, `note`, `starts_at`, `ends_at`, `enabled`, `created_by`, `created_at`, `updated_at`) VALUES (3,'CP-SEED-300','无门槛 10 元券','free',0.00,10.0000,'amount_off',NULL,1000,3,248,86,'全平台通用','2026-01-01 00:00:00.000','2026-12-31 23:59:59.000',1,3,'2026-09-11 10:00:00.000','2026-11-11 11:20:13.398');

SET FOREIGN_KEY_CHECKS = 1;

-- ============================================================================
--  执瓷 · 演示店可见性（db/init.sql）
--
--  ★ 这一步**只用于本地/演示环境**，生产初始化不要执行。
--
--  背景：作品与店铺的所有 C 端查询（店铺列表/详情、作品列表/详情、搜索、
--  相似推荐、评价、溯源）都带 `AND s.is_test = 0`，这是"线上不得出现测试内容"的硬规则。
--  而匠人测试号 T100002 只拥有演示店 S-DEV-01，若它保持 is_test=1，
--  顾客永远搜不到它的作品 → 匠人端无法演示完整下单链路。
--
--  因此把"让演示店对顾客可见"拆成独立一步：
--    · 本地/演示初始化：执行本文件 → S-DEV-01.is_test = 0，全链路可演示；
--    · 生产/客户初始化：不执行本文件 → S-DEV-01 保持 is_test = 1，C 端不可见。
--
--  幂等：条件 is_test = 1，重复执行不再改动。
--  可逆：UPDATE shop SET is_test = 1 WHERE shop_no = 'S-DEV-01';
-- ============================================================================

SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;

UPDATE `shop`
SET `is_test` = 0
WHERE `shop_no` = 'S-DEV-01'
  AND `is_test` = 1;

-- 执行结果自证：演示店当前可见性 + C 端可列出的作品数
SELECT '45_demo_visibility' AS step,
       (SELECT `is_test` FROM `shop` WHERE `shop_no` = 'S-DEV-01') AS dev_shop_is_test,
       (SELECT COUNT(*)
          FROM `product` p
          JOIN `shop` s ON s.id = p.shop_id
         WHERE p.`deleted_at` IS NULL
           AND p.`status` = 'on_sale'
           AND s.`is_test` = 0) AS c_side_listable_products;

-- ============================================================================
--  执瓷 · 交易与内容种子（50_trade_seed.sql）
--
--  目的：让「顾客下单 → 支付 → 匠人发货 → 顾客收货 → 评价 / 售后」这条链路
--        在**全新初始化的库**里就有一批真实可读的历史数据，而不是空列表。
--
--  ★ 幂等设计（重复执行安全）
--    · 每一行都有唯一自然键（order_no / shop_order_no / aftersale_no / coupon_no），
--      插入前用 NOT EXISTS 判定，已存在即整条跳过；
--    · 子表（子单 / 明细 / 流水 / 物流 / 评价）的父 id 一律用自然键回查，
--      **不写死自增 id**，因此换一台机器初始化也能对上；
--    · 全程不 UPDATE 业务金额、不 DELETE 任何行；唯一的 UPDATE 是券模板
--      claimed_count 与其真实领取行数对齐（见文件末尾，属口径校正）。
--
--  ★ 账号与人物的对应关系（与 20_account_seed.sql 一致）
--    T100001 顾客（13800000001）—— 全部顾客视角数据的主体
--    T100004 顾客（13800000002）
--    T100002 匠人（13800000004）—— 店铺 S-DEV-01 店主，负责发货
--    T100003 管理员（13800000003）
--
--  ★ 状态取值以代码为唯一依据
--    订单：unpaid / paid / shipped / completed / cancelled / refunding / closed
--          （module/order/OrderStatuses.java）
--    支付：success（PaymentService.STATUS_SUCCESS），provider=mock
--    售后：pending / agreed / rejected（AftersaleService）
--
--  ★ 已知边界（不伪装）
--    支付流水 provider 固定为 mock —— 真实微信支付未接入，这里记录的是
--    「本地测试支付已完成」这一事实，不得表述为已接通支付通道。
-- ============================================================================

SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;
SET FOREIGN_KEY_CHECKS = 0;

-- ---------------------------------------------------------------------------
-- 0. 自然键解析（用变量承载，后续全部按变量落库）
-- ---------------------------------------------------------------------------
SET @buyer    := (SELECT id FROM user_account WHERE user_no = 'T100001');
SET @buyer2   := (SELECT id FROM user_account WHERE user_no = 'T100004');
SET @artisan  := (SELECT id FROM user_account WHERE user_no = 'T100002');
SET @admin    := (SELECT id FROM user_account WHERE user_no = 'T100003');

SET @shop_dev := (SELECT id FROM shop WHERE shop_no = 'S-DEV-01');
SET @shop_s1  := (SELECT id FROM shop WHERE shop_no = 'S1');
SET @shop_s3  := (SELECT id FROM shop WHERE shop_no = 'S3');
SET @shop_s9  := (SELECT id FROM shop WHERE shop_no = 'S9');

SET @p_dev1   := (SELECT id FROM product WHERE product_no = 'T-P0001');
SET @p_dev2   := (SELECT id FROM product WHERE product_no = 'T-P0002');
SET @p_1001   := (SELECT id FROM product WHERE product_no = 'P1001');
SET @p_1003   := (SELECT id FROM product WHERE product_no = 'P1003');
SET @p_1009   := (SELECT id FROM product WHERE product_no = 'P1009');

-- 券：模板 1 = 满 99 减 30；模板 3 = 无门槛减 10
SET @tpl_full30 := (SELECT id FROM coupon_template WHERE coupon_code = 'CP-SEED-100');
SET @tpl_free10 := (SELECT id FROM coupon_template WHERE coupon_code = 'CP-SEED-300');

-- ---------------------------------------------------------------------------
-- 1. 我的券（顾客 T100001：1 张已用、1 张可用；T100004：1 张可用）
--    先落券，订单才能引用 coupon_id。
-- ---------------------------------------------------------------------------
INSERT INTO user_coupon (id, coupon_no, user_id, coupon_template_id, status, claimed_at, used_at, used_order_id, expires_at)
SELECT 9001, 'UC-SEED-9001', @buyer, @tpl_full30, 'used',
       NOW() - INTERVAL 30 DAY, NOW() - INTERVAL 10 DAY, NULL, NOW() + INTERVAL 60 DAY
FROM DUAL
WHERE @buyer IS NOT NULL AND @tpl_full30 IS NOT NULL
  AND NOT EXISTS (SELECT 1 FROM user_coupon WHERE coupon_no = 'UC-SEED-9001');

INSERT INTO user_coupon (id, coupon_no, user_id, coupon_template_id, status, claimed_at, used_at, used_order_id, expires_at)
SELECT 9002, 'UC-SEED-9002', @buyer, @tpl_free10, 'unused',
       NOW() - INTERVAL 3 DAY, NULL, NULL, NOW() + INTERVAL 27 DAY
FROM DUAL
WHERE @buyer IS NOT NULL AND @tpl_free10 IS NOT NULL
  AND NOT EXISTS (SELECT 1 FROM user_coupon WHERE coupon_no = 'UC-SEED-9002');

INSERT INTO user_coupon (id, coupon_no, user_id, coupon_template_id, status, claimed_at, used_at, used_order_id, expires_at)
SELECT 9003, 'UC-SEED-9003', @buyer2, @tpl_free10, 'unused',
       NOW() - INTERVAL 1 DAY, NULL, NULL, NOW() + INTERVAL 29 DAY
FROM DUAL
WHERE @buyer2 IS NOT NULL AND @tpl_free10 IS NOT NULL
  AND NOT EXISTS (SELECT 1 FROM user_coupon WHERE coupon_no = 'UC-SEED-9003');

-- ---------------------------------------------------------------------------
-- 2. 订单 1：待支付（顾客可在「我的订单」里继续支付 / 取消）
-- ---------------------------------------------------------------------------
INSERT INTO orders (order_no, client_request_id, buyer_user_id, status,
                    goods_amount, coupon_discount_amount, shipping_fee, payable_amount,
                    paid_amount, refunded_amount, coupon_id, item_count, buyer_note,
                    receiver_name, receiver_phone, receiver_province, receiver_city,
                    receiver_district, receiver_detail, pay_expire_at, created_at)
SELECT 'ZCDEMO2611170001', 'seed-demo-0001', @buyer, 'unpaid',
       980.00, 0.00, 0.00, 980.00, 0.00, 0.00, NULL, 1, '请用锦盒包装',
       '张三', NULL, '江西省', '景德镇市', '珠山区', '新厂路 1 号',
       NOW() + INTERVAL 30 DAY, NOW() - INTERVAL 1 HOUR
FROM DUAL
WHERE @buyer IS NOT NULL AND @p_dev1 IS NOT NULL
  AND NOT EXISTS (SELECT 1 FROM orders WHERE order_no = 'ZCDEMO2611170001');

INSERT INTO shop_orders (shop_order_no, order_id, shop_id, status,
                         goods_amount, discount_amount, shipping_fee, payable_amount,
                         settle_status, created_at)
SELECT 'ZCDEMO2611170001-1', o.id, @shop_dev, 'unpaid',
       980.00, 0.00, 0.00, 980.00, 'pending', NOW() - INTERVAL 1 HOUR
FROM orders o
WHERE o.order_no = 'ZCDEMO2611170001'
  AND NOT EXISTS (SELECT 1 FROM shop_orders WHERE shop_order_no = 'ZCDEMO2611170001-1');

INSERT INTO order_item (shop_order_id, product_id, product_no_snapshot, title_snapshot,
                        cover_snapshot, shop_name_snapshot, unit_price, quantity, line_amount, product_snapshot)
SELECT so.id, p.id, p.product_no, p.title,
       IFNULL((SELECT pm.object_key FROM product_media pm
                WHERE pm.product_id = p.id AND pm.media_type = 'image'
                ORDER BY FIELD(pm.media_role, 'cover', 'gallery'), pm.sort_no, pm.id LIMIT 1), ''),
       s.name, p.price, 1, p.price,
       JSON_OBJECT('productNo', p.product_no, 'title', p.title, 'shopName', s.name,
                   'sizeNote', p.size_note, 'unitPrice', CAST(p.price AS CHAR))
FROM shop_orders so
JOIN orders o ON o.id = so.order_id
JOIN product p ON p.id = @p_dev1
JOIN shop s ON s.id = p.shop_id
WHERE so.shop_order_no = 'ZCDEMO2611170001-1'
  AND NOT EXISTS (SELECT 1 FROM order_item oi WHERE oi.shop_order_id = so.id);

INSERT INTO order_status_log (order_id, shop_order_id, from_status, to_status, actor_type, actor_id, note, created_at)
SELECT o.id, NULL, '', 'unpaid', 'buyer', @buyer, '买家提交订单', NOW() - INTERVAL 1 HOUR
FROM orders o
WHERE o.order_no = 'ZCDEMO2611170001'
  AND NOT EXISTS (SELECT 1 FROM order_status_log l WHERE l.order_id = o.id AND l.to_status = 'unpaid');

-- ---------------------------------------------------------------------------
-- 3. 订单 2：已支付、待发货（匠人端「发货」按钮的真实对象）
-- ---------------------------------------------------------------------------
INSERT INTO orders (order_no, client_request_id, buyer_user_id, status,
                    goods_amount, coupon_discount_amount, shipping_fee, payable_amount,
                    paid_amount, refunded_amount, coupon_id, item_count, buyer_note,
                    receiver_name, receiver_phone, receiver_province, receiver_city,
                    receiver_district, receiver_detail, pay_expire_at, created_at, paid_at)
SELECT 'ZCDEMO2611170002', 'seed-demo-0002', @buyer, 'paid',
       1560.00, 0.00, 0.00, 1560.00, 1560.00, 0.00, NULL, 1, '',
       '张三', NULL, '江西省', '景德镇市', '珠山区', '新厂路 1 号',
       NOW() - INTERVAL 2 DAY, NOW() - INTERVAL 2 DAY, NOW() - INTERVAL 2 DAY
FROM DUAL
WHERE @buyer IS NOT NULL AND @p_dev2 IS NOT NULL
  AND NOT EXISTS (SELECT 1 FROM orders WHERE order_no = 'ZCDEMO2611170002');

INSERT INTO shop_orders (shop_order_no, order_id, shop_id, status,
                         goods_amount, discount_amount, shipping_fee, payable_amount,
                         settle_status, created_at)
SELECT 'ZCDEMO2611170002-1', o.id, @shop_dev, 'paid',
       1560.00, 0.00, 0.00, 1560.00, 'pending', NOW() - INTERVAL 2 DAY
FROM orders o
WHERE o.order_no = 'ZCDEMO2611170002'
  AND NOT EXISTS (SELECT 1 FROM shop_orders WHERE shop_order_no = 'ZCDEMO2611170002-1');

INSERT INTO order_item (shop_order_id, product_id, product_no_snapshot, title_snapshot,
                        cover_snapshot, shop_name_snapshot, unit_price, quantity, line_amount, product_snapshot)
SELECT so.id, p.id, p.product_no, p.title,
       IFNULL((SELECT pm.object_key FROM product_media pm
                WHERE pm.product_id = p.id AND pm.media_type = 'image'
                ORDER BY FIELD(pm.media_role, 'cover', 'gallery'), pm.sort_no, pm.id LIMIT 1), ''),
       s.name, p.price, 1, p.price,
       JSON_OBJECT('productNo', p.product_no, 'title', p.title, 'shopName', s.name,
                   'sizeNote', p.size_note, 'unitPrice', CAST(p.price AS CHAR))
FROM shop_orders so
JOIN orders o ON o.id = so.order_id
JOIN product p ON p.id = @p_dev2
JOIN shop s ON s.id = p.shop_id
WHERE so.shop_order_no = 'ZCDEMO2611170002-1'
  AND NOT EXISTS (SELECT 1 FROM order_item oi WHERE oi.shop_order_id = so.id);

INSERT INTO order_status_log (order_id, shop_order_id, from_status, to_status, actor_type, actor_id, note, created_at)
SELECT o.id, NULL, '', 'unpaid', 'buyer', @buyer, '买家提交订单', NOW() - INTERVAL 2 DAY
FROM orders o WHERE o.order_no = 'ZCDEMO2611170002'
  AND NOT EXISTS (SELECT 1 FROM order_status_log l WHERE l.order_id = o.id AND l.to_status = 'unpaid');

INSERT INTO order_status_log (order_id, shop_order_id, from_status, to_status, actor_type, actor_id, note, created_at)
SELECT o.id, NULL, 'unpaid', 'paid', 'system', NULL, '支付成功（mock 通道）', NOW() - INTERVAL 2 DAY
FROM orders o WHERE o.order_no = 'ZCDEMO2611170002'
  AND NOT EXISTS (SELECT 1 FROM order_status_log l WHERE l.order_id = o.id AND l.to_status = 'paid');

INSERT INTO payment_transaction (order_id, provider, provider_transaction_no, amount, status, request_id, paid_at, raw_response, created_at)
SELECT o.id, 'mock', NULL, 1560.00, 'success', 'mock:ZCDEMO2611170002',
       NOW() - INTERVAL 2 DAY, JSON_OBJECT('mock', true, 'channel', 'mock'), NOW() - INTERVAL 2 DAY
FROM orders o WHERE o.order_no = 'ZCDEMO2611170002'
  AND NOT EXISTS (SELECT 1 FROM payment_transaction t WHERE t.request_id = 'mock:ZCDEMO2611170002');

-- ---------------------------------------------------------------------------
-- 4. 订单 3：已发货（含 2 件作品、顺丰运单与 3 条轨迹；顾客可确认收货）
-- ---------------------------------------------------------------------------
INSERT INTO orders (order_no, client_request_id, buyer_user_id, status,
                    goods_amount, coupon_discount_amount, shipping_fee, payable_amount,
                    paid_amount, refunded_amount, coupon_id, item_count, buyer_note,
                    receiver_name, receiver_phone, receiver_province, receiver_city,
                    receiver_district, receiver_detail, pay_expire_at, created_at, paid_at)
SELECT 'ZCDEMO2611170003', 'seed-demo-0003', @buyer, 'shipped',
       2540.00, 0.00, 0.00, 2540.00, 2540.00, 0.00, NULL, 2, '两件一起寄',
       '张三', NULL, '江西省', '景德镇市', '珠山区', '新厂路 1 号',
       NOW() - INTERVAL 5 DAY, NOW() - INTERVAL 5 DAY, NOW() - INTERVAL 5 DAY
FROM DUAL
WHERE @buyer IS NOT NULL AND @p_dev1 IS NOT NULL AND @p_dev2 IS NOT NULL
  AND NOT EXISTS (SELECT 1 FROM orders WHERE order_no = 'ZCDEMO2611170003');

INSERT INTO shop_orders (shop_order_no, order_id, shop_id, status,
                         goods_amount, discount_amount, shipping_fee, payable_amount,
                         settle_status, shipped_at, created_at)
SELECT 'ZCDEMO2611170003-1', o.id, @shop_dev, 'shipped',
       2540.00, 0.00, 0.00, 2540.00, 'pending', NOW() - INTERVAL 4 DAY, NOW() - INTERVAL 5 DAY
FROM orders o
WHERE o.order_no = 'ZCDEMO2611170003'
  AND NOT EXISTS (SELECT 1 FROM shop_orders WHERE shop_order_no = 'ZCDEMO2611170003-1');

INSERT INTO order_item (shop_order_id, product_id, product_no_snapshot, title_snapshot,
                        cover_snapshot, shop_name_snapshot, unit_price, quantity, line_amount, product_snapshot)
SELECT so.id, p.id, p.product_no, p.title,
       IFNULL((SELECT pm.object_key FROM product_media pm
                WHERE pm.product_id = p.id AND pm.media_type = 'image'
                ORDER BY FIELD(pm.media_role, 'cover', 'gallery'), pm.sort_no, pm.id LIMIT 1), ''),
       s.name, p.price, 1, p.price,
       JSON_OBJECT('productNo', p.product_no, 'title', p.title, 'shopName', s.name,
                   'sizeNote', p.size_note, 'unitPrice', CAST(p.price AS CHAR))
FROM shop_orders so
JOIN orders o ON o.id = so.order_id
JOIN product p ON p.id IN (@p_dev1, @p_dev2)
JOIN shop s ON s.id = p.shop_id
WHERE so.shop_order_no = 'ZCDEMO2611170003-1'
  AND NOT EXISTS (SELECT 1 FROM order_item oi WHERE oi.shop_order_id = so.id AND oi.product_id = p.id);

INSERT INTO order_status_log (order_id, shop_order_id, from_status, to_status, actor_type, actor_id, note, created_at)
SELECT o.id, NULL, '', 'unpaid', 'buyer', @buyer, '买家提交订单', NOW() - INTERVAL 5 DAY
FROM orders o WHERE o.order_no = 'ZCDEMO2611170003'
  AND NOT EXISTS (SELECT 1 FROM order_status_log l WHERE l.order_id = o.id AND l.to_status = 'unpaid');

INSERT INTO order_status_log (order_id, shop_order_id, from_status, to_status, actor_type, actor_id, note, created_at)
SELECT o.id, NULL, 'unpaid', 'paid', 'system', NULL, '支付成功（mock 通道）', NOW() - INTERVAL 5 DAY
FROM orders o WHERE o.order_no = 'ZCDEMO2611170003'
  AND NOT EXISTS (SELECT 1 FROM order_status_log l WHERE l.order_id = o.id AND l.to_status = 'paid');

INSERT INTO order_status_log (order_id, shop_order_id, from_status, to_status, actor_type, actor_id, note, created_at)
SELECT o.id, so.id, 'paid', 'shipped', 'seller', @artisan, '已由顺丰揽收', NOW() - INTERVAL 4 DAY
FROM orders o JOIN shop_orders so ON so.order_id = o.id
WHERE o.order_no = 'ZCDEMO2611170003'
  AND NOT EXISTS (SELECT 1 FROM order_status_log l WHERE l.order_id = o.id AND l.to_status = 'shipped');

INSERT INTO payment_transaction (order_id, provider, provider_transaction_no, amount, status, request_id, paid_at, raw_response, created_at)
SELECT o.id, 'mock', NULL, 2540.00, 'success', 'mock:ZCDEMO2611170003',
       NOW() - INTERVAL 5 DAY, JSON_OBJECT('mock', true, 'channel', 'mock'), NOW() - INTERVAL 5 DAY
FROM orders o WHERE o.order_no = 'ZCDEMO2611170003'
  AND NOT EXISTS (SELECT 1 FROM payment_transaction t WHERE t.request_id = 'mock:ZCDEMO2611170003');

INSERT INTO shipment (shop_order_id, carrier_code, carrier_name, tracking_no, status, shipped_at, created_at)
SELECT so.id, 'SF', '顺丰速运', 'SF1234567890123', 'in_transit', NOW() - INTERVAL 4 DAY, NOW() - INTERVAL 4 DAY
FROM shop_orders so
WHERE so.shop_order_no = 'ZCDEMO2611170003-1'
  AND NOT EXISTS (SELECT 1 FROM shipment sh WHERE sh.tracking_no = 'SF1234567890123');

INSERT INTO shipment_track (shipment_id, event_code, description, occurred_at)
SELECT sh.id, 'collected', '快件已由顺丰速运揽收', NOW() - INTERVAL 4 DAY
FROM shipment sh WHERE sh.tracking_no = 'SF1234567890123'
  AND NOT EXISTS (SELECT 1 FROM shipment_track t WHERE t.shipment_id = sh.id AND t.event_code = 'collected');

INSERT INTO shipment_track (shipment_id, event_code, description, occurred_at)
SELECT sh.id, 'transit', '快件已到达【景德镇转运中心】', NOW() - INTERVAL 3 DAY
FROM shipment sh WHERE sh.tracking_no = 'SF1234567890123'
  AND NOT EXISTS (SELECT 1 FROM shipment_track t WHERE t.shipment_id = sh.id AND t.event_code = 'transit');

INSERT INTO shipment_track (shipment_id, event_code, description, occurred_at)
SELECT sh.id, 'delivering', '快件正在派送途中，请保持电话畅通', NOW() - INTERVAL 1 DAY
FROM shipment sh WHERE sh.tracking_no = 'SF1234567890123'
  AND NOT EXISTS (SELECT 1 FROM shipment_track t WHERE t.shipment_id = sh.id AND t.event_code = 'delivering');

-- ---------------------------------------------------------------------------
-- 5. 订单 4：已完成 + 已评价（用了满 99 减 30 的券，金额链路可核对）
--    368.00 - 30.00 = 338.00 实付
-- ---------------------------------------------------------------------------
INSERT INTO orders (order_no, client_request_id, buyer_user_id, status,
                    goods_amount, coupon_discount_amount, shipping_fee, payable_amount,
                    paid_amount, refunded_amount, coupon_id, item_count, buyer_note,
                    receiver_name, receiver_phone, receiver_province, receiver_city,
                    receiver_district, receiver_detail, pay_expire_at, created_at, paid_at, completed_at)
SELECT 'ZCDEMO2611170004', 'seed-demo-0004', @buyer, 'completed',
       368.00, 30.00, 0.00, 338.00, 338.00, 0.00, 9001, 1, '',
       '张三', NULL, '江西省', '景德镇市', '珠山区', '新厂路 1 号',
       NOW() - INTERVAL 10 DAY, NOW() - INTERVAL 10 DAY,
       NOW() - INTERVAL 10 DAY, NOW() - INTERVAL 6 DAY
FROM DUAL
WHERE @buyer IS NOT NULL AND @p_1001 IS NOT NULL AND @tpl_full30 IS NOT NULL
  AND NOT EXISTS (SELECT 1 FROM orders WHERE order_no = 'ZCDEMO2611170004');

UPDATE user_coupon uc
JOIN orders o ON o.order_no = 'ZCDEMO2611170004'
SET uc.used_order_id = o.id
WHERE uc.coupon_no = 'UC-SEED-9001' AND uc.used_order_id IS NULL;

INSERT INTO coupon_redemption (user_coupon_id, order_id, discount_amount, redeemed_at)
SELECT uc.id, o.id, 30.00, NOW() - INTERVAL 10 DAY
FROM user_coupon uc JOIN orders o ON o.order_no = 'ZCDEMO2611170004'
WHERE uc.coupon_no = 'UC-SEED-9001'
  AND NOT EXISTS (SELECT 1 FROM coupon_redemption cr WHERE cr.user_coupon_id = uc.id AND cr.order_id = o.id);

INSERT INTO shop_orders (shop_order_no, order_id, shop_id, status,
                         goods_amount, discount_amount, shipping_fee, payable_amount,
                         settle_status, shipped_at, completed_at, created_at)
SELECT 'ZCDEMO2611170004-1', o.id, @shop_s1, 'completed',
       368.00, 30.00, 0.00, 338.00, 'pending',
       NOW() - INTERVAL 8 DAY, NOW() - INTERVAL 6 DAY, NOW() - INTERVAL 10 DAY
FROM orders o
WHERE o.order_no = 'ZCDEMO2611170004'
  AND NOT EXISTS (SELECT 1 FROM shop_orders WHERE shop_order_no = 'ZCDEMO2611170004-1');

INSERT INTO order_item (shop_order_id, product_id, product_no_snapshot, title_snapshot,
                        cover_snapshot, shop_name_snapshot, unit_price, quantity, line_amount, product_snapshot)
SELECT so.id, p.id, p.product_no, p.title,
       IFNULL((SELECT pm.object_key FROM product_media pm
                WHERE pm.product_id = p.id AND pm.media_type = 'image'
                ORDER BY FIELD(pm.media_role, 'cover', 'gallery'), pm.sort_no, pm.id LIMIT 1), ''),
       s.name, p.price, 1, p.price,
       JSON_OBJECT('productNo', p.product_no, 'title', p.title, 'shopName', s.name,
                   'sizeNote', p.size_note, 'unitPrice', CAST(p.price AS CHAR))
FROM shop_orders so
JOIN orders o ON o.id = so.order_id
JOIN product p ON p.id = @p_1001
JOIN shop s ON s.id = p.shop_id
WHERE so.shop_order_no = 'ZCDEMO2611170004-1'
  AND NOT EXISTS (SELECT 1 FROM order_item oi WHERE oi.shop_order_id = so.id);

INSERT INTO order_status_log (order_id, shop_order_id, from_status, to_status, actor_type, actor_id, note, created_at)
SELECT o.id, NULL, '', 'unpaid', 'buyer', @buyer, '买家提交订单', NOW() - INTERVAL 10 DAY
FROM orders o WHERE o.order_no = 'ZCDEMO2611170004'
  AND NOT EXISTS (SELECT 1 FROM order_status_log l WHERE l.order_id = o.id AND l.to_status = 'unpaid');

INSERT INTO order_status_log (order_id, shop_order_id, from_status, to_status, actor_type, actor_id, note, created_at)
SELECT o.id, NULL, 'unpaid', 'paid', 'system', NULL, '支付成功（mock 通道）', NOW() - INTERVAL 10 DAY
FROM orders o WHERE o.order_no = 'ZCDEMO2611170004'
  AND NOT EXISTS (SELECT 1 FROM order_status_log l WHERE l.order_id = o.id AND l.to_status = 'paid');

INSERT INTO order_status_log (order_id, shop_order_id, from_status, to_status, actor_type, actor_id, note, created_at)
SELECT o.id, so.id, 'paid', 'shipped', 'seller', u.id, '已发货', NOW() - INTERVAL 8 DAY
FROM orders o
JOIN shop_orders so ON so.order_id = o.id
JOIN shop_member sm ON sm.shop_id = so.shop_id AND sm.member_role = 'owner'
JOIN user_account u ON u.id = sm.user_id
WHERE o.order_no = 'ZCDEMO2611170004'
  AND NOT EXISTS (SELECT 1 FROM order_status_log l WHERE l.order_id = o.id AND l.to_status = 'shipped');

INSERT INTO order_status_log (order_id, shop_order_id, from_status, to_status, actor_type, actor_id, note, created_at)
SELECT o.id, so.id, 'shipped', 'completed', 'buyer', @buyer, '买家确认收货', NOW() - INTERVAL 6 DAY
FROM orders o JOIN shop_orders so ON so.order_id = o.id
WHERE o.order_no = 'ZCDEMO2611170004'
  AND NOT EXISTS (SELECT 1 FROM order_status_log l WHERE l.order_id = o.id AND l.to_status = 'completed');

INSERT INTO payment_transaction (order_id, provider, provider_transaction_no, amount, status, request_id, paid_at, raw_response, created_at)
SELECT o.id, 'mock', NULL, 338.00, 'success', 'mock:ZCDEMO2611170004',
       NOW() - INTERVAL 10 DAY, JSON_OBJECT('mock', true, 'channel', 'mock'), NOW() - INTERVAL 10 DAY
FROM orders o WHERE o.order_no = 'ZCDEMO2611170004'
  AND NOT EXISTS (SELECT 1 FROM payment_transaction t WHERE t.request_id = 'mock:ZCDEMO2611170004');

INSERT INTO product_review (order_item_id, product_id, shop_id, user_id, stars, content, is_anonymous, created_at)
SELECT oi.id, oi.product_id, so.shop_id, @buyer, 5,
       '釉色温润，杯壁薄厚均匀，握感很舒服。窑变的层次在自然光下尤其好看，包装也扎实，值得等这些天。',
       0, NOW() - INTERVAL 5 DAY
FROM order_item oi
JOIN shop_orders so ON so.id = oi.shop_order_id
JOIN orders o ON o.id = so.order_id
WHERE o.order_no = 'ZCDEMO2611170004'
  AND NOT EXISTS (SELECT 1 FROM product_review r WHERE r.order_item_id = oi.id);

INSERT INTO review_tag (review_id, tag_name, sort_no)
SELECT r.id, t.name, t.sort_no
FROM product_review r
JOIN order_item oi ON oi.id = r.order_item_id
JOIN shop_orders so ON so.id = oi.shop_order_id
JOIN orders o ON o.id = so.order_id
JOIN (SELECT '做工细致' AS name, 0 AS sort_no
      UNION ALL SELECT '釉色好', 1
      UNION ALL SELECT '包装用心', 2) t
WHERE o.order_no = 'ZCDEMO2611170004'
  AND NOT EXISTS (SELECT 1 FROM review_tag rt WHERE rt.review_id = r.id AND rt.tag_name = t.name);

INSERT INTO review_followup (review_id, user_id, content, created_at)
SELECT r.id, u.id, '谢谢您的认可，这把杯子的天青釉是柴窑第三日降温段出来的，颜色确实难得。', NOW() - INTERVAL 4 DAY
FROM product_review r
JOIN order_item oi ON oi.id = r.order_item_id
JOIN shop_orders so ON so.id = oi.shop_order_id
JOIN orders o ON o.id = so.order_id
JOIN shop_member sm ON sm.shop_id = so.shop_id AND sm.member_role = 'owner'
JOIN user_account u ON u.id = sm.user_id
WHERE o.order_no = 'ZCDEMO2611170004'
  AND NOT EXISTS (SELECT 1 FROM review_followup f WHERE f.review_id = r.id);

-- 作品评价数与销量随真实数据对齐（不改金额，只同步派生计数）
UPDATE product p
JOIN (SELECT oi.product_id, COUNT(*) AS cnt
        FROM product_review r JOIN order_item oi ON oi.id = r.order_item_id
       GROUP BY oi.product_id) x ON x.product_id = p.id
SET p.sales_count = GREATEST(p.sales_count, x.cnt);

-- ---------------------------------------------------------------------------
-- 6. 订单 5：另一顾客（T100004）已完成并评价 —— 让作品评价列表不止一条
-- ---------------------------------------------------------------------------
INSERT INTO orders (order_no, client_request_id, buyer_user_id, status,
                    goods_amount, coupon_discount_amount, shipping_fee, payable_amount,
                    paid_amount, refunded_amount, coupon_id, item_count, buyer_note,
                    receiver_name, receiver_phone, receiver_province, receiver_city,
                    receiver_district, receiver_detail, pay_expire_at, created_at, paid_at, completed_at)
SELECT 'ZCDEMO2611170005', 'seed-demo-0005', @buyer2, 'completed',
       268.00, 0.00, 0.00, 268.00, 268.00, 0.00, NULL, 1, '',
       '李四', NULL, '北京市', '北京市', '东城区', '东城一号',
       NOW() - INTERVAL 20 DAY, NOW() - INTERVAL 20 DAY,
       NOW() - INTERVAL 20 DAY, NOW() - INTERVAL 15 DAY
FROM DUAL
WHERE @buyer2 IS NOT NULL AND @p_1003 IS NOT NULL
  AND NOT EXISTS (SELECT 1 FROM orders WHERE order_no = 'ZCDEMO2611170005');

INSERT INTO shop_orders (shop_order_no, order_id, shop_id, status,
                         goods_amount, discount_amount, shipping_fee, payable_amount,
                         settle_status, shipped_at, completed_at, created_at)
SELECT 'ZCDEMO2611170005-1', o.id, @shop_s3, 'completed',
       268.00, 0.00, 0.00, 268.00, 'pending',
       NOW() - INTERVAL 18 DAY, NOW() - INTERVAL 15 DAY, NOW() - INTERVAL 20 DAY
FROM orders o
WHERE o.order_no = 'ZCDEMO2611170005'
  AND NOT EXISTS (SELECT 1 FROM shop_orders WHERE shop_order_no = 'ZCDEMO2611170005-1');

INSERT INTO order_item (shop_order_id, product_id, product_no_snapshot, title_snapshot,
                        cover_snapshot, shop_name_snapshot, unit_price, quantity, line_amount, product_snapshot)
SELECT so.id, p.id, p.product_no, p.title,
       IFNULL((SELECT pm.object_key FROM product_media pm
                WHERE pm.product_id = p.id AND pm.media_type = 'image'
                ORDER BY FIELD(pm.media_role, 'cover', 'gallery'), pm.sort_no, pm.id LIMIT 1), ''),
       s.name, p.price, 1, p.price,
       JSON_OBJECT('productNo', p.product_no, 'title', p.title, 'shopName', s.name,
                   'sizeNote', p.size_note, 'unitPrice', CAST(p.price AS CHAR))
FROM shop_orders so
JOIN orders o ON o.id = so.order_id
JOIN product p ON p.id = @p_1003
JOIN shop s ON s.id = p.shop_id
WHERE so.shop_order_no = 'ZCDEMO2611170005-1'
  AND NOT EXISTS (SELECT 1 FROM order_item oi WHERE oi.shop_order_id = so.id);

INSERT INTO order_status_log (order_id, shop_order_id, from_status, to_status, actor_type, actor_id, note, created_at)
SELECT o.id, NULL, '', 'unpaid', 'buyer', @buyer2, '买家提交订单', NOW() - INTERVAL 20 DAY
FROM orders o WHERE o.order_no = 'ZCDEMO2611170005'
  AND NOT EXISTS (SELECT 1 FROM order_status_log l WHERE l.order_id = o.id AND l.to_status = 'unpaid');

INSERT INTO order_status_log (order_id, shop_order_id, from_status, to_status, actor_type, actor_id, note, created_at)
SELECT o.id, NULL, 'unpaid', 'paid', 'system', NULL, '支付成功（mock 通道）', NOW() - INTERVAL 20 DAY
FROM orders o WHERE o.order_no = 'ZCDEMO2611170005'
  AND NOT EXISTS (SELECT 1 FROM order_status_log l WHERE l.order_id = o.id AND l.to_status = 'paid');

INSERT INTO order_status_log (order_id, shop_order_id, from_status, to_status, actor_type, actor_id, note, created_at)
SELECT o.id, so.id, 'paid', 'shipped', 'seller', u.id, '已发货', NOW() - INTERVAL 18 DAY
FROM orders o
JOIN shop_orders so ON so.order_id = o.id
JOIN shop_member sm ON sm.shop_id = so.shop_id AND sm.member_role = 'owner'
JOIN user_account u ON u.id = sm.user_id
WHERE o.order_no = 'ZCDEMO2611170005'
  AND NOT EXISTS (SELECT 1 FROM order_status_log l WHERE l.order_id = o.id AND l.to_status = 'shipped');

INSERT INTO order_status_log (order_id, shop_order_id, from_status, to_status, actor_type, actor_id, note, created_at)
SELECT o.id, so.id, 'shipped', 'completed', 'buyer', @buyer2, '买家确认收货', NOW() - INTERVAL 15 DAY
FROM orders o JOIN shop_orders so ON so.order_id = o.id
WHERE o.order_no = 'ZCDEMO2611170005'
  AND NOT EXISTS (SELECT 1 FROM order_status_log l WHERE l.order_id = o.id AND l.to_status = 'completed');

INSERT INTO payment_transaction (order_id, provider, provider_transaction_no, amount, status, request_id, paid_at, raw_response, created_at)
SELECT o.id, 'mock', NULL, 268.00, 'success', 'mock:ZCDEMO2611170005',
       NOW() - INTERVAL 20 DAY, JSON_OBJECT('mock', true, 'channel', 'mock'), NOW() - INTERVAL 20 DAY
FROM orders o WHERE o.order_no = 'ZCDEMO2611170005'
  AND NOT EXISTS (SELECT 1 FROM payment_transaction t WHERE t.request_id = 'mock:ZCDEMO2611170005');

INSERT INTO product_review (order_item_id, product_id, shop_id, user_id, stars, content, is_anonymous, created_at)
SELECT oi.id, oi.product_id, so.shop_id, @buyer2, 4,
       '青花发色沉稳，杯型周正。唯一小遗憾是礼盒略简，自用完全够。',
       1, NOW() - INTERVAL 14 DAY
FROM order_item oi
JOIN shop_orders so ON so.id = oi.shop_order_id
JOIN orders o ON o.id = so.order_id
WHERE o.order_no = 'ZCDEMO2611170005'
  AND NOT EXISTS (SELECT 1 FROM product_review r WHERE r.order_item_id = oi.id);

INSERT INTO review_tag (review_id, tag_name, sort_no)
SELECT r.id, t.name, t.sort_no
FROM product_review r
JOIN order_item oi ON oi.id = r.order_item_id
JOIN shop_orders so ON so.id = oi.shop_order_id
JOIN orders o ON o.id = so.order_id
JOIN (SELECT '器型周正' AS name, 0 AS sort_no
      UNION ALL SELECT '发货快', 1) t
WHERE o.order_no = 'ZCDEMO2611170005'
  AND NOT EXISTS (SELECT 1 FROM review_tag rt WHERE rt.review_id = r.id AND rt.tag_name = t.name);

-- ---------------------------------------------------------------------------
-- 7. 订单 6：已完成 + 售后处理中（顾客申请仅退款 300 元，匠人端可「同意/驳回」）
--    ★ 退款执行尚未接入：售后只到 agreed/rejected，不会产生退款流水，也不会
--      把订单改成 refunding —— 这是当前真实能力边界，种子数据同样遵守。
-- ---------------------------------------------------------------------------
INSERT INTO orders (order_no, client_request_id, buyer_user_id, status,
                    goods_amount, coupon_discount_amount, shipping_fee, payable_amount,
                    paid_amount, refunded_amount, coupon_id, item_count, buyer_note,
                    receiver_name, receiver_phone, receiver_province, receiver_city,
                    receiver_district, receiver_detail, pay_expire_at, created_at, paid_at, completed_at)
SELECT 'ZCDEMO2611170006', 'seed-demo-0006', @buyer, 'completed',
       1560.00, 0.00, 0.00, 1560.00, 1560.00, 0.00, NULL, 1, '',
       '张三', NULL, '江西省', '景德镇市', '珠山区', '新厂路 1 号',
       NOW() - INTERVAL 12 DAY, NOW() - INTERVAL 12 DAY,
       NOW() - INTERVAL 12 DAY, NOW() - INTERVAL 7 DAY
FROM DUAL
WHERE @buyer IS NOT NULL AND @p_dev2 IS NOT NULL
  AND NOT EXISTS (SELECT 1 FROM orders WHERE order_no = 'ZCDEMO2611170006');

INSERT INTO shop_orders (shop_order_no, order_id, shop_id, status,
                         goods_amount, discount_amount, shipping_fee, payable_amount,
                         settle_status, shipped_at, completed_at, created_at)
SELECT 'ZCDEMO2611170006-1', o.id, @shop_dev, 'completed',
       1560.00, 0.00, 0.00, 1560.00, 'pending',
       NOW() - INTERVAL 10 DAY, NOW() - INTERVAL 7 DAY, NOW() - INTERVAL 12 DAY
FROM orders o
WHERE o.order_no = 'ZCDEMO2611170006'
  AND NOT EXISTS (SELECT 1 FROM shop_orders WHERE shop_order_no = 'ZCDEMO2611170006-1');

INSERT INTO order_item (shop_order_id, product_id, product_no_snapshot, title_snapshot,
                        cover_snapshot, shop_name_snapshot, unit_price, quantity, line_amount, product_snapshot)
SELECT so.id, p.id, p.product_no, p.title,
       IFNULL((SELECT pm.object_key FROM product_media pm
                WHERE pm.product_id = p.id AND pm.media_type = 'image'
                ORDER BY FIELD(pm.media_role, 'cover', 'gallery'), pm.sort_no, pm.id LIMIT 1), ''),
       s.name, p.price, 1, p.price,
       JSON_OBJECT('productNo', p.product_no, 'title', p.title, 'shopName', s.name,
                   'sizeNote', p.size_note, 'unitPrice', CAST(p.price AS CHAR))
FROM shop_orders so
JOIN orders o ON o.id = so.order_id
JOIN product p ON p.id = @p_dev2
JOIN shop s ON s.id = p.shop_id
WHERE so.shop_order_no = 'ZCDEMO2611170006-1'
  AND NOT EXISTS (SELECT 1 FROM order_item oi WHERE oi.shop_order_id = so.id);

INSERT INTO order_status_log (order_id, shop_order_id, from_status, to_status, actor_type, actor_id, note, created_at)
SELECT o.id, NULL, '', 'unpaid', 'buyer', @buyer, '买家提交订单', NOW() - INTERVAL 12 DAY
FROM orders o WHERE o.order_no = 'ZCDEMO2611170006'
  AND NOT EXISTS (SELECT 1 FROM order_status_log l WHERE l.order_id = o.id AND l.to_status = 'unpaid');

INSERT INTO order_status_log (order_id, shop_order_id, from_status, to_status, actor_type, actor_id, note, created_at)
SELECT o.id, NULL, 'unpaid', 'paid', 'system', NULL, '支付成功（mock 通道）', NOW() - INTERVAL 12 DAY
FROM orders o WHERE o.order_no = 'ZCDEMO2611170006'
  AND NOT EXISTS (SELECT 1 FROM order_status_log l WHERE l.order_id = o.id AND l.to_status = 'paid');

INSERT INTO order_status_log (order_id, shop_order_id, from_status, to_status, actor_type, actor_id, note, created_at)
SELECT o.id, so.id, 'paid', 'shipped', 'seller', @artisan, '已发货', NOW() - INTERVAL 10 DAY
FROM orders o JOIN shop_orders so ON so.order_id = o.id
WHERE o.order_no = 'ZCDEMO2611170006'
  AND NOT EXISTS (SELECT 1 FROM order_status_log l WHERE l.order_id = o.id AND l.to_status = 'shipped');

INSERT INTO order_status_log (order_id, shop_order_id, from_status, to_status, actor_type, actor_id, note, created_at)
SELECT o.id, so.id, 'shipped', 'completed', 'buyer', @buyer, '买家确认收货', NOW() - INTERVAL 7 DAY
FROM orders o JOIN shop_orders so ON so.order_id = o.id
WHERE o.order_no = 'ZCDEMO2611170006'
  AND NOT EXISTS (SELECT 1 FROM order_status_log l WHERE l.order_id = o.id AND l.to_status = 'completed');

INSERT INTO payment_transaction (order_id, provider, provider_transaction_no, amount, status, request_id, paid_at, raw_response, created_at)
SELECT o.id, 'mock', NULL, 1560.00, 'success', 'mock:ZCDEMO2611170006',
       NOW() - INTERVAL 12 DAY, JSON_OBJECT('mock', true, 'channel', 'mock'), NOW() - INTERVAL 12 DAY
FROM orders o WHERE o.order_no = 'ZCDEMO2611170006'
  AND NOT EXISTS (SELECT 1 FROM payment_transaction t WHERE t.request_id = 'mock:ZCDEMO2611170006');

INSERT INTO aftersale_request (aftersale_no, order_id, shop_order_id, applicant_user_id, type,
                               reason_code, description, requested_amount, approved_amount, status, created_at)
SELECT 'ZC-AS-SEED-0001', o.id, so.id, @buyer, 'refundOnly',
       'quality', '壶盖内侧有一处细小磕碰，希望部分退款自行修补。',
       300.00, NULL, 'pending', NOW() - INTERVAL 3 DAY
FROM orders o JOIN shop_orders so ON so.order_id = o.id
WHERE o.order_no = 'ZCDEMO2611170006'
  AND NOT EXISTS (SELECT 1 FROM aftersale_request ar WHERE ar.aftersale_no = 'ZC-AS-SEED-0001');

INSERT INTO aftersale_item (aftersale_id, order_item_id, quantity, requested_amount)
SELECT ar.id, oi.id, 1, 300.00
FROM aftersale_request ar
JOIN orders o ON o.id = ar.order_id
JOIN order_item oi ON oi.shop_order_id = ar.shop_order_id
WHERE ar.aftersale_no = 'ZC-AS-SEED-0001'
  AND NOT EXISTS (SELECT 1 FROM aftersale_item ai WHERE ai.aftersale_id = ar.id);

INSERT INTO aftersale_status_log (aftersale_id, actor_user_id, from_status, to_status, note, created_at)
SELECT ar.id, @buyer, '', 'pending', '买家提交售后申请', NOW() - INTERVAL 3 DAY
FROM aftersale_request ar
WHERE ar.aftersale_no = 'ZC-AS-SEED-0001'
  AND NOT EXISTS (SELECT 1 FROM aftersale_status_log l WHERE l.aftersale_id = ar.id AND l.to_status = 'pending');

-- ---------------------------------------------------------------------------
-- 8. 订单 7：已取消（顾客主动取消，库存已回补的形态）
-- ---------------------------------------------------------------------------
INSERT INTO orders (order_no, client_request_id, buyer_user_id, status,
                    goods_amount, coupon_discount_amount, shipping_fee, payable_amount,
                    paid_amount, refunded_amount, coupon_id, item_count, buyer_note,
                    receiver_name, receiver_phone, receiver_province, receiver_city,
                    receiver_district, receiver_detail, pay_expire_at, created_at, cancelled_at)
SELECT 'ZCDEMO2611170007', 'seed-demo-0007', @buyer, 'cancelled',
       2180.00, 0.00, 0.00, 2180.00, 0.00, 0.00, NULL, 1, '',
       '张三', NULL, '江西省', '景德镇市', '珠山区', '新厂路 1 号',
       NOW() - INTERVAL 9 DAY, NOW() - INTERVAL 9 DAY, NOW() - INTERVAL 9 DAY
FROM DUAL
WHERE @buyer IS NOT NULL AND @p_1009 IS NOT NULL
  AND NOT EXISTS (SELECT 1 FROM orders WHERE order_no = 'ZCDEMO2611170007');

INSERT INTO shop_orders (shop_order_no, order_id, shop_id, status,
                         goods_amount, discount_amount, shipping_fee, payable_amount,
                         settle_status, created_at)
SELECT 'ZCDEMO2611170007-1', o.id, @shop_s9, 'cancelled',
       2180.00, 0.00, 0.00, 2180.00, 'pending', NOW() - INTERVAL 9 DAY
FROM orders o
WHERE o.order_no = 'ZCDEMO2611170007'
  AND NOT EXISTS (SELECT 1 FROM shop_orders WHERE shop_order_no = 'ZCDEMO2611170007-1');

INSERT INTO order_item (shop_order_id, product_id, product_no_snapshot, title_snapshot,
                        cover_snapshot, shop_name_snapshot, unit_price, quantity, line_amount, product_snapshot)
SELECT so.id, p.id, p.product_no, p.title,
       IFNULL((SELECT pm.object_key FROM product_media pm
                WHERE pm.product_id = p.id AND pm.media_type = 'image'
                ORDER BY FIELD(pm.media_role, 'cover', 'gallery'), pm.sort_no, pm.id LIMIT 1), ''),
       s.name, p.price, 1, p.price,
       JSON_OBJECT('productNo', p.product_no, 'title', p.title, 'shopName', s.name,
                   'sizeNote', p.size_note, 'unitPrice', CAST(p.price AS CHAR))
FROM shop_orders so
JOIN orders o ON o.id = so.order_id
JOIN product p ON p.id = @p_1009
JOIN shop s ON s.id = p.shop_id
WHERE so.shop_order_no = 'ZCDEMO2611170007-1'
  AND NOT EXISTS (SELECT 1 FROM order_item oi WHERE oi.shop_order_id = so.id);

INSERT INTO order_status_log (order_id, shop_order_id, from_status, to_status, actor_type, actor_id, note, created_at)
SELECT o.id, NULL, '', 'unpaid', 'buyer', @buyer, '买家提交订单', NOW() - INTERVAL 9 DAY
FROM orders o WHERE o.order_no = 'ZCDEMO2611170007'
  AND NOT EXISTS (SELECT 1 FROM order_status_log l WHERE l.order_id = o.id AND l.to_status = 'unpaid');

INSERT INTO order_status_log (order_id, shop_order_id, from_status, to_status, actor_type, actor_id, note, created_at)
SELECT o.id, NULL, 'unpaid', 'cancelled', 'buyer', @buyer, '买家取消订单', NOW() - INTERVAL 9 DAY
FROM orders o WHERE o.order_no = 'ZCDEMO2611170007'
  AND NOT EXISTS (SELECT 1 FROM order_status_log l WHERE l.order_id = o.id AND l.to_status = 'cancelled');

-- ---------------------------------------------------------------------------
-- 9. 收藏 / 足迹（顾客「我的收藏」「浏览足迹」页面的真实数据）
-- ---------------------------------------------------------------------------
INSERT INTO user_favorite (user_id, target_type, target_id, created_at)
SELECT @buyer, 'product', p.id, NOW() - INTERVAL 2 DAY
FROM product p
WHERE p.product_no IN ('P1004', 'P1010', 'P1019') AND @buyer IS NOT NULL
  AND NOT EXISTS (SELECT 1 FROM user_favorite f
                   WHERE f.user_id = @buyer AND f.target_type = 'product' AND f.target_id = p.id);

INSERT INTO user_browse_history (user_id, product_id, viewed_at)
SELECT @buyer, p.id, NOW() - INTERVAL 2 DAY
FROM product p
WHERE p.product_no IN ('P1001', 'P1004', 'P1010') AND @buyer IS NOT NULL
  AND NOT EXISTS (SELECT 1 FROM user_browse_history h
                   WHERE h.user_id = @buyer AND h.product_id = p.id);

-- ---------------------------------------------------------------------------
-- 10. 客服会话（顾客 T100001 ↔ 店铺 S-DEV-01），消息中心 / 店铺留言的真实内容
-- ---------------------------------------------------------------------------
INSERT INTO conversation (conversation_type, shop_id, order_id, title, created_at, updated_at)
SELECT 'consult', @shop_dev, o.id, '关于天青盖碗的釉色', NOW() - INTERVAL 6 DAY, NOW() - INTERVAL 5 DAY
FROM orders o
WHERE o.order_no = 'ZCDEMO2611170003' AND @buyer IS NOT NULL AND @shop_dev IS NOT NULL
  AND NOT EXISTS (SELECT 1 FROM conversation c
                   WHERE c.conversation_type = 'consult' AND c.shop_id = @shop_dev AND c.order_id = o.id);

INSERT INTO conversation_member (conversation_id, user_id, member_role, last_read_at)
SELECT c.id, @buyer, 'buyer', NOW() - INTERVAL 5 DAY
FROM conversation c
WHERE c.conversation_type = 'consult' AND c.shop_id = @shop_dev
  AND c.order_id = (SELECT id FROM orders WHERE order_no = 'ZCDEMO2611170003')
  AND NOT EXISTS (SELECT 1 FROM conversation_member m WHERE m.conversation_id = c.id AND m.user_id = @buyer);

INSERT INTO conversation_member (conversation_id, user_id, member_role, last_read_at)
SELECT c.id, @artisan, 'seller', NULL
FROM conversation c
WHERE c.conversation_type = 'consult' AND c.shop_id = @shop_dev
  AND c.order_id = (SELECT id FROM orders WHERE order_no = 'ZCDEMO2611170003')
  AND NOT EXISTS (SELECT 1 FROM conversation_member m WHERE m.conversation_id = c.id AND m.user_id = @artisan);

INSERT INTO message (conversation_id, sender_user_id, message_type, content, created_at)
SELECT c.id, @buyer, 'text', '您好，这两件能一起寄吗？想赶在周末送人。', NOW() - INTERVAL 6 DAY
FROM conversation c
WHERE c.conversation_type = 'consult' AND c.shop_id = @shop_dev
  AND c.order_id = (SELECT id FROM orders WHERE order_no = 'ZCDEMO2611170003')
  AND NOT EXISTS (SELECT 1 FROM message m WHERE m.conversation_id = c.id
                   AND m.content = '您好，这两件能一起寄吗？想赶在周末送人。');

INSERT INTO message (conversation_id, sender_user_id, message_type, content, created_at)
SELECT c.id, @artisan, 'text', '可以，已按同一单打包，顺丰发出后会把单号发您。', NOW() - INTERVAL 5 DAY
FROM conversation c
WHERE c.conversation_type = 'consult' AND c.shop_id = @shop_dev
  AND c.order_id = (SELECT id FROM orders WHERE order_no = 'ZCDEMO2611170003')
  AND NOT EXISTS (SELECT 1 FROM message m WHERE m.conversation_id = c.id
                   AND m.content = '可以，已按同一单打包，顺丰发出后会把单号发您。');

-- ---------------------------------------------------------------------------
-- 11. 券模板口径校正：claimed_count / used_count 与真实领取、核销行数对齐
--     （原始值 36 / 248 是历史假数据，库里没有任何 user_coupon 行支撑；
--      以 MySQL 为唯一事实来源，就把计数改成真实行数。幂等：每次都是重算。）
-- ---------------------------------------------------------------------------
UPDATE coupon_template t
SET t.claimed_count = (SELECT COUNT(*) FROM user_coupon uc WHERE uc.coupon_template_id = t.id),
    t.used_count    = (SELECT COUNT(*) FROM user_coupon uc
                        WHERE uc.coupon_template_id = t.id AND uc.status = 'used');

SET FOREIGN_KEY_CHECKS = 1;

