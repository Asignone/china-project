<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'

import { fetchAdminOrderStats, fetchAdminOrders } from '@/api/modules/admin-order'
import DataTable from '@/components/DataTable.vue'
import { usePagedList } from '@/composables/usePagedList'
import type { AdminOrderListItem, AdminOrderQuery, AdminOrderStats } from '@/types/order-admin'
import type { DataTableColumn } from '@/types/table'
import { formatMoney, formatServerDateTime, formatText } from '@/utils/format'
import { orderStatusLabel, orderStatusTagType } from '@/utils/labels'

/**
 * 订单管理 · 列表。
 *
 * 数据：`GET /api/v1/admin/orders` + `GET /admin/orders/stats`（均为真实库）。
 *
 * 边界（与后端一致，页面不越界）：
 * - **不改订单状态**：状态由下单/支付/发货/确认收货驱动，后台只看；
 * - **不改金额**：没有改价、改运费、退款入口；
 * - 后台可写只有"风控打标 / 备注"，在详情页操作，且会进审计日志。
 */
const router = useRouter()

const statusOptions = [
  { value: '', label: '全部状态' },
  { value: 'unpaid', label: '待付款' },
  { value: 'paid', label: '待发货' },
  { value: 'shipped', label: '待收货' },
  { value: 'completed', label: '已完成' },
  { value: 'refunding', label: '退款中' },
  { value: 'cancelled', label: '已取消' },
  { value: 'closed', label: '已关闭' },
]

const columns: DataTableColumn[] = [
  { prop: 'orderNo', label: '订单号', width: 190 },
  { prop: 'statusText', label: '状态', width: 100, slot: true },
  { prop: 'buyerNickname', label: '买家', minWidth: 130, slot: true },
  { prop: 'shopNames', label: '店铺', minWidth: 160 },
  { prop: 'payableAmount', label: '应付', width: 110, align: 'right', slot: true },
  { prop: 'paidAmount', label: '实付', width: 110, align: 'right', slot: true },
  { prop: 'alerts', label: '风险 / 售后', width: 130, slot: true },
  { prop: 'createdAt', label: '下单时间', width: 150, slot: true },
  { prop: 'actions', label: '操作', width: 90, slot: true },
]

const statusFilter = ref('')
const keywordInput = ref('')
const dateRange = ref<[string, string] | null>(null)
const riskOnly = ref(false)

const stats = ref<AdminOrderStats | null>(null)
const statsError = ref<string | null>(null)

const emptyText = computed(() =>
  statusFilter.value || keywordInput.value.trim() || dateRange.value || riskOnly.value
    ? '没有符合条件的订单'
    : '暂无订单数据（尚未产生真实订单）',
)

const { rows, total, page, pageSize, loading, error, load, search, setPage, setPageSize } =
  usePagedList<AdminOrderListItem, AdminOrderQuery>({
    fetcher: fetchAdminOrders,
    buildQuery: (currentPage, currentPageSize) => {
      const query: AdminOrderQuery = { page: currentPage, page_size: currentPageSize }
      if (statusFilter.value) {
        query.status = statusFilter.value
      }
      const keyword = keywordInput.value.trim()
      if (keyword) {
        query.keyword = keyword
      }
      if (dateRange.value) {
        query.from = dateRange.value[0]
        query.to = dateRange.value[1]
      }
      if (riskOnly.value) {
        query.risk_only = true
      }
      return query
    },
  })

/** 概览失败只影响自己那一块，不把列表判为失败。 */
async function loadStats(): Promise<void> {
  statsError.value = null
  try {
    stats.value = await fetchAdminOrderStats()
  } catch (cause) {
    stats.value = null
    statsError.value = cause instanceof Error ? cause.message : '订单概览加载失败'
  }
}

function handleReset(): void {
  statusFilter.value = ''
  keywordInput.value = ''
  dateRange.value = null
  riskOnly.value = false
  search()
}

function openDetail(row: AdminOrderListItem): void {
  void router.push({ name: 'order-detail', params: { no: row.orderNo } })
}

function statusCount(status: string): number {
  return stats.value?.byStatus?.[status] ?? 0
}

onMounted(loadStats)
</script>

<template>
  <div class="order-list">
    <el-card shadow="never">
      <template #header>
        <div class="order-list__header">
          <span>订单概览</span>
          <span class="order-list__hint">
            来自 <code>GET /api/v1/admin/orders/stats</code>；"今日实付"按自然日统计，退款不回冲。
          </span>
        </div>
      </template>

      <el-alert
        v-if="statsError"
        type="warning"
        :closable="false"
        show-icon
        :title="`订单概览加载失败：${statsError}`"
      />
      <div v-else class="order-list__metrics">
        <div class="order-list__metric">
          <span class="order-list__metric-label">待付款</span>
          <span class="order-list__metric-value">{{ statusCount('unpaid') }}</span>
        </div>
        <div class="order-list__metric">
          <span class="order-list__metric-label">待发货</span>
          <span class="order-list__metric-value">{{ statusCount('paid') }}</span>
        </div>
        <div class="order-list__metric">
          <span class="order-list__metric-label">待收货</span>
          <span class="order-list__metric-value">{{ statusCount('shipped') }}</span>
        </div>
        <div class="order-list__metric">
          <span class="order-list__metric-label">今日新建</span>
          <span class="order-list__metric-value">{{ stats?.todayCreated ?? 0 }}</span>
        </div>
        <div class="order-list__metric">
          <span class="order-list__metric-label">今日实付</span>
          <span class="order-list__metric-value">{{ formatMoney(stats?.todayPaidAmount) }}</span>
        </div>
        <div class="order-list__metric order-list__metric--warn">
          <span class="order-list__metric-label">超时未付</span>
          <span class="order-list__metric-value">{{ stats?.overdueUnpaid ?? 0 }}</span>
        </div>
        <div class="order-list__metric order-list__metric--warn">
          <span class="order-list__metric-label">未解除风控</span>
          <span class="order-list__metric-value">{{ stats?.openFlags ?? 0 }}</span>
        </div>
        <div class="order-list__metric">
          <span class="order-list__metric-label">售后在跑</span>
          <span class="order-list__metric-value">{{ stats?.openAftersale ?? 0 }}</span>
        </div>
      </div>
    </el-card>

    <el-card shadow="never">
      <template #header>
        <div class="order-list__header">
          <span>订单列表</span>
          <span class="order-list__hint">
            后台不提供改状态、改金额、退款入口；风控打标与备注在详情页，操作会写入审计日志。
          </span>
        </div>
      </template>

      <el-form :inline="true" class="order-list__filters" @submit.prevent="search">
        <el-form-item label="状态">
          <el-select v-model="statusFilter" class="order-list__select" placeholder="全部状态">
            <el-option
              v-for="option in statusOptions"
              :key="option.value"
              :label="option.label"
              :value="option.value"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="关键词">
          <el-input
            v-model="keywordInput"
            class="order-list__input"
            placeholder="订单号 / 买家编号 / 昵称"
            clearable
            @keyup.enter="search"
          />
        </el-form-item>
        <el-form-item label="下单日期">
          <el-date-picker
            v-model="dateRange"
            type="daterange"
            value-format="YYYY-MM-DD"
            start-placeholder="开始"
            end-placeholder="结束"
            class="order-list__date"
          />
        </el-form-item>
        <el-form-item>
          <el-checkbox v-model="riskOnly">只看有风控标记</el-checkbox>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :loading="loading" @click="search">查询</el-button>
          <el-button @click="handleReset">重置</el-button>
        </el-form-item>
      </el-form>

      <DataTable
        :columns="columns"
        :rows="rows"
        :loading="loading"
        :error="error"
        :total="total"
        :page="page"
        :page-size="pageSize"
        :empty-text="emptyText"
        row-key="orderNo"
        error-title="订单列表加载失败"
        @update:page="setPage"
        @update:page-size="setPageSize"
        @retry="load"
      >
        <template #cell-statusText="{ row }">
          <el-tag :type="orderStatusTagType(row.status)" size="small" effect="light">
            {{ formatText(row.statusText || orderStatusLabel(row.status)) }}
          </el-tag>
        </template>

        <template #cell-buyerNickname="{ row }">
          <div class="order-list__buyer">
            <span>{{ formatText(row.buyerNickname) }}</span>
            <span class="order-list__sub">{{ row.buyerUserNo }}</span>
          </div>
        </template>

        <template #cell-payableAmount="{ row }">{{ formatMoney(row.payableAmount) }}</template>
        <template #cell-paidAmount="{ row }">{{ formatMoney(row.paidAmount) }}</template>

        <template #cell-alerts="{ row }">
          <div class="order-list__alerts">
            <el-tag v-if="row.overdue" type="danger" size="small" effect="plain">超时未付</el-tag>
            <el-tag v-if="row.openFlagCount > 0" type="warning" size="small" effect="plain">
              风控 {{ row.openFlagCount }}
            </el-tag>
            <el-tag v-if="row.openAftersaleCount > 0" type="primary" size="small" effect="plain">
              售后 {{ row.openAftersaleCount }}
            </el-tag>
            <span v-if="!row.overdue && row.openFlagCount === 0 && row.openAftersaleCount === 0">
              —
            </span>
          </div>
        </template>

        <template #cell-createdAt="{ row }">{{ formatServerDateTime(row.createdAt) }}</template>

        <template #cell-actions="{ row }">
          <el-button link type="primary" @click="openDetail(row)">详情</el-button>
        </template>
      </DataTable>
    </el-card>
  </div>
</template>

<style scoped>
.order-list {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.order-list__header {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.order-list__hint {
  font-size: 12px;
  font-weight: normal;
  color: var(--el-text-color-secondary);
}

.order-list__metrics {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(120px, 1fr));
  gap: 12px;
}

.order-list__metric {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 12px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
}

.order-list__metric--warn .order-list__metric-value {
  color: var(--el-color-danger);
}

.order-list__metric-label {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.order-list__metric-value {
  font-size: 20px;
  font-weight: 600;
}

.order-list__filters {
  margin-bottom: 4px;
}

.order-list__select {
  width: 130px;
}

.order-list__input {
  width: 220px;
}

.order-list__date {
  width: 260px;
}

.order-list__buyer {
  display: flex;
  flex-direction: column;
}

.order-list__sub {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.order-list__alerts {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
}
</style>
