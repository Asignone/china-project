<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'

import { fetchDashboardStats } from '@/api/modules/admin-dashboard'
import { describeApiError } from '@/composables/usePagedList'
import { useAuthStore } from '@/stores/auth'
import type { DashboardStats } from '@/types/dashboard-admin'
import { formatMoney } from '@/utils/format'
import { accountRoleLabel } from '@/utils/labels'

/**
 * 工作台。
 *
 * 数据：`GET /api/v1/admin/dashboard` —— **一条**聚合查询拿首屏全部计数，
 * 数字全部来自 MySQL（user_account / shop / product / orders / aftersale_request /
 * dispute_case / shop_application / shop_qualification_document / order_risk_flag）。
 *
 * 不做的事：
 * - 不画趋势/增长率：库里没有历史快照，反推即编造；
 * - 不把"今日实付"当"营收"：退款不回冲，口径写在指标提示里；
 * - 不在前端拼数字：每个格子都有对应后端字段。
 */
const auth = useAuthStore()
const router = useRouter()

const stats = ref<DashboardStats | null>(null)
const loading = ref(true)
const error = ref<string | null>(null)

const roleText = computed(() =>
  auth.account?.roles?.length
    ? auth.account.roles.map((role) => accountRoleLabel(role)).join(' / ')
    : '—',
)

interface Metric {
  label: string
  value: string | number
  hint?: string
  warn?: boolean
  path?: string
}

/** 待办：每项都能点进去处理，避免"看得到数字却找不到入口"。 */
const todoMetrics = computed<Metric[]>(() => {
  const todo = stats.value?.todo
  return [
    {
      label: '待审入驻申请',
      value: todo?.applicationsPending ?? 0,
      hint: 'shop_application.status = pending',
      path: '/shop-applications',
      warn: (todo?.applicationsPending ?? 0) > 0,
    },
    {
      label: '待审资质材料',
      value: todo?.qualificationsPending ?? 0,
      hint: 'shop_qualification_document.review_status = pending',
      path: '/shops',
      warn: (todo?.qualificationsPending ?? 0) > 0,
    },
    {
      label: '待审作品',
      value: todo?.productsPending ?? 0,
      hint: 'product.status = pending',
      path: '/products/audit',
      warn: (todo?.productsPending ?? 0) > 0,
    },
    {
      label: '待处理售后',
      value: todo?.aftersalesOpen ?? 0,
      hint: 'pending / agreed / inspecting / refunding',
      path: '/aftersales',
      warn: (todo?.aftersalesOpen ?? 0) > 0,
    },
    {
      label: '仲裁中争议',
      value: todo?.disputesOpen ?? 0,
      hint: 'dispute_case.status = reviewing',
      path: '/disputes',
      warn: (todo?.disputesOpen ?? 0) > 0,
    },
    {
      label: '超时未付订单',
      value: todo?.ordersOverdue ?? 0,
      hint: 'unpaid 且已过 pay_expire_at',
      path: '/orders',
      warn: (todo?.ordersOverdue ?? 0) > 0,
    },
    {
      label: '未解除风控',
      value: todo?.riskFlagsOpen ?? 0,
      hint: 'order_risk_flag.cleared_at IS NULL',
      path: '/orders',
      warn: (todo?.riskFlagsOpen ?? 0) > 0,
    },
  ]
})

const businessMetrics = computed<Metric[]>(() => {
  const data = stats.value
  return [
    {
      label: '账号总数',
      value: data?.accounts.total ?? 0,
      hint: `启用 ${data?.accounts.active ?? 0} · 今日新增 ${data?.accounts.today ?? 0}`,
      path: '/accounts',
    },
    {
      label: '匠人',
      value: data?.accounts.artisans ?? 0,
      hint: 'user_role.role_code = artisan',
      path: '/accounts',
    },
    {
      label: '店铺',
      value: data?.shops.total ?? 0,
      hint: `正常营业 ${data?.shops.active ?? 0}`,
      path: '/shops',
    },
    {
      label: '在售作品',
      value: data?.trade.productsOnSale ?? 0,
      hint: 'product.status = on_sale',
      path: '/products/audit',
    },
  ]
})

const tradeMetrics = computed<Metric[]>(() => {
  const trade = stats.value?.trade
  return [
    { label: '待发货订单', value: trade?.ordersPaid ?? 0, path: '/orders' },
    { label: '待收货订单', value: trade?.ordersShipped ?? 0, path: '/orders' },
    { label: '今日新建订单', value: trade?.ordersToday ?? 0, hint: '自然日 00:00 起算' },
    {
      label: '今日实付',
      value: formatMoney(trade?.paidToday),
      hint: '按 paid_at 当日实付合计，退款不回冲',
    },
  ]
})

const entries = [
  { title: '订单管理', desc: '全平台订单、状态流水、异常监控', path: '/orders' },
  { title: '售后管理', desc: '跨店铺售后单，非退款边处理', path: '/aftersales' },
  { title: '争议仲裁', desc: '争议单与处理意见留痕', path: '/disputes' },
  { title: '广告投放', desc: '轮播/广告计划与关键词竞价', path: '/ops/ads' },
  { title: '商品类目', desc: '场景 / 工艺 / 产区 / 器形字典', path: '/ops/categories' },
  { title: '优惠券', desc: '平台券模板与上下架', path: '/ops/coupons' },
  { title: '财务结算', desc: '交易 / 结算 / 流水（只读）', path: '/finance' },
  { title: '审计日志', desc: '后台写操作全量留痕', path: '/audit-logs' },
]

async function load(): Promise<void> {
  loading.value = true
  error.value = null
  try {
    stats.value = await fetchDashboardStats()
  } catch (cause) {
    stats.value = null
    error.value = describeApiError(cause)
  } finally {
    loading.value = false
  }
}

function go(path?: string): void {
  if (path) {
    void router.push(path)
  }
}

onMounted(load)
</script>

<template>
  <div class="dashboard">
    <el-card shadow="never">
      <div class="dashboard__hero">
        <div>
          <h2 class="dashboard__title">工作台</h2>
          <p class="dashboard__sub">
            {{ auth.displayName }} · {{ roleText }}
            <span class="dashboard__muted">（管理员身份与 step-up 状态见右上角）</span>
          </p>
        </div>
        <el-button :loading="loading" @click="load">刷新数据</el-button>
      </div>
    </el-card>

    <el-alert
      v-if="error"
      type="error"
      :closable="false"
      show-icon
      title="工作台数据加载失败"
      :description="error"
    />

    <el-card v-if="!error" shadow="never">
      <template #header>
        <div class="dashboard__card-head">
          <span>待办事项</span>
          <span class="dashboard__muted">点数字进入对应页面处理</span>
        </div>
      </template>
      <el-skeleton v-if="loading && !stats" :rows="2" animated />
      <div v-else class="dashboard__grid">
        <div
          v-for="metric in todoMetrics"
          :key="metric.label"
          class="dashboard__cell"
          :class="{ 'dashboard__cell--warn': metric.warn, 'dashboard__cell--link': metric.path }"
          @click="go(metric.path)"
        >
          <span class="dashboard__cell-label">{{ metric.label }}</span>
          <span class="dashboard__cell-value">{{ metric.value }}</span>
          <span class="dashboard__cell-hint">{{ metric.hint }}</span>
        </div>
      </div>
    </el-card>

    <div v-if="!error" class="dashboard__row">
      <el-card shadow="never">
        <template #header><span>用户与商家</span></template>
        <div class="dashboard__grid dashboard__grid--narrow">
          <div
            v-for="metric in businessMetrics"
            :key="metric.label"
            class="dashboard__cell dashboard__cell--link"
            @click="go(metric.path)"
          >
            <span class="dashboard__cell-label">{{ metric.label }}</span>
            <span class="dashboard__cell-value">{{ metric.value }}</span>
            <span class="dashboard__cell-hint">{{ metric.hint }}</span>
          </div>
        </div>
      </el-card>

      <el-card shadow="never">
        <template #header><span>交易</span></template>
        <div class="dashboard__grid dashboard__grid--narrow">
          <div
            v-for="metric in tradeMetrics"
            :key="metric.label"
            class="dashboard__cell"
            :class="{ 'dashboard__cell--link': metric.path }"
            @click="go(metric.path)"
          >
            <span class="dashboard__cell-label">{{ metric.label }}</span>
            <span class="dashboard__cell-value">{{ metric.value }}</span>
            <span class="dashboard__cell-hint">{{ metric.hint }}</span>
          </div>
        </div>
      </el-card>
    </div>

    <el-card shadow="never">
      <template #header><span>快捷入口</span></template>
      <div class="dashboard__entries">
        <div
          v-for="entry in entries"
          :key="entry.path"
          class="dashboard__entry"
          @click="go(entry.path)"
        >
          <span class="dashboard__entry-title">{{ entry.title }}</span>
          <span class="dashboard__entry-desc">{{ entry.desc }}</span>
        </div>
      </div>
    </el-card>
  </div>
</template>

<style scoped>
.dashboard {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.dashboard__hero {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
}

.dashboard__title {
  margin: 0 0 4px;
  font-size: 20px;
}

.dashboard__sub {
  margin: 0;
  font-size: 13px;
  color: var(--el-text-color-regular);
}

.dashboard__muted {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.dashboard__card-head {
  display: flex;
  align-items: baseline;
  gap: 8px;
}

.dashboard__grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(160px, 1fr));
  gap: 12px;
}

.dashboard__grid--narrow {
  grid-template-columns: repeat(auto-fit, minmax(140px, 1fr));
}

.dashboard__cell {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 12px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
  transition: border-color 0.2s ease;
}

.dashboard__cell--link {
  cursor: pointer;
}

.dashboard__cell--link:hover {
  border-color: var(--el-color-primary);
}

.dashboard__cell--warn {
  border-color: var(--el-color-danger-light-5);
  background: var(--el-color-danger-light-9);
}

.dashboard__cell-label {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.dashboard__cell-value {
  font-size: 22px;
  font-weight: 600;
}

.dashboard__cell-hint {
  font-size: 11px;
  color: var(--el-text-color-placeholder);
}

.dashboard__row {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(360px, 1fr));
  gap: 16px;
}

.dashboard__entries {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(180px, 1fr));
  gap: 12px;
}

.dashboard__entry {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 12px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
  cursor: pointer;
}

.dashboard__entry:hover {
  border-color: var(--el-color-primary);
}

.dashboard__entry-title {
  font-weight: 600;
}

.dashboard__entry-desc {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
</style>
