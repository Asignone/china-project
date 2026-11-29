<script setup lang="ts">
import { ElMessage } from 'element-plus'
import { defineAsyncComponent, onBeforeUnmount, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'

import { ApiError } from '@/api/http'
import { useAuthStore } from '@/stores/auth'

/**
 * 登录页。
 *
 * 流程严格按后端现有接口：
 * 手机号 → `POST /auth/sms-code` → `POST /auth/login/phone` 取 JWT →
 * `GET /auth/session` 校验角色 → `GET /auth/admin-verify` 判是否需要 step-up。
 *
 * 不存在的入口一律不实现：没有管理员口令登录、没有 refresh token、没有"记住我"。
 */
const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const phone = ref('')
const code = ref('')
const errorText = ref('')
const devCode = ref('')
const sending = ref(false)
const submitting = ref(false)
const countdown = ref(0)
let timer: number | undefined

/**
 * 开发验证码回显组件（仅本地开发加载）。
 *
 * `import.meta.env.DEV` 在构建时被静态替换：生产产物里这个三元表达式恒为 null，
 * 动态导入与其文案一并被摇树删除（已用产物 grep 验证）。后端本就只在开发登录开启时返回 devCode。
 */
const DevSmsCodeHint = import.meta.env.DEV
  ? defineAsyncComponent(() => import('@/components/DevSmsCodeHint.vue'))
  : null

/** 本地开发才提示"短信通道未接入"；生产构建不包含这段提示文案。 */
const showEnvNotice = import.meta.env.MODE !== 'production'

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

/** 与后端 PhoneNormalizer 对齐的宽松处理：去空格/连字符/国际前缀，最终按 11 位校验。 */
function normalizePhone(input: string): string {
  const compact = input.replace(/[\s-]/g, '')
  return compact.replace(/^(?:\+86|0086|86)(?=1\d{10}$)/, '')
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

async function handleSendCode(): Promise<void> {
  if (sending.value || countdown.value > 0) {
    return
  }
  const normalized = normalizePhone(phone.value)
  if (!/^1[3-9]\d{9}$/.test(normalized)) {
    errorText.value = '请输入正确的 11 位手机号'
    return
  }
  sending.value = true
  errorText.value = ''
  try {
    const result = await auth.sendCode(normalized)
    // 只在本地开发读取 devCode：生产构建里这一行被静态丢弃，产物中不再出现该字段读取
    if (import.meta.env.DEV) {
      devCode.value = result.devCode ?? ''
    }
    startCountdown(result.ttl > 0 ? Math.min(result.ttl, 60) : 60)
    ElMessage.success('验证码已发送')
  } catch (error) {
    errorText.value = describeError(error)
  } finally {
    sending.value = false
  }
}

async function handleSubmit(): Promise<void> {
  const normalized = normalizePhone(phone.value)
  if (!/^1[3-9]\d{9}$/.test(normalized)) {
    errorText.value = '请输入正确的 11 位手机号'
    return
  }
  if (!/^\d{4,8}$/.test(code.value.trim())) {
    errorText.value = '请输入短信验证码'
    return
  }

  submitting.value = true
  errorText.value = ''
  try {
    await auth.login(normalized, code.value.trim())
    ElMessage.success('登录成功')
    const redirect = typeof route.query.redirect === 'string' ? route.query.redirect : ''
    await router.replace(redirect || { name: 'dashboard' })
  } catch (error) {
    errorText.value = describeError(error)
    auth.clearLocal()
  } finally {
    submitting.value = false
  }
}

onBeforeUnmount(stopTimer)
</script>

<template>
  <div class="login">
    <div class="login__card">
      <header class="login__header">
        <span class="login__logo">执</span>
        <div>
          <h1 class="login__title">执瓷管理后台</h1>
          <p class="login__subtitle">平台运营端 · 仅限管理员账号</p>
        </div>
      </header>

      <el-form label-position="top" class="login__form" @submit.prevent="handleSubmit">
        <el-form-item label="手机号">
          <el-input
            v-model="phone"
            placeholder="请输入管理员手机号"
            maxlength="20"
            autocomplete="username"
          />
        </el-form-item>

        <el-form-item label="短信验证码">
          <div class="login__code-row">
            <el-input
              v-model="code"
              placeholder="请输入验证码"
              maxlength="8"
              autocomplete="one-time-code"
              @keyup.enter="handleSubmit"
            />
            <el-button :loading="sending" :disabled="countdown > 0" @click="handleSendCode">
              {{ countdown > 0 ? `${countdown}s 后重发` : '获取验证码' }}
            </el-button>
          </div>
        </el-form-item>

        <p v-if="errorText" class="login__error">{{ errorText }}</p>

        <el-button type="primary" class="login__submit" :loading="submitting" @click="handleSubmit">
          登录
        </el-button>
      </el-form>

      <component :is="DevSmsCodeHint" v-if="DevSmsCodeHint && devCode" :code="devCode" class="login__alert" />

      <el-alert
        v-if="showEnvNotice"
        class="login__alert"
        type="warning"
        :closable="false"
        title="开发阶段限制：生产短信通道尚未接入"
        description="当前验证码依赖后端 dev-code（固定码 + 手机号白名单）。生产环境登录接口返回 403/40310（开发登录未启用），需后端先接入真实短信通道，前端无需改动接口契约。"
      />

      <ul class="login__notes">
        <li>非管理员账号登录后会立即退出并清理本地会话。</li>
        <li>
          登录成功后将进行管理员二次验证：验证码发往同一绑定手机号，属于限时会话，不等同于双因素认证。
        </li>
        <li>JWT 无 refresh token，登录有效期由服务端配置决定，过期后需重新登录。</li>
      </ul>
    </div>
  </div>
</template>

<style scoped>
.login {
  display: flex;
  align-items: center;
  justify-content: center;
  min-height: 100vh;
  padding: 24px;
  background: var(--el-fill-color-light);
}

.login__card {
  width: 100%;
  max-width: 420px;
  padding: 28px;
  border-radius: 12px;
  background: var(--el-bg-color);
  box-shadow: var(--el-box-shadow-light);
}

.login__header {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 20px;
}

.login__logo {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 40px;
  height: 40px;
  border-radius: 10px;
  background: var(--el-color-primary);
  color: #fff;
  font-size: 18px;
  flex: none;
}

.login__title {
  margin: 0;
  font-size: 18px;
  font-weight: 600;
}

.login__subtitle {
  margin: 4px 0 0;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.login__code-row {
  display: flex;
  gap: 8px;
  width: 100%;
}

.login__error {
  margin: 0 0 12px;
  color: var(--el-color-danger);
  font-size: 13px;
}

.login__submit {
  width: 100%;
}

.login__alert {
  margin-top: 16px;
}

.login__notes {
  margin: 16px 0 0;
  padding-left: 18px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
  line-height: 1.7;
}
</style>
