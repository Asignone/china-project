<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'

import {
  addAdminOrderFlag,
  clearAdminOrderFlag,
  fetchAdminOrderDetail,
  updateAdminOrderRisk,
} from '@/api/modules/admin-order'
import { describeApiError } from '@/composables/usePagedList'
import { useWriteAction } from '@/composables/useWriteAction'
import type { AdminOrderDetail } from '@/types/order-admin'
import { formatMoney, formatServerDateTime, formatText } from '@/utils/format'
import {
  aftersaleStatusLabel,
  orderFlagLabel,
  orderStatusLabel,
  orderStatusTagType,
  riskLevelLabel,
} from '@/utils/labels'

/**
 * 订单详情。
 *
 * 数据：`GET /api/v1/admin/orders/{no}`（明细 / 子单 / 状态流水 / 风控 / 售后 / 支付退款一次返回）。
 *
 * 可写（都会写 `admin_operation_log`，与业务同事务）：
 * - 人工打标 / 解标：`POST /admin/orders/{no}/flags`、`POST .../flags/{id}/clear`；
 * - 风险等级与备注：`POST /admin/orders/{no}/risk`。
 *
 * 不可写（后端也没有路由）：改订单状态、改金额、退款。页面因此不画这些按钮。
 */
const route = useRoute()
const router = useRouter()

const orderNo = computed(() => String(route.params.no ?? ''))
const detail = ref<AdminOrderDetail | null>(null)
const loading = ref(false)
const error = ref<string | null>(null)

const flagOptions = [
  { value: 'manual_review', label: '人工复核' },
  { value: 'big_amount', label: '大额订单' },
  { value: 'repeat_addr', label: '地址重复' },
  { value: 'abnormal_logistics', label: '物流异常' },
]
const flagCode = ref('manual_review')
const riskLevel = ref<'low' | 'medium' | 'high'>('low')
const riskNote = ref('')

const { submitting, error: writeError, run } = useWriteAction()

/** 未解除的标签才显示"解除"按钮；已解除的保留在列表里作为历史。 */
const openFlags = computed(() => detail.value?.flags?.filter((flag) => !flag.clearedAt) ?? [])

async function load(): Promise<void> {
  loading.value = true
  error.value = null
  try {
    const data = await fetchAdminOrderDetail(orderNo.value)
    detail.value = data
    riskLevel.value = data.risk?.riskLevel ?? 'low'
    riskNote.value = data.risk?.manualNote ?? ''
  } catch (cause) {
    detail.value = null
    error.value = describeApiError(cause)
  } finally {
    loading.value = false
  }
}

async function handleAddFlag(): Promise<void> {
  const ok = await run(() => addAdminOrderFlag(orderNo.value, flagCode.value), {
    title: '添加风控标签',
    confirm: `确认为订单 ${orderNo.value} 添加「${orderFlagLabel(flagCode.value)}」标签？`,
    success: '已打标（已记入审计日志）',
  })
  if (ok) {
    await load()
  }
}

async function handleClearFlag(flagId: number, code: string): Promise<void> {
  const ok = await run(() => clearAdminOrderFlag(orderNo.value, flagId), {
    title: '解除风控标签',
    confirm: `确认解除「${orderFlagLabel(code)}」标签？解除动作会记入审计日志。`,
    success: '已解除',
    danger: true,
  })
  if (ok) {
    await load()
  }
}

async function handleSaveRisk(): Promise<void> {
  const ok = await run(
    () => updateAdminOrderRisk(orderNo.value, { risk_level: riskLevel.value, note: riskNote.value }),
    {
      title: '保存风控备注',
      confirm: '确认保存风险等级与备注？该操作会覆盖此单原有的备注记录，并记入审计日志。',
      success: '已保存',
    },
  )
  if (ok) {
    await load()
  }
}

function receiverText(data: AdminOrderDetail): string {
  const region = [data.receiverProvince, data.receiverCity, data.receiverDistrict]
    .filter((part) => part)
    .join(' ')
  return `${region} ${data.receiverDetail}`.trim() || '—'
}

onMounted(load)
</script>

<template>
  <div class="order-detail">
    <div class="order-detail__bar">
      <el-button @click="router.back()">返回列表</el-button>
      <el-button :loading="loading" @click="load">刷新</el-button>
      <span class="order-detail__no">订单号：{{ orderNo }}</span>
    </div>

    <el-alert
      v-if="error"
      type="error"
      :closable="false"
      show-icon
      :title="error"
    />

    <template v-else-if="detail">
      <el-alert v-if="writeError" type="error" :closable="false" show-icon :title="writeError" />

      <el-card shadow="never">
        <template #header>
          <div class="order-detail__header">
            <span>订单概要</span>
            <el-tag :type="orderStatusTagType(detail.status)" size="small" effect="light">
              {{ formatText(detail.statusText || orderStatusLabel(detail.status)) }}
            </el-tag>
            <el-tag v-if="detail.overdue" type="danger" size="small" effect="plain">超时未付</el-tag>
          </div>
        </template>

        <el-descriptions :column="3" border>
          <el-descriptions-item label="买家">
            {{ formatText(detail.buyerNickname) }}（{{ detail.buyerUserNo }}）
          </el-descriptions-item>
          <el-descriptions-item label="下单时间">
            {{ formatServerDateTime(detail.createdAt) }}
          </el-descriptions-item>
          <el-descriptions-item label="支付时间">
            {{ formatServerDateTime(detail.paidAt) }}
          </el-descriptions-item>
          <el-descriptions-item label="应付金额">{{ formatMoney(detail.payableAmount) }}</el-descriptions-item>
          <el-descriptions-item label="实付金额">{{ formatMoney(detail.paidAmount) }}</el-descriptions-item>
          <el-descriptions-item label="已退款">{{ formatMoney(detail.refundedAmount) }}</el-descriptions-item>
          <el-descriptions-item label="商品总额">{{ formatMoney(detail.goodsAmount) }}</el-descriptions-item>
          <el-descriptions-item label="优惠减免">{{ formatMoney(detail.couponDiscountAmount) }}</el-descriptions-item>
          <el-descriptions-item label="运费">{{ formatMoney(detail.shippingFee) }}</el-descriptions-item>
          <el-descriptions-item label="收货人">{{ formatText(detail.receiverName) }}</el-descriptions-item>
          <el-descriptions-item label="收货地址" :span="2">{{ receiverText(detail) }}</el-descriptions-item>
          <el-descriptions-item label="买家留言" :span="3">
            {{ formatText(detail.buyerNote) }}
          </el-descriptions-item>
        </el-descriptions>
        <p class="order-detail__note">
          收件电话为密文存储，后台不解密；需要联系买家请走客服流程。
        </p>
      </el-card>

      <el-card shadow="never">
        <template #header><span>商品明细</span></template>
        <el-table :data="detail.items" border size="small">
          <el-table-column prop="title" label="作品" min-width="200" />
          <el-table-column prop="productNo" label="作品编号" width="130" />
          <el-table-column prop="shopName" label="店铺" min-width="140" />
          <el-table-column label="单价" width="110" align="right">
            <template #default="{ row }">{{ formatMoney(row.unitPrice) }}</template>
          </el-table-column>
          <el-table-column prop="quantity" label="数量" width="80" align="right" />
          <el-table-column label="小计" width="110" align="right">
            <template #default="{ row }">{{ formatMoney(row.lineAmount) }}</template>
          </el-table-column>
        </el-table>
      </el-card>

      <el-card shadow="never">
        <template #header><span>子订单与结算状态</span></template>
        <el-table :data="detail.shopOrders" border size="small">
          <el-table-column prop="shopOrderNo" label="子单号" width="180" />
          <el-table-column prop="shopName" label="店铺" min-width="140" />
          <el-table-column prop="status" label="子单状态" width="110" />
          <el-table-column prop="settleStatus" label="结算" width="100" />
          <el-table-column label="本店应付" width="120" align="right">
            <template #default="{ row }">{{ formatMoney(row.payableAmount) }}</template>
          </el-table-column>
          <el-table-column label="物流" min-width="180">
            <template #default="{ row }">
              <span v-if="row.trackingNo">{{ row.carrierName }} {{ row.trackingNo }}</span>
              <span v-else class="order-detail__muted">未发货</span>
            </template>
          </el-table-column>
        </el-table>
      </el-card>

      <el-card shadow="never">
        <template #header><span>状态流水</span></template>
        <el-table :data="detail.logs" border size="small">
          <el-table-column label="变更" min-width="180">
            <template #default="{ row }">
              {{ formatText(row.fromStatus || '—') }} → {{ formatText(row.toStatus) }}
            </template>
          </el-table-column>
          <el-table-column prop="actorType" label="操作方" width="110" />
          <el-table-column prop="note" label="备注" min-width="200" />
          <el-table-column label="时间" width="160">
            <template #default="{ row }">{{ formatServerDateTime(row.createdAt) }}</template>
          </el-table-column>
        </el-table>
        <el-empty v-if="detail.logs.length === 0" description="暂无状态流水" :image-size="60" />
      </el-card>

      <el-card shadow="never">
        <template #header>
          <div class="order-detail__header">
            <span>异常监控（风控标签与备注）</span>
            <span class="order-detail__muted">仅记录，不改订单状态与金额</span>
          </div>
        </template>

        <div class="order-detail__flag-form">
          <el-select v-model="flagCode" class="order-detail__flag-select">
            <el-option
              v-for="option in flagOptions"
              :key="option.value"
              :label="option.label"
              :value="option.value"
            />
          </el-select>
          <el-button type="primary" :loading="submitting" @click="handleAddFlag">
            添加风控标签
          </el-button>
        </div>

        <el-table :data="detail.flags" border size="small">
          <el-table-column label="标签" min-width="140">
            <template #default="{ row }">{{ orderFlagLabel(row.flagCode) }}</template>
          </el-table-column>
          <el-table-column prop="source" label="来源" width="90" />
          <el-table-column label="标记时间" width="160">
            <template #default="{ row }">{{ formatServerDateTime(row.createdAt) }}</template>
          </el-table-column>
          <el-table-column label="解除时间" width="160">
            <template #default="{ row }">
              {{ row.clearedAt ? formatServerDateTime(row.clearedAt) : '未解除' }}
            </template>
          </el-table-column>
          <el-table-column label="操作" width="100">
            <template #default="{ row }">
              <el-button
                v-if="!row.clearedAt"
                link
                type="danger"
                :loading="submitting"
                @click="handleClearFlag(row.id, row.flagCode)"
              >
                解除
              </el-button>
              <span v-else class="order-detail__muted">—</span>
            </template>
          </el-table-column>
        </el-table>
        <p v-if="openFlags.length === 0" class="order-detail__note">当前没有未解除的风控标签。</p>

        <el-divider />

        <el-form label-width="90px" class="order-detail__risk-form">
          <el-form-item label="风险等级">
            <el-radio-group v-model="riskLevel">
              <el-radio value="low">低</el-radio>
              <el-radio value="medium">中</el-radio>
              <el-radio value="high">高</el-radio>
            </el-radio-group>
          </el-form-item>
          <el-form-item label="人工备注">
            <el-input
              v-model="riskNote"
              type="textarea"
              :rows="3"
              maxlength="512"
              show-word-limit
              placeholder="记录核查结论（不超过 512 字）"
            />
          </el-form-item>
          <el-form-item>
            <el-button type="primary" :loading="submitting" @click="handleSaveRisk">
              保存风控备注
            </el-button>
            <span class="order-detail__muted">
              当前：
              <template v-if="detail.risk">
                {{ riskLevelLabel(detail.risk.riskLevel) }} / 更新于
                {{ formatServerDateTime(detail.risk.updatedAt) }}
              </template>
              <template v-else>尚未记录</template>
            </span>
          </el-form-item>
        </el-form>
      </el-card>

      <el-card shadow="never">
        <template #header><span>售后与资金流水</span></template>
        <el-table :data="detail.aftersales" border size="small">
          <el-table-column prop="aftersaleNo" label="售后单号" width="180" />
          <el-table-column prop="type" label="类型" width="120" />
          <el-table-column label="状态" width="140">
            <template #default="{ row }">{{ aftersaleStatusLabel(row.status) }}</template>
          </el-table-column>
          <el-table-column label="申请金额" width="120" align="right">
            <template #default="{ row }">{{ formatMoney(row.requestedAmount) }}</template>
          </el-table-column>
          <el-table-column label="核定金额" width="120" align="right">
            <template #default="{ row }">
              {{ row.approvedAmount === null ? '—' : formatMoney(row.approvedAmount) }}
            </template>
          </el-table-column>
          <el-table-column label="申请时间" width="160">
            <template #default="{ row }">{{ formatServerDateTime(row.createdAt) }}</template>
          </el-table-column>
        </el-table>
        <el-empty
          v-if="detail.aftersales.length === 0"
          description="该订单没有售后申请"
          :image-size="60"
        />

        <el-divider />

        <el-table :data="detail.payments" border size="small">
          <el-table-column prop="provider" label="支付通道" width="110" />
          <el-table-column prop="providerTransactionNo" label="通道流水号" min-width="180" />
          <el-table-column label="金额" width="110" align="right">
            <template #default="{ row }">{{ formatMoney(row.amount) }}</template>
          </el-table-column>
          <el-table-column prop="status" label="状态" width="100" />
          <el-table-column label="支付时间" width="160">
            <template #default="{ row }">{{ formatServerDateTime(row.paidAt) }}</template>
          </el-table-column>
        </el-table>
        <el-empty
          v-if="detail.payments.length === 0"
          description="没有支付流水（未支付或支付未接入）"
          :image-size="60"
        />
      </el-card>
    </template>

    <el-skeleton v-else :rows="6" animated />
  </div>
</template>

<style scoped>
.order-detail {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.order-detail__bar {
  display: flex;
  align-items: center;
  gap: 8px;
}

.order-detail__no {
  margin-left: 8px;
  font-size: 13px;
  color: var(--el-text-color-secondary);
}

.order-detail__header {
  display: flex;
  align-items: center;
  gap: 8px;
}

.order-detail__note {
  margin: 12px 0 0;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.order-detail__muted {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.order-detail__flag-form {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 12px;
}

.order-detail__flag-select {
  width: 180px;
}

.order-detail__risk-form {
  max-width: 620px;
}
</style>
