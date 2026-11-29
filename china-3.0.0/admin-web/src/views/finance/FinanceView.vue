<script setup lang="ts">
import { onMounted, ref } from 'vue'

import {
  fetchFinanceOverview,
  fetchLedger,
  fetchSettlementDetail,
  fetchSettlements,
} from '@/api/modules/admin-finance'
import DataTable from '@/components/DataTable.vue'
import { describeApiError, usePagedList } from '@/composables/usePagedList'
import type {
  FinanceOverview,
  LedgerEntry,
  LedgerQuery,
  SettlementDetail,
  SettlementQuery,
  SettlementRecord,
} from '@/types/finance'
import type { DataTableColumn } from '@/types/table'
import { formatMoney, formatServerDateTime } from '@/utils/format'
import {
  ledgerDirectionLabel,
  ledgerSourceLabel,
  settlementStatusLabel,
  settlementStatusTagType,
} from '@/utils/labels'

/**
 * 财务与结算（只读）。
 *
 * 三段口径刻意分开，不做加总（加总口径不同=错）：
 * - 交易：订单口径（实付/退款）；
 * - 结算：结算单口径（应付商家）；
 * - 流水：平台自己的进出账。
 *
 * 打款与"标记已结算"属资金动作，后端不提供写路由；本页也不提供按钮，
 * 原因来自 `payoutsAvailable=false` + `payoutsBlockedReason`，由后端说了算。
 */
const activeTab = ref<'overview' | 'settlements' | 'ledger'>('overview')

const overview = ref<FinanceOverview | null>(null)
const overviewError = ref<string | null>(null)
const overviewLoading = ref(false)

/* ---------------- 结算单 ---------------- */

const settlementColumns: DataTableColumn[] = [
  { prop: 'settlementNo', label: '结算单号', width: 180 },
  { prop: 'shopName', label: '店铺', minWidth: 140 },
  { prop: 'period', label: '账期', width: 200, slot: true },
  { prop: 'grossAmount', label: '成交额', width: 110, align: 'right', slot: true },
  { prop: 'commissionAmount', label: '佣金', width: 100, align: 'right', slot: true },
  { prop: 'refundAmount', label: '退款', width: 100, align: 'right', slot: true },
  { prop: 'payableAmount', label: '应打款', width: 110, align: 'right', slot: true },
  { prop: 'status', label: '状态', width: 100, slot: true },
  { prop: 'itemCount', label: '明细数', width: 90, align: 'right' },
  { prop: 'actions', label: '操作', width: 90, slot: true },
]

const settlementStatusFilter = ref('')
const settlementPeriod = ref<[string, string] | null>(null)

const {
  rows: settlements,
  total: settlementTotal,
  page: settlementPage,
  pageSize: settlementPageSize,
  loading: settlementLoading,
  error: settlementError,
  load: loadSettlements,
  search: searchSettlements,
  setPage: setSettlementPage,
  setPageSize: setSettlementPageSize,
} = usePagedList<SettlementRecord, SettlementQuery>({
  fetcher: fetchSettlements,
  buildQuery: (currentPage, currentPageSize) => {
    const query: SettlementQuery = { page: currentPage, page_size: currentPageSize }
    if (settlementStatusFilter.value) {
      query.status = settlementStatusFilter.value
    }
    if (settlementPeriod.value) {
      query.period_from = settlementPeriod.value[0]
      query.period_to = settlementPeriod.value[1]
    }
    return query
  },
})

const detailVisible = ref(false)
const detail = ref<SettlementDetail | null>(null)
const detailLoading = ref(false)
const detailError = ref<string | null>(null)

async function openDetail(row: SettlementRecord): Promise<void> {
  detailVisible.value = true
  detail.value = null
  detailError.value = null
  detailLoading.value = true
  try {
    detail.value = await fetchSettlementDetail(row.settlementNo)
  } catch (cause) {
    detailError.value = describeApiError(cause)
  } finally {
    detailLoading.value = false
  }
}

/* ---------------- 平台流水 ---------------- */

const ledgerColumns: DataTableColumn[] = [
  { prop: 'entryNo', label: '流水号', width: 180 },
  { prop: 'accountType', label: '账户', width: 100 },
  { prop: 'direction', label: '方向', width: 90, slot: true },
  { prop: 'amount', label: '金额', width: 120, align: 'right', slot: true },
  { prop: 'sourceType', label: '来源', width: 100, slot: true },
  { prop: 'sourceId', label: '来源单号', width: 110, slot: true },
  { prop: 'occurredAt', label: '发生时间', width: 160, slot: true },
]

const ledgerDirection = ref('')
const ledgerSource = ref('')

const {
  rows: ledgerRows,
  total: ledgerTotal,
  page: ledgerPage,
  pageSize: ledgerPageSize,
  loading: ledgerLoading,
  error: ledgerError,
  load: loadLedger,
  search: searchLedger,
  setPage: setLedgerPage,
  setPageSize: setLedgerPageSize,
} = usePagedList<LedgerEntry, LedgerQuery>({
  fetcher: fetchLedger,
  buildQuery: (currentPage, currentPageSize) => {
    const query: LedgerQuery = { page: currentPage, page_size: currentPageSize }
    if (ledgerDirection.value) {
      query.direction = ledgerDirection.value
    }
    if (ledgerSource.value) {
      query.source_type = ledgerSource.value
    }
    return query
  },
})

async function loadOverview(): Promise<void> {
  overviewLoading.value = true
  overviewError.value = null
  try {
    overview.value = await fetchFinanceOverview()
  } catch (cause) {
    overview.value = null
    overviewError.value = describeApiError(cause)
  } finally {
    overviewLoading.value = false
  }
}

function settlementCount(status: string): number {
  return overview.value?.settlements?.[status]?.count ?? 0
}

function settlementAmount(status: string): number {
  return overview.value?.settlements?.[status]?.payableAmount ?? 0
}

onMounted(async () => {
  await loadOverview()
  await loadSettlements()
  await loadLedger()
})
</script>

<template>
  <div class="finance">
    <el-alert
      v-if="overview && !overview.payoutsAvailable"
      type="info"
      :closable="false"
      show-icon
      title="本模块为只读"
      :description="overview.payoutsBlockedReason"
    />

    <el-card shadow="never">
      <el-tabs v-model="activeTab">
        <el-tab-pane label="财务概览" name="overview">
          <el-alert
            v-if="overviewError"
            type="error"
            :closable="false"
            show-icon
            :title="overviewError"
          />
          <el-skeleton v-else-if="overviewLoading" :rows="4" animated />

          <template v-else-if="overview">
            <h4 class="finance__section">交易（订单口径）</h4>
            <div class="finance__metrics">
              <div class="finance__metric">
                <span class="finance__metric-label">订单总数</span>
                <span class="finance__metric-value">{{ overview.trade.totalOrderCount }}</span>
              </div>
              <div class="finance__metric">
                <span class="finance__metric-label">已支付订单</span>
                <span class="finance__metric-value">{{ overview.trade.paidOrderCount }}</span>
              </div>
              <div class="finance__metric">
                <span class="finance__metric-label">已完成订单</span>
                <span class="finance__metric-value">{{ overview.trade.completedOrderCount }}</span>
              </div>
              <div class="finance__metric">
                <span class="finance__metric-label">实付合计</span>
                <span class="finance__metric-value">{{ formatMoney(overview.trade.paidAmount) }}</span>
              </div>
              <div class="finance__metric">
                <span class="finance__metric-label">累计退款</span>
                <span class="finance__metric-value">{{ formatMoney(overview.trade.refundedAmount) }}</span>
              </div>
            </div>

            <h4 class="finance__section">结算（结算单口径）</h4>
            <div class="finance__metrics">
              <div class="finance__metric">
                <span class="finance__metric-label">待结算（单数）</span>
                <span class="finance__metric-value">{{ settlementCount('pending') }}</span>
              </div>
              <div class="finance__metric">
                <span class="finance__metric-label">待结算金额</span>
                <span class="finance__metric-value">
                  {{ formatMoney(settlementAmount('pending')) }}
                </span>
              </div>
              <div class="finance__metric">
                <span class="finance__metric-label">已打款（单数）</span>
                <span class="finance__metric-value">{{ settlementCount('paid') }}</span>
              </div>
              <div class="finance__metric">
                <span class="finance__metric-label">已打款金额</span>
                <span class="finance__metric-value">
                  {{ formatMoney(settlementAmount('paid')) }}
                </span>
              </div>
              <div class="finance__metric">
                <span class="finance__metric-label">待归集子单金额</span>
                <span class="finance__metric-value">
                  {{ formatMoney(overview.pendingSettleAmount) }}
                </span>
              </div>
            </div>

            <h4 class="finance__section">平台流水</h4>
            <div class="finance__metrics">
              <div class="finance__metric">
                <span class="finance__metric-label">收入笔数</span>
                <span class="finance__metric-value">{{ overview.ledger.inCount }}</span>
              </div>
              <div class="finance__metric">
                <span class="finance__metric-label">收入合计</span>
                <span class="finance__metric-value">{{ formatMoney(overview.ledger.inAmount) }}</span>
              </div>
              <div class="finance__metric">
                <span class="finance__metric-label">支出笔数</span>
                <span class="finance__metric-value">{{ overview.ledger.outCount }}</span>
              </div>
              <div class="finance__metric">
                <span class="finance__metric-label">支出合计</span>
                <span class="finance__metric-value">{{ formatMoney(overview.ledger.outAmount) }}</span>
              </div>
            </div>

            <p class="finance__note">
              三段口径不同（订单 / 结算单 / 流水），本页<b>不做加总</b>，也不推算净利润。
            </p>
          </template>
        </el-tab-pane>

        <el-tab-pane label="结算单" name="settlements">
          <el-form :inline="true" class="finance__filters" @submit.prevent="searchSettlements">
            <el-form-item label="状态">
              <el-select v-model="settlementStatusFilter" class="finance__select-sm">
                <el-option label="全部状态" value="" />
                <el-option label="待结算" value="pending" />
                <el-option label="已打款" value="paid" />
                <el-option label="已关闭" value="closed" />
              </el-select>
            </el-form-item>
            <el-form-item label="账期">
              <el-date-picker
                v-model="settlementPeriod"
                type="daterange"
                value-format="YYYY-MM-DD"
                start-placeholder="开始"
                end-placeholder="结束"
                class="finance__date"
              />
            </el-form-item>
            <el-form-item>
              <el-button type="primary" :loading="settlementLoading" @click="searchSettlements">
                查询
              </el-button>
            </el-form-item>
          </el-form>

          <DataTable
            :columns="settlementColumns"
            :rows="settlements"
            :loading="settlementLoading"
            :error="settlementError"
            :total="settlementTotal"
            :page="settlementPage"
            :page-size="settlementPageSize"
            empty-text="暂无结算单（结算单需财务流程生成，本模块不生成）"
            row-key="settlementNo"
            error-title="结算单加载失败"
            @update:page="setSettlementPage"
            @update:page-size="setSettlementPageSize"
            @retry="loadSettlements"
          >
            <template #cell-period="{ row }">{{ row.periodStart }} ~ {{ row.periodEnd }}</template>
            <template #cell-grossAmount="{ row }">{{ formatMoney(row.grossAmount) }}</template>
            <template #cell-commissionAmount="{ row }">
              {{ formatMoney(row.commissionAmount) }}
            </template>
            <template #cell-refundAmount="{ row }">{{ formatMoney(row.refundAmount) }}</template>
            <template #cell-payableAmount="{ row }">{{ formatMoney(row.payableAmount) }}</template>
            <template #cell-status="{ row }">
              <el-tag :type="settlementStatusTagType(row.status)" size="small" effect="light">
                {{ settlementStatusLabel(row.status) }}
              </el-tag>
            </template>
            <template #cell-actions="{ row }">
              <el-button link type="primary" @click="openDetail(row)">明细</el-button>
            </template>
          </DataTable>
        </el-tab-pane>

        <el-tab-pane label="平台流水" name="ledger">
          <el-form :inline="true" class="finance__filters" @submit.prevent="searchLedger">
            <el-form-item label="方向">
              <el-select v-model="ledgerDirection" class="finance__select-sm">
                <el-option label="全部" value="" />
                <el-option label="收入" value="in" />
                <el-option label="支出" value="out" />
              </el-select>
            </el-form-item>
            <el-form-item label="来源">
              <el-select v-model="ledgerSource" class="finance__select-sm">
                <el-option label="全部" value="" />
                <el-option label="订单" value="order" />
                <el-option label="退款" value="refund" />
                <el-option label="结算" value="settlement" />
                <el-option label="广告" value="ad" />
                <el-option label="认证" value="cert" />
              </el-select>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" :loading="ledgerLoading" @click="searchLedger">
                查询
              </el-button>
            </el-form-item>
          </el-form>

          <DataTable
            :columns="ledgerColumns"
            :rows="ledgerRows"
            :loading="ledgerLoading"
            :error="ledgerError"
            :total="ledgerTotal"
            :page="ledgerPage"
            :page-size="ledgerPageSize"
            empty-text="暂无平台流水（支付接入前不会产生流水）"
            row-key="id"
            error-title="流水加载失败"
            @update:page="setLedgerPage"
            @update:page-size="setLedgerPageSize"
            @retry="loadLedger"
          >
            <template #cell-direction="{ row }">
              <el-tag
                :type="row.direction === 'in' ? 'success' : 'warning'"
                size="small"
                effect="plain"
              >
                {{ ledgerDirectionLabel(row.direction) }}
              </el-tag>
            </template>
            <template #cell-amount="{ row }">{{ formatMoney(row.amount) }}</template>
            <template #cell-sourceType="{ row }">{{ ledgerSourceLabel(row.sourceType) }}</template>
            <template #cell-sourceId="{ row }">{{ row.sourceId ?? '—' }}</template>
            <template #cell-occurredAt="{ row }">
              {{ formatServerDateTime(row.occurredAt) }}
            </template>
          </DataTable>
        </el-tab-pane>
      </el-tabs>
    </el-card>

    <el-drawer v-model="detailVisible" title="结算单明细" size="620px">
      <el-alert v-if="detailError" type="error" :closable="false" show-icon :title="detailError" />
      <el-skeleton v-else-if="detailLoading" :rows="5" animated />

      <template v-else-if="detail">
        <el-descriptions :column="2" border size="small">
          <el-descriptions-item label="结算单号">
            {{ detail.settlement.settlementNo }}
          </el-descriptions-item>
          <el-descriptions-item label="店铺">{{ detail.settlement.shopName }}</el-descriptions-item>
          <el-descriptions-item label="账期">
            {{ detail.settlement.periodStart }} ~ {{ detail.settlement.periodEnd }}
          </el-descriptions-item>
          <el-descriptions-item label="状态">
            <el-tag
              :type="settlementStatusTagType(detail.settlement.status)"
              size="small"
              effect="light"
            >
              {{ settlementStatusLabel(detail.settlement.status) }}
            </el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="成交额">
            {{ formatMoney(detail.settlement.grossAmount) }}
          </el-descriptions-item>
          <el-descriptions-item label="佣金">
            {{ formatMoney(detail.settlement.commissionAmount) }}
          </el-descriptions-item>
          <el-descriptions-item label="退款">
            {{ formatMoney(detail.settlement.refundAmount) }}
          </el-descriptions-item>
          <el-descriptions-item label="应打款">
            {{ formatMoney(detail.settlement.payableAmount) }}
          </el-descriptions-item>
          <el-descriptions-item label="打款时间" :span="2">
            {{ detail.settlement.paidAt ? formatServerDateTime(detail.settlement.paidAt) : '未打款' }}
          </el-descriptions-item>
        </el-descriptions>

        <h4 class="finance__section">明细行（{{ detail.items.length }}）</h4>
        <el-table :data="detail.items" border size="small">
          <el-table-column prop="orderNo" label="订单号" width="180" />
          <el-table-column prop="shopOrderNo" label="子单号" min-width="170" />
          <el-table-column label="成交额" width="100" align="right">
            <template #default="{ row }">{{ formatMoney(row.amount) }}</template>
          </el-table-column>
          <el-table-column label="佣金" width="90" align="right">
            <template #default="{ row }">{{ formatMoney(row.commissionAmount) }}</template>
          </el-table-column>
          <el-table-column label="退款" width="90" align="right">
            <template #default="{ row }">{{ formatMoney(row.refundAmount) }}</template>
          </el-table-column>
        </el-table>
        <el-empty
          v-if="detail.items.length === 0"
          description="该结算单尚无明细行"
          :image-size="60"
        />

        <el-alert
          class="finance__payout-tip"
          type="warning"
          :closable="false"
          show-icon
          title="打款不可在此操作"
          :description="detail.payoutBlockedReason"
        />
        <el-button class="finance__payout-btn" disabled>标记已结算（需资金流程）</el-button>
      </template>
    </el-drawer>
  </div>
</template>

<style scoped>
.finance {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.finance__section {
  margin: 8px 0 10px;
}

.finance__metrics {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(140px, 1fr));
  gap: 12px;
  margin-bottom: 16px;
}

.finance__metric {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 12px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
}

.finance__metric-label {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.finance__metric-value {
  font-size: 20px;
  font-weight: 600;
}

.finance__note {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.finance__filters {
  margin-bottom: 4px;
}

.finance__select-sm {
  width: 130px;
}

.finance__date {
  width: 260px;
}

.finance__payout-tip {
  margin-top: 16px;
}

.finance__payout-btn {
  margin-top: 8px;
}
</style>
