<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'

import { fetchAdminProductPage } from '@/api/modules/product'
import DataTable from '@/components/DataTable.vue'
import { describeApiError } from '@/composables/usePagedList'
import type { AdminProductQuery, ProductManageVO } from '@/types/product'
import type { DataTableColumn } from '@/types/table'
import { formatMoney, formatStockMode, formatText } from '@/utils/format'
import { productStatusLabel, productStatusTagType } from '@/utils/labels'
import { onHttpEvent } from '@/utils/httpEvents'

/**
 * 作品管理与审核 · 只读列表（W0 第一条真实接口）。
 *
 * 真实调用：`GET /api/v1/admin/products`
 * 参数严格按后端 `@RequestParam`：`status` / `keyword` / `shopId` / `page` / `page_size`。
 * 不提供后端没有的筛选（没有时间区间、没有审核人、没有渠道），也没有任何本地 mock 兜底。
 *
 * 本轮不实现审核写操作（通过 / 驳回）：那是下一轮的范围，
 * 这里放按钮就等于给出一个点了没反应或越权的功能。
 * 详情入口对应真实接口 `GET /admin/products/{id}`（W2 接入）。
 */
const router = useRouter()

function openDetail(row: ProductManageVO): void {
  void router.push({ name: 'product-audit-detail', params: { id: row.id } })
}

const columns: DataTableColumn[] = [
  { prop: 'productNo', label: '作品编号', width: 150 },
  { prop: 'title', label: '作品标题', minWidth: 200 },
  { prop: 'shopName', label: '所属店铺', width: 150 },
  { prop: 'price', label: '售价', width: 130, align: 'right', slot: true },
  { prop: 'statusText', label: '状态', width: 100, slot: true },
  { prop: 'inventory', label: '库存', width: 120, slot: true },
  { prop: 'submittedAt', label: '提审时间', width: 150, slot: true },
  { prop: 'updatedAt', label: '更新时间', width: 150 },
  { prop: 'rejectReason', label: '驳回原因', minWidth: 180, slot: true },
  { prop: 'actions', label: '操作', width: 90, slot: true },
]

const statusOptions = [
  { value: '', label: '全部状态' },
  { value: 'pending', label: '待审核' },
  { value: 'on_sale', label: '在售' },
  { value: 'off_shelf', label: '已下架' },
  { value: 'rejected', label: '已驳回' },
  { value: 'draft', label: '草稿' },
]

/**
 * 默认不传 status，与后端 `@RequestParam(required=false) String status`（空 = 全部）保持一致。
 * 这样首屏不会因为"待审为 0"看起来像接口没通；要审队列把状态切到"待审核"即可。
 */
const statusFilter = ref('')
const keywordInput = ref('')
const shopIdInput = ref('')

/** 有筛选条件时的空态与"库里本来就没有数据"区分开。 */
const emptyText = computed(() =>
  statusFilter.value ||
    keywordInput.value.trim() ||
    shopIdInput.value.trim()
    ? '没有符合条件的作品'
    : '暂无作品数据',
)

const rows = ref<ProductManageVO[]>([])
const total = ref(0)
const page = ref(1)
const pageSize = ref(20)
const loading = ref(false)
const error = ref<string | null>(null)

let offConflict: (() => void) | undefined

async function load(): Promise<void> {
  loading.value = true
  error.value = null

  const query: AdminProductQuery = { page: page.value, page_size: pageSize.value }
  if (statusFilter.value) {
    query.status = statusFilter.value
  }
  const keyword = keywordInput.value.trim()
  if (keyword) {
    query.keyword = keyword
  }
  const shopIdRaw = shopIdInput.value.trim()
  if (shopIdRaw) {
    const parsed = Number(shopIdRaw)
    if (!Number.isInteger(parsed) || parsed <= 0) {
      error.value = '店铺 ID 必须是正整数'
      rows.value = []
      total.value = 0
      loading.value = false
      return
    }
    query.shopId = parsed
  }

  try {
    const result = await fetchAdminProductPage(query)
    rows.value = result.list
    total.value = result.total
    // 页码越界（数据被他人改动后总数变少）：回退到第一页再取一次，最多一次
    if (result.list.length === 0 && result.total > 0 && page.value > 1) {
      page.value = 1
      const retried = await fetchAdminProductPage({ ...query, page: 1 })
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
  shopIdInput.value = ''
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

onMounted(() => {
  offConflict = onHttpEvent('conflict', () => {
    // 409/40901：说明列表数据已被他人改动，直接重取当前页
    void load()
  })
  void load()
})

onBeforeUnmount(() => {
  offConflict?.()
})
</script>

<template>
  <div class="product-audit">
    <el-card shadow="never">
      <template #header>
        <div class="product-audit__header">
          <span>作品管理与审核</span>
          <span class="product-audit__hint">
            数据来自 <code>GET /api/v1/admin/products</code>，跨店铺；本轮只读，审核操作为下一轮范围。
          </span>
        </div>
      </template>

      <el-form :inline="true" class="product-audit__filters" @submit.prevent="handleSearch">
        <el-form-item label="状态">
          <el-select v-model="statusFilter" class="product-audit__select" placeholder="全部状态">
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
            class="product-audit__input"
            placeholder="标题 / 作品编号 / 店铺名"
            clearable
            @keyup.enter="handleSearch"
          />
        </el-form-item>
        <el-form-item label="店铺 ID">
          <el-input
            v-model="shopIdInput"
            class="product-audit__input-sm"
            placeholder="可选"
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
        :empty-text="emptyText"
        error-title="作品列表加载失败"
        @update:page="handlePageChange"
        @update:page-size="handlePageSizeChange"
        @retry="load"
      >
        <template #cell-price="{ row }">
          {{ formatMoney(row.price) }}
        </template>

        <template #cell-statusText="{ row }">
          <el-tag :type="productStatusTagType(row.status)" size="small" effect="light">
            {{ row.statusText ?? productStatusLabel(row.status) }}
          </el-tag>
        </template>

        <template #cell-inventory="{ row }">
          {{ formatStockMode(row.stockMode, row.inventory) }}
        </template>

        <template #cell-submittedAt="{ row }">
          {{ formatText(row.submittedAt) }}
        </template>

        <template #cell-rejectReason="{ row }">
          {{ formatText(row.rejectReason) }}
        </template>

        <template #cell-actions="{ row }">
          <el-button link type="primary" @click="openDetail(row)">详情</el-button>
        </template>
      </DataTable>
    </el-card>
  </div>
</template>

<style scoped>
.product-audit {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.product-audit__header {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.product-audit__hint {
  font-size: 12px;
  font-weight: normal;
  color: var(--el-text-color-secondary);
}

.product-audit__filters {
  margin-bottom: 4px;
}

.product-audit__select {
  width: 160px;
}

.product-audit__input {
  width: 220px;
}

.product-audit__input-sm {
  width: 120px;
}
</style>
