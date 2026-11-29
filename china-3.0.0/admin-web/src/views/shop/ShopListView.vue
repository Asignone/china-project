<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'

import {
  fetchAdminShopPage,
  fetchAdminShopQualifications,
  reviewAdminShopQualification,
  updateAdminShopStatus,
} from '@/api/modules/shop'
import DataTable from '@/components/DataTable.vue'
import { describeApiError } from '@/composables/usePagedList'
import { useWriteAction } from '@/composables/useWriteAction'
import type { AdminQualificationVO, AdminShopVO, ShopAuditQuery } from '@/types/shop'
import type { DataTableColumn } from '@/types/table'
import { formatServerDateTime, formatText } from '@/utils/format'
import { shopStatusTagType } from '@/utils/labels'
import { onHttpEvent } from '@/utils/httpEvents'

/**
 * 店铺管理 · 只读列表 + 资质查看。
 *
 * 真实接口：
 * - `GET /api/v1/admin/shops`（`status` / `keyword` / `is_test` / `page` / `page_size`）
 * - `GET /api/v1/admin/shops/{shopId}/qualifications`（裸数组，不分页）
 *
 * 边界：
 * - 后端**没有店铺单条详情接口**，抽屉只展示列表行字段 + 资质文件，不编造基本信息；
 * 写操作（W6-1）：
 * - `POST /admin/shops/{shopId}/status`：暂停 / 恢复（`closed` 后端未开放，前端不提供）；
 * - `POST /admin/shops/{shopId}/qualifications/{docId}/review`：资质通过 / 驳回（驳回必填原因）。
 * 状态文案直接用后端 `statusText`，前端不另造一套。
 */
const statusOptions = [
  { value: '', label: '全部状态' },
  { value: 'pending', label: '待审核' },
  { value: 'active', label: '正常' },
  { value: 'suspended', label: '已暂停' },
  { value: 'closed', label: '已关闭' },
]

const columns: DataTableColumn[] = [
  { prop: 'shopNo', label: '店铺编号', width: 130 },
  { prop: 'name', label: '店铺名称', minWidth: 170 },
  { prop: 'statusText', label: '状态', width: 95, slot: true },
  { prop: 'levelCode', label: '等级', width: 90 },
  { prop: 'city', label: '城市', width: 120 },
  { prop: 'ownerUserNo', label: '店主', width: 150, slot: true },
  { prop: 'productCount', label: '作品数', width: 90, align: 'right' },
  { prop: 'pendingQualifications', label: '待审资质', width: 100, align: 'right', slot: true },
  { prop: 'isTest', label: '店铺类型', width: 95, slot: true },
  { prop: 'createdAt', label: '创建时间', width: 150, slot: true },
  { prop: 'actions', label: '操作', width: 90, slot: true },
]

const statusFilter = ref('')
const keywordInput = ref('')
/** '' = 不限；'true' = 只看测试店；'false' = 只看正式店 */
const isTestFilter = ref('')

/** 有筛选条件时的空态与"库里本来就没有数据"区分开。 */
const emptyText = computed(() =>
  statusFilter.value ||
    keywordInput.value.trim() ||
    isTestFilter.value
    ? '没有符合条件的店铺'
    : '暂无店铺数据',
)

const rows = ref<AdminShopVO[]>([])
const total = ref(0)
const page = ref(1)
const pageSize = ref(20)
const loading = ref(false)
const error = ref<string | null>(null)

const drawerVisible = ref(false)
const drawerShop = ref<AdminShopVO | null>(null)
const qualifications = ref<AdminQualificationVO[]>([])
const qualificationsLoading = ref(false)
const qualificationsError = ref<string | null>(null)

let offConflict: (() => void) | undefined

/* ---------------- 写操作（W6-1） ---------------- */

const { submitting, error: writeError, run } = useWriteAction()
const reviewNote = ref('')
const reviewNoteError = ref<string | null>(null)
const reviewingDocId = ref<number | null>(null)

function resetReviewForm(): void {
  reviewNote.value = ''
  reviewNoteError.value = null
  reviewingDocId.value = null
}

/** 暂停 / 恢复。目标状态由当前状态推导；closed 不在可选集合内。 */
async function toggleShopStatus(): Promise<void> {
  const shop = drawerShop.value
  if (!shop) {
    return
  }
  const to = shop.status === 'active' ? 'suspended' : 'active'
  const ok = await run(() => updateAdminShopStatus(shop.id, { to }), {
    title: to === 'suspended' ? '暂停店铺' : '恢复店铺',
    confirm:
      to === 'suspended'
        ? `确认暂停「${shop.name}」？暂停后该店铺作品在 C 端不可见。`
        : `确认恢复「${shop.name}」？`,
    success: to === 'suspended' ? '已暂停' : '已恢复',
    danger: to === 'suspended',
  })
  if (ok) {
    await refreshDrawer()
  }
}

/** 资质审核：decision = passed / rejected。 */
async function reviewQualification(docId: number, decision: 'passed' | 'rejected'): Promise<void> {
  const shop = drawerShop.value
  if (!shop) {
    return
  }
  const note = reviewNote.value.trim()
  if (decision === 'rejected' && !note) {
    reviewingDocId.value = docId
    reviewNoteError.value = '驳回必须填写原因'
    return
  }
  reviewNoteError.value = null
  reviewingDocId.value = docId
  const ok = await run(
    () => reviewAdminShopQualification(shop.id, docId, { decision, note: note || undefined }),
    {
      title: decision === 'passed' ? '资质通过' : '资质驳回',
      confirm:
        decision === 'passed'
          ? '确认通过该资质文件？'
          : '确认驳回该资质文件？',
      success: decision === 'passed' ? '已通过' : '已驳回',
      danger: decision === 'rejected',
    },
  )
  reviewingDocId.value = null
  if (ok) {
    resetReviewForm()
    await refreshDrawer()
  }
}

function qualificationTagType(status: string): 'success' | 'warning' | 'info' | 'danger' {
  switch (status) {
    case 'passed':
      return 'success'
    case 'pending':
      return 'warning'
    case 'rejected':
      return 'danger'
    default:
      return 'info'
  }
}

async function load(): Promise<void> {
  loading.value = true
  error.value = null

  const query: ShopAuditQuery = { page: page.value, page_size: pageSize.value }
  if (statusFilter.value) {
    query.status = statusFilter.value
  }
  const keyword = keywordInput.value.trim()
  if (keyword) {
    query.keyword = keyword
  }
  if (isTestFilter.value) {
    query.is_test = isTestFilter.value === 'true'
  }

  try {
    const result = await fetchAdminShopPage(query)
    rows.value = result.list
    total.value = result.total
    if (result.list.length === 0 && result.total > 0 && page.value > 1) {
      page.value = 1
      const retried = await fetchAdminShopPage({ ...query, page: 1 })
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
  isTestFilter.value = ''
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

async function openQualifications(row: AdminShopVO): Promise<void> {
  drawerShop.value = row
  drawerVisible.value = true
  qualifications.value = []
  qualificationsError.value = null
  qualificationsLoading.value = true
  try {
    qualifications.value = await fetchAdminShopQualifications(row.id)
  } catch (cause) {
    qualificationsError.value = describeApiError(cause)
  } finally {
    qualificationsLoading.value = false
  }
}

/**
 * 写操作成功后刷新：列表 + 抽屉。
 *
 * 不能只刷新资质列表——店铺状态变了，抽屉顶部展示的 `statusText` 也要跟着变。
 * 用 id 回查最新行，避免继续持有写前那份快照。
 */
async function refreshDrawer(): Promise<void> {
  const id = drawerShop.value?.id
  await load()
  if (id === undefined || id === null) {
    return
  }
  const fresh = rows.value.find((item) => item.id === id)
  if (fresh) {
    await openQualifications(fresh)
  } else {
    drawerVisible.value = false
  }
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
  <div class="shop-list">
    <el-card shadow="never">
      <template #header>
        <div class="shop-list__header">
          <span>店铺管理</span>
          <span class="shop-list__hint">
            数据来自 <code>GET /api/v1/admin/shops</code>；本页只读，状态变更与资质审核为下一阶段范围。
          </span>
        </div>
      </template>

      <el-form :inline="true" class="shop-list__filters" @submit.prevent="handleSearch">
        <el-form-item label="状态">
          <el-select v-model="statusFilter" class="shop-list__select" placeholder="全部状态">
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
            class="shop-list__input"
            placeholder="店铺名 / 店铺编号 / 店主昵称"
            clearable
            @keyup.enter="handleSearch"
          />
        </el-form-item>
        <el-form-item label="类型">
          <el-select v-model="isTestFilter" class="shop-list__select-sm" placeholder="不限">
            <el-option label="不限" value="" />
            <el-option label="正式店" value="false" />
            <el-option label="测试店" value="true" />
          </el-select>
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
        :empty-text="emptyText"
        error-title="店铺列表加载失败"
        @update:page="handlePageChange"
        @update:page-size="handlePageSizeChange"
        @retry="load"
      >
        <template #cell-statusText="{ row }">
          <el-tag :type="shopStatusTagType(row.status)" size="small" effect="light">
            {{ formatText(row.statusText) }}
          </el-tag>
        </template>

        <template #cell-ownerUserNo="{ row }">
          <div class="shop-list__owner">
            <span>{{ formatText(row.ownerUserNo) }}</span>
            <span class="shop-list__owner-name">{{ formatText(row.ownerNickname) }}</span>
          </div>
        </template>

        <template #cell-pendingQualifications="{ row }">
          <el-tag
            v-if="row.pendingQualifications && row.pendingQualifications > 0"
            type="warning"
            size="small"
            effect="plain"
          >
            {{ row.pendingQualifications }}
          </el-tag>
          <span v-else>0</span>
        </template>

        <template #cell-isTest="{ row }">
          <el-tag v-if="row.isTest" type="info" size="small" effect="plain">测试店</el-tag>
          <span v-else>正式店</span>
        </template>

        <template #cell-createdAt="{ row }">
          {{ formatServerDateTime(row.createdAt) }}
        </template>

        <template #cell-actions="{ row }">
          <el-button link type="primary" @click="openQualifications(row)">资质</el-button>
        </template>
      </DataTable>
    </el-card>

    <el-drawer v-model="drawerVisible" title="店铺与资质" size="560px">
      <template v-if="drawerShop">
        <el-descriptions :column="2" border>
          <el-descriptions-item label="店铺编号">{{ drawerShop.shopNo }}</el-descriptions-item>
          <el-descriptions-item label="店铺名称">{{ drawerShop.name }}</el-descriptions-item>
          <el-descriptions-item label="状态">
            {{ formatText(drawerShop.statusText) }}
          </el-descriptions-item>
          <el-descriptions-item label="等级">{{ formatText(drawerShop.levelCode) }}</el-descriptions-item>
          <el-descriptions-item label="主体类型">
            {{ drawerShop.entityType === 'company' ? '企业' : drawerShop.entityType === 'personal' ? '个人' : formatText(drawerShop.entityType) }}
          </el-descriptions-item>
          <el-descriptions-item label="城市">{{ formatText(drawerShop.city) }}</el-descriptions-item>
          <el-descriptions-item label="店主">
            {{ formatText(drawerShop.ownerUserNo) }}（{{ formatText(drawerShop.ownerNickname) }}）
          </el-descriptions-item>
          <el-descriptions-item label="作品数">
            {{ drawerShop.productCount ?? 0 }}
          </el-descriptions-item>
        </el-descriptions>

        <div class="shop-list__section">
          <h4>店铺状态</h4>
          <el-alert
            v-if="writeError"
            type="error"
            :closable="false"
            show-icon
            :title="writeError"
          />
          <div class="shop-list__status-actions">
            <el-button
              v-if="drawerShop.status === 'active'"
              type="warning"
              :loading="submitting"
              @click="toggleShopStatus"
            >
              暂停店铺
            </el-button>
            <el-button
              v-else-if="drawerShop.status === 'suspended'"
              type="success"
              :loading="submitting"
              @click="toggleShopStatus"
            >
              恢复店铺
            </el-button>
            <span v-else class="shop-list__status-hint">
              当前状态不支持前端操作（closed 需另行流程）
            </span>
            <span class="shop-list__status-hint">
              走 <code>POST /admin/shops/{shopId}/status</code>
            </span>
          </div>
        </div>

        <div class="shop-list__section">
          <h4>资质文件</h4>
          <el-alert
            v-if="qualificationsError"
            type="error"
            :closable="false"
            show-icon
            :title="qualificationsError"
          />
          <el-form
            v-if="qualifications.some((item) => item.reviewStatus === 'pending')"
            class="shop-list__review-note"
            label-width="72px"
          >
            <el-form-item label="审核意见" :error="reviewNoteError || undefined">
              <el-input
                v-model="reviewNote"
                type="textarea"
                :rows="2"
                maxlength="255"
                show-word-limit
                placeholder="通过可不填；驳回必填"
              />
            </el-form-item>
          </el-form>
          <el-table
            v-else
            v-loading="qualificationsLoading"
            :data="qualifications"
            border
            size="small"
          >
            <el-table-column prop="documentTypeText" label="类型" width="100" />
            <el-table-column prop="documentNo" label="证件号" min-width="150" show-overflow-tooltip />
            <el-table-column prop="validUntil" label="有效期" width="110">
              <template #default="scope">
                {{ formatText(scope.row.validUntil, '长期') }}
              </template>
            </el-table-column>
            <el-table-column label="审核" width="100">
              <template #default="scope">
                <el-tag :type="qualificationTagType(scope.row.reviewStatus)" size="small">
                  {{ formatText(scope.row.reviewStatusText) }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="150">
              <template #default="scope">
                <template v-if="scope.row.reviewStatus === 'pending'">
                  <el-button
                    link
                    type="success"
                    :loading="submitting && reviewingDocId === scope.row.id"
                    @click="reviewQualification(scope.row.id, 'passed')"
                  >
                    通过
                  </el-button>
                  <el-button
                    link
                    type="danger"
                    :loading="submitting && reviewingDocId === scope.row.id"
                    @click="reviewQualification(scope.row.id, 'rejected')"
                  >
                    驳回
                  </el-button>
                </template>
                <span v-else>—</span>
              </template>
            </el-table-column>

            <el-table-column label="提示" width="110">
              <template #default="scope">
                <el-tag v-if="scope.row.expired" type="danger" size="small" effect="plain">已过期</el-tag>
                <el-tag
                  v-else-if="scope.row.expiringSoon"
                  type="warning"
                  size="small"
                  effect="plain"
                >
                  即将到期
                </el-tag>
                <span v-else>—</span>
              </template>
            </el-table-column>
            <el-table-column label="文件" width="80">
              <template #default="scope">
                <el-link
                  v-if="scope.row.documentUrl"
                  type="primary"
                  :href="scope.row.documentUrl"
                  target="_blank"
                  rel="noopener noreferrer"
                >
                  查看
                </el-link>
                <span v-else>—</span>
              </template>
            </el-table-column>
            <template #empty>
              <el-empty description="该店铺暂无资质文件" :image-size="60" />
            </template>
          </el-table>
        </div>
      </template>
    </el-drawer>
  </div>
</template>

<style scoped>
.shop-list__status-actions {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}

.shop-list__status-hint {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.shop-list__review-note {
  margin-bottom: 8px;
}

.shop-list {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.shop-list__header {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.shop-list__hint {
  font-size: 12px;
  font-weight: normal;
  color: var(--el-text-color-secondary);
}

.shop-list__filters {
  margin-bottom: 4px;
}

.shop-list__select {
  width: 150px;
}

.shop-list__select-sm {
  width: 120px;
}

.shop-list__input {
  width: 240px;
}

.shop-list__owner {
  display: flex;
  flex-direction: column;
  line-height: 1.4;
}

.shop-list__owner-name {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.shop-list__section {
  margin-top: 18px;
}

.shop-list__section h4 {
  margin: 0 0 8px;
  font-size: 13px;
  color: var(--el-text-color-regular);
}
</style>
