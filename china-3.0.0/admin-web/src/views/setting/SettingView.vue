<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'

import {
  fetchAdminSettingAudit,
  fetchAdminSettings,
  resetAdminSettings,
  updateAdminSettings,
} from '@/api/modules/setting'
import { describeApiError } from '@/composables/usePagedList'
import { useWriteAction } from '@/composables/useWriteAction'
import type { SettingAuditVO, SettingItemVO, SettingSnapshotVO } from '@/types/setting'
import { formatServerDateTime, formatText } from '@/utils/format'
import { SETTING_GROUP_ORDER, settingGroupLabel } from '@/utils/labels'

/**
 * 平台设置 · 只读快照。
 *
 * 真实接口：
 * - `GET /api/v1/admin/settings`（快照：values + items + total + persisted）
 * - `GET /api/v1/admin/settings/{key}/audit?limit=20`（单键变更记录，只读）
 *
 * 严格边界：
 * 写操作（W6-1）：`PATCH /admin/settings`（单键/多键批量保存）与 `POST /admin/settings/reset`（恢复默认，高危）；
 * 保存走"只提交改动键"，避免把未展示的键一起覆盖；重置必须二次确认。
 * - 页面必须区分三件事：库里有没有值（source）、业务代码是否读取该键、业务是否真按该值执行。
 *   本页只能展示第一件事，因此文案里不出现"已生效"三个字；
 * - 参数键是后端 `SettingSchema` 的白名单，前端不新增键、不推断语义。
 */
const snapshot = ref<SettingSnapshotVO | null>(null)
const loading = ref(false)
const error = ref<string | null>(null)
const activeGroup = ref('')

const auditVisible = ref(false)
const auditLoading = ref(false)
const auditError = ref<string | null>(null)
const auditKey = ref('')
const auditLabel = ref('')
const auditRows = ref<SettingAuditVO[]>([])

const groupOrder = [...SETTING_GROUP_ORDER] as string[]

const groups = computed(() => {
  const map = new Map<string, SettingItemVO[]>()
  for (const item of snapshot.value?.items ?? []) {
    const code = item.groupCode || 'unknown'
    const list = map.get(code)
    if (list) {
      list.push(item)
    } else {
      map.set(code, [item])
    }
  }
  const codes = [...map.keys()].sort((a, b) => {
    const indexA = groupOrder.indexOf(a)
    const indexB = groupOrder.indexOf(b)
    return (indexA < 0 ? groupOrder.length : indexA) - (indexB < 0 ? groupOrder.length : indexB)
  })
  return codes.map((code) => ({
    code,
    label: settingGroupLabel(code),
    rows: map.get(code) ?? [],
  }))
})

/** 值渲染：布尔原样给 true/false，不做"开启/关闭"这类会被误读成"已生效"的措辞。 */
function formatValue(item: SettingItemVO): string {
  const value = item.value
  if (value === null || value === undefined || value === '') {
    return '—'
  }
  if (item.valueType === 'boolean') {
    return value === true ? 'true' : 'false'
  }
  return String(value)
}

function formatRange(item: SettingItemVO): string {
  if (item.options && item.options.length > 0) {
    return item.options.join(' / ')
  }
  if (item.min !== null && item.max !== null) {
    return `${item.min} – ${item.max}`
  }
  return '—'
}

function sourceTagType(source: string): 'success' | 'info' {
  return source === 'db' ? 'success' : 'info'
}

function sourceText(source: string): string {
  return source === 'db' ? '库中已配置' : '代码默认值（未落库）'
}

async function load(): Promise<void> {
  loading.value = true
  error.value = null
  try {
    snapshot.value = await fetchAdminSettings()
    const first = groups.value[0]
    activeGroup.value = first ? first.code : ''
  } catch (cause) {
    snapshot.value = null
    error.value = describeApiError(cause)
  } finally {
    loading.value = false
  }
}

async function openAudit(item: SettingItemVO): Promise<void> {
  auditKey.value = item.key
  auditLabel.value = item.label
  auditRows.value = []
  auditError.value = null
  auditVisible.value = true
  auditLoading.value = true
  try {
    auditRows.value = await fetchAdminSettingAudit(item.key, 20)
  } catch (cause) {
    auditError.value = describeApiError(cause)
  } finally {
    auditLoading.value = false
  }
}

/* ---------------- 写操作（W6-1） ---------------- */

const { submitting, error: writeError, run } = useWriteAction()

const editVisible = ref(false)
const editing = ref<SettingItemVO | null>(null)
const editError = ref<string | null>(null)
// 三种输入分开存：模板里的 v-model 必须是可赋值的具体类型，
// 用 `union` + `as` 强转在模板编译期不成立（踩过），因此按 valueType 各用各的 ref。
const editBool = ref(false)
const editNum = ref(0)
const editText = ref('')

function openEdit(item: SettingItemVO): void {
  editing.value = item
  editError.value = null
  editBool.value = Boolean(item.value)
  editNum.value = Number(item.value ?? 0)
  editText.value = item.value === null || item.value === undefined ? '' : String(item.value)
  editVisible.value = true
}

async function submitEdit(): Promise<void> {
  const item = editing.value
  if (!item) {
    return
  }
  let value: unknown
  if (item.valueType === 'boolean') {
    value = editBool.value
  } else if (item.valueType === 'number') {
    const num = Number(editNum.value)
    if (!Number.isFinite(num)) {
      editError.value = '请输入合法数字'
      return
    }
    if (item.min !== null && num < item.min) {
      editError.value = `不能小于 ${item.min}`
      return
    }
    if (item.max !== null && num > item.max) {
      editError.value = `不能大于 ${item.max}`
      return
    }
    value = num
  } else {
    value = editText.value
  }
  editError.value = null
  const ok = await run(() => updateAdminSettings({ [item.key]: value }), {
    success: `已保存「${item.label}」`,
  })
  if (ok) {
    editVisible.value = false
    await load()
  }
}

async function doReset(): Promise<void> {
  const ok = await run(() => resetAdminSettings(), {
    title: '恢复出厂默认',
    confirm: '确认把全部已落库参数重置为出厂默认？该操作影响全平台，且会写入变更审计。',
    success: '已恢复默认值',
    danger: true,
  })
  if (ok) {
    await load()
  }
}

onMounted(load)
</script>

<template>
  <div class="setting-view">
    <el-card shadow="never">
      <template #header>
        <div class="setting-view__header">
          <span>平台设置</span>
          <span class="setting-view__hint">
            数据来自 <code>GET /api/v1/admin/settings</code>；
            单键修改走 <code>PATCH /admin/settings</code>，重置走 <code>POST /admin/settings/reset</code>（ADMIN + step-up）。
          </span>
          <el-button type="danger" plain :loading="submitting" @click="doReset">恢复默认</el-button>
        </div>
      </template>

      <el-alert
        type="warning"
        :closable="false"
        show-icon
        title="只读视图：配置存在 ≠ 业务已生效"
        description="「库中已配置」只表示 platform_setting 表里有该键的覆盖值；「代码默认值（未落库）」表示当前展示的是后端白名单里的出厂默认值。两者都不代表业务逻辑已经按该值执行——是否真正执行取决于对应业务代码是否读取该键，本页无法判定。"
      />

      <el-alert
        v-if="writeError"
        class="setting-view__write-error"
        type="error"
        :closable="false"
        show-icon
        :title="writeError"
      />

      <el-skeleton v-if="loading" class="setting-view__skeleton" :rows="6" animated />

      <el-result
        v-else-if="error"
        icon="error"
        title="平台设置加载失败"
        :sub-title="error"
      >
        <template #extra>
          <el-button type="primary" @click="load">重试</el-button>
        </template>
      </el-result>

      <template v-else-if="snapshot">
        <p class="setting-view__summary">
          共 <strong>{{ snapshot.total }}</strong> 项参数，其中
          <strong>{{ snapshot.persisted }}</strong> 项已在库中覆盖，其余为代码默认值。
        </p>

        <el-tabs v-model="activeGroup">
          <el-tab-pane
            v-for="group in groups"
            :key="group.code"
            :label="`${group.label}（${group.rows.length}）`"
            :name="group.code"
          >
            <el-table :data="group.rows" border size="small">
              <el-table-column prop="label" label="参数名称" min-width="180" show-overflow-tooltip />
              <el-table-column prop="key" label="参数键" width="200" show-overflow-tooltip />
              <el-table-column label="当前值" width="140">
                <template #default="scope">{{ formatValue(scope.row) }}</template>
              </el-table-column>
              <el-table-column label="来源" width="150">
                <template #default="scope">
                  <el-tag :type="sourceTagType(scope.row.source)" size="small" effect="plain">
                    {{ sourceText(scope.row.source) }}
                  </el-tag>
                </template>
              </el-table-column>
              <el-table-column label="取值范围 / 可选值" min-width="160" show-overflow-tooltip>
                <template #default="scope">{{ formatRange(scope.row) }}</template>
              </el-table-column>
              <el-table-column label="更新时间" width="150">
                <template #default="scope">
                  {{ formatServerDateTime(scope.row.updatedAt) }}
                </template>
              </el-table-column>
              <el-table-column label="操作" width="160">
                <template #default="scope">
                  <el-button link type="primary" @click="openEdit(scope.row)">修改</el-button>
                  <el-button link type="primary" @click="openAudit(scope.row)">变更记录</el-button>
                </template>
              </el-table-column>
              <template #empty>
                <el-empty description="该分组暂无参数" :image-size="60" />
              </template>
            </el-table>
          </el-tab-pane>
        </el-tabs>

        <p class="setting-view__footnote">
          参数键由后端 <code>SettingSchema</code> 白名单定义，前端不能新增键，也不能修改取值。
        </p>
      </template>
    </el-card>

    <el-drawer v-model="auditVisible" :title="`变更记录 · ${auditLabel}`" size="560px">
      <p class="setting-view__audit-key">参数键：{{ auditKey }}</p>
      <el-skeleton v-if="auditLoading" :rows="4" animated />
      <el-alert v-else-if="auditError" type="error" :closable="false" show-icon :title="auditError" />
      <el-table v-else-if="auditRows.length" :data="auditRows" border size="small">
        <el-table-column label="时间" width="150">
          <template #default="scope">{{ formatServerDateTime(scope.row.createdAt) }}</template>
        </el-table-column>
        <el-table-column label="变更前" min-width="120">
          <template #default="scope">{{ formatText(scope.row.oldValue, '（首次写入）') }}</template>
        </el-table-column>
        <el-table-column label="变更后" min-width="120">
          <template #default="scope">{{ formatText(scope.row.newValue) }}</template>
        </el-table-column>
        <el-table-column label="操作人" width="100">
          <template #default="scope">
            {{ scope.row.actorUserId === null ? '—' : `#${scope.row.actorUserId}` }}
          </template>
        </el-table-column>
      </el-table>
      <el-empty v-else description="该参数没有变更记录" :image-size="60" />
    </el-drawer>

    <el-dialog v-model="editVisible" title="修改参数" width="480px">
      <el-alert
        v-if="editError || writeError"
        class="setting-view__write-error"
        type="error"
        :closable="false"
        show-icon
        :title="editError || writeError || ''"
      />
      <el-form v-if="editing" label-width="96px">
        <el-form-item label="参数名称">{{ editing.label }}</el-form-item>
        <el-form-item label="参数键"><code>{{ editing.key }}</code></el-form-item>
        <el-form-item label="取值范围">{{ formatRange(editing) }}</el-form-item>
        <el-form-item label="新值">
          <el-switch v-if="editing.valueType === 'boolean'" v-model="editBool" />
          <el-input-number
            v-else-if="editing.valueType === 'number'"
            v-model="editNum"
            :controls="false"
          />
          <el-select
            v-else-if="editing.valueType === 'enum' && editing.options"
            v-model="editText"
          >
            <el-option v-for="opt in editing.options" :key="opt" :label="opt" :value="opt" />
          </el-select>
          <el-input v-else v-model="editText" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="editVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitEdit">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.setting-view__write-error {
  margin: 12px 0;
}

.setting-view__header {
  display: flex;
  flex-direction: column;
  gap: 4px;
  align-items: flex-start;
}

.setting-view {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.setting-view__header {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.setting-view__hint {
  font-size: 12px;
  font-weight: normal;
  color: var(--el-text-color-secondary);
}

.setting-view__skeleton {
  margin-top: 16px;
}

.setting-view__summary {
  margin: 16px 0 0;
  font-size: 13px;
  color: var(--el-text-color-regular);
}

.setting-view__footnote {
  margin: 12px 0 0;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.setting-view__audit-key {
  margin: 0 0 12px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
</style>
