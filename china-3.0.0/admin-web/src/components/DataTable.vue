<script setup lang="ts" generic="T extends object">
import type { DataTableColumn } from '@/types/table'

/**
 * 通用分页表格。
 *
 * 只做"展示 + 分页交互"，不自己发请求：
 * 加载/错误/重试状态由业务页持有并传入，避免组件里出现第二套请求逻辑
 * （也就不会有人在这里偷偷塞 mock 兜底）。
 */
const props = withDefaults(
  defineProps<{
    columns: DataTableColumn[]
    rows: T[]
    /** 是否加载中 */
    loading?: boolean
    /** 非空表示加载失败；有数据时顶部提示，无数据时整块错误态 */
    error?: string | null
    total?: number
    page: number
    pageSize: number
    pageSizes?: number[]
    emptyText?: string
    rowKey?: string
    errorTitle?: string
  }>(),
  {
    loading: false,
    error: null,
    total: 0,
    pageSizes: () => [10, 20, 50, 100],
    emptyText: '暂无数据',
    rowKey: 'id',
    errorTitle: '数据加载失败',
  },
)

const emit = defineEmits<{
  'update:page': [page: number]
  'update:pageSize': [pageSize: number]
  retry: []
}>()
</script>

<template>
  <div class="data-table">
    <el-alert
      v-if="props.error && props.rows.length > 0"
      class="data-table__alert"
      type="error"
      :title="props.error"
      :closable="false"
      show-icon
    >
      <el-button link type="primary" @click="emit('retry')">重新加载</el-button>
    </el-alert>

    <el-empty v-if="props.error && props.rows.length === 0" :description="props.errorTitle">
      <p class="data-table__error-detail">{{ props.error }}</p>
      <el-button type="primary" :loading="props.loading" @click="emit('retry')">重试</el-button>
    </el-empty>

    <template v-else>
      <el-table
        v-loading="props.loading"
        :data="props.rows"
        :row-key="props.rowKey"
        border
        stripe
        size="default"
      >
        <el-table-column
          v-for="column in props.columns"
          :key="column.prop"
          :prop="column.prop"
          :label="column.label"
          :width="column.width"
          :min-width="column.minWidth"
          :align="column.align ?? 'left'"
          show-overflow-tooltip
        >
          <template v-if="column.slot" #default="scope">
            <slot
              :name="`cell-${column.prop}`"
              :row="scope.row"
              :value="scope.row[column.prop]"
            />
          </template>
        </el-table-column>

        <template #empty>
          <el-empty :description="props.emptyText" :image-size="72" />
        </template>
      </el-table>

      <div class="data-table__footer">
        <el-pagination
          background
          layout="total, sizes, prev, pager, next, jumper"
          :total="props.total"
          :current-page="props.page"
          :page-size="props.pageSize"
          :page-sizes="props.pageSizes"
          @current-change="(next: number) => emit('update:page', next)"
          @size-change="(size: number) => emit('update:pageSize', size)"
        />
      </div>
    </template>
  </div>
</template>

<style scoped>
.data-table {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.data-table__alert {
  margin-bottom: 4px;
}

.data-table__error-detail {
  margin: 0 0 12px;
  color: var(--el-text-color-secondary);
  font-size: 13px;
  word-break: break-all;
}

.data-table__footer {
  display: flex;
  justify-content: flex-end;
  padding-top: 4px;
}
</style>
