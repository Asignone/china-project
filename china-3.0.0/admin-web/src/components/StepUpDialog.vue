<script setup lang="ts">
import { ElMessage } from 'element-plus'
import { computed, onBeforeUnmount, ref, watch } from 'vue'

import { ApiError } from '@/api/http'
import { sendStepUpCode, verifyStepUp } from '@/api/modules/auth'
import { useAuthStore } from '@/stores/auth'

/**
 * 全局 step-up 验证弹窗。
 *
 * 事实约束（不可在文案或实现里美化）：
 * - 验证码发往该管理员账号**已绑定的同一手机号**（后端按 userId 回查，前端无法指定）；
 * - 与登录是同一持有因素，**不是双因素认证**；
 * - 有效期由服务端决定，重放请求只能靠"验证成功后服务端状态变为 verified"，
 *   前端不缓存、不续期、不自行判定。
 */
const props = defineProps<{ visible: boolean }>()

const emit = defineEmits<{
  resolved: [expiresAt: string]
  dismissed: []
}>()

const auth = useAuthStore()

const code = ref('')
const errorText = ref('')
const sending = ref(false)
const submitting = ref(false)
const countdown = ref(0)
let timer: number | undefined

const phoneMask = computed<string>(() => auth.account?.phoneMask ?? '当前管理员绑定手机号')

function stopTimer(): void {
  if (timer !== undefined) {
    window.clearInterval(timer)
    timer = undefined
  }
}

function startCountdown(seconds: number): void {
  stopTimer()
  countdown.value = seconds
  timer = window.setInterval(() => {
    countdown.value -= 1
    if (countdown.value <= 0) {
      countdown.value = 0
      stopTimer()
    }
  }, 1000)
}

function describeError(error: unknown): string {
  if (error instanceof ApiError) {
    return error.message
  }
  if (error instanceof Error) {
    return error.message
  }
  return '操作失败，请稍后重试'
}

async function handleSend(): Promise<void> {
  if (sending.value || countdown.value > 0) {
    return
  }
  sending.value = true
  errorText.value = ''
  try {
    const result = await sendStepUpCode()
    // ttl 是服务端给的验证码有效期；重发冷却固定 60s，两者取小以免刷接口
    startCountdown(Math.min(Math.max(result.ttl, 30), 60))
    ElMessage.success('验证码已发送至该管理员账号绑定的手机号')
  } catch (error) {
    errorText.value = describeError(error)
  } finally {
    sending.value = false
  }
}

async function handleSubmit(): Promise<void> {
  const value = code.value.trim()
  if (!/^\d{4,8}$/.test(value)) {
    errorText.value = '请输入短信中的数字验证码'
    return
  }
  submitting.value = true
  errorText.value = ''
  try {
    const result = await verifyStepUp(value)
    ElMessage.success('管理员验证通过')
    code.value = ''
    stopTimer()
    countdown.value = 0
    emit('resolved', result.expiresAt)
  } catch (error) {
    errorText.value = describeError(error)
  } finally {
    submitting.value = false
  }
}

function handleCancel(): void {
  if (submitting.value) {
    return
  }
  emit('dismissed')
}

function handleVisibleChange(visible: boolean): void {
  if (!visible) {
    handleCancel()
  }
}

watch(
  () => props.visible,
  (visible) => {
    if (visible) {
      errorText.value = ''
      code.value = ''
    }
  },
)

onBeforeUnmount(stopTimer)
</script>

<template>
  <el-dialog
    :model-value="props.visible"
    title="管理员二次验证"
    width="440px"
    :close-on-click-modal="false"
    @update:model-value="handleVisibleChange"
  >
    <div class="step-up">
      <el-alert
        type="warning"
        :closable="false"
        show-icon
        title="验证码发送到当前管理员账号绑定的手机号"
        description="与登录使用同一手机号、同一持有因素，属于限时的管理员会话，不等同于双因素认证。"
      />
      <p class="step-up__phone">接收号码：{{ phoneMask }}</p>

      <div class="step-up__row">
        <el-input
          v-model="code"
          maxlength="8"
          placeholder="请输入短信验证码"
          @keyup.enter="handleSubmit"
        />
        <el-button :loading="sending" :disabled="countdown > 0" @click="handleSend">
          {{ countdown > 0 ? `${countdown}s 后重发` : '发送验证码' }}
        </el-button>
      </div>

      <p v-if="errorText" class="step-up__error">{{ errorText }}</p>
    </div>

    <template #footer>
      <el-button @click="handleCancel">取消</el-button>
      <el-button type="primary" :loading="submitting" @click="handleSubmit">
        验证并继续
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.step-up {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.step-up__phone {
  margin: 0;
  color: var(--el-text-color-regular);
  font-size: 14px;
}

.step-up__row {
  display: flex;
  gap: 8px;
}

.step-up__error {
  margin: 0;
  color: var(--el-color-danger);
  font-size: 13px;
}
</style>
