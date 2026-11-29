<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'

import {
  createAdminBid,
  createAdminCampaign,
  fetchAdminBids,
  fetchAdminCampaigns,
  fetchAdPositions,
  setAdminBidStatus,
  setAdminCampaignStatus,
  updateAdminBid,
} from '@/api/modules/admin-ops'
import DataTable from '@/components/DataTable.vue'
import { usePagedList } from '@/composables/usePagedList'
import { useWriteAction } from '@/composables/useWriteAction'
import type {
  AdPosition,
  AdminAdCampaign,
  AdminAdQuery,
  AdminBidQuery,
  AdminKeywordBid,
  BidCreatePayload,
  BidUpdatePayload,
} from '@/types/ops'
import type { DataTableColumn } from '@/types/table'
import { formatMoney, formatServerDateTime, formatText } from '@/utils/format'
import {
  adLinkTypeLabel,
  adStatusLabel,
  adStatusTagType,
  bidLandingTypeLabel,
  bidMatchTypeLabel,
} from '@/utils/labels'

/**
 * 运营管理：广告投放 + 关键词竞价。
 *
 * 背景：小程序 `admin-ads` / `admin-bid` 把配置存在 `wx.storage`，改完只对本机生效。
 * 本页全部走真实接口：
 * - 投放：`/api/v1/admin/ads/positions`、`/admin/ads/campaigns`（新建恒为 draft，上线需素材 + 广告位启用）；
 * - 竞价：`/api/v1/admin/bids`（无 DELETE，停用即"删除"，避免 CASCADE 带走历史统计）。
 */
const activeTab = ref<'campaigns' | 'bids'>('campaigns')

/* ==================== 投放计划 ==================== */

const positions = ref<AdPosition[]>([])
const positionsError = ref<string | null>(null)

const campaignColumns: DataTableColumn[] = [
  { prop: 'campaignNo', label: '计划编号', width: 160 },
  { prop: 'positionName', label: '广告位', width: 140, slot: true },
  { prop: 'title', label: '标题', minWidth: 160 },
  { prop: 'subtitle', label: '副标题', minWidth: 140 },
  { prop: 'linkType', label: '跳转', width: 110, slot: true },
  { prop: 'weight', label: '权重', width: 80, align: 'right' },
  { prop: 'status', label: '状态', width: 100, slot: true },
  { prop: 'updatedAt', label: '更新时间', width: 150, slot: true },
  { prop: 'actions', label: '操作', width: 190, slot: true },
]

const campaignStatusFilter = ref('')
const campaignPositionFilter = ref('')
const campaignKeyword = ref('')

const {
  rows: campaignRows,
  total: campaignTotal,
  page: campaignPage,
  pageSize: campaignPageSize,
  loading: campaignLoading,
  error: campaignError,
  load: loadCampaigns,
  search: searchCampaigns,
  setPage: setCampaignPage,
  setPageSize: setCampaignPageSize,
} = usePagedList<AdminAdCampaign, AdminAdQuery>({
  fetcher: fetchAdminCampaigns,
  buildQuery: (currentPage, currentPageSize) => {
    const query: AdminAdQuery = { page: currentPage, page_size: currentPageSize }
    if (campaignStatusFilter.value) {
      query.status = campaignStatusFilter.value
    }
    if (campaignPositionFilter.value) {
      query.position_code = campaignPositionFilter.value
    }
    const keyword = campaignKeyword.value.trim()
    if (keyword) {
      query.keyword = keyword
    }
    return query
  },
})

const { submitting, error: writeError, run } = useWriteAction()

const createVisible = ref(false)
const createForm = reactive({
  position_code: '',
  title: '',
  subtitle: '',
  media_key: '',
  link_type: 'none' as 'none' | 'work' | 'shop' | 'page',
  link_id: '',
  weight: 0,
  starts_at: '',
  ends_at: '',
})

function openCreate(): void {
  createForm.position_code = positions.value[0]?.positionCode ?? ''
  createForm.title = ''
  createForm.subtitle = ''
  createForm.media_key = ''
  createForm.link_type = 'none'
  createForm.link_id = ''
  createForm.weight = 0
  createForm.starts_at = ''
  createForm.ends_at = ''
  createVisible.value = true
}

async function submitCreate(): Promise<void> {
  const payload = {
    position_code: createForm.position_code,
    title: createForm.title.trim(),
    subtitle: createForm.subtitle.trim() || undefined,
    media_key: createForm.media_key.trim() || undefined,
    link_type: createForm.link_type,
    link_id: createForm.link_type === 'none' ? undefined : createForm.link_id.trim(),
    weight: createForm.weight,
    starts_at: createForm.starts_at || undefined,
    ends_at: createForm.ends_at || undefined,
  }
  const ok = await run(() => createAdminCampaign(payload), {
    title: '新建投放计划',
    success: '已创建（草稿状态，需上线后才会投放）',
  })
  if (ok) {
    createVisible.value = false
    await loadCampaigns()
    await loadPositions()
  }
}

async function changeStatus(
  row: AdminAdCampaign,
  status: 'online' | 'paused' | 'offline',
): Promise<void> {
  const labels: Record<string, string> = {
    online: '上线投放',
    paused: '暂停投放',
    offline: '下线',
  }
  const ok = await run(() => setAdminCampaignStatus(row.campaignNo, status), {
    title: labels[status],
    confirm: `确认将计划「${row.title || row.campaignNo}」${labels[status]}？上线要求素材非空且广告位启用。`,
    success: `${labels[status]}成功`,
    danger: status === 'offline',
  })
  if (ok) {
    await loadCampaigns()
  }
}

/* ==================== 关键词竞价 ==================== */

const bidColumns: DataTableColumn[] = [
  { prop: 'keyword', label: '关键词', minWidth: 140 },
  { prop: 'shopName', label: '店铺', minWidth: 130 },
  { prop: 'matchType', label: '匹配', width: 90, slot: true },
  { prop: 'bidAmount', label: '出价', width: 100, align: 'right', slot: true },
  { prop: 'dailyBudget', label: '日预算', width: 110, align: 'right', slot: true },
  { prop: 'qualityScore', label: '质量分', width: 90, align: 'right' },
  { prop: 'landingType', label: '落地页', width: 100, slot: true },
  { prop: 'status', label: '状态', width: 90, slot: true },
  { prop: 'actions', label: '操作', width: 150, slot: true },
]

const bidStatusFilter = ref('')
const bidKeyword = ref('')

const {
  rows: bidRows,
  total: bidTotal,
  page: bidPage,
  pageSize: bidPageSize,
  loading: bidLoading,
  error: bidError,
  load: loadBids,
  search: searchBids,
  setPage: setBidPage,
  setPageSize: setBidPageSize,
} = usePagedList<AdminKeywordBid, AdminBidQuery>({
  fetcher: fetchAdminBids,
  buildQuery: (currentPage, currentPageSize) => {
    const query: AdminBidQuery = { page: currentPage, page_size: currentPageSize }
    if (bidStatusFilter.value) {
      query.status = bidStatusFilter.value
    }
    const keyword = bidKeyword.value.trim()
    if (keyword) {
      query.keyword = keyword
    }
    return query
  },
})

const bidDialogVisible = ref(false)
const bidEditingId = ref<number | null>(null)
const bidForm = reactive({
  shop_id: 0,
  keyword: '',
  match_type: 'exact',
  bid_amount: 0,
  daily_budget: 0,
  region_code: '',
  landing_type: 'product',
  landing_id: undefined as number | undefined,
})

function openBidCreate(): void {
  bidEditingId.value = null
  bidForm.shop_id = 0
  bidForm.keyword = ''
  bidForm.match_type = 'exact'
  bidForm.bid_amount = 0
  bidForm.daily_budget = 0
  bidForm.region_code = ''
  bidForm.landing_type = 'product'
  bidForm.landing_id = undefined
  bidDialogVisible.value = true
}

function openBidEdit(row: AdminKeywordBid): void {
  bidEditingId.value = row.id
  bidForm.shop_id = row.shopId
  bidForm.keyword = row.keyword
  bidForm.match_type = row.matchType
  bidForm.bid_amount = row.bidAmount
  bidForm.daily_budget = row.dailyBudget
  bidForm.region_code = row.regionCode
  bidForm.landing_type = row.landingType
  bidForm.landing_id = row.landingId ?? undefined
  bidDialogVisible.value = true
}

async function submitBid(): Promise<void> {
  if (bidEditingId.value === null) {
    const payload: BidCreatePayload = {
      shop_id: bidForm.shop_id,
      keyword: bidForm.keyword.trim(),
      match_type: bidForm.match_type,
      bid_amount: bidForm.bid_amount,
      daily_budget: bidForm.daily_budget,
      region_code: bidForm.region_code.trim() || undefined,
      landing_type: bidForm.landing_type,
      landing_id: bidForm.landing_id,
    }
    const ok = await run(() => createAdminBid(payload), {
      title: '新增关键词',
      success: '已新增（默认启用）',
    })
    if (ok) {
      bidDialogVisible.value = false
      await loadBids()
    }
    return
  }

  const payload: BidUpdatePayload = {
    keyword: bidForm.keyword.trim(),
    match_type: bidForm.match_type,
    bid_amount: bidForm.bid_amount,
    daily_budget: bidForm.daily_budget,
    region_code: bidForm.region_code.trim(),
    landing_type: bidForm.landing_type,
    landing_id: bidForm.landing_id,
  }
  const ok = await run(() => updateAdminBid(bidEditingId.value!, payload), {
    title: '修改关键词',
    success: '已保存',
  })
  if (ok) {
    bidDialogVisible.value = false
    await loadBids()
  }
}

async function toggleBid(row: AdminKeywordBid): Promise<void> {
  const to = row.status === 'enabled' ? 'disabled' : 'enabled'
  const ok = await run(() => setAdminBidStatus(row.id, to), {
    title: to === 'disabled' ? '停用关键词' : '启用关键词',
    confirm:
      to === 'disabled'
        ? `确认停用「${row.keyword}」？停用后 C 端不再参与该词匹配（历史投放统计保留）。`
        : `确认启用「${row.keyword}」？`,
    success: to === 'disabled' ? '已停用' : '已启用',
    danger: to === 'disabled',
  })
  if (ok) {
    await loadBids()
  }
}

/* ==================== 公用 ==================== */

const campaignEmptyText = computed(() =>
  campaignStatusFilter.value || campaignPositionFilter.value || campaignKeyword.value.trim()
    ? '没有符合条件的投放计划'
    : '暂无投放计划',
)

const bidEmptyText = computed(() =>
  bidStatusFilter.value || bidKeyword.value.trim() ? '没有符合条件的关键词' : '暂无关键词竞价',
)

async function loadPositions(): Promise<void> {
  positionsError.value = null
  try {
    positions.value = await fetchAdPositions()
  } catch (cause) {
    positions.value = []
    positionsError.value = cause instanceof Error ? cause.message : '广告位加载失败'
  }
}

onMounted(async () => {
  // 关键词列表由 usePagedList 自己在 onMounted 里加载，这里只补广告位字典
  await loadPositions()
})
</script>

<template>
  <div class="ops">
    <el-alert v-if="writeError" type="error" :closable="false" show-icon :title="writeError" />

    <el-card shadow="never">
      <el-tabs v-model="activeTab">
        <el-tab-pane label="广告投放" name="campaigns">
          <div class="ops__panel-head">
            <span class="ops__hint">
              广告位来自 <code>SELECT ad_position</code>；计划新建后为草稿，<b>上线</b>需要素材非空且广告位启用。
              下线不删除数据（历史投放统计在 <code>ad_stats_daily</code>）。
            </span>
            <el-button type="primary" @click="openCreate">新建投放计划</el-button>
          </div>

          <el-alert
            v-if="positionsError"
            type="warning"
            :closable="false"
            show-icon
            :title="`广告位加载失败：${positionsError}`"
          />
          <div v-else class="ops__positions">
            <div v-for="position in positions" :key="position.id" class="ops__position">
              <div class="ops__position-name">{{ position.name }}</div>
              <div class="ops__position-meta">
                {{ position.positionCode }} · {{ position.slotCount }} 位 · {{ position.pricingModel }}
              </div>
              <el-tag :type="position.enabled ? 'success' : 'info'" size="small" effect="plain">
                {{ position.enabled ? '启用' : '停用' }} · {{ position.campaignCount }} 个计划
              </el-tag>
            </div>
          </div>

          <el-form :inline="true" class="ops__filters" @submit.prevent="searchCampaigns">
            <el-form-item label="广告位">
              <el-select v-model="campaignPositionFilter" class="ops__select">
                <el-option label="全部广告位" value="" />
                <el-option
                  v-for="position in positions"
                  :key="position.positionCode"
                  :label="position.name"
                  :value="position.positionCode"
                />
              </el-select>
            </el-form-item>
            <el-form-item label="状态">
              <el-select v-model="campaignStatusFilter" class="ops__select-sm">
                <el-option label="全部状态" value="" />
                <el-option label="草稿" value="draft" />
                <el-option label="投放中" value="online" />
                <el-option label="已暂停" value="paused" />
                <el-option label="已下线" value="offline" />
              </el-select>
            </el-form-item>
            <el-form-item label="关键词">
              <el-input
                v-model="campaignKeyword"
                class="ops__input"
                placeholder="标题 / 计划编号"
                clearable
                @keyup.enter="searchCampaigns"
              />
            </el-form-item>
            <el-form-item>
              <el-button type="primary" :loading="campaignLoading" @click="searchCampaigns">
                查询
              </el-button>
            </el-form-item>
          </el-form>

          <DataTable
            :columns="campaignColumns"
            :rows="campaignRows"
            :loading="campaignLoading"
            :error="campaignError"
            :total="campaignTotal"
            :page="campaignPage"
            :page-size="campaignPageSize"
            :empty-text="campaignEmptyText"
            row-key="campaignNo"
            error-title="投放计划加载失败"
            @update:page="setCampaignPage"
            @update:page-size="setCampaignPageSize"
            @retry="loadCampaigns"
          >
            <template #cell-positionName="{ row }">
              {{ formatText(row.positionName) }}
              <span class="ops__sub">{{ row.positionCode }}</span>
            </template>
            <template #cell-linkType="{ row }">{{ adLinkTypeLabel(row.linkType) }}</template>
            <template #cell-status="{ row }">
              <el-tag :type="adStatusTagType(row.status)" size="small" effect="light">
                {{ adStatusLabel(row.status) }}
              </el-tag>
            </template>
            <template #cell-updatedAt="{ row }">
              {{ formatServerDateTime(row.updatedAt) }}
            </template>
            <template #cell-actions="{ row }">
              <el-button
                v-if="row.status !== 'online'"
                link
                type="primary"
                :loading="submitting"
                @click="changeStatus(row, 'online')"
              >
                上线
              </el-button>
              <el-button
                v-if="row.status === 'online'"
                link
                type="warning"
                :loading="submitting"
                @click="changeStatus(row, 'paused')"
              >
                暂停
              </el-button>
              <el-button
                v-if="row.status !== 'offline'"
                link
                type="danger"
                :loading="submitting"
                @click="changeStatus(row, 'offline')"
              >
                下线
              </el-button>
              <span v-if="row.status === 'offline'" class="ops__sub">已下线</span>
            </template>
          </DataTable>
        </el-tab-pane>

        <el-tab-pane label="关键词竞价" name="bids">
          <div class="ops__panel-head">
            <span class="ops__hint">
              出价与日预算真实落库；<b>质量分只读</b>（系统评估，不允许人工刷分）。
              "停用"即删除语义，避免历史投放统计被 CASCADE 删除。
            </span>
            <el-button type="primary" @click="openBidCreate">新增关键词</el-button>
          </div>

          <el-form :inline="true" class="ops__filters" @submit.prevent="searchBids">
            <el-form-item label="状态">
              <el-select v-model="bidStatusFilter" class="ops__select-sm">
                <el-option label="全部状态" value="" />
                <el-option label="启用" value="enabled" />
                <el-option label="停用" value="disabled" />
              </el-select>
            </el-form-item>
            <el-form-item label="关键词">
              <el-input
                v-model="bidKeyword"
                class="ops__input"
                placeholder="关键词 / 店铺名"
                clearable
                @keyup.enter="searchBids"
              />
            </el-form-item>
            <el-form-item>
              <el-button type="primary" :loading="bidLoading" @click="searchBids">查询</el-button>
            </el-form-item>
          </el-form>

          <DataTable
            :columns="bidColumns"
            :rows="bidRows"
            :loading="bidLoading"
            :error="bidError"
            :total="bidTotal"
            :page="bidPage"
            :page-size="bidPageSize"
            :empty-text="bidEmptyText"
            row-key="id"
            error-title="关键词列表加载失败"
            @update:page="setBidPage"
            @update:page-size="setBidPageSize"
            @retry="loadBids"
          >
            <template #cell-matchType="{ row }">{{ bidMatchTypeLabel(row.matchType) }}</template>
            <template #cell-bidAmount="{ row }">{{ formatMoney(row.bidAmount) }}</template>
            <template #cell-dailyBudget="{ row }">{{ formatMoney(row.dailyBudget) }}</template>
            <template #cell-landingType="{ row }">
              {{ bidLandingTypeLabel(row.landingType) }}
            </template>
            <template #cell-status="{ row }">
              <el-tag :type="row.status === 'enabled' ? 'success' : 'info'" size="small" effect="light">
                {{ row.status === 'enabled' ? '启用' : '停用' }}
              </el-tag>
            </template>
            <template #cell-actions="{ row }">
              <el-button link type="primary" @click="openBidEdit(row)">编辑</el-button>
              <el-button
                link
                :type="row.status === 'enabled' ? 'danger' : 'primary'"
                :loading="submitting"
                @click="toggleBid(row)"
              >
                {{ row.status === 'enabled' ? '停用' : '启用' }}
              </el-button>
            </template>
          </DataTable>
        </el-tab-pane>
      </el-tabs>
    </el-card>

    <!-- 新建投放计划 -->
    <el-dialog v-model="createVisible" title="新建投放计划" width="560px">
      <el-form label-width="96px">
        <el-form-item label="广告位">
          <el-select v-model="createForm.position_code" class="ops__full">
            <el-option
              v-for="position in positions"
              :key="position.positionCode"
              :label="`${position.name}（${position.positionCode}）`"
              :value="position.positionCode"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="标题">
          <el-input v-model="createForm.title" maxlength="128" show-word-limit />
        </el-form-item>
        <el-form-item label="副标题">
          <el-input v-model="createForm.subtitle" maxlength="128" show-word-limit />
        </el-form-item>
        <el-form-item label="素材地址">
          <el-input
            v-model="createForm.media_key"
            placeholder="图片/视频 URL（上线前必填）"
            maxlength="512"
          />
        </el-form-item>
        <el-form-item label="跳转类型">
          <el-select v-model="createForm.link_type" class="ops__full">
            <el-option label="无跳转" value="none" />
            <el-option label="作品详情" value="work" />
            <el-option label="店铺主页" value="shop" />
            <el-option label="指定页面" value="page" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="createForm.link_type !== 'none'" label="跳转目标">
          <el-input v-model="createForm.link_id" placeholder="作品 id / 店铺 id / 页面路径" />
        </el-form-item>
        <el-form-item label="权重">
          <el-input-number v-model="createForm.weight" :min="0" :max="10000" />
        </el-form-item>
        <el-form-item label="开始时间">
          <el-input v-model="createForm.starts_at" placeholder="yyyy-MM-dd HH:mm:ss（可空）" />
        </el-form-item>
        <el-form-item label="结束时间">
          <el-input v-model="createForm.ends_at" placeholder="yyyy-MM-dd HH:mm:ss（可空）" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createVisible = false">取消</el-button>
        <el-button
          type="primary"
          :loading="submitting"
          :disabled="!createForm.position_code || !createForm.title.trim()"
          @click="submitCreate"
        >
          创建
        </el-button>
      </template>
    </el-dialog>

    <!-- 关键词新增 / 编辑 -->
    <el-dialog
      v-model="bidDialogVisible"
      :title="bidEditingId === null ? '新增关键词' : '编辑关键词'"
      width="520px"
    >
      <el-form label-width="96px">
        <el-form-item label="店铺 ID">
          <el-input-number v-model="bidForm.shop_id" :min="1" :disabled="bidEditingId !== null" />
          <span class="ops__sub">店铺 id 不可在编辑中变更</span>
        </el-form-item>
        <el-form-item label="关键词">
          <el-input v-model="bidForm.keyword" maxlength="64" show-word-limit />
        </el-form-item>
        <el-form-item label="匹配方式">
          <el-select v-model="bidForm.match_type" class="ops__full">
            <el-option label="精确" value="exact" />
            <el-option label="短语" value="phrase" />
            <el-option label="广泛" value="broad" />
          </el-select>
        </el-form-item>
        <el-form-item label="出价（元）">
          <el-input-number v-model="bidForm.bid_amount" :min="0" :precision="2" />
        </el-form-item>
        <el-form-item label="日预算（元）">
          <el-input-number v-model="bidForm.daily_budget" :min="0" :precision="2" />
        </el-form-item>
        <el-form-item label="地区编码">
          <el-input v-model="bidForm.region_code" maxlength="32" placeholder="可空" />
        </el-form-item>
        <el-form-item label="落地类型">
          <el-select v-model="bidForm.landing_type" class="ops__full">
            <el-option label="作品" value="product" />
            <el-option label="店铺" value="shop" />
            <el-option label="页面" value="page" />
          </el-select>
        </el-form-item>
        <el-form-item label="落地 ID">
          <el-input-number v-model="bidForm.landing_id" :min="1" />
          <span class="ops__sub">作品/店铺 id；page 类型可空</span>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="bidDialogVisible = false">取消</el-button>
        <el-button
          type="primary"
          :loading="submitting"
          :disabled="!bidForm.keyword.trim() || bidForm.shop_id <= 0"
          @click="submitBid"
        >
          保存
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.ops {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.ops__panel-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 12px;
  margin-bottom: 12px;
}

.ops__hint {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.ops__positions {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(200px, 1fr));
  gap: 12px;
  margin-bottom: 16px;
}

.ops__position {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 12px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
}

.ops__position-name {
  font-weight: 600;
}

.ops__position-meta {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.ops__filters {
  margin-bottom: 4px;
}

.ops__select {
  width: 200px;
}

.ops__select-sm {
  width: 120px;
}

.ops__input {
  width: 220px;
}

.ops__full {
  width: 100%;
}

.ops__sub {
  margin-left: 6px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
</style>
