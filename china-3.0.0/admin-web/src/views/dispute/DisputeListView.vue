<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'

import {
  addAdminDisputeNote,
  fetchAdminDisputeDetail,
  fetchAdminDisputes,
  fetchAdminDisputeStats,
} from '@/api/modules/admin-service-desk'
import DataTable from '@/components/DataTable.vue'
import { describeApiError, usePagedList } from '@/composables/usePagedList'
import { useWriteAction } from '@/composables/useWriteAction'
import type { AdminDispute, AdminDisputeQuery } from '@/types/service-desk'
import type { DataTableColumn } from '@/types/table'
import { formatMoney, formatServerDateTime, formatText } from '@/utils/format'
import { disputeStatusLabel, disputeStatusTagType } from '@/utils/labels'

/**
 * 争议仲裁。
 *
 * 这张表此前完全没有后端（小程序把争议单存在 wx.storage）。本轮补齐的是**读 + 备注**：
 * - 列表 / 详情 / 往来备注 / 时间线 / 证据：`GET /api/v1/admin/disputes/**`；
 * - 追加处理意见：`POST /admin/disputes/{no}/notes`（写 `dispute_note` + `dispute_timeline` + 审计）。
 *
 * 裁决按钮<b>禁用</b>，原因由后端 `verdictAvailable=false` / `verdictBlockedReason` 给出：
 * 裁决必然产生退款，退款执行仍被 D-07（支付未接入）/D-08（双人复核未设计）阻塞。
 * 写"已裁决"却不退钱，比不写更糟。
 */
const statusOptions = [
  { value: '', label: '全部状态' },
  { value: 'reviewing', label: '仲裁中' },
  { value: 'resolved', label: '已裁决' },
  { value: 'closed', label: '已关闭' },
]

const columns: DataTableColumn[] = [
  { prop: 'no', label: '争议单号', width: 180 },
  { prop: 'orderNo', label: '订单号', width: 180 },
  { prop: 'shopName', label: '店铺', minWidth: 130 },
  { prop: 'status', label: '状态', width: 100, slot: true },
  { prop: 'refundAmount', label: '争议金额', width: 110, align: 'right', slot: true },
  { prop: 'agingHours', label: '已挂时长', width: 100, slot: true },
  { prop: 'createdAt', label: '创建时间', width: 150, slot: true },
  { prop: 'actions', label: '操作', width: 110, slot: true },
]

const statusFilter = ref('')
const keywordInput = ref('')

const stats = ref<Record<string, number> | null>(null)
const statsError = ref<string | null>(null)

const emptyText = computed(() =>
  statusFilter.value || keywordInput.value.trim()
    ? '没有符合条件的争议单'
    : '暂无争议单（当前所有售后都在商家环节解决）',
)

const { rows, total, page, pageSize, loading, error, load, search, setPage, setPageSize } =
  usePagedList<AdminDispute, AdminDisputeQuery>({
    fetcher: fetchAdminDisputes,
    buildQuery: (currentPage, currentPageSize) => {
      const query: AdminDisputeQuery = { page: currentPage, page_size: currentPageSize }
      if (statusFilter.value) {
        query.status = statusFilter.value
      }
      const keyword = keywordInput.value.trim()
      if (keyword) {
        query.keyword = keyword
      }
      return query
    },
  })

const drawerVisible = ref(false)
const detail = ref<AdminDispute | null>(null)
const detailLoading = ref(false)
const detailError = ref<string | null>(null)
const noteContent = ref('')
const noteTag = ref<'note' | 'intervention' | 'request_evidence'>('note')

const { submitting, error: writeError, run } = useWriteAction()

const canAddNote = computed(
  () => detail.value !== null && detail.value.status !== 'closed',
)

async function openDetail(row: AdminDispute): Promise<void> {
  drawerVisible.value = true
  detail.value = null
  detailError.value = null
  detailLoading.value = true
  noteContent.value = ''
  noteTag.value = 'note'
  try {
    detail.value = await fetchAdminDisputeDetail(row.no)
  } catch (cause) {
    detailError.value = describeApiError(cause)
  } finally {
    detailLoading.value = false
  }
}

async function submitNote(): Promise<void> {
  if (!detail.value) {
    return
  }
  const content = noteContent.value.trim()
  if (!content) {
    return
  }
  const ok = await run(
    () => addAdminDisputeNote(detail.value!.no, { content, tag: noteTag.value }),
    {
      title: '追加仲裁备注',
      confirm: '备注会写入争议时间线并记入审计日志，提交后不可修改。',
      success: '已记录处理意见',
    },
  )
  if (ok) {
    noteContent.value = ''
    detail.value = await fetchAdminDisputeDetail(detail.value!.no)
    await Promise.all([load(), loadStats()])
  }
}

async function loadStats(): Promise<void> {
  statsError.value = null
  try {
    stats.value = await fetchAdminDisputeStats()
  } catch (cause) {
    stats.value = null
    statsError.value = cause instanceof Error ? cause.message : '争议统计加载失败'
  }
}

function handleReset(): void {
  statusFilter.value = ''
  keywordInput.value = ''
  search()
}

function agingText(hours: number | null): string {
  if (hours === null || hours === undefined) {
    return '—'
  }
  return hours < 24 ? `${hours} 小时` : `${Math.floor(hours / 24)} 天`
}

onMounted(loadStats)
</script>

<template>
  <div class="dispute">
    <el-card shadow="never">
      <template #header>
        <div class="dispute__header">
          <span>仲裁概览</span>
          <span class="dispute__hint">
            来自 <code>GET /api/v1/admin/disputes/stats</code>。裁决与退款未开放，见下方说明。
          </span>
        </div>
      </template>
      <el-alert
        v-if="statsError"
        type="warning"
        :closable="false"
        show-icon
        :title="`争议统计加载失败：${statsError}`"
      />
      <div v-else class="dispute__metrics">
        <div class="dispute__metric">
          <span class="dispute__metric-label">仲裁中</span>
          <span class="dispute__metric-value">{{ stats?.reviewing ?? 0 }}</span>
        </div>
        <div class="dispute__metric">
          <span class="dispute__metric-label">已裁决</span>
          <span class="dispute__metric-value">{{ stats?.resolved ?? 0 }}</span>
        </div>
        <div class="dispute__metric">
          <span class="dispute__metric-label">已关闭</span>
          <span class="dispute__metric-value">{{ stats?.closed ?? 0 }}</span>
        </div>
      </div>
    </el-card>

    <el-card shadow="never">
      <template #header>
        <div class="dispute__header">
          <span>争议单</span>
          <span class="dispute__hint">
            可追加处理意见（真实落库 + 审计）；裁决结论需同时退款，暂不提供。
          </span>
        </div>
      </template>

      <el-form :inline="true" class="dispute__filters" @submit.prevent="search">
        <el-form-item label="状态">
          <el-select v-model="statusFilter" class="dispute__select">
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
            class="dispute__input"
            placeholder="争议单号 / 订单号 / 售后单号"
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
        error-title="争议列表加载失败"
        @update:page="setPage"
        @update:page-size="setPageSize"
        @retry="load"
      >
        <template #cell-status="{ row }">
          <el-tag :type="disputeStatusTagType(row.status)" size="small" effect="light">
            {{ disputeStatusLabel(row.status) }}
          </el-tag>
        </template>
        <template #cell-refundAmount="{ row }">{{ formatMoney(row.refundAmount) }}</template>
        <template #cell-agingHours="{ row }">{{ agingText(row.agingHours) }}</template>
        <template #cell-createdAt="{ row }">{{ formatServerDateTime(row.createdAt) }}</template>
        <template #cell-actions="{ row }">
          <el-button link type="primary" @click="openDetail(row)">查看</el-button>
        </template>
      </DataTable>
    </el-card>

    <el-drawer v-model="drawerVisible" title="争议详情" size="640px">
      <el-alert v-if="detailError" type="error" :closable="false" show-icon :title="detailError" />
      <el-skeleton v-else-if="detailLoading" :rows="6" animated />

      <template v-else-if="detail">
        <el-descriptions :column="2" border size="small">
          <el-descriptions-item label="争议单号">{{ detail.no }}</el-descriptions-item>
          <el-descriptions-item label="订单号">{{ detail.orderNo }}</el-descriptions-item>
          <el-descriptions-item label="售后单">
            {{ formatText(detail.aftersaleNo) }}
          </el-descriptions-item>
          <el-descriptions-item label="店铺">{{ formatText(detail.shopName) }}</el-descriptions-item>
          <el-descriptions-item label="状态">
            <el-tag :type="disputeStatusTagType(detail.status)" size="small" effect="light">
              {{ disputeStatusLabel(detail.status) }}
            </el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="争议金额">
            {{ formatMoney(detail.refundAmount) }}
          </el-descriptions-item>
          <el-descriptions-item label="买家主张" :span="2">
            {{ formatText(detail.buyerClaim) }}
          </el-descriptions-item>
          <el-descriptions-item label="商家答辩" :span="2">
            {{ formatText(detail.sellerReply) }}
          </el-descriptions-item>
          <el-descriptions-item label="裁决码">
            {{ detail.verdictCode || '未裁决' }}
          </el-descriptions-item>
          <el-descriptions-item label="裁决说明">
            {{ formatText(detail.verdictNote) }}
          </el-descriptions-item>
        </el-descriptions>

        <h4 class="dispute__section">证据（{{ detail.evidence?.length ?? 0 }}）</h4>
        <ul v-if="detail.evidence && detail.evidence.length > 0" class="dispute__evidence">
          <li v-for="item in detail.evidence" :key="item.id">
            <el-tag size="small" effect="plain">{{ item.evidenceType }}</el-tag>
            <span class="dispute__evidence-key">{{ item.objectKey }}</span>
            <span class="dispute__muted">{{ item.note }}</span>
          </li>
        </ul>
        <p v-else class="dispute__muted">暂无上传证据。</p>

        <h4 class="dispute__section">时间线</h4>
        <el-timeline v-if="detail.timeline && detail.timeline.length > 0">
          <el-timeline-item
            v-for="item in detail.timeline"
            :key="item.id"
            :timestamp="formatServerDateTime(item.createdAt)"
            placement="top"
          >
            <el-tag size="small" effect="plain">{{ item.eventCode }}</el-tag>
            <span>{{ item.content }}</span>
          </el-timeline-item>
        </el-timeline>
        <p v-else class="dispute__muted">暂无时间线记录。</p>

        <h4 class="dispute__section">处理意见（{{ detail.notes?.length ?? 0 }}）</h4>
        <ul v-if="detail.notes && detail.notes.length > 0" class="dispute__notes">
          <li v-for="note in detail.notes" :key="note.id">
            <div class="dispute__note-head">
              <el-tag size="small" effect="plain">{{ note.tag }}</el-tag>
              <span class="dispute__muted">
                {{ formatText(note.actorNickname || `#${note.actorUserId}`) }} ·
                {{ formatServerDateTime(note.createdAt) }}
              </span>
            </div>
            <p class="dispute__note-content">{{ note.content }}</p>
          </li>
        </ul>
        <p v-else class="dispute__muted">还没有处理意见。</p>

        <el-divider />

        <el-alert v-if="writeError" type="error" :closable="false" show-icon :title="writeError" />

        <el-form v-if="canAddNote" label-width="90px">
          <el-form-item label="意见类型">
            <el-select v-model="noteTag" class="dispute__select">
              <el-option label="一般备注" value="note" />
              <el-option label="平台介入" value="intervention" />
              <el-option label="要求补充证据" value="request_evidence" />
            </el-select>
          </el-form-item>
          <el-form-item label="处理意见">
            <el-input
              v-model="noteContent"
              type="textarea"
              :rows="3"
              maxlength="1024"
              show-word-limit
              placeholder="记录核查过程与结论（不超过 1024 字）"
            />
          </el-form-item>
          <el-form-item>
            <el-button
              type="primary"
              :loading="submitting"
              :disabled="!noteContent.trim()"
              @click="submitNote"
            >
              提交处理意见
            </el-button>
          </el-form-item>
        </el-form>
        <el-alert
          v-else
          type="info"
          :closable="false"
          show-icon
          title="争议已关闭，不能再追加备注"
        />

        <el-alert
          class="dispute__verdict-tip"
          type="warning"
          :closable="false"
          show-icon
          title="裁决暂不可用"
          :description="detail.verdictBlockedReason"
        />
        <el-button class="dispute__verdict-btn" disabled>做出裁决（需退款能力）</el-button>
      </template>
    </el-drawer>
  </div>
</template>

<style scoped>
.dispute {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.dispute__header {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.dispute__hint {
  font-size: 12px;
  font-weight: normal;
  color: var(--el-text-color-secondary);
}

.dispute__metrics {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(120px, 1fr));
  gap: 12px;
}

.dispute__metric {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 12px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
}

.dispute__metric-label {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.dispute__metric-value {
  font-size: 20px;
  font-weight: 600;
}

.dispute__filters {
  margin-bottom: 4px;
}

.dispute__select {
  width: 150px;
}

.dispute__input {
  width: 240px;
}

.dispute__section {
  margin: 16px 0 8px;
}

.dispute__muted {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.dispute__evidence,
.dispute__notes {
  margin: 0;
  padding-left: 18px;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.dispute__evidence-key {
  margin: 0 6px;
  font-family: monospace;
  font-size: 12px;
  word-break: break-all;
}

.dispute__note-head {
  display: flex;
  align-items: center;
  gap: 8px;
}

.dispute__note-content {
  margin: 4px 0 0;
}

.dispute__verdict-tip {
  margin-top: 16px;
}

.dispute__verdict-btn {
  margin-top: 8px;
}
</style>
