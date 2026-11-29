<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'

import {
  decideAdminAftersale,
  fetchAdminAftersaleDetail,
  fetchAdminAftersales,
  fetchAdminAftersaleStats,
} from '@/api/modules/admin-service-desk'
import DataTable from '@/components/DataTable.vue'
import { describeApiError, usePagedList } from '@/composables/usePagedList'
import { useWriteAction } from '@/composables/useWriteAction'
import type {
  AdminAftersaleListItem,
  AdminAftersaleQuery,
  AftersaleDetail,
} from '@/types/service-desk'
import type { DataTableColumn } from '@/types/table'
import { formatMoney, formatServerDateTime, formatText } from '@/utils/format'
import { aftersaleStatusLabel, aftersaleStatusTagType, aftersaleTypeLabel } from '@/utils/labels'

/**
 * 售后管理。
 *
 * 列表：`GET /api/v1/admin/aftersales`（跨店铺、可筛选、分页）——真实库，不是 localStorage。
 * 详情/处理：`GET /admin/aftersales/{no}` + `POST /admin/aftersales/{no}/status`，
 * 后端直接委托 `AftersaleService`，因此**与商家侧同一套状态机**：
 * 只开放 `pending→agreed|rejected`、`agreed→rejected` 三条非退款边。
 *
 * 退款（`refunding` / `done`）刻意不提供按钮：退款执行需支付接入 + 双人复核，
 * 后端会 409 并给出原因；页面直接写明"待退款能力"，不给点了会失败的入口。
 */
const typeOptions = [
  { value: '', label: '全部类型' },
  { value: 'refundOnly', label: '仅退款' },
  { value: 'returnRefund', label: '退货退款' },
  { value: 'exchange', label: '换货' },
]

const statusOptions = [
  { value: '', label: '全部状态' },
  { value: 'pending', label: '待商家处理' },
  { value: 'agreed', label: '商家已同意' },
  { value: 'rejected', label: '商家已驳回' },
  { value: 'refunding', label: '退款中' },
  { value: 'done', label: '售后完成' },
  { value: 'closed', label: '已关闭' },
]

const columns: DataTableColumn[] = [
  { prop: 'no', label: '售后单号', width: 180 },
  { prop: 'orderNo', label: '订单号', width: 180 },
  { prop: 'shopName', label: '店铺', minWidth: 130 },
  { prop: 'typeText', label: '类型', width: 100, slot: true },
  { prop: 'statusText', label: '状态', width: 130, slot: true },
  { prop: 'requestedAmount', label: '申请金额', width: 110, align: 'right', slot: true },
  { prop: 'approvedAmount', label: '核定金额', width: 110, align: 'right', slot: true },
  { prop: 'agingHours', label: '已挂时长', width: 100, slot: true },
  { prop: 'createdAt', label: '申请时间', width: 150, slot: true },
  { prop: 'actions', label: '操作', width: 110, slot: true },
]

const typeFilter = ref('')
const statusFilter = ref('')
const keywordInput = ref('')

const stats = ref<Record<string, number> | null>(null)
const statsError = ref<string | null>(null)

const emptyText = computed(() =>
  typeFilter.value || statusFilter.value || keywordInput.value.trim()
    ? '没有符合条件的售后单'
    : '暂无售后单',
)

const { rows, total, page, pageSize, loading, error, load, search, setPage, setPageSize } =
  usePagedList<AdminAftersaleListItem, AdminAftersaleQuery>({
    fetcher: fetchAdminAftersales,
    buildQuery: (currentPage, currentPageSize) => {
      const query: AdminAftersaleQuery = { page: currentPage, page_size: currentPageSize }
      if (statusFilter.value) {
        query.status = statusFilter.value
      }
      if (typeFilter.value) {
        query.type = typeFilter.value
      }
      const keyword = keywordInput.value.trim()
      if (keyword) {
        query.keyword = keyword
      }
      return query
    },
  })

/* ---------------- 详情与处理 ---------------- */

const drawerVisible = ref(false)
const detail = ref<AftersaleDetail | null>(null)
const detailLoading = ref(false)
const detailError = ref<string | null>(null)
const decideNote = ref('')
const approvedAmountInput = ref<number | null>(null)

const { submitting, error: writeError, run } = useWriteAction()

/** 可处理的源状态：pending 与 agreed（与后端白名单一致）。 */
const canDecide = computed(
  () => detail.value?.status === 'pending' || detail.value?.status === 'agreed',
)

async function openDetail(row: AdminAftersaleListItem): Promise<void> {
  drawerVisible.value = true
  detail.value = null
  detailError.value = null
  detailLoading.value = true
  decideNote.value = ''
  approvedAmountInput.value = null
  try {
    detail.value = await fetchAdminAftersaleDetail(row.no)
  } catch (cause) {
    detailError.value = describeApiError(cause)
  } finally {
    detailLoading.value = false
  }
}

async function decide(to: 'agreed' | 'rejected'): Promise<void> {
  if (!detail.value) {
    return
  }
  const payload: { to: 'agreed' | 'rejected'; note?: string; approved_amount?: number } = { to }
  if (decideNote.value.trim()) {
    payload.note = decideNote.value.trim()
  }
  if (to === 'agreed' && approvedAmountInput.value !== null) {
    payload.approved_amount = approvedAmountInput.value
  }
  const ok = await run(() => decideAdminAftersale(detail.value!.no, payload), {
    title: to === 'agreed' ? '同意售后' : '驳回售后',
    confirm:
      to === 'agreed'
        ? '同意后进入"待寄回"环节。本操作只核定金额，不会产生任何退款。'
        : '确认驳回该售后申请？驳回后买家可重新申请（同一订单行仅一张未结案售后单）。',
    success: to === 'agreed' ? '已同意（未产生退款）' : '已驳回',
    danger: to === 'rejected',
  })
  if (ok) {
    detail.value = await fetchAdminAftersaleDetail(detail.value!.no)
    await Promise.all([load(), loadStats()])
  }
}

async function loadStats(): Promise<void> {
  statsError.value = null
  try {
    stats.value = await fetchAdminAftersaleStats()
  } catch (cause) {
    stats.value = null
    statsError.value = cause instanceof Error ? cause.message : '售后统计加载失败'
  }
}

function handleReset(): void {
  typeFilter.value = ''
  statusFilter.value = ''
  keywordInput.value = ''
  search()
}

function agingText(hours: number | null): string {
  if (hours === null || hours === undefined) {
    return '—'
  }
  if (hours < 24) {
    return `${hours} 小时`
  }
  return `${Math.floor(hours / 24)} 天`
}

onMounted(loadStats)
</script>

<template>
  <div class="aftersale">
    <el-card shadow="never">
      <template #header>
        <div class="aftersale__header">
          <span>售后概览</span>
          <span class="aftersale__hint">
            来自 <code>GET /api/v1/admin/aftersales/stats</code>；退款执行未开放，本页只做到"非退款边"。
          </span>
        </div>
      </template>
      <el-alert
        v-if="statsError"
        type="warning"
        :closable="false"
        show-icon
        :title="`售后统计加载失败：${statsError}`"
      />
      <div v-else class="aftersale__metrics">
        <div v-for="option in statusOptions.slice(1)" :key="option.value" class="aftersale__metric">
          <span class="aftersale__metric-label">{{ option.label }}</span>
          <span class="aftersale__metric-value">{{ stats?.[option.value] ?? 0 }}</span>
        </div>
      </div>
    </el-card>

    <el-card shadow="never">
      <template #header>
        <div class="aftersale__header">
          <span>售后单</span>
          <span class="aftersale__hint">
            处理动作直接调用 <code>POST /admin/aftersales/{no}/status</code>，后端与商家侧共用同一状态机。
          </span>
        </div>
      </template>

      <el-form :inline="true" class="aftersale__filters" @submit.prevent="search">
        <el-form-item label="状态">
          <el-select v-model="statusFilter" class="aftersale__select">
            <el-option
              v-for="option in statusOptions"
              :key="option.value"
              :label="option.label"
              :value="option.value"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="类型">
          <el-select v-model="typeFilter" class="aftersale__select-sm">
            <el-option
              v-for="option in typeOptions"
              :key="option.value"
              :label="option.label"
              :value="option.value"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="关键词">
          <el-input
            v-model="keywordInput"
            class="aftersale__input"
            placeholder="售后单号 / 订单号 / 买家昵称"
            clearable
            @keyup.enter="search"
          />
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
        row-key="no"
        error-title="售后列表加载失败"
        @update:page="setPage"
        @update:page-size="setPageSize"
        @retry="load"
      >
        <template #cell-typeText="{ row }">
          {{ formatText(row.typeText || aftersaleTypeLabel(row.type)) }}
        </template>

        <template #cell-statusText="{ row }">
          <el-tag :type="aftersaleStatusTagType(row.status)" size="small" effect="light">
            {{ formatText(row.statusText || aftersaleStatusLabel(row.status)) }}
          </el-tag>
        </template>

        <template #cell-requestedAmount="{ row }">{{ formatMoney(row.requestedAmount) }}</template>
        <template #cell-approvedAmount="{ row }">
          {{ row.approvedAmount === null ? '—' : formatMoney(row.approvedAmount) }}
        </template>
        <template #cell-agingHours="{ row }">{{ agingText(row.agingHours) }}</template>
        <template #cell-createdAt="{ row }">{{ formatServerDateTime(row.createdAt) }}</template>

        <template #cell-actions="{ row }">
          <el-button link type="primary" @click="openDetail(row)">查看 / 处理</el-button>
        </template>
      </DataTable>
    </el-card>

    <el-drawer v-model="drawerVisible" title="售后详情" size="620px">
      <el-alert
        v-if="detailError"
        type="error"
        :closable="false"
        show-icon
        :title="detailError"
      />
      <el-skeleton v-else-if="detailLoading" :rows="6" animated />

      <template v-else-if="detail">
        <el-descriptions :column="2" border size="small">
          <el-descriptions-item label="售后单号">{{ detail.no }}</el-descriptions-item>
          <el-descriptions-item label="订单号">{{ detail.orderNo }}</el-descriptions-item>
          <el-descriptions-item label="店铺">{{ formatText(detail.shopName) }}</el-descriptions-item>
          <el-descriptions-item label="状态">
            <el-tag :type="aftersaleStatusTagType(detail.status)" size="small" effect="light">
              {{ formatText(detail.statusText) }}
            </el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="类型">{{ formatText(detail.typeText) }}</el-descriptions-item>
          <el-descriptions-item label="原因">{{ formatText(detail.reason) }}</el-descriptions-item>
          <el-descriptions-item label="申请金额">{{ formatMoney(detail.amount) }}</el-descriptions-item>
          <el-descriptions-item label="核定金额">
            {{ detail.approvedAmount === null ? '—' : formatMoney(detail.approvedAmount) }}
          </el-descriptions-item>
          <el-descriptions-item label="说明" :span="2">
            {{ formatText(detail.desc) }}
          </el-descriptions-item>
          <el-descriptions-item label="申请时间" :span="2">
            {{ formatText(detail.createdAt) }}
          </el-descriptions-item>
        </el-descriptions>

        <h4 class="aftersale__section">商品明细</h4>
        <el-table :data="detail.items" border size="small">
          <el-table-column prop="title" label="作品" min-width="180" />
          <el-table-column prop="quantity" label="数量" width="70" align="right" />
          <el-table-column label="金额" width="100" align="right">
            <template #default="{ row }">{{ formatMoney(row.amount) }}</template>
          </el-table-column>
        </el-table>

        <h4 class="aftersale__section">处理流水</h4>
        <el-timeline v-if="detail.logs.length > 0">
          <el-timeline-item
            v-for="(log, index) in detail.logs"
            :key="index"
            :timestamp="log.at"
            placement="top"
          >
            {{ formatText(log.fromStatus) }} → {{ formatText(log.toStatus) }}
            <span v-if="log.note" class="aftersale__muted">（{{ log.note }}）</span>
          </el-timeline-item>
        </el-timeline>
        <p v-else class="aftersale__muted">暂无处理流水。</p>

        <el-divider />

        <el-alert
          v-if="detail.imgs && detail.imgs.length > 0"
          class="aftersale__evidence"
          type="info"
          :closable="false"
          show-icon
          :title="`买家上传 ${detail.imgs.length} 张凭证`"
        />

        <el-alert v-if="writeError" type="error" :closable="false" show-icon :title="writeError" />

        <template v-if="canDecide">
          <el-form label-width="90px" class="aftersale__decide">
            <el-form-item label="核定金额">
              <el-input-number
                v-model="approvedAmountInput"
                :min="0"
                :max="detail.amount"
                :precision="2"
                placeholder="留空则按申请金额"
              />
              <span class="aftersale__muted">仅"同意"时生效；不传则等于申请金额</span>
            </el-form-item>
            <el-form-item label="处理说明">
              <el-input
                v-model="decideNote"
                type="textarea"
                :rows="2"
                maxlength="255"
                show-word-limit
                placeholder="给买家/商家看的说明（可选）"
              />
            </el-form-item>
            <el-form-item>
              <el-button type="primary" :loading="submitting" @click="decide('agreed')">
                同意（不退款）
              </el-button>
              <el-button type="danger" :loading="submitting" @click="decide('rejected')">
                驳回
              </el-button>
            </el-form-item>
          </el-form>
        </template>
        <el-alert
          v-else
          type="info"
          :closable="false"
          show-icon
          title="当前状态不可再由平台处理（仅 pending / agreed 可流转）"
        />

        <el-alert
          class="aftersale__refund-tip"
          type="warning"
          :closable="false"
          show-icon
          title="退款相关动作未开放"
          description="退款（refunding / done）需要支付通道接入与双人复核机制，后端会以 409 拒绝。请按线下财务流程处理。"
        />
      </template>
    </el-drawer>
  </div>
</template>

<style scoped>
.aftersale {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.aftersale__header {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.aftersale__hint {
  font-size: 12px;
  font-weight: normal;
  color: var(--el-text-color-secondary);
}

.aftersale__metrics {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(110px, 1fr));
  gap: 12px;
}

.aftersale__metric {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 12px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
}

.aftersale__metric-label {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.aftersale__metric-value {
  font-size: 20px;
  font-weight: 600;
}

.aftersale__filters {
  margin-bottom: 4px;
}

.aftersale__select {
  width: 150px;
}

.aftersale__select-sm {
  width: 130px;
}

.aftersale__input {
  width: 240px;
}

.aftersale__section {
  margin: 16px 0 8px;
}

.aftersale__muted {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.aftersale__evidence {
  margin-bottom: 12px;
}

.aftersale__decide {
  max-width: 520px;
}

.aftersale__refund-tip {
  margin-top: 16px;
}
</style>
