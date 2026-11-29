<script setup lang="ts">
import { computed, ref } from 'vue'

import { fetchAdminAccountDetail, fetchAdminAccounts, updateAdminAccountStatus } from '@/api/modules/account'
import DataTable from '@/components/DataTable.vue'
import { describeApiError, usePagedList } from '@/composables/usePagedList'
import { useWriteAction } from '@/composables/useWriteAction'
import type { AdminAccountDetail, AdminAccountQuery, AdminAccountVO } from '@/types/account'
import type { DataTableColumn } from '@/types/table'
import { formatServerDateTime, formatText } from '@/utils/format'
import { accountRoleLabel, accountRoleTagType, shopStatusTagType } from '@/utils/labels'

/**
 * 账号管理。
 *
 * 真实接口：`GET /api/v1/admin/accounts`（列表）、`GET /admin/accounts/{id}`（详情）、
 * `POST /admin/accounts/{id}/status`（禁用/启用）。
 *
 * 边界：
 * - 详情只给"账号状态 + 店铺归属 + 业务计数"，不含手机号、证件、地址明细；
 * - 禁用/启用由后端拒绝"禁用自己与其他管理员"，前端不重复实现该规则，只如实展示 403/409；
 * - 角色按后端返回的 `roles` 数组逐个展示，不取"主角色"，不据角色推断任何权限。
 */
const roleOptions = [
  { value: '', label: '全部角色' },
  { value: 'admin', label: '管理员' },
  { value: 'artisan', label: '匠人' },
  { value: 'customer', label: '顾客' },
]

const statusOptions = [
  { value: '', label: '全部状态' },
  { value: 'active', label: '正常' },
  { value: 'disabled', label: '已禁用' },
]

const columns: DataTableColumn[] = [
  { prop: 'userNo', label: '用户编号', width: 130 },
  { prop: 'nickname', label: '昵称', minWidth: 140 },
  { prop: 'roles', label: '角色', width: 170, slot: true },
  { prop: 'statusText', label: '状态', width: 100, slot: true },
  { prop: 'isTest', label: '账号类型', width: 100, slot: true },
  { prop: 'shopCount', label: '店铺数', width: 90, align: 'right' },
  { prop: 'lastLoginAt', label: '最近登录', width: 150, slot: true },
  { prop: 'createdAt', label: '注册时间', width: 150, slot: true },
  { prop: 'actions', label: '操作', width: 150, slot: true },
]

const roleFilter = ref('')
const statusFilter = ref('')
/** '' = 不限；'true' = 只看测试号；'false' = 只看正式号 */
const isTestFilter = ref('')
const keywordInput = ref('')

/** 有筛选条件时的空态与"库里本来就没有数据"区分开。 */
const emptyText = computed(() =>
  roleFilter.value || statusFilter.value || isTestFilter.value ||
    keywordInput.value.trim()
    ? '没有符合条件的账号'
    : '暂无账号数据',
)

const { rows, total, page, pageSize, loading, error, load, search, setPage, setPageSize } =
  usePagedList<AdminAccountVO, AdminAccountQuery>({
    fetcher: fetchAdminAccounts,
    buildQuery: (currentPage, currentPageSize) => {
      const query: AdminAccountQuery = { page: currentPage, page_size: currentPageSize }
      if (roleFilter.value) {
        query.role = roleFilter.value
      }
      if (statusFilter.value) {
        query.status = statusFilter.value
      }
      if (isTestFilter.value) {
        query.is_test = isTestFilter.value === 'true'
      }
      const keyword = keywordInput.value.trim()
      if (keyword) {
        query.keyword = keyword
      }
      return query
    },
  })

function handleReset(): void {
  roleFilter.value = ''
  statusFilter.value = ''
  isTestFilter.value = ''
  keywordInput.value = ''
  search()
}

function roleList(row: AdminAccountVO): string[] {
  return Array.isArray(row.roles) ? row.roles : []
}

/* ---------------- 详情（W7 补口） ---------------- */

const drawerVisible = ref(false)
const detail = ref<AdminAccountDetail | null>(null)
const detailLoading = ref(false)
const detailError = ref<string | null>(null)

async function openDetail(row: AdminAccountVO): Promise<void> {
  drawerVisible.value = true
  detail.value = null
  detailError.value = null
  detailLoading.value = true
  try {
    detail.value = await fetchAdminAccountDetail(row.id)
  } catch (cause) {
    detailError.value = describeApiError(cause)
  } finally {
    detailLoading.value = false
  }
}

/* ---------------- 写操作（W6-1） ---------------- */

const { submitting, error: writeError, run } = useWriteAction()

/** 禁用 / 启用。目标状态由当前状态取反，不接受页面自定义。 */
async function toggleStatus(row: AdminAccountVO): Promise<void> {
  const to = row.status === 'active' ? 'disabled' : 'active'
  const ok = await run(
    () => updateAdminAccountStatus(row.id, { status: to }),
    {
      title: to === 'disabled' ? '禁用账号' : '启用账号',
      confirm:
        to === 'disabled'
          ? `确认禁用「${row.nickname || row.userNo}」？该账号将立即失去访问权限（缓存窗口内最长 5 分钟生效）。`
          : `确认启用「${row.nickname || row.userNo}」？`,
      success: to === 'disabled' ? '已禁用' : '已启用',
      danger: to === 'disabled',
    },
  )
  if (ok) {
    await load()
  }
}
</script>

<template>
  <div class="account-list">
    <el-card shadow="never">
      <template #header>
        <div class="account-list__header">
          <span>账号管理</span>
          <span class="account-list__hint">
            数据来自 <code>GET /api/v1/admin/accounts</code>；后端不返回手机号与证件，本页也不请求。
            禁用 / 启用走 <code>POST /admin/accounts/{id}/status</code>（ADMIN + step-up）。
          </span>
        </div>
      </template>

      <el-form :inline="true" class="account-list__filters" @submit.prevent="search">
        <el-form-item label="角色">
          <el-select v-model="roleFilter" class="account-list__select" placeholder="全部角色">
            <el-option
              v-for="option in roleOptions"
              :key="option.value"
              :label="option.label"
              :value="option.value"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="statusFilter" class="account-list__select-sm" placeholder="全部状态">
            <el-option
              v-for="option in statusOptions"
              :key="option.value"
              :label="option.label"
              :value="option.value"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="类型">
          <el-select v-model="isTestFilter" class="account-list__select-sm" placeholder="不限">
            <el-option label="不限" value="" />
            <el-option label="正式账号" value="false" />
            <el-option label="测试账号" value="true" />
          </el-select>
        </el-form-item>
        <el-form-item label="关键词">
          <el-input
            v-model="keywordInput"
            class="account-list__input"
            placeholder="用户编号 / 昵称"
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
        class="account-list__write-error"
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
        error-title="账号列表加载失败"
        @update:page="setPage"
        @update:page-size="setPageSize"
        @retry="load"
      >
        <template #cell-roles="{ row }">
          <div class="account-list__roles">
            <el-tag
              v-for="role in roleList(row)"
              :key="role"
              :type="accountRoleTagType(role)"
              size="small"
              effect="plain"
            >
              {{ accountRoleLabel(role) }}
            </el-tag>
            <span v-if="roleList(row).length === 0">—</span>
          </div>
        </template>

        <template #cell-statusText="{ row }">
          <el-tag :type="row.status === 'active' ? 'success' : 'danger'" size="small" effect="light">
            {{ formatText(row.statusText) }}
          </el-tag>
        </template>

        <template #cell-isTest="{ row }">
          <el-tag v-if="row.isTest" type="info" size="small" effect="plain">测试账号</el-tag>
          <span v-else>正式账号</span>
        </template>

        <template #cell-lastLoginAt="{ row }">
          {{ formatServerDateTime(row.lastLoginAt) }}
        </template>

        <template #cell-createdAt="{ row }">
          {{ formatServerDateTime(row.createdAt) }}
        </template>

        <template #cell-actions="{ row }">
          <el-button link type="primary" @click="openDetail(row)">详情</el-button>
          <el-button
            link
            :type="row.status === 'active' ? 'danger' : 'primary'"
            :loading="submitting"
            @click="toggleStatus(row)"
          >
            {{ row.status === 'active' ? '禁用' : '启用' }}
          </el-button>
        </template>
      </DataTable>
    </el-card>

    <el-drawer v-model="drawerVisible" title="用户详情" size="560px">
      <el-alert v-if="detailError" type="error" :closable="false" show-icon :title="detailError" />
      <el-skeleton v-else-if="detailLoading" :rows="5" animated />

      <template v-else-if="detail">
        <el-descriptions :column="2" border size="small">
          <el-descriptions-item label="用户编号">{{ detail.userNo }}</el-descriptions-item>
          <el-descriptions-item label="昵称">{{ formatText(detail.nickname) }}</el-descriptions-item>
          <el-descriptions-item label="状态">
            <el-tag :type="detail.status === 'active' ? 'success' : 'danger'" size="small" effect="light">
              {{ formatText(detail.statusText) }}
            </el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="账号类型">
            {{ detail.isTest ? '测试账号' : '正式账号' }}
          </el-descriptions-item>
          <el-descriptions-item label="角色" :span="2">
            <div class="account-list__roles">
              <el-tag
                v-for="role in detail.roles"
                :key="role"
                :type="accountRoleTagType(role)"
                size="small"
                effect="plain"
              >
                {{ accountRoleLabel(role) }}
              </el-tag>
              <span v-if="detail.roles.length === 0">—</span>
            </div>
          </el-descriptions-item>
          <el-descriptions-item label="最近登录">
            {{ formatServerDateTime(detail.lastLoginAt) }}
          </el-descriptions-item>
          <el-descriptions-item label="注册时间">
            {{ formatServerDateTime(detail.createdAt) }}
          </el-descriptions-item>
        </el-descriptions>

        <h4 class="account-list__section">业务概览</h4>
        <div class="account-list__counts">
          <div class="account-list__count">
            <span class="account-list__count-label">订单（买家）</span>
            <span class="account-list__count-value">{{ detail.orderCount }}</span>
          </div>
          <div class="account-list__count">
            <span class="account-list__count-label">售后申请</span>
            <span class="account-list__count-value">{{ detail.aftersaleCount }}</span>
          </div>
          <div class="account-list__count">
            <span class="account-list__count-label">评价</span>
            <span class="account-list__count-value">{{ detail.reviewCount }}</span>
          </div>
          <div class="account-list__count">
            <span class="account-list__count-label">收货地址</span>
            <span class="account-list__count-value">{{ detail.addressCount }}</span>
          </div>
        </div>

        <h4 class="account-list__section">店铺归属（{{ detail.shops.length }}）</h4>
        <el-table v-if="detail.shops.length > 0" :data="detail.shops" border size="small">
          <el-table-column prop="shopNo" label="店铺编号" width="130" />
          <el-table-column prop="name" label="店铺名" min-width="150" />
          <el-table-column prop="levelCode" label="等级" width="100" />
          <el-table-column label="状态" width="100">
            <template #default="{ row }">
              <el-tag :type="shopStatusTagType(row.status)" size="small" effect="light">
                {{ row.status }}
              </el-tag>
            </template>
          </el-table-column>
        </el-table>
        <p v-else class="account-list__muted">该账号不是任何店铺的店主。</p>

        <p class="account-list__muted account-list__privacy">
          后台不返回手机号、证件与地址明细；需要联系用户请走客服流程。
        </p>
      </template>
    </el-drawer>
  </div>
</template>

<style scoped>
.account-list {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.account-list__header {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.account-list__hint {
  font-size: 12px;
  font-weight: normal;
  color: var(--el-text-color-secondary);
}

.account-list__filters {
  margin-bottom: 4px;
}

.account-list__select {
  width: 140px;
}

.account-list__select-sm {
  width: 120px;
}

.account-list__input {
  width: 200px;
}

.account-list__write-error {
  margin-bottom: 12px;
}

.account-list__roles {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
}

.account-list__section {
  margin: 16px 0 8px;
}

.account-list__counts {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(110px, 1fr));
  gap: 12px;
}

.account-list__count {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 10px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
}

.account-list__count-label {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.account-list__count-value {
  font-size: 18px;
  font-weight: 600;
}

.account-list__muted {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.account-list__privacy {
  margin-top: 16px;
}
</style>
