<script setup lang="ts">
import { computed, ref } from 'vue'

import {
  batchReviewAdminActivityApplications,
  collectAdminActivityResult,
  createAdminActivity,
  createAdminActivityApplication,
  deleteAdminActivity,
  fetchAdminActivities,
  fetchAdminActivityDetail,
  reviewAdminActivityApplication,
  updateAdminActivity,
  updateAdminActivityStatus,
} from '@/api/modules/activity'
import DataTable from '@/components/DataTable.vue'
import { describeApiError, usePagedList } from '@/composables/usePagedList'
import { useWriteAction } from '@/composables/useWriteAction'
import type { AdminActivityQuery, ActivityApplicationVO, ActivityVO } from '@/types/activity'
import type { DataTableColumn } from '@/types/table'
import { formatMoney, formatServerDateTime, formatText } from '@/utils/format'
import {
  activityApplicationStatusLabel,
  activityStatusLabel,
  activityStatusTagType,
  activityTypeLabel,
} from '@/utils/labels'

/**
 * 运营活动管理 · 只读列表 + 详情抽屉。
 *
 * 真实接口：
 * - `GET /api/v1/admin/activities`（`status` / `keyword` / `page` / **`pageSize`**）
 * - `GET /api/v1/admin/activities/{id}`（详情：报名清单 + 效果数据）
 *
 * 边界：不创建 / 编辑 / 删除 / 流转状态 / 代报名 / 审核报名 / 回收效果；
 * 效果数据只在后端回收后展示，**前端不计算、不估算、不补零**（未回收就显示"未回收"）。
 */
const statusOptions = [
  { value: '', label: '全部状态' },
  { value: 'draft', label: '草稿' },
  { value: 'enrolling', label: '报名中' },
  { value: 'online', label: '进行中' },
  { value: 'ended', label: '已结束' },
]

const columns: DataTableColumn[] = [
  { prop: 'activityNo', label: '活动编号', width: 120 },
  { prop: 'title', label: '活动名称', minWidth: 200 },
  { prop: 'activityType', label: '类型', width: 90, slot: true },
  { prop: 'status', label: '状态', width: 100, slot: true },
  { prop: 'startsAt', label: '开始时间', width: 150, slot: true },
  { prop: 'endsAt', label: '结束时间', width: 150, slot: true },
  { prop: 'slots', label: '名额', width: 80, align: 'right' },
  { prop: 'minDiscount', label: '最低让利', width: 110, align: 'right', slot: true },
  { prop: 'applicationCount', label: '报名数', width: 90, align: 'right' },
  { prop: 'pendingCount', label: '待审报名', width: 100, align: 'right', slot: true },
  { prop: 'actions', label: '操作', width: 220, slot: true },
]

const statusFilter = ref('')
const keywordInput = ref('')

/** 有筛选条件时的空态与"库里本来就没有数据"区分开。 */
const emptyText = computed(() =>
  statusFilter.value ||
    keywordInput.value.trim()
    ? '没有符合条件的活动'
    : '暂无活动数据',
)

const { rows, total, page, pageSize, loading, error, load, search, setPage, setPageSize } =
  usePagedList<ActivityVO, AdminActivityQuery>({
    fetcher: fetchAdminActivities,
    buildQuery: (currentPage, currentPageSize) => {
      const query: AdminActivityQuery = { page: currentPage, pageSize: currentPageSize }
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

const detailVisible = ref(false)
const detailLoading = ref(false)
const detailError = ref<string | null>(null)
const detail = ref<ActivityVO | null>(null)

function handleReset(): void {
  statusFilter.value = ''
  keywordInput.value = ''
  search()
}

/** 让利值按库语义原样展示（0.90 = 9 折），不换算成"折"以免与库值混淆。 */
function formatDiscount(value: number | null): string {
  if (value === null || value === undefined) {
    return '—'
  }
  return value.toFixed(2)
}

function applicationRows(): ActivityApplicationVO[] {
  return detail.value?.applications ?? []
}

/* ---------------- 写操作（W6-1，共 8 条） ---------------- */

const { submitting, error: writeError, run } = useWriteAction()

const formVisible = ref(false)
const editingId = ref<number | null>(null)
const formError = ref<string | null>(null)
const form = ref({
  title: '',
  activityType: 'discount' as 'discount' | 'new_arrival' | 'festival' | 'live',
  description: '',
  startsAt: '',
  endsAt: '',
  slots: 10,
  minDiscount: 0,
})

const appForm = ref({ shopId: 0, worksCount: 1, discount: 0 })
const resultForm = ref({ gmv: 0, orderCount: 0, buyerCount: 0, note: '' })
const selectedAppIds = ref<number[]>([])
const reviewNote = ref('')

function resetForm(): void {
  formError.value = null
  form.value = {
    title: '',
    activityType: 'discount',
    description: '',
    startsAt: '',
    endsAt: '',
    slots: 10,
    minDiscount: 0,
  }
}

function openCreate(): void {
  editingId.value = null
  resetForm()
  formVisible.value = true
}

async function openEdit(row: ActivityVO): Promise<void> {
  editingId.value = row.id
  resetForm()
  formVisible.value = true
  try {
    const full = await fetchAdminActivityDetail(row.id)
    form.value = {
      title: full.title ?? '',
      activityType: full.activityType as 'discount' | 'new_arrival' | 'festival' | 'live',
      description: full.description ?? '',
      startsAt: full.startsAt ? String(full.startsAt).replace('T', ' ').slice(0, 19) : '',
      endsAt: full.endsAt ? String(full.endsAt).replace('T', ' ').slice(0, 19) : '',
      slots: full.slots ?? 10,
      minDiscount: Number(full.minDiscount ?? 0),
    }
  } catch (cause) {
    formError.value = describeApiError(cause)
  }
}

async function submitForm(): Promise<void> {
  const title = form.value.title.trim()
  if (title.length < 2) {
    formError.value = '活动名称至少 2 个字符'
    return
  }
  if (!form.value.startsAt.trim() || !form.value.endsAt.trim()) {
    formError.value = '开始与结束时间必填（yyyy-MM-dd HH:mm:ss）'
    return
  }
  const payload = {
    title,
    activityType: form.value.activityType,
    description: form.value.description.trim() || undefined,
    startsAt: form.value.startsAt.trim(),
    endsAt: form.value.endsAt.trim(),
    slots: Number(form.value.slots) || undefined,
    minDiscount: Number(form.value.minDiscount) || undefined,
  }
  const id = editingId.value
  const ok = await run(
    () => (id === null ? createAdminActivity(payload) : updateAdminActivity(id, payload)),
    { success: id === null ? '已创建' : '已保存' },
  )
  if (ok) {
    formVisible.value = false
    await load()
  }
}

async function doDelete(row: ActivityVO): Promise<void> {
  const ok = await run(() => deleteAdminActivity(row.id), {
    title: '删除活动',
    confirm: `确认删除「${row.title}」？仅筹备中或已结束可删，删除不可恢复。`,
    success: '已删除',
    danger: true,
  })
  if (ok) {
    await load()
  }
}

/** 下一步状态：draft→enrolling→online；online→ended 走效果回收（要填数据）。 */
const nextStatus = computed<{ to: 'enrolling' | 'online'; label: string } | null>(() => {
  const status = detail.value?.status
  if (status === 'draft') {
    return { to: 'enrolling', label: '开始报名' }
  }
  if (status === 'enrolling') {
    return { to: 'online', label: '上线活动' }
  }
  return null
})

async function advanceStatus(): Promise<void> {
  const step = nextStatus.value
  const current = detail.value
  if (!step || !current) {
    return
  }
  const ok = await run(() => updateAdminActivityStatus(current.id, step.to), {
    title: step.label,
    confirm: `确认把「${current.title}」变更为「${step.label}」？`,
    success: `已${step.label}`,
  })
  if (ok) {
    await reloadDetail()
  }
}

async function submitApplication(): Promise<void> {
  const current = detail.value
  if (!current) {
    return
  }
  if (!appForm.value.shopId) {
    writeError.value = '请填写店铺 ID'
    return
  }
  const ok = await run(
    () =>
      createAdminActivityApplication(current.id, {
        shopId: Number(appForm.value.shopId),
        worksCount: Number(appForm.value.worksCount) || undefined,
        discount: Number(appForm.value.discount) || undefined,
      }),
    { success: '已代报名' },
  )
  if (ok) {
    appForm.value = { shopId: 0, worksCount: 1, discount: 0 }
    await reloadDetail()
  }
}

async function reviewApplication(appId: number, decision: 'approved' | 'rejected'): Promise<void> {
  const current = detail.value
  if (!current) {
    return
  }
  const note = reviewNote.value.trim()
  if (decision === 'rejected' && !note) {
    writeError.value = '驳回必须填写原因'
    return
  }
  const ok = await run(
    () => reviewAdminActivityApplication(current.id, appId, { decision, note: note || undefined }),
    { success: decision === 'approved' ? '已通过' : '已驳回' },
  )
  if (ok) {
    await reloadDetail()
  }
}

async function batchReview(decision: 'approved' | 'rejected'): Promise<void> {
  const current = detail.value
  if (!current) {
    return
  }
  if (selectedAppIds.value.length === 0) {
    writeError.value = '请先勾选报名记录'
    return
  }
  const note = reviewNote.value.trim()
  if (decision === 'rejected' && !note) {
    writeError.value = '驳回必须填写原因'
    return
  }
  const ok = await run(
    () =>
      batchReviewAdminActivityApplications(current.id, {
        decision,
        note: note || undefined,
        ids: selectedAppIds.value,
      }),
    {
      title: '批量审核',
      confirm: `确认批量${decision === 'approved' ? '通过' : '驳回'} ${selectedAppIds.value.length} 条报名？`,
      success: '已处理',
      danger: decision === 'rejected',
    },
  )
  if (ok) {
    selectedAppIds.value = []
    await reloadDetail()
  }
}

async function collectResult(): Promise<void> {
  const current = detail.value
  if (!current) {
    return
  }
  const ok = await run(
    () =>
      collectAdminActivityResult(current.id, {
        gmv: Number(resultForm.value.gmv) || undefined,
        orderCount: Number(resultForm.value.orderCount) || undefined,
        buyerCount: Number(resultForm.value.buyerCount) || undefined,
        note: resultForm.value.note.trim() || undefined,
      }),
    {
      title: '结束并回收效果',
      confirm: '确认结束该活动并写入效果数据？结束后不可再变更状态。',
      success: '已回收并结束',
      danger: true,
    },
  )
  if (ok) {
    await reloadDetail()
  }
}

async function reloadDetail(): Promise<void> {
  const id = detail.value?.id
  await load()
  if (id === undefined) {
    return
  }
  try {
    detail.value = await fetchAdminActivityDetail(id)
  } catch {
    detailVisible.value = false
  }
}

function onSelectionChange(rows: ActivityApplicationVO[]): void {
  selectedAppIds.value = rows.map((row) => row.id)
}

async function openDetail(row: ActivityVO): Promise<void> {
  detailVisible.value = true
  detail.value = null
  detailError.value = null
  detailLoading.value = true
  try {
    detail.value = await fetchAdminActivityDetail(row.id)
  } catch (cause) {
    detailError.value = describeApiError(cause)
  } finally {
    detailLoading.value = false
  }
}
</script>

<template>
  <div class="activity-list">
    <el-card shadow="never">
      <template #header>
        <div class="activity-list__header">
          <span>运营活动</span>
          <span class="activity-list__hint">
            数据来自 <code>GET /api/v1/admin/activities</code>；
            创建 / 编辑 / 状态流转 / 代报名 / 报名审核 / 效果回收均已接通（ADMIN + step-up）。
          </span>
          <el-button type="primary" @click="openCreate">新建活动</el-button>
        </div>
      </template>

      <el-form :inline="true" class="activity-list__filters" @submit.prevent="search">
        <el-form-item label="状态">
          <el-select v-model="statusFilter" class="activity-list__select" placeholder="全部状态">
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
            class="activity-list__input"
            placeholder="活动名称 / 活动编号"
            clearable
            @keyup.enter="search"
          />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :loading="loading" @click="search">查询</el-button>
          <el-button @click="handleReset">重置</el-button>
        </el-form-item>
      </el-form>

      <el-alert
        v-if="writeError"
        class="activity-list__write-error"
        type="error"
        :closable="false"
        show-icon
        :title="writeError"
      />

      <DataTable
        :columns="columns"
        :rows="rows"
        :loading="loading"
        :error="error"
        :total="total"
        :page="page"
        :page-size="pageSize"
        :empty-text="emptyText"
        error-title="活动列表加载失败"
        @update:page="setPage"
        @update:page-size="setPageSize"
        @retry="load"
      >
        <template #cell-activityType="{ row }">
          {{ activityTypeLabel(row.activityType) }}
        </template>

        <template #cell-status="{ row }">
          <el-tag :type="activityStatusTagType(row.status)" size="small" effect="light">
            {{ activityStatusLabel(row.status) }}
          </el-tag>
        </template>

        <template #cell-startsAt="{ row }">
          {{ formatServerDateTime(row.startsAt) }}
        </template>

        <template #cell-endsAt="{ row }">
          {{ formatServerDateTime(row.endsAt) }}
        </template>

        <template #cell-minDiscount="{ row }">
          {{ formatDiscount(row.minDiscount) }}
        </template>

        <template #cell-pendingCount="{ row }">
          <el-tag
            v-if="row.pendingCount && row.pendingCount > 0"
            type="warning"
            size="small"
            effect="plain"
          >
            {{ row.pendingCount }}
          </el-tag>
          <span v-else>0</span>
        </template>

        <template #cell-actions="{ row }">
          <el-button link type="primary" @click="openDetail(row)">详情</el-button>
          <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
          <el-button
            v-if="row.status === 'draft' || row.status === 'ended'"
            link
            type="danger"
            :loading="submitting"
            @click="doDelete(row)"
          >
            删除
          </el-button>
        </template>
      </DataTable>

      <p class="activity-list__footnote">
        说明：`最低让利` 为库语义（0.90 = 9 折），页面不做折算，避免与库值混淆。
      </p>
    </el-card>

    <el-drawer v-model="detailVisible" title="活动详情" size="680px">
      <el-skeleton v-if="detailLoading" :rows="6" animated />
      <el-alert v-else-if="detailError" type="error" :closable="false" show-icon :title="detailError" />
      <template v-else-if="detail">
        <el-descriptions :column="2" border>
          <el-descriptions-item label="活动编号">{{ detail.activityNo }}</el-descriptions-item>
          <el-descriptions-item label="活动名称">{{ detail.title }}</el-descriptions-item>
          <el-descriptions-item label="类型">
            {{ activityTypeLabel(detail.activityType) }}
          </el-descriptions-item>
          <el-descriptions-item label="状态">
            <el-tag :type="activityStatusTagType(detail.status)" size="small" effect="light">
              {{ activityStatusLabel(detail.status) }}
            </el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="开始时间">
            {{ formatServerDateTime(detail.startsAt) }}
          </el-descriptions-item>
          <el-descriptions-item label="结束时间">
            {{ formatServerDateTime(detail.endsAt) }}
          </el-descriptions-item>
          <el-descriptions-item label="名额">{{ detail.slots ?? '—' }}</el-descriptions-item>
          <el-descriptions-item label="最低让利">
            {{ formatDiscount(detail.minDiscount) }}
          </el-descriptions-item>
          <el-descriptions-item label="报名总数">
            {{ detail.applicationCount ?? 0 }}
          </el-descriptions-item>
          <el-descriptions-item label="已通过">
            {{ detail.approvedCount ?? 0 }}
          </el-descriptions-item>
        </el-descriptions>

        <div class="activity-list__section">
          <h4>运营操作</h4>
          <el-alert
            v-if="writeError"
            type="error"
            :closable="false"
            show-icon
            :title="writeError"
          />
          <div class="activity-list__ops">
            <el-button
              v-if="nextStatus"
              type="primary"
              :loading="submitting"
              @click="advanceStatus"
            >
              {{ nextStatus.label }}
            </el-button>
            <span v-else-if="detail.status === 'ended'" class="activity-list__empty">
              活动已结束（终态，不可再变更）
            </span>
            <span v-else class="activity-list__empty">
              进行中：请在下方回收效果数据以结束活动
            </span>
          </div>

          <el-form
            v-if="detail.status === 'enrolling'"
            class="activity-list__inline-form"
            label-width="80px"
          >
            <el-form-item label="代报名">
              <el-input-number v-model="appForm.shopId" :min="1" :controls="false" placeholder="店铺 ID" />
              <el-input-number v-model="appForm.worksCount" :min="1" :controls="false" placeholder="作品数" />
              <el-input-number v-model="appForm.discount" :min="0" :precision="2" :controls="false" placeholder="让利" />
              <el-button type="primary" :loading="submitting" @click="submitApplication">报名</el-button>
            </el-form-item>
          </el-form>

          <el-form
            v-if="detail.status === 'online'"
            class="activity-list__inline-form"
            label-width="80px"
          >
            <el-form-item label="效果回收">
              <el-input-number v-model="resultForm.gmv" :min="0" :precision="2" :controls="false" placeholder="GMV" />
              <el-input-number v-model="resultForm.orderCount" :min="0" :controls="false" placeholder="订单数" />
              <el-input-number v-model="resultForm.buyerCount" :min="0" :controls="false" placeholder="买家数" />
              <el-input v-model="resultForm.note" placeholder="备注（可选）" style="width: 160px" />
              <el-button type="warning" :loading="submitting" @click="collectResult">结束并回收</el-button>
            </el-form-item>
          </el-form>
        </div>

        <div class="activity-list__section">
          <h4>活动说明</h4>
          <p class="activity-list__text">{{ formatText(detail.description, '（未填写）') }}</p>
        </div>

        <div class="activity-list__section">
          <h4>报名清单（{{ applicationRows().length }}）</h4>
          <div v-if="applicationRows().length" class="activity-list__batch">
            <el-input
              v-model="reviewNote"
              placeholder="审核意见（驳回必填）"
              style="width: 220px"
              maxlength="255"
            />
            <el-button type="success" :loading="submitting" @click="batchReview('approved')">
              批量通过（{{ selectedAppIds.length }}）
            </el-button>
            <el-button type="danger" plain :loading="submitting" @click="batchReview('rejected')">
              批量驳回
            </el-button>
          </div>
          <el-table
            v-if="applicationRows().length"
            :data="applicationRows()"
            border
            size="small"
            @selection-change="onSelectionChange"
          >
            <el-table-column type="selection" width="44" />
            <el-table-column prop="shopNo" label="店铺编号" width="110" />
            <el-table-column prop="shopName" label="店铺名称" min-width="140" show-overflow-tooltip />
            <el-table-column label="状态" width="90">
              <template #default="scope">
                {{ activityApplicationStatusLabel(scope.row.status) }}
              </template>
            </el-table-column>
            <el-table-column prop="worksCount" label="作品数" width="80" align="right" />
            <el-table-column label="让利" width="80" align="right">
              <template #default="scope">{{ formatDiscount(scope.row.discount) }}</template>
            </el-table-column>
            <el-table-column label="报名时间" width="140">
              <template #default="scope">{{ formatServerDateTime(scope.row.appliedAt) }}</template>
            </el-table-column>
            <el-table-column label="操作" width="130">
              <template #default="scope">
                <template v-if="scope.row.status === 'pending'">
                  <el-button link type="success" @click="reviewApplication(scope.row.id, 'approved')">
                    通过
                  </el-button>
                  <el-button link type="danger" @click="reviewApplication(scope.row.id, 'rejected')">
                    驳回
                  </el-button>
                </template>
                <span v-else>—</span>
              </template>
            </el-table-column>
            <template #empty>
              <el-empty description="暂无报名" :image-size="60" />
            </template>
          </el-table>
          <span v-else class="activity-list__empty">暂无报名</span>
        </div>

        <div class="activity-list__section">
          <h4>效果数据</h4>
          <el-descriptions v-if="detail.result" :column="2" border size="small">
            <el-descriptions-item label="成交额">
              {{ formatMoney(detail.result.gmv) }}
            </el-descriptions-item>
            <el-descriptions-item label="订单数">
              {{ detail.result.orderCount ?? 0 }}
            </el-descriptions-item>
            <el-descriptions-item label="买家数">
              {{ detail.result.buyerCount ?? 0 }}
            </el-descriptions-item>
            <el-descriptions-item label="回收时间">
              {{ formatServerDateTime(detail.result.collectedAt) }}
            </el-descriptions-item>
            <el-descriptions-item label="备注" :span="2">
              {{ formatText(detail.result.note) }}
            </el-descriptions-item>
          </el-descriptions>
          <span v-else class="activity-list__empty">
            尚未回收效果数据（后端 `result` 为空，前端不做估算）
          </span>
        </div>
      </template>
    </el-drawer>

    <el-dialog
      v-model="formVisible"
      :title="editingId === null ? '新建活动' : '编辑活动'"
      width="620px"
    >
      <el-alert
        v-if="formError || writeError"
        class="activity-list__write-error"
        type="error"
        :closable="false"
        show-icon
        :title="formError || writeError || ''"
      />
      <el-form label-width="88px">
        <el-form-item label="活动名称">
          <el-input v-model="form.title" maxlength="128" show-word-limit />
        </el-form-item>
        <el-form-item label="活动类型">
          <el-select v-model="form.activityType">
            <el-option label="折扣" value="discount" />
            <el-option label="上新" value="new_arrival" />
            <el-option label="节日" value="festival" />
            <el-option label="直播" value="live" />
          </el-select>
        </el-form-item>
        <el-form-item label="开始时间">
          <el-input v-model="form.startsAt" placeholder="yyyy-MM-dd HH:mm:ss" />
        </el-form-item>
        <el-form-item label="结束时间">
          <el-input v-model="form.endsAt" placeholder="yyyy-MM-dd HH:mm:ss" />
        </el-form-item>
        <el-form-item label="名额">
          <el-input-number v-model="form.slots" :min="1" :controls="false" />
        </el-form-item>
        <el-form-item label="最低让利">
          <el-input-number v-model="form.minDiscount" :min="0" :precision="2" :controls="false" />
        </el-form-item>
        <el-form-item label="活动说明">
          <el-input v-model="form.description" type="textarea" :rows="4" maxlength="2000" show-word-limit />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="formVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitForm">
          {{ editingId === null ? '创建' : '保存' }}
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.activity-list {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.activity-list__header {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.activity-list__write-error {
  margin-bottom: 12px;
}

.activity-list__ops {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
  margin-bottom: 8px;
}

.activity-list__inline-form :deep(.el-form-item__content) {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}

.activity-list__batch {
  display: flex;
  gap: 8px;
  align-items: center;
  margin-bottom: 8px;
  flex-wrap: wrap;
}

.activity-list__header {
  display: flex;
  flex-direction: column;
  gap: 4px;
  align-items: flex-start;
}

.activity-list__hint {
  font-size: 12px;
  font-weight: normal;
  color: var(--el-text-color-secondary);
}

.activity-list__filters {
  margin-bottom: 4px;
}

.activity-list__select {
  width: 140px;
}

.activity-list__input {
  width: 220px;
}

.activity-list__footnote {
  margin: 12px 0 0;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.activity-list__section {
  margin-top: 18px;
}

.activity-list__section h4 {
  margin: 0 0 8px;
  font-size: 13px;
  color: var(--el-text-color-regular);
}

.activity-list__text {
  margin: 0;
  white-space: pre-wrap;
  line-height: 1.8;
}

.activity-list__empty {
  font-size: 13px;
  color: var(--el-text-color-secondary);
}
</style>
