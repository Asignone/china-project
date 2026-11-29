<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'

import {
  decideAdminShopApplication,
  fetchAdminShopApplicationPage,
} from '@/api/modules/shop-application'
import DataTable from '@/components/DataTable.vue'
import { useWriteAction } from '@/composables/useWriteAction'
import { describeApiError } from '@/composables/usePagedList'
import type { AdminShopApplicationQuery, AdminShopApplicationVO } from '@/types/shop-application'
import type { DataTableColumn } from '@/types/table'
import { formatServerDateTime, formatText } from '@/utils/format'
import {
  shopApplicationStatusLabel,
  shopApplicationStatusTagType,
} from '@/utils/labels'
import { onHttpEvent } from '@/utils/httpEvents'

/**
 * 匠人入驻申请 · 只读列表。
 *
 * 真实接口：`GET /api/v1/admin/shops/applications`
 * 参数严格按后端 `@RequestParam`：`status` / `keyword` / `page` / `page_size`。
 *
 * 边界：
 * - **没有单条详情接口**，抽屉里展示的字段全部来自列表 VO，不额外造接口；
 * - 审批（`POST .../{no}/decide`）是写操作，本页不提供，也不做假的"待开发"按钮；
 * - `contactPhone` 后端只给掩码，前端不还原、不拼接明文。
 */
const statusOptions = [
  { value: '', label: '全部状态' },
  { value: 'pending', label: '待审核' },
  { value: 'approved', label: '已通过' },
  { value: 'rejected', label: '已驳回' },
  { value: 'withdrawn', label: '已撤回' },
]

const columns: DataTableColumn[] = [
  { prop: 'applyNo', label: '申请单号', width: 190 },
  { prop: 'shopName', label: '店铺名称', minWidth: 160 },
  { prop: 'entityType', label: '主体类型', width: 100, slot: true },
  { prop: 'applicantUserNo', label: '申请人', width: 160, slot: true },
  { prop: 'contactName', label: '联系人', width: 110 },
  { prop: 'contactPhone', label: '联系电话', width: 130 },
  { prop: 'status', label: '状态', width: 100, slot: true },
  { prop: 'submittedAt', label: '提交时间', width: 150, slot: true },
  { prop: 'decidedAt', label: '审批时间', width: 150, slot: true },
  { prop: 'actions', label: '操作', width: 90, slot: true },
]

/**
 * 默认不传 status = 全部。
 * 后端不传该参数时默认是 pending（审核台看代办），这里显式传空串表示"全部"，
 * 避免首屏只看到 1 条被误判成接口异常；要看待办切"待审核"即可。
 */
const statusFilter = ref('')
const keywordInput = ref('')

const rows = ref<AdminShopApplicationVO[]>([])
const total = ref(0)
const page = ref(1)
const pageSize = ref(20)
const loading = ref(false)
const error = ref<string | null>(null)

const detailVisible = ref(false)
const current = ref<AdminShopApplicationVO | null>(null)

let offConflict: (() => void) | undefined

function entityTypeText(entityType: string | null): string {
  if (entityType === 'personal') {
    return '个人'
  }
  if (entityType === 'company') {
    return '企业'
  }
  return formatText(entityType)
}

/** 有筛选条件时的空态要与"库里本来就没有数据"区分开。 */
const emptyText = computed(() =>
  statusFilter.value || keywordInput.value.trim()
    ? '没有符合条件的入驻申请'
    : '暂无入驻申请数据',
)

async function load(): Promise<void> {
  loading.value = true
  error.value = null

  const query: AdminShopApplicationQuery = { page: page.value, page_size: pageSize.value }
  // 空串是有意义的：告诉后端"不过滤"，而不是让它套用默认 pending
  query.status = statusFilter.value
  const keyword = keywordInput.value.trim()
  if (keyword) {
    query.keyword = keyword
  }

  try {
    const result = await fetchAdminShopApplicationPage(query)
    rows.value = result.list
    total.value = result.total
    if (result.list.length === 0 && result.total > 0 && page.value > 1) {
      page.value = 1
      const retried = await fetchAdminShopApplicationPage({ ...query, page: 1 })
      rows.value = retried.list
      total.value = retried.total
    }
  } catch (cause) {
    rows.value = []
    total.value = 0
    error.value = describeApiError(cause)
  } finally {
    loading.value = false
  }
}

function handleSearch(): void {
  page.value = 1
  void load()
}

function handleReset(): void {
  statusFilter.value = ''
  keywordInput.value = ''
  page.value = 1
  void load()
}

function handlePageChange(next: number): void {
  page.value = next
  void load()
}

function handlePageSizeChange(size: number): void {
  pageSize.value = size
  page.value = 1
  void load()
}

/* ---------------- 写操作（W6-1） ---------------- */

const { submitting, error: writeError, run } = useWriteAction()
const decisionNote = ref('')
const decisionNoteError = ref<string | null>(null)

function resetDecisionForm(): void {
  decisionNote.value = ''
  decisionNoteError.value = null
}

/**
 * 审批：`decision` 必须传后端的码值 `approved` / `rejected`。
 *
 * 曾经传 `approve` / `reject`，后端 `ShopApplicationDecideRequest` 按字符串精确比对，
 * 直接 400「decision 只能是 approved 或 rejected」——按钮语义与契约码值不同名，这里以契约为准。
 */
async function decide(decision: 'approved' | 'rejected'): Promise<void> {
  if (!current.value) {
    return
  }
  const note = decisionNote.value.trim()
  if (decision === 'rejected' && !note) {
    decisionNoteError.value = '驳回必须填写原因'
    return
  }
  decisionNoteError.value = null
  const app = current.value
  const approving = decision === 'approved'
  const ok = await run(
    () => decideAdminShopApplication(app.applyNo, { decision, note: note || undefined }),
    {
      title: approving ? '通过入驻申请' : '驳回入驻申请',
      confirm: approving
        ? `确认通过「${app.shopName}」？将同时创建店铺、写入店主成员并授予匠人身份。`
        : `确认驳回「${app.shopName}」？`,
      success: approving ? '已通过' : '已驳回',
      danger: !approving,
    },
  )
  if (ok) {
    detailVisible.value = false
    resetDecisionForm()
    await load()
  }
}

function openDetail(row: AdminShopApplicationVO): void {
  current.value = row
  resetDecisionForm()
  detailVisible.value = true
}

onMounted(() => {
  offConflict = onHttpEvent('conflict', () => {
    void load()
  })
  void load()
})

onBeforeUnmount(() => {
  offConflict?.()
})
</script>

<template>
  <div class="shop-application">
    <el-card shadow="never">
      <template #header>
        <div class="shop-application__header">
          <span>匠人入驻管理</span>
          <span class="shop-application__hint">
            数据来自 <code>GET /api/v1/admin/shops/applications</code>；本页只读，审批（通过 / 驳回）为下一阶段范围。
          </span>
        </div>
      </template>

      <el-form :inline="true" class="shop-application__filters" @submit.prevent="handleSearch">
        <el-form-item label="状态">
          <el-select
            v-model="statusFilter"
            class="shop-application__select"
            placeholder="全部状态"
          >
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
            class="shop-application__input"
            placeholder="申请单号 / 店铺名 / 联系人"
            clearable
            @keyup.enter="handleSearch"
          />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :loading="loading" @click="handleSearch">查询</el-button>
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
        row-key="applyNo"
        :empty-text="emptyText"
        error-title="入驻申请列表加载失败"
        @update:page="handlePageChange"
        @update:page-size="handlePageSizeChange"
        @retry="load"
      >
        <template #cell-entityType="{ row }">
          {{ entityTypeText(row.entityType) }}
        </template>

        <template #cell-applicantUserNo="{ row }">
          <div class="shop-application__applicant">
            <span>{{ formatText(row.applicantUserNo) }}</span>
            <span class="shop-application__nickname">{{ formatText(row.applicantNickname) }}</span>
          </div>
        </template>

        <template #cell-status="{ row }">
          <el-tag :type="shopApplicationStatusTagType(row.status)" size="small" effect="light">
            {{ shopApplicationStatusLabel(row.status) }}
          </el-tag>
        </template>

        <template #cell-submittedAt="{ row }">
          {{ formatServerDateTime(row.submittedAt) }}
        </template>

        <template #cell-decidedAt="{ row }">
          {{ formatServerDateTime(row.decidedAt) }}
        </template>

        <template #cell-actions="{ row }">
          <el-button link type="primary" @click="openDetail(row)">查看</el-button>
        </template>
      </DataTable>
    </el-card>

    <el-drawer v-model="detailVisible" title="入驻申请信息" size="480px">
      <template v-if="current">
        <el-descriptions :column="1" border>
          <el-descriptions-item label="申请单号">{{ current.applyNo }}</el-descriptions-item>
          <el-descriptions-item label="店铺名称">{{ current.shopName }}</el-descriptions-item>
          <el-descriptions-item label="主体类型">
            {{ entityTypeText(current.entityType) }}
          </el-descriptions-item>
          <el-descriptions-item label="申请人">
            {{ formatText(current.applicantUserNo) }}（{{ formatText(current.applicantNickname) }}）
          </el-descriptions-item>
          <el-descriptions-item label="联系人">
            {{ formatText(current.contactName) }}
          </el-descriptions-item>
          <el-descriptions-item label="联系电话">
            {{ formatText(current.contactPhone) }}
          </el-descriptions-item>
          <el-descriptions-item label="营业执照号">
            {{ formatText(current.licenseNo) }}
          </el-descriptions-item>
          <el-descriptions-item label="状态">
            <el-tag :type="shopApplicationStatusTagType(current.status)" size="small" effect="light">
              {{ shopApplicationStatusLabel(current.status) }}
            </el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="提交时间">
            {{ formatServerDateTime(current.submittedAt) }}
          </el-descriptions-item>
          <el-descriptions-item label="审批时间">
            {{ formatServerDateTime(current.decidedAt) }}
          </el-descriptions-item>
          <el-descriptions-item label="审批人">
            {{ current.reviewerUserId === null ? '—' : `用户 #${current.reviewerUserId}` }}
          </el-descriptions-item>
          <el-descriptions-item label="审核意见">
            {{ formatText(current.reviewNote) }}
          </el-descriptions-item>
        </el-descriptions>

        <div class="shop-application__intro">
          <h4>店铺简介</h4>
          <p>{{ formatText(current.intro) }}</p>
        </div>

        <el-alert
          class="shop-application__note"
          type="info"
          :closable="false"
          show-icon
          title="以上字段来自列表接口返回，当前没有单条详情接口"
        />

        <div v-if="current.status === 'pending'" class="shop-application__decide">
          <h4>审批</h4>
          <el-alert
            v-if="writeError"
            type="error"
            :closable="false"
            show-icon
            :title="writeError"
          />
          <el-form label-width="72px">
            <el-form-item label="审核意见" :error="decisionNoteError || undefined">
              <el-input
                v-model="decisionNote"
                type="textarea"
                :rows="3"
                maxlength="255"
                show-word-limit
                placeholder="通过可不填；驳回必填"
              />
            </el-form-item>
          </el-form>
          <div class="shop-application__decide-actions">
            <el-button type="success" :loading="submitting" @click="decide('approved')">
              通过
            </el-button>
            <el-button type="danger" plain :loading="submitting" @click="decide('rejected')">
              驳回
            </el-button>
            <span class="shop-application__decide-hint">
              走 <code>POST /admin/shops/applications/{no}/decide</code>
            </span>
          </div>
        </div>
      </template>
    </el-drawer>
  </div>
</template>

<style scoped>
.shop-application__decide {
  margin-top: 16px;
}

.shop-application__decide h4 {
  margin: 0 0 8px;
  font-size: 13px;
  color: var(--el-text-color-regular);
}

.shop-application__decide-actions {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}

.shop-application__decide-hint {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.shop-application {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.shop-application__header {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.shop-application__hint {
  font-size: 12px;
  font-weight: normal;
  color: var(--el-text-color-secondary);
}

.shop-application__filters {
  margin-bottom: 4px;
}

.shop-application__select {
  width: 150px;
}

.shop-application__input {
  width: 240px;
}

.shop-application__applicant {
  display: flex;
  flex-direction: column;
  line-height: 1.4;
}

.shop-application__nickname {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.shop-application__intro {
  margin-top: 16px;
}

.shop-application__intro h4 {
  margin: 0 0 6px;
  font-size: 13px;
  color: var(--el-text-color-regular);
}

.shop-application__intro p {
  margin: 0;
  font-size: 13px;
  color: var(--el-text-color-primary);
  white-space: pre-wrap;
}

.shop-application__note {
  margin-top: 16px;
}
</style>
