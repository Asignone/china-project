<script setup lang="ts">
import { computed, ref } from 'vue'

import { fetchAdminAuditLogs } from '@/api/modules/audit'
import DataTable from '@/components/DataTable.vue'
import { usePagedList } from '@/composables/usePagedList'
import type { AdminAuditLogQuery, AdminAuditLogVO } from '@/types/audit'
import type { DataTableColumn } from '@/types/table'
import { formatServerDateTime, formatText } from '@/utils/format'

/**
 * 审计日志 · 只读查询台。
 *
 * 真实接口：`GET /api/v1/admin/audit-logs`
 * 参数：`action` / `target_type` / `target_id` / `actor_user_id` / `from` / `to` / `page` / `page_size`。
 *
 * 边界：
 * - 审计是证据，**可查不可改**：后端没有改/删/导出路由，本页也不提供；
 * - `beforeJson/afterJson` 是写入时已脱敏的文本，页面原样展示，不做二次加工，
 *   否则同一份记录在两个出口会不一致，失去证据意义；
 * - `ip/ua` 当前写入方一律写空串，页面按"—"展示，不补造。
 */
const columns: DataTableColumn[] = [
  { prop: 'createdAt', label: '时间', width: 155, slot: true },
  { prop: 'actorUserNo', label: '操作人', width: 170, slot: true },
  { prop: 'action', label: '动作', width: 190, slot: true },
  { prop: 'targetType', label: '对象类型', width: 170 },
  { prop: 'targetId', label: '对象标识', width: 140 },
  { prop: 'ip', label: 'IP', width: 120, slot: true },
  { prop: 'actions', label: '操作', width: 80, slot: true },
]

const actionInput = ref('')
const targetTypeInput = ref('')
const targetIdInput = ref('')
const actorInput = ref('')
/** 时间范围合并为一个选择器，减少筛选栏换行 */
const timeRange = ref<[string, string] | null>(null)

const filtersActive = computed(
  () =>
    Boolean(
      actionInput.value.trim() ||
        targetTypeInput.value.trim() ||
        targetIdInput.value.trim() ||
        actorInput.value.trim() ||
        timeRange.value,
    ),
)

const emptyText = computed(() =>
  filtersActive.value ? '没有符合筛选条件的审计记录' : '暂无审计记录',
)

const { rows, total, page, pageSize, loading, error, load, search, setPage, setPageSize } =
  usePagedList<AdminAuditLogVO, AdminAuditLogQuery>({
    fetcher: fetchAdminAuditLogs,
    buildQuery: (currentPage, currentPageSize) => {
      const query: AdminAuditLogQuery = { page: currentPage, page_size: currentPageSize }
      const action = actionInput.value.trim()
      if (action) {
        query.action = action
      }
      const targetType = targetTypeInput.value.trim()
      if (targetType) {
        query.target_type = targetType
      }
      const targetId = targetIdInput.value.trim()
      if (targetId) {
        query.target_id = targetId
      }
      const actor = actorInput.value.trim()
      if (actor) {
        const parsed = Number(actor)
        if (Number.isInteger(parsed) && parsed > 0) {
          query.actor_user_id = parsed
        }
      }
      const range = timeRange.value
      if (range && range.length === 2) {
        query.from = range[0]
        query.to = range[1]
      }
      return query
    },
  })

const detailVisible = ref(false)
const current = ref<AdminAuditLogVO | null>(null)

function handleReset(): void {
  actionInput.value = ''
  targetTypeInput.value = ''
  targetIdInput.value = ''
  actorInput.value = ''
  timeRange.value = null
  search()
}

function openDetail(row: AdminAuditLogVO): void {
  current.value = row
  detailVisible.value = true
}

/** JSON 文本原样展示；null 显示"（无）"而不是空字符串，避免看成字段缺失。 */
function rawJson(value: string | null): string {
  if (value === null) {
    return '（无）'
  }
  return value === '' ? '（空）' : value
}
</script>

<template>
  <div class="audit-log">
    <el-card shadow="never">
      <template #header>
        <div class="audit-log__header">
          <span>审计日志</span>
          <span class="audit-log__hint">
            数据来自 <code>GET /api/v1/admin/audit-logs</code>；审计可查不可改，
            后端未提供修改 / 删除 / 导出接口。
          </span>
        </div>
      </template>

      <el-alert
        class="audit-log__notice"
        type="info"
        :closable="false"
        show-icon
        title="变更前后内容为写入时已脱敏的原文"
        description="页面原样展示，不做二次加工；IP / UA 当前由写入方留空，显示为「—」不代表记录缺失。"
      />

      <el-form :inline="true" class="audit-log__filters" @submit.prevent="search">
        <el-form-item label="动作码">
          <el-input
            v-model="actionInput"
            class="audit-log__input"
            placeholder="精确匹配，如 product.audit"
            clearable
            @keyup.enter="search"
          />
        </el-form-item>
        <el-form-item label="对象类型">
          <el-input
            v-model="targetTypeInput"
            class="audit-log__input-sm"
            placeholder="如 product"
            clearable
            @keyup.enter="search"
          />
        </el-form-item>
        <el-form-item label="对象标识">
          <el-input
            v-model="targetIdInput"
            class="audit-log__input-sm"
            placeholder="如 P1001"
            clearable
            @keyup.enter="search"
          />
        </el-form-item>
        <el-form-item label="操作人 ID">
          <el-input
            v-model="actorInput"
            class="audit-log__input-xs"
            placeholder="数字"
            clearable
            @keyup.enter="search"
          />
        </el-form-item>
        <el-form-item label="时间范围">
          <el-date-picker
            v-model="timeRange"
            type="datetimerange"
            range-separator="至"
            start-placeholder="起始"
            end-placeholder="结束"
            value-format="YYYY-MM-DD HH:mm:ss"
            class="audit-log__range"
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
        error-title="审计日志加载失败"
        @update:page="setPage"
        @update:page-size="setPageSize"
        @retry="load"
      >
        <template #cell-createdAt="{ row }">
          {{ formatServerDateTime(row.createdAt) }}
        </template>

        <template #cell-actorUserNo="{ row }">
          <div class="audit-log__actor">
            <span>{{ formatText(row.actorUserNo) }}</span>
            <span class="audit-log__actor-name">
              {{ formatText(row.actorNickname) }}
              <template v-if="row.actorUserId !== null">· #{{ row.actorUserId }}</template>
            </span>
          </div>
        </template>

        <template #cell-action="{ row }">
          <code>{{ row.action }}</code>
        </template>

        <template #cell-ip="{ row }">
          {{ formatText(row.ip) }}
        </template>

        <template #cell-actions="{ row }">
          <el-button link type="primary" @click="openDetail(row)">详情</el-button>
        </template>
      </DataTable>
    </el-card>

    <el-drawer v-model="detailVisible" title="审计记录详情" size="620px">
      <template v-if="current">
        <el-descriptions :column="1" border>
          <el-descriptions-item label="记录 ID">{{ current.id }}</el-descriptions-item>
          <el-descriptions-item label="时间">
            {{ formatServerDateTime(current.createdAt) }}
          </el-descriptions-item>
          <el-descriptions-item label="操作人">
            {{ formatText(current.actorUserNo) }}（{{ formatText(current.actorNickname) }}）
            <template v-if="current.actorUserId !== null">
              · #{{ current.actorUserId }}
            </template>
          </el-descriptions-item>
          <el-descriptions-item label="动作">
            <code>{{ current.action }}</code>
          </el-descriptions-item>
          <el-descriptions-item label="对象">
            {{ formatText(current.targetType) }} / {{ formatText(current.targetId) }}
          </el-descriptions-item>
          <el-descriptions-item label="IP">
            {{ formatText(current.ip) }}
          </el-descriptions-item>
          <el-descriptions-item label="UA">
            {{ formatText(current.ua) }}
          </el-descriptions-item>
        </el-descriptions>

        <div class="audit-log__section">
          <h4>变更前</h4>
          <pre class="audit-log__json">{{ rawJson(current.beforeJson) }}</pre>
        </div>

        <div class="audit-log__section">
          <h4>变更后</h4>
          <pre class="audit-log__json">{{ rawJson(current.afterJson) }}</pre>
        </div>
      </template>
    </el-drawer>
  </div>
</template>

<style scoped>
.audit-log {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.audit-log__header {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.audit-log__hint {
  font-size: 12px;
  font-weight: normal;
  color: var(--el-text-color-secondary);
}

.audit-log__notice {
  margin-bottom: 12px;
}

.audit-log__filters {
  margin-bottom: 4px;
}

.audit-log__input {
  width: 190px;
}

.audit-log__input-sm {
  width: 130px;
}

.audit-log__input-xs {
  width: 90px;
}

.audit-log__range {
  width: 380px;
}

.audit-log__actor {
  display: flex;
  flex-direction: column;
  line-height: 1.4;
}

.audit-log__actor-name {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.audit-log__section {
  margin-top: 16px;
}

.audit-log__section h4 {
  margin: 0 0 8px;
  font-size: 13px;
  color: var(--el-text-color-regular);
}

.audit-log__json {
  margin: 0;
  padding: 10px 12px;
  max-height: 240px;
  overflow: auto;
  border-radius: 6px;
  background: var(--el-fill-color-light);
  font-size: 12px;
  line-height: 1.7;
  white-space: pre-wrap;
  word-break: break-all;
}
</style>
