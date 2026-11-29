<script setup lang="ts">
import { computed, ref } from 'vue'

import { describeApiError, usePagedList } from '@/composables/usePagedList'
import { useWriteAction } from '@/composables/useWriteAction'
import {
  createAdminAnnouncement,
  deleteAdminAnnouncement,
  fetchAdminAnnouncementDetail,
  fetchAdminAnnouncements,
  publishAdminAnnouncement,
  restoreAdminAnnouncement,
  updateAdminAnnouncement,
  withdrawAdminAnnouncement,
} from '@/api/modules/announcement'
import DataTable from '@/components/DataTable.vue'
import type { AdminAnnouncementQuery, AnnouncementVO } from '@/types/announcement'
import type { DataTableColumn } from '@/types/table'
import { formatServerDateTime, formatText } from '@/utils/format'
import {
  announcementScopeLabel,
  announcementStatusLabel,
  announcementStatusTagType,
  announcementTypeLabel,
} from '@/utils/labels'

/**
 * 公告管理 · 只读列表 + 详情抽屉。
 *
 * 真实接口：
 * - `GET /api/v1/admin/announcements`（`status` / `type` / `audienceScope` / `keyword` / `page` / **`pageSize`**）
 * - `GET /api/v1/admin/announcements/{id}`（详情，含正文）
 *
 * 写操作（W6-1，共 6 条）：新建 / 编辑 / 发布 / 下架 / 转草稿 / 删除。
 * 状态机由后端把关（published 不能直接编辑、只有 draft/withdrawn 可删），
 * 前端按状态给按钮，但**不替后端判定**——冲突一律以 409 的提示为准。
 * 不展示后端 `stats` 聚合：它与筛选后的 `total` 口径不同，混排会误导。
 */
const statusOptions = [
  { value: '', label: '全部状态' },
  { value: 'draft', label: '草稿' },
  { value: 'scheduled', label: '定时发布' },
  { value: 'published', label: '已发布' },
  { value: 'withdrawn', label: '已撤回' },
]

const typeOptions = [
  { value: '', label: '全部类型' },
  { value: 'notice', label: '通知' },
  { value: 'rule', label: '规则' },
  { value: 'activity', label: '活动' },
  { value: 'maintenance', label: '维护' },
]

const scopeOptions = [
  { value: '', label: '全部投放' },
  { value: 'all', label: '全部用户' },
  { value: 'customer', label: '顾客' },
  { value: 'artisan', label: '匠人' },
]

const columns: DataTableColumn[] = [
  { prop: 'title', label: '标题', minWidth: 220 },
  { prop: 'type', label: '类型', width: 95, slot: true },
  { prop: 'audienceScope', label: '投放', width: 110, slot: true },
  { prop: 'status', label: '状态', width: 110, slot: true },
  { prop: 'isTop', label: '置顶', width: 80, slot: true },
  { prop: 'publishedAt', label: '发布时间', width: 150, slot: true },
  { prop: 'scheduledAt', label: '定时时间', width: 150, slot: true },
  { prop: 'readCount', label: '已读', width: 80, align: 'right' },
  { prop: 'createdAt', label: '创建时间', width: 150, slot: true },
  { prop: 'actions', label: '操作', width: 210, slot: true },
]

const statusFilter = ref('')
const typeFilter = ref('')
const scopeFilter = ref('')
const keywordInput = ref('')

/** 有筛选条件时的空态与"库里本来就没有数据"区分开。 */
const emptyText = computed(() =>
  statusFilter.value || typeFilter.value || scopeFilter.value ||
    keywordInput.value.trim()
    ? '没有符合条件的公告'
    : '暂无公告数据',
)

const { rows, total, page, pageSize, loading, error, load, search, setPage, setPageSize } =
  usePagedList<AnnouncementVO, AdminAnnouncementQuery>({
    fetcher: fetchAdminAnnouncements,
    buildQuery: (currentPage, currentPageSize) => {
      const query: AdminAnnouncementQuery = { page: currentPage, pageSize: currentPageSize }
      if (statusFilter.value) {
        query.status = statusFilter.value
      }
      if (typeFilter.value) {
        query.type = typeFilter.value
      }
      if (scopeFilter.value) {
        query.audienceScope = scopeFilter.value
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
const detail = ref<AnnouncementVO | null>(null)

function handleReset(): void {
  statusFilter.value = ''
  typeFilter.value = ''
  scopeFilter.value = ''
  keywordInput.value = ''
  search()
}

/* ---------------- 写操作（W6-1） ---------------- */

const { submitting, error: writeError, run } = useWriteAction()

const formVisible = ref(false)
const editingId = ref<number | null>(null)
const formError = ref<string | null>(null)
const form = ref({
  title: '',
  content: '',
  type: 'notice' as 'notice' | 'rule' | 'activity' | 'maintenance',
  audienceScope: 'all' as 'all' | 'customer' | 'artisan',
  isTop: false,
  scheduledAt: '',
})

function resetForm(): void {
  formError.value = null
  form.value = {
    title: '',
    content: '',
    type: 'notice',
    audienceScope: 'all',
    isTop: false,
    scheduledAt: '',
  }
}

function openCreate(): void {
  editingId.value = null
  resetForm()
  formVisible.value = true
}

async function openEdit(row: AnnouncementVO): Promise<void> {
  editingId.value = row.id
  resetForm()
  formVisible.value = true
  try {
    const full = await fetchAdminAnnouncementDetail(row.id)
    form.value = {
      title: full.title ?? '',
      content: full.content ?? '',
      type: full.type as 'notice' | 'rule' | 'activity' | 'maintenance',
      audienceScope: full.audienceScope as 'all' | 'customer' | 'artisan',
      isTop: !!full.isTop,
      scheduledAt: full.scheduledAt ? full.scheduledAt.replace('T', ' ').slice(0, 19) : '',
    }
  } catch (cause) {
    formError.value = describeApiError(cause)
  }
}

async function submitForm(): Promise<void> {
  const title = form.value.title.trim()
  const content = form.value.content.trim()
  if (title.length < 4) {
    formError.value = '标题至少 4 个字符'
    return
  }
  if (content.length < 10) {
    formError.value = '正文至少 10 个字符'
    return
  }
  const payload = {
    title,
    content,
    type: form.value.type,
    audienceScope: form.value.audienceScope,
    isTop: form.value.isTop,
    scheduledAt: form.value.scheduledAt.trim() || null,
  }
  const id = editingId.value
  const ok = await run(
    () => (id === null ? createAdminAnnouncement(payload) : updateAdminAnnouncement(id, payload)),
    { success: id === null ? '已创建' : '已保存' },
  )
  if (ok) {
    formVisible.value = false
    await load()
  }
}

async function doPublish(row: AnnouncementVO): Promise<void> {
  const ok = await run(() => publishAdminAnnouncement(row.id), {
    title: '发布公告',
    confirm: `确认发布「${row.title}」？发布后 C 端立即可见。`,
    success: '已发布',
  })
  if (ok) {
    await load()
  }
}

async function doWithdraw(row: AnnouncementVO): Promise<void> {
  const ok = await run(() => withdrawAdminAnnouncement(row.id), {
    title: '下架公告',
    confirm: `确认下架「${row.title}」？`,
    success: '已下架',
    danger: true,
  })
  if (ok) {
    await load()
  }
}

async function doRestore(row: AnnouncementVO): Promise<void> {
  const ok = await run(() => restoreAdminAnnouncement(row.id), {
    title: '转回草稿',
    confirm: `确认把「${row.title}」转回草稿？`,
    success: '已转回草稿',
  })
  if (ok) {
    await load()
  }
}

async function doDelete(row: AnnouncementVO): Promise<void> {
  const ok = await run(() => deleteAdminAnnouncement(row.id), {
    title: '删除公告',
    confirm: `确认删除「${row.title}」？此操作不可恢复。`,
    success: '已删除',
    danger: true,
  })
  if (ok) {
    await load()
  }
}

async function openDetail(row: AnnouncementVO): Promise<void> {
  detailVisible.value = true
  detail.value = null
  detailError.value = null
  detailLoading.value = true
  try {
    detail.value = await fetchAdminAnnouncementDetail(row.id)
  } catch (cause) {
    detailError.value = describeApiError(cause)
  } finally {
    detailLoading.value = false
  }
}
</script>

<template>
  <div class="announcement-list">
    <el-card shadow="never">
      <template #header>
        <div class="announcement-list__header">
          <span>公告管理</span>
          <span class="announcement-list__hint">
            数据来自 <code>GET /api/v1/admin/announcements</code>；
            新建 / 编辑 / 发布 / 下架 / 转草稿 / 删除均已接通（ADMIN + step-up）。
          </span>
          <el-button type="primary" @click="openCreate">新建公告</el-button>
        </div>
      </template>

      <el-form :inline="true" class="announcement-list__filters" @submit.prevent="search">
        <el-form-item label="状态">
          <el-select v-model="statusFilter" class="announcement-list__select" placeholder="全部状态">
            <el-option
              v-for="option in statusOptions"
              :key="option.value"
              :label="option.label"
              :value="option.value"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="类型">
          <el-select v-model="typeFilter" class="announcement-list__select-sm" placeholder="全部类型">
            <el-option
              v-for="option in typeOptions"
              :key="option.value"
              :label="option.label"
              :value="option.value"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="投放">
          <el-select v-model="scopeFilter" class="announcement-list__select-sm" placeholder="全部投放">
            <el-option
              v-for="option in scopeOptions"
              :key="option.value"
              :label="option.label"
              :value="option.value"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="关键词">
          <el-input
            v-model="keywordInput"
            class="announcement-list__input"
            placeholder="标题关键词"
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
        class="announcement-list__write-error"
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
        error-title="公告列表加载失败"
        @update:page="setPage"
        @update:page-size="setPageSize"
        @retry="load"
      >
        <template #cell-type="{ row }">
          {{ announcementTypeLabel(row.type) }}
        </template>

        <template #cell-audienceScope="{ row }">
          {{ announcementScopeLabel(row.audienceScope) }}
        </template>

        <template #cell-status="{ row }">
          <el-tag :type="announcementStatusTagType(row.status)" size="small" effect="light">
            {{ announcementStatusLabel(row.status) }}
          </el-tag>
        </template>

        <template #cell-isTop="{ row }">
          <el-tag v-if="row.isTop" type="warning" size="small" effect="plain">置顶</el-tag>
          <span v-else>—</span>
        </template>

        <template #cell-publishedAt="{ row }">
          {{ formatServerDateTime(row.publishedAt) }}
        </template>

        <template #cell-scheduledAt="{ row }">
          {{ formatServerDateTime(row.scheduledAt) }}
        </template>

        <template #cell-createdAt="{ row }">
          {{ formatServerDateTime(row.createdAt) }}
        </template>

        <template #cell-actions="{ row }">
          <el-button link type="primary" @click="openDetail(row)">详情</el-button>
          <el-button
            v-if="row.status !== 'published'"
            link
            type="primary"
            @click="openEdit(row)"
          >
            编辑
          </el-button>
          <el-button
            v-if="row.status === 'draft' || row.status === 'scheduled'"
            link
            type="success"
            :loading="submitting"
            @click="doPublish(row)"
          >
            发布
          </el-button>
          <el-button
            v-if="row.status === 'published' || row.status === 'scheduled'"
            link
            type="warning"
            :loading="submitting"
            @click="doWithdraw(row)"
          >
            下架
          </el-button>
          <el-button
            v-if="row.status === 'withdrawn'"
            link
            type="primary"
            :loading="submitting"
            @click="doRestore(row)"
          >
            转草稿
          </el-button>
          <el-button
            v-if="row.status === 'draft' || row.status === 'withdrawn'"
            link
            type="danger"
            :loading="submitting"
            @click="doDelete(row)"
          >
            删除
          </el-button>
        </template>
      </DataTable>
    </el-card>

    <el-drawer v-model="detailVisible" title="公告详情" size="560px">
      <el-skeleton v-if="detailLoading" :rows="6" animated />
      <el-alert v-else-if="detailError" type="error" :closable="false" show-icon :title="detailError" />
      <template v-else-if="detail">
        <el-descriptions :column="1" border>
          <el-descriptions-item label="标题">{{ detail.title }}</el-descriptions-item>
          <el-descriptions-item label="类型">
            {{ announcementTypeLabel(detail.type) }}
          </el-descriptions-item>
          <el-descriptions-item label="投放">
            {{ announcementScopeLabel(detail.audienceScope) }}
          </el-descriptions-item>
          <el-descriptions-item label="状态">
            <el-tag :type="announcementStatusTagType(detail.status)" size="small" effect="light">
              {{ announcementStatusLabel(detail.status) }}
            </el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="置顶">
            {{ detail.isTop ? '是' : '否' }}
          </el-descriptions-item>
          <el-descriptions-item label="发布时间">
            {{ formatServerDateTime(detail.publishedAt) }}
          </el-descriptions-item>
          <el-descriptions-item label="定时时间">
            {{ formatServerDateTime(detail.scheduledAt) }}
          </el-descriptions-item>
          <el-descriptions-item label="撤回时间">
            {{ formatServerDateTime(detail.withdrawnAt) }}
          </el-descriptions-item>
          <el-descriptions-item label="创建时间">
            {{ formatServerDateTime(detail.createdAt) }}
          </el-descriptions-item>
          <el-descriptions-item label="已读人数">{{ detail.readCount ?? 0 }}</el-descriptions-item>
        </el-descriptions>

        <div class="announcement-list__content">
          <h4>正文</h4>
          <p>{{ formatText(detail.content, '（无正文）') }}</p>
        </div>
      </template>
    </el-drawer>

    <el-dialog
      v-model="formVisible"
      :title="editingId === null ? '新建公告' : '编辑公告'"
      width="620px"
    >
      <el-alert
        v-if="formError || writeError"
        class="announcement-list__write-error"
        type="error"
        :closable="false"
        show-icon
        :title="formError || writeError || ''"
      />
      <el-form label-width="88px">
        <el-form-item label="标题">
          <el-input v-model="form.title" maxlength="128" show-word-limit placeholder="4–128 字符" />
        </el-form-item>
        <el-form-item label="类型">
          <el-select v-model="form.type">
            <el-option label="通知" value="notice" />
            <el-option label="规则" value="rule" />
            <el-option label="活动" value="activity" />
            <el-option label="维护" value="maintenance" />
          </el-select>
        </el-form-item>
        <el-form-item label="投放">
          <el-select v-model="form.audienceScope">
            <el-option label="全部用户" value="all" />
            <el-option label="顾客" value="customer" />
            <el-option label="匠人" value="artisan" />
          </el-select>
        </el-form-item>
        <el-form-item label="置顶">
          <el-switch v-model="form.isTop" />
        </el-form-item>
        <el-form-item label="定时发布">
          <el-input
            v-model="form.scheduledAt"
            placeholder="留空 = 立即；格式 yyyy-MM-dd HH:mm:ss"
          />
        </el-form-item>
        <el-form-item label="正文">
          <el-input
            v-model="form.content"
            type="textarea"
            :rows="8"
            maxlength="20000"
            show-word-limit
            placeholder="10–20000 字符"
          />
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
.announcement-list {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.announcement-list__header {
  display: flex;
  flex-direction: column;
  gap: 4px;
  align-items: flex-start;
}

.announcement-list__write-error {
  margin-bottom: 12px;
}

.announcement-list__hint {
  font-size: 12px;
  font-weight: normal;
  color: var(--el-text-color-secondary);
}

.announcement-list__filters {
  margin-bottom: 4px;
}

.announcement-list__select {
  width: 140px;
}

.announcement-list__select-sm {
  width: 120px;
}

.announcement-list__input {
  width: 200px;
}

.announcement-list__content {
  margin-top: 16px;
}

.announcement-list__content h4 {
  margin: 0 0 8px;
  font-size: 13px;
  color: var(--el-text-color-regular);
}

.announcement-list__content p {
  margin: 0;
  white-space: pre-wrap;
  line-height: 1.8;
  color: var(--el-text-color-primary);
}
</style>
