<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'

import {
  createCouponTemplate,
  deleteCouponTemplate,
  fetchCouponTemplates,
  toggleCouponTemplate,
} from '@/api/modules/admin-ops'
import { describeApiError } from '@/composables/usePagedList'
import { useWriteAction } from '@/composables/useWriteAction'
import type { AdminCouponTemplate, CouponTemplateCreatePayload } from '@/types/ops'
import { formatMoney, formatServerDateTime, formatText } from '@/utils/format'
import { couponTypeLabel } from '@/utils/labels'

/**
 * 优惠券模板（平台券）。
 *
 * 迁移自小程序 `admin-coupons`，但<b>不新建后端</b>：`/api/v1/coupons/templates`
 * 的 4 条写路由（create / update / toggle / delete）早已实装并登记在
 * `SecurityPaths.ADMIN_AREA` + step-up 注册里，本页只是补齐 PC 入口，直接复用。
 *
 * 读接口 `GET /coupons/templates` 对管理员返回全量（含已停用），因此这里能看到全部模板。
 */
const templates = ref<AdminCouponTemplate[]>([])
const loading = ref(false)
const error = ref<string | null>(null)

const { submitting, error: writeError, run } = useWriteAction()

const dialogVisible = ref(false)
/**
 * 新建表单。
 *
 * `discountUnit` 不在表单里让用户选：后端只接受 `amount_off`（减金额）与 `rate_bp`（折扣基点，
 * 9000 = 9 折），且与券类型强绑定（full/free → amount_off，discount → rate_bp）。
 * 让用户在两个枚举里猜，比替他按类型决定更容易出错。
 */
const form = reactive({
  couponType: 'full' as 'full' | 'discount' | 'free',
  name: '',
  thresholdAmount: 0,
  discountValue: 10,
  maxDiscountAmount: undefined as number | undefined,
  totalQuantity: 100,
  perUserLimit: 1,
  note: '',
  startsAt: '',
  endsAt: '',
})

async function load(): Promise<void> {
  loading.value = true
  error.value = null
  try {
    templates.value = await fetchCouponTemplates()
  } catch (cause) {
    templates.value = []
    error.value = describeApiError(cause)
  } finally {
    loading.value = false
  }
}

function openCreate(): void {
  form.couponType = 'full'
  form.name = ''
  form.thresholdAmount = 0
  form.discountValue = 10
  form.maxDiscountAmount = undefined
  form.totalQuantity = 100
  form.perUserLimit = 1
  form.note = ''
  form.startsAt = ''
  form.endsAt = ''
  dialogVisible.value = true
}

async function submit(): Promise<void> {
  const payload: CouponTemplateCreatePayload = {
    couponType: form.couponType,
    name: form.name.trim(),
    totalQuantity: form.totalQuantity,
    perUserLimit: form.perUserLimit,
  }
  if (form.couponType === 'full') {
    payload.thresholdAmount = form.thresholdAmount
    payload.discountValue = form.discountValue
    payload.discountUnit = 'amount_off'
  } else if (form.couponType === 'discount') {
    payload.thresholdAmount = form.thresholdAmount
    payload.discountValue = form.discountValue
    payload.discountUnit = 'rate_bp'
    if (form.maxDiscountAmount !== undefined) {
      payload.maxDiscountAmount = form.maxDiscountAmount
    }
  } else {
    // free 无门槛：后端要求 threshold=0、单位为 amount_off
    payload.thresholdAmount = 0
    payload.discountValue = form.discountValue
    payload.discountUnit = 'amount_off'
  }
  if (form.note.trim()) {
    payload.note = form.note.trim()
  }
  if (form.startsAt) {
    payload.startsAt = form.startsAt
  }
  if (form.endsAt) {
    payload.endsAt = form.endsAt
  }

  const ok = await run(() => createCouponTemplate(payload), {
    title: '新建优惠券',
    success: '券模板已创建（默认启用）',
  })
  if (ok) {
    dialogVisible.value = false
    await load()
  }
}

async function toggle(row: AdminCouponTemplate): Promise<void> {
  const next = !row.enabled
  const ok = await run(() => toggleCouponTemplate(row.id, next), {
    title: next ? '上架券模板' : '下架券模板',
    confirm: next
      ? `确认上架「${row.name}」？`
      : `确认下架「${row.name}」？已领取的券不受影响，但用户不能再领。`,
    success: next ? '已上架' : '已下架',
  })
  if (ok) {
    await load()
  }
}

async function remove(row: AdminCouponTemplate): Promise<void> {
  const ok = await run(() => deleteCouponTemplate(row.id), {
    title: '删除券模板',
    confirm: `确认删除「${row.name}」？已发放过的模板后端会 409 拒绝。`,
    success: '已删除',
    danger: true,
  })
  if (ok) {
    await load()
  }
}

/** 已发放的模板不能删（后端同样规则），按钮直接禁用。 */
function deleteDisabled(row: AdminCouponTemplate): boolean {
  return (row.claimedCount ?? 0) > 0
}

/**
 * 优惠内容的展示口径（与 `OrderPricing` 一致）：
 * - `amount_off`：满 X 减 Y（X=0 时显示"无门槛减 Y"）；
 * - `rate_bp`：9000 = 9 折（减免 = 金额 ×(10000−rate)/10000）。
 */
function discountText(row: AdminCouponTemplate): string {
  if (row.discountUnit === 'rate_bp') {
    // rate_bp/1000 保留一位小数即"几折"，9000 → 9.0 → 9 折
    const rate = Number(row.discountValue) / 1000
    const rateText = Number.isInteger(rate) ? String(rate) : rate.toFixed(1)
    return `${rateText} 折`
  }
  const threshold = Number(row.thresholdAmount ?? 0)
  if (threshold <= 0) {
    return `无门槛减 ${formatMoney(row.discountValue)}`
  }
  return `满 ${formatMoney(threshold)} 减 ${formatMoney(row.discountValue)}`
}

onMounted(load)
</script>

<template>
  <div class="coupon">
    <el-card shadow="never">
      <template #header>
        <div class="coupon__header">
          <span>优惠券模板</span>
          <span class="coupon__hint">
            复用既有接口 <code>/api/v1/coupons/templates</code>（写路由 ADMIN + step-up）；
            已发放的模板不能删除，只能下架。
          </span>
        </div>
      </template>

      <div class="coupon__toolbar">
        <el-button :loading="loading" @click="load">刷新</el-button>
        <el-button type="primary" @click="openCreate">新建优惠券</el-button>
      </div>

      <el-alert v-if="writeError" type="error" :closable="false" show-icon :title="writeError" />
      <el-alert v-if="error" type="error" :closable="false" show-icon :title="error" />

      <el-table v-loading="loading" :data="templates" border stripe row-key="id">
        <el-table-column prop="couponCode" label="券码" width="150" />
        <el-table-column prop="name" label="名称" min-width="150" />
        <el-table-column label="类型" width="90">
          <template #default="{ row }">{{ couponTypeLabel(row.couponType) }}</template>
        </el-table-column>
        <el-table-column label="优惠内容" min-width="170">
          <template #default="{ row }">{{ discountText(row) }}</template>
        </el-table-column>
        <el-table-column label="发放 / 库存" width="120" align="right">
          <template #default="{ row }">{{ row.claimedCount }} / {{ row.totalQuantity }}</template>
        </el-table-column>
        <el-table-column prop="usedCount" label="已使用" width="90" align="right" />
        <el-table-column label="每人限" width="90" align="right">
          <template #default="{ row }">{{ row.perUserLimit }}</template>
        </el-table-column>
        <el-table-column label="有效期" min-width="200">
          <template #default="{ row }">
            {{ formatServerDateTime(row.startsAt) }} ~ {{ formatServerDateTime(row.endsAt) }}
          </template>
        </el-table-column>
        <el-table-column label="状态" width="90">
          <template #default="{ row }">
            <el-tag :type="row.enabled ? 'success' : 'info'" size="small" effect="light">
              {{ row.enabled ? '启用' : '停用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="备注" min-width="140">
          <template #default="{ row }">{{ formatText(row.note) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="150" fixed="right">
          <template #default="{ row }">
            <el-button
              link
              :type="row.enabled ? 'warning' : 'primary'"
              :loading="submitting"
              @click="toggle(row)"
            >
              {{ row.enabled ? '下架' : '上架' }}
            </el-button>
            <el-tooltip
              :disabled="!deleteDisabled(row)"
              content="已发放的券模板不能删除（后端同样 409），请改为下架"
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
          <el-empty description="暂无券模板" :image-size="72" />
        </template>
      </el-table>
    </el-card>

    <el-dialog v-model="dialogVisible" title="新建优惠券" width="540px">
      <el-form label-width="110px">
        <el-form-item label="券类型">
          <el-radio-group v-model="form.couponType">
            <el-radio value="full">满减</el-radio>
            <el-radio value="discount">折扣</el-radio>
            <el-radio value="free">免邮</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="名称">
          <el-input v-model="form.name" maxlength="64" show-word-limit />
        </el-form-item>
        <el-form-item v-if="form.couponType !== 'free'" label="使用门槛">
          <el-input-number v-model="form.thresholdAmount" :min="0" :precision="2" />
          <span class="coupon__sub">元（0 表示无门槛）</span>
        </el-form-item>
        <el-form-item v-if="form.couponType === 'full'" label="减免金额">
          <el-input-number v-model="form.discountValue" :min="0.01" :precision="2" />
          <span class="coupon__sub">元</span>
        </el-form-item>
        <el-form-item v-if="form.couponType === 'discount'" label="折扣（rate_bp）">
          <el-input-number v-model="form.discountValue" :min="1" :max="10000" :step="100" />
          <span class="coupon__sub">9000 = 9 折（减免 = 金额 ×(10000−rate)/10000）</span>
        </el-form-item>
        <el-form-item v-if="form.couponType === 'discount'" label="最高减免">
          <el-input-number v-model="form.maxDiscountAmount" :min="0" :precision="2" />
          <span class="coupon__sub">可空</span>
        </el-form-item>
        <el-form-item v-if="form.couponType === 'free'" label="减免金额">
          <el-input-number v-model="form.discountValue" :min="0.01" :precision="2" />
          <span class="coupon__sub">元（无门槛券，门槛固定为 0）</span>
        </el-form-item>
        <el-form-item label="发放总量">
          <el-input-number v-model="form.totalQuantity" :min="1" :max="999999" />
        </el-form-item>
        <el-form-item label="每人限领">
          <el-input-number v-model="form.perUserLimit" :min="1" :max="99" />
        </el-form-item>
        <el-form-item label="开始时间">
          <el-input v-model="form.startsAt" placeholder="yyyy-MM-dd HH:mm:ss（可空）" />
        </el-form-item>
        <el-form-item label="结束时间">
          <el-input v-model="form.endsAt" placeholder="yyyy-MM-dd HH:mm:ss（可空）" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="form.note" type="textarea" :rows="2" maxlength="255" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button
          type="primary"
          :loading="submitting"
          :disabled="!form.name.trim()"
          @click="submit"
        >
          创建
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.coupon {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.coupon__header {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.coupon__hint {
  font-size: 12px;
  font-weight: normal;
  color: var(--el-text-color-secondary);
}

.coupon__toolbar {
  display: flex;
  gap: 8px;
  margin-bottom: 12px;
}

.coupon__sub {
  margin-left: 6px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
</style>
