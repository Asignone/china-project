<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'

import {
  createAdminCategory,
  deleteAdminCategory,
  fetchAdminCategories,
  setAdminCategoryEnabled,
  updateAdminCategory,
} from '@/api/modules/admin-ops'
import { describeApiError } from '@/composables/usePagedList'
import { useWriteAction } from '@/composables/useWriteAction'
import type { AdminCategory, CategoryCreatePayload, CategoryType } from '@/types/ops'
import { formatServerDateTime, formatText } from '@/utils/format'
import { categoryTypeLabel } from '@/utils/labels'

/**
 * 商品类目管理（场景 / 工艺 / 工艺细分 / 产区 / 器形）。
 *
 * 迁移自小程序 `admin-category`：那边把整棵类目树存在 `wx.storage`，
 * 而 C 端 `GET /catalog/categories` 读的是 `catalog_category` 表——两边长期不一致。
 * 本页直接读写该表，C 端刷新即生效。
 *
 * 三条硬规则（后端强制，前端只是把原因展示出来）：
 * 1. `category_type` 不可改（既有外键按类型解释含义）；
 * 2. `craft_sub` 必须挂在 `craft` 父类目下；
 * 3. 有子类目或被作品/店铺引用 → 不能删，只能停用。
 */
const categories = ref<AdminCategory[]>([])
const loading = ref(false)
const error = ref<string | null>(null)
const typeFilter = ref<CategoryType | ''>('')
const keyword = ref('')

const { submitting, error: writeError, run } = useWriteAction()

const typeOptions: Array<{ value: CategoryType; label: string }> = [
  { value: 'scene', label: '场景' },
  { value: 'craft', label: '工艺' },
  { value: 'craft_sub', label: '工艺细分' },
  { value: 'region', label: '产区' },
  { value: 'vessel', label: '器形' },
]

const parentMap = computed(() => {
  const map = new Map<number, string>()
  for (const item of categories.value) {
    map.set(item.id, item.name)
  }
  return map
})

/** craft_sub 的可选父类目：只有 craft 类型可以当父级。 */
const craftOptions = computed(() =>
  categories.value.filter((item) => item.categoryType === 'craft'),
)

const filtered = computed(() => {
  const word = keyword.value.trim()
  return categories.value.filter((item) => {
    if (typeFilter.value && item.categoryType !== typeFilter.value) {
      return false
    }
    if (word && !item.name.includes(word) && !item.categoryCode.includes(word)) {
      return false
    }
    return true
  })
})

const summary = computed(() => {
  const result: Record<string, number> = {}
  for (const option of typeOptions) {
    result[option.value] = categories.value.filter(
      (item) => item.categoryType === option.value,
    ).length
  }
  return result
})

const dialogVisible = ref(false)
const editingId = ref<number | null>(null)
const form = reactive({
  category_code: '',
  category_type: 'scene' as CategoryType,
  name: '',
  parent_id: undefined as number | undefined,
  sort_no: 1,
  description: '',
  icon: '',
})

async function load(): Promise<void> {
  loading.value = true
  error.value = null
  try {
    categories.value = await fetchAdminCategories()
  } catch (cause) {
    categories.value = []
    error.value = describeApiError(cause)
  } finally {
    loading.value = false
  }
}

function openCreate(): void {
  editingId.value = null
  form.category_code = ''
  form.category_type = typeFilter.value || 'scene'
  form.name = ''
  form.parent_id = undefined
  form.sort_no = 1
  form.description = ''
  form.icon = ''
  dialogVisible.value = true
}

function openEdit(row: AdminCategory): void {
  editingId.value = row.id
  form.category_code = row.categoryCode
  form.category_type = row.categoryType
  form.name = row.name
  form.parent_id = row.parentId ?? undefined
  form.sort_no = row.sortNo
  form.description = row.description
  form.icon = row.icon
  dialogVisible.value = true
}

async function submit(): Promise<void> {
  if (editingId.value === null) {
    const payload: CategoryCreatePayload = {
      category_code: form.category_code.trim(),
      category_type: form.category_type,
      name: form.name.trim(),
      sort_no: form.sort_no,
      description: form.description.trim() || undefined,
      icon: form.icon.trim() || undefined,
    }
    if (form.category_type === 'craft_sub' && form.parent_id) {
      payload.parent_id = form.parent_id
    }
    const ok = await run(() => createAdminCategory(payload), {
      title: '新增类目',
      success: '已新增（C 端刷新后可见）',
    })
    if (ok) {
      dialogVisible.value = false
      await load()
    }
    return
  }

  const ok = await run(
    () =>
      updateAdminCategory(editingId.value!, {
        name: form.name.trim(),
        sort_no: form.sort_no,
        description: form.description.trim(),
        icon: form.icon.trim(),
      }),
    { title: '修改类目', success: '已保存' },
  )
  if (ok) {
    dialogVisible.value = false
    await load()
  }
}

async function toggleEnabled(row: AdminCategory): Promise<void> {
  const next = !row.enabled
  const ok = await run(() => setAdminCategoryEnabled(row.id, next), {
    title: next ? '启用类目' : '停用类目',
    confirm: next
      ? `确认启用「${row.name}」？启用后 C 端类目字典会重新返回它。`
      : `确认停用「${row.name}」？停用后 C 端不再展示，但既有作品的外键保留（不迁移数据）。`,
    success: next ? '已启用' : '已停用',
  })
  if (ok) {
    await load()
  }
}

async function remove(row: AdminCategory): Promise<void> {
  const ok = await run(() => deleteAdminCategory(row.id), {
    title: '删除类目',
    confirm: `确认删除「${row.name}」？有子类目或被引用时后端会拒绝并给出原因。`,
    success: '已删除',
    danger: true,
  })
  if (ok) {
    await load()
  }
}

/** 引用了就不能删——按钮直接禁用，避免用户点了才看到 409。 */
function deleteDisabled(row: AdminCategory): boolean {
  return row.childCount > 0 || row.refCount > 0
}

onMounted(load)
</script>

<template>
  <div class="category">
    <el-card shadow="never">
      <template #header>
        <div class="category__header">
          <span>类目字典</span>
          <span class="category__hint">
            数据来自 <code>GET /api/v1/admin/categories</code>，直接读写 <code>catalog_category</code>；
            C 端 <code>GET /catalog/categories</code> 读同一张表，改完刷新即生效。
          </span>
        </div>
      </template>

      <div class="category__metrics">
        <div v-for="option in typeOptions" :key="option.value" class="category__metric">
          <span class="category__metric-label">{{ option.label }}</span>
          <span class="category__metric-value">{{ summary[option.value] ?? 0 }}</span>
        </div>
      </div>

      <div class="category__toolbar">
        <el-select v-model="typeFilter" class="category__select">
          <el-option label="全部类型" value="" />
          <el-option
            v-for="option in typeOptions"
            :key="option.value"
            :label="option.label"
            :value="option.value"
          />
        </el-select>
        <el-input
          v-model="keyword"
          class="category__input"
          placeholder="类目名称 / 编码"
          clearable
        />
        <el-button :loading="loading" @click="load">刷新</el-button>
        <el-button type="primary" @click="openCreate">新增类目</el-button>
      </div>

      <el-alert v-if="writeError" type="error" :closable="false" show-icon :title="writeError" />
      <el-alert v-if="error" type="error" :closable="false" show-icon :title="error" />

      <el-table v-loading="loading" :data="filtered" border stripe size="default" row-key="id">
        <el-table-column prop="name" label="名称" min-width="160" />
        <el-table-column prop="categoryCode" label="编码" width="160" />
        <el-table-column label="类型" width="110">
          <template #default="{ row }">
            <el-tag size="small" effect="plain">{{ categoryTypeLabel(row.categoryType) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="父类目" width="140">
          <template #default="{ row }">
            {{ row.parentId ? formatText(parentMap.get(row.parentId)) : '—' }}
          </template>
        </el-table-column>
        <el-table-column prop="sortNo" label="排序" width="80" align="right" />
        <el-table-column label="状态" width="90">
          <template #default="{ row }">
            <el-tag :type="row.enabled ? 'success' : 'info'" size="small" effect="light">
              {{ row.enabled ? '启用' : '停用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="引用" width="90" align="right">
          <template #default="{ row }">
            <span :class="{ 'category__ref-warn': row.refCount > 0 }">{{ row.refCount }}</span>
          </template>
        </el-table-column>
        <el-table-column label="子类目" width="90" align="right">
          <template #default="{ row }">{{ row.childCount }}</template>
        </el-table-column>
        <el-table-column label="更新时间" width="150">
          <template #default="{ row }">{{ formatServerDateTime(row.updatedAt) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="180" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
            <el-button
              link
              :type="row.enabled ? 'warning' : 'primary'"
              :loading="submitting"
              @click="toggleEnabled(row)"
            >
              {{ row.enabled ? '停用' : '启用' }}
            </el-button>
            <el-tooltip
              :disabled="!deleteDisabled(row)"
              content="有子类目或被业务数据引用，不能删除；请改为停用"
              placement="top"
            >
              <span>
                <el-button
                  link
                  type="danger"
                  :disabled="deleteDisabled(row)"
                  :loading="submitting"
                  @click="remove(row)"
                >
                  删除
                </el-button>
              </span>
            </el-tooltip>
          </template>
        </el-table-column>
        <template #empty>
          <el-empty description="没有符合条件的类目" :image-size="72" />
        </template>
      </el-table>
    </el-card>

    <el-dialog
      v-model="dialogVisible"
      :title="editingId === null ? '新增类目' : '编辑类目'"
      width="520px"
    >
      <el-form label-width="96px">
        <el-form-item label="编码">
          <el-input
            v-model="form.category_code"
            :disabled="editingId !== null"
            placeholder="小写字母/数字/下划线，如 tea_set"
            maxlength="64"
          />
        </el-form-item>
        <el-form-item label="类型">
          <el-select v-model="form.category_type" class="category__full" :disabled="editingId !== null">
            <el-option
              v-for="option in typeOptions"
              :key="option.value"
              :label="option.label"
              :value="option.value"
            />
          </el-select>
        </el-form-item>
        <el-form-item v-if="form.category_type === 'craft_sub'" label="父工艺">
          <el-select v-model="form.parent_id" class="category__full" placeholder="必须选择 craft 类型">
            <el-option
              v-for="option in craftOptions"
              :key="option.id"
              :label="option.name"
              :value="option.id"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="名称">
          <el-input v-model="form.name" maxlength="64" show-word-limit />
        </el-form-item>
        <el-form-item label="排序">
          <el-input-number v-model="form.sort_no" :min="0" :max="9999" />
        </el-form-item>
        <el-form-item label="说明">
          <el-input v-model="form.description" type="textarea" :rows="2" maxlength="512" />
        </el-form-item>
        <el-form-item label="图标">
          <el-input v-model="form.icon" maxlength="32" placeholder="可空" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button
          type="primary"
          :loading="submitting"
          :disabled="!form.name.trim() || (editingId === null && !form.category_code.trim())"
          @click="submit"
        >
          保存
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.category {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.category__header {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.category__hint {
  font-size: 12px;
  font-weight: normal;
  color: var(--el-text-color-secondary);
}

.category__metrics {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(110px, 1fr));
  gap: 12px;
  margin-bottom: 16px;
}

.category__metric {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 12px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
}

.category__metric-label {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.category__metric-value {
  font-size: 20px;
  font-weight: 600;
}

.category__toolbar {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 12px;
}

.category__select {
  width: 140px;
}

.category__input {
  width: 220px;
}

.category__full {
  width: 100%;
}

.category__ref-warn {
  color: var(--el-color-warning);
  font-weight: 600;
}
</style>
