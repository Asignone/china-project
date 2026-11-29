<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'

import { ApiError } from '@/api/http'
import { auditAdminProduct, fetchAdminProductDetail } from '@/api/modules/product'
import { describeApiError } from '@/composables/usePagedList'
import { useWriteAction } from '@/composables/useWriteAction'
import type { ProductManageDetail } from '@/types/product'
import { formatMoney, formatServerDateTime, formatText } from '@/utils/format'
import { productStatusLabel, productStatusTagType } from '@/utils/labels'

/**
 * 作品详情（只读）。
 *
 * 真实接口：`GET /api/v1/admin/products/{id}`（返回 `ProductManageVO` + `auditLogs`）。
 * 不存在时后端返回 `404/40401`，页面显示"作品不存在"而不是"加载失败，请重试"。
 *
 * 写操作（W6-1）：`POST /admin/products/{id}/audit`（approve / reject）。
 * 只在 `status=pending` 时出现按钮——不是前端"限制"，而是后端只接受 pending（其余 409）。
 * 驳回必须填原因（后端 400/40001），前端就地校验一次，减少一次往返。
 * 媒体只展示渲染地址，不回显写回用的 key。
 */
const route = useRoute()
const router = useRouter()

const detail = ref<ProductManageDetail | null>(null)
const loading = ref(false)
const error = ref<string | null>(null)
const notFound = ref(false)

const productId = computed(() => Number(route.params.id))

const gallery = computed<string[]>(() => detail.value?.gallery ?? [])
const introImages = computed<string[]>(() => detail.value?.introImgs ?? [])
const specEntries = computed<Array<{ key: string; value: string }>>(() => {
  const spec = detail.value?.spec
  if (!spec) {
    return []
  }
  return Object.entries(spec).map(([key, value]) => ({ key, value: String(value) }))
})

async function load(): Promise<void> {
  if (!Number.isInteger(productId.value) || productId.value <= 0) {
    notFound.value = true
    error.value = null
    return
  }
  loading.value = true
  error.value = null
  notFound.value = false
  try {
    detail.value = await fetchAdminProductDetail(productId.value)
  } catch (cause) {
    detail.value = null
    if (cause instanceof ApiError && cause.code === 40401) {
      notFound.value = true
    } else {
      error.value = describeApiError(cause)
    }
  } finally {
    loading.value = false
  }
}

onMounted(load)

/* ---------------- 写操作（W6-1） ---------------- */

const { submitting, error: writeError, run } = useWriteAction()

const rejectDialogVisible = ref(false)
const rejectNote = ref('')
const rejectNoteError = ref<string | null>(null)

const canAudit = computed(() => detail.value?.status === 'pending')

async function approve(): Promise<void> {
  if (!detail.value) {
    return
  }
  const ok = await run(() => auditAdminProduct(detail.value!.id, { decision: 'approve' }), {
    title: '审核通过',
    confirm: `确认通过「${detail.value.title}」？通过后立即在 C 端上架。`,
    success: '已通过审核',
  })
  if (ok) {
    await load()
  }
}

function openReject(): void {
  rejectNote.value = ''
  rejectNoteError.value = null
  rejectDialogVisible.value = true
}

async function confirmReject(): Promise<void> {
  if (!detail.value) {
    return
  }
  const note = rejectNote.value.trim()
  if (!note) {
    rejectNoteError.value = '驳回必须填写原因'
    return
  }
  rejectNoteError.value = null
  const ok = await run(
    () => auditAdminProduct(detail.value!.id, { decision: 'reject', note }),
    { success: '已驳回' },
  )
  if (ok) {
    rejectDialogVisible.value = false
    await load()
  }
}
</script>

<template>
  <div class="product-detail">
    <el-page-header content="作品详情" @back="router.push({ name: 'product-audit' })" />

    <el-skeleton v-if="loading" :rows="8" animated />

    <el-result
      v-else-if="notFound"
      icon="warning"
      title="作品不存在"
      sub-title="该作品可能已被删除，或链接中的编号不正确（后端返回 404/40401）。"
    >
      <template #extra>
        <el-button type="primary" @click="router.push({ name: 'product-audit' })">
          返回列表
        </el-button>
      </template>
    </el-result>

    <el-result v-else-if="error" icon="error" title="作品详情加载失败" :sub-title="error">
      <template #extra>
        <el-button type="primary" @click="load">重试</el-button>
        <el-button @click="router.push({ name: 'product-audit' })">返回列表</el-button>
      </template>
    </el-result>

    <template v-else-if="detail">
      <el-card v-if="canAudit" shadow="never">
        <template #header>审核操作</template>
        <el-alert
          v-if="writeError"
          class="product-detail__write-error"
          type="error"
          :closable="false"
          show-icon
          :title="writeError"
        />
        <div class="product-detail__audit">
          <el-button type="success" :loading="submitting" @click="approve">通过</el-button>
          <el-button type="danger" plain :loading="submitting" @click="openReject">驳回</el-button>
          <span class="product-detail__audit-hint">
            审核走 <code>POST /admin/products/{id}/audit</code>；只有 pending 可审，重复提交返回 409。
          </span>
        </div>
      </el-card>

      <el-alert
        v-if="detail.status === 'rejected' && detail.rejectReason"
        type="error"
        :closable="false"
        show-icon
        title="该作品已被驳回"
        :description="detail.rejectReason"
      />

      <el-card shadow="never">
        <template #header>基础信息</template>
        <el-descriptions :column="3" border>
          <el-descriptions-item label="作品编号">{{ detail.productNo }}</el-descriptions-item>
          <el-descriptions-item label="作品标题">{{ detail.title }}</el-descriptions-item>
          <el-descriptions-item label="状态">
            <el-tag :type="productStatusTagType(detail.status)" size="small" effect="light">
              {{ formatText(detail.statusText) }}
            </el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="所属店铺">
            {{ formatText(detail.shopName) }}
          </el-descriptions-item>
          <el-descriptions-item label="店铺编号">{{ formatText(detail.sid) }}</el-descriptions-item>
          <el-descriptions-item label="店铺 ID">{{ detail.shopId ?? '—' }}</el-descriptions-item>
          <el-descriptions-item label="售价">{{ formatMoney(detail.price) }}</el-descriptions-item>
          <el-descriptions-item label="划线价">
            {{ formatMoney(detail.originalPrice) }}
          </el-descriptions-item>
          <el-descriptions-item label="库存">
            {{ detail.stockMode === 'custom' ? '定制' : `${detail.inventory ?? 0}` }}
          </el-descriptions-item>
          <el-descriptions-item label="销量">{{ detail.salesCount ?? 0 }}</el-descriptions-item>
          <el-descriptions-item label="使用场景">
            {{ formatText(detail.sceneName) }}
          </el-descriptions-item>
          <el-descriptions-item label="装饰工艺">
            {{ formatText(detail.craftName) }}
          </el-descriptions-item>
          <el-descriptions-item label="子工艺">{{ formatText(detail.craftSub) }}</el-descriptions-item>
          <el-descriptions-item label="产区">{{ formatText(detail.regionName) }}</el-descriptions-item>
          <el-descriptions-item label="规格备注">
            {{ formatText(detail.sizeNote) }}
          </el-descriptions-item>
          <el-descriptions-item label="上架时间">
            {{ formatServerDateTime(detail.publishedAt) }}
          </el-descriptions-item>
          <el-descriptions-item label="创建时间">
            {{ formatServerDateTime(detail.createdAt) }}
          </el-descriptions-item>
          <el-descriptions-item label="更新时间">
            {{ formatServerDateTime(detail.updatedAt) }}
          </el-descriptions-item>
          <el-descriptions-item label="最近提审">
            {{ formatServerDateTime(detail.submittedAt) }}
          </el-descriptions-item>
        </el-descriptions>
      </el-card>

      <el-card shadow="never">
        <template #header>作品描述</template>
        <p class="product-detail__text">{{ formatText(detail.description, '（未填写）') }}</p>
      </el-card>

      <el-card shadow="never">
        <template #header>图片与视频</template>
        <div class="product-detail__media-block">
          <h4>封面</h4>
          <el-image
            v-if="detail.cover"
            :src="detail.cover"
            :preview-src-list="[detail.cover]"
            fit="cover"
            class="product-detail__cover"
            preview-teleported
          />
          <span v-else class="product-detail__empty">暂无封面</span>
        </div>

        <div class="product-detail__media-block">
          <h4>画廊（{{ gallery.length }}）</h4>
          <div v-if="gallery.length" class="product-detail__grid">
            <el-image
              v-for="(url, index) in gallery"
              :key="`gallery-${index}`"
              :src="url"
              :preview-src-list="gallery"
              :initial-index="index"
              fit="cover"
              class="product-detail__thumb"
              preview-teleported
            />
          </div>
          <span v-else class="product-detail__empty">暂无画廊图片</span>
        </div>

        <div class="product-detail__media-block">
          <h4>介绍图（{{ introImages.length }}）</h4>
          <div v-if="introImages.length" class="product-detail__grid">
            <el-image
              v-for="(url, index) in introImages"
              :key="`intro-${index}`"
              :src="url"
              :preview-src-list="introImages"
              :initial-index="index"
              fit="cover"
              class="product-detail__thumb"
              preview-teleported
            />
          </div>
          <span v-else class="product-detail__empty">暂无介绍图</span>
        </div>

        <div class="product-detail__media-block">
          <h4>视频</h4>
          <template v-if="detail.video && detail.video.url">
            <el-link type="primary" :href="detail.video.url" target="_blank" rel="noopener noreferrer">
              打开视频文件
            </el-link>
            <span class="product-detail__video-meta">
              时长 {{ formatText(detail.video.duration) }}
            </span>
          </template>
          <span v-else class="product-detail__empty">暂无视频</span>
        </div>
      </el-card>

      <el-card shadow="never">
        <template #header>器型 · 标签 · 属性</template>
        <div class="product-detail__media-block">
          <h4>器型</h4>
          <div v-if="detail.vessels?.length" class="product-detail__tags">
            <el-tag v-for="item in detail.vessels" :key="item" size="small" effect="plain">
              {{ item }}
            </el-tag>
          </div>
          <span v-else class="product-detail__empty">未填写</span>
        </div>

        <div class="product-detail__media-block">
          <h4>标签</h4>
          <div v-if="detail.tags?.length" class="product-detail__tags">
            <el-tag v-for="item in detail.tags" :key="item" size="small">{{ item }}</el-tag>
          </div>
          <span v-else class="product-detail__empty">未填写</span>
        </div>

        <div class="product-detail__media-block">
          <h4>属性</h4>
          <el-descriptions v-if="specEntries.length" :column="2" border size="small">
            <el-descriptions-item v-for="item in specEntries" :key="item.key" :label="item.key">
              {{ item.value }}
            </el-descriptions-item>
          </el-descriptions>
          <span v-else class="product-detail__empty">未填写</span>
        </div>

        <div class="product-detail__media-block">
          <h4>材质</h4>
          <el-descriptions v-if="detail.material" :column="2" border size="small">
            <el-descriptions-item label="胎体">
              {{ formatText(detail.material.body) }}
            </el-descriptions-item>
            <el-descriptions-item label="烧成">
              {{ formatText(detail.material.firing) }}
            </el-descriptions-item>
            <el-descriptions-item label="表面">
              {{ formatText(detail.material.surface) }}
            </el-descriptions-item>
            <el-descriptions-item label="颜料">
              {{ formatText(detail.material.pigment) }}
            </el-descriptions-item>
          </el-descriptions>
          <span v-else class="product-detail__empty">未填写</span>
        </div>
      </el-card>

      <el-card shadow="never">
        <template #header>审核流转记录</template>
        <el-table v-if="detail.auditLogs?.length" :data="detail.auditLogs" border size="small">
          <el-table-column prop="createdAt" label="时间" width="150">
            <template #default="scope">{{ formatServerDateTime(scope.row.createdAt) }}</template>
          </el-table-column>
          <el-table-column label="状态变更" width="200">
            <template #default="scope">
              {{ productStatusLabel(scope.row.fromStatus) }} → {{ productStatusLabel(scope.row.toStatus) }}
            </template>
          </el-table-column>
          <el-table-column prop="note" label="说明" min-width="220" show-overflow-tooltip />
          <el-table-column prop="actorUserId" label="操作人 ID" width="120">
            <template #default="scope">{{ formatText(scope.row.actorUserId) }}</template>
          </el-table-column>
        </el-table>
        <el-empty v-else description="没有审核流转记录" :image-size="60" />
      </el-card>
    </template>

    <el-dialog v-model="rejectDialogVisible" title="驳回作品" width="480px">
      <el-form label-width="72px">
        <el-form-item label="驳回原因" :error="rejectNoteError || undefined">
          <el-input
            v-model="rejectNote"
            type="textarea"
            :rows="4"
            maxlength="255"
            show-word-limit
            placeholder="请说明驳回原因（必填，会展示给商家）"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="rejectDialogVisible = false">取消</el-button>
        <el-button type="danger" :loading="submitting" @click="confirmReject">确认驳回</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.product-detail__write-error {
  margin-bottom: 12px;
}

.product-detail__audit {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}

.product-detail__audit-hint {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.product-detail {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.product-detail__text {
  margin: 0;
  white-space: pre-wrap;
  color: var(--el-text-color-primary);
  line-height: 1.8;
}

.product-detail__media-block {
  margin-bottom: 16px;
}

.product-detail__media-block:last-child {
  margin-bottom: 0;
}

.product-detail__media-block h4 {
  margin: 0 0 8px;
  font-size: 13px;
  color: var(--el-text-color-regular);
}

.product-detail__cover {
  width: 220px;
  height: 220px;
  border-radius: 8px;
}

.product-detail__grid {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.product-detail__thumb {
  width: 104px;
  height: 104px;
  border-radius: 6px;
}

.product-detail__tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.product-detail__empty {
  font-size: 13px;
  color: var(--el-text-color-secondary);
}

.product-detail__video-meta {
  margin-left: 8px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
</style>
