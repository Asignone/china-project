<script setup lang="ts">
import StepUpDialog from '@/components/StepUpDialog.vue'
import { useAppStore } from '@/stores/app'
import { cancelStepUp, completeStepUp } from '@/utils/stepUpGate'

/**
 * 根组件：只负责挂载路由出口与**全局唯一**的 step-up 弹窗。
 * 弹窗放在根级，保证任何页面（包括路由守卫触发的场景）都共用同一个实例。
 */
const app = useAppStore()
</script>

<template>
  <router-view />
  <StepUpDialog
    :visible="app.stepUpVisible"
    @resolved="completeStepUp"
    @dismissed="cancelStepUp()"
  />
</template>
