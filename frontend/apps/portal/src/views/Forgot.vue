<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute } from 'vue-router'
import AuthLayout from '../components/AuthLayout.vue'
import CaptchaField from '../components/CaptchaField.vue'
import { http, ApiError } from '../lib/http'
import { useCaptcha } from '../lib/captcha'
import { validateCaptcha, validateConfirm, validatePassword } from '../lib/validate'

const route = useRoute()
const redirect = computed(() => route.query.redirect)

const step = ref<1 | 2>(1)
const form = reactive({ account: '', code: '', password: '', confirm: '' })
const errors = reactive({ account: '', captcha: '', code: '', password: '', confirm: '' })
const serverError = ref('')
const notice = ref('')
const done = ref(false)
const sending = ref(false)
const submitting = ref(false)

const { captchaId, question, answer, loading: captchaLoading, refresh } = useCaptcha()

async function sendCode() {
  if (sending.value) {
    return
  }
  serverError.value = ''
  notice.value = ''
  errors.account = form.account.trim() ? '' : '请输入用户名或邮箱'
  errors.captcha = validateCaptcha(answer.value)
  if (errors.account || errors.captcha) {
    return
  }
  sending.value = true
  try {
    await http('/api/auth/reset-code', {
      body: {
        account: form.account.trim(),
        captchaId: captchaId.value,
        captchaAnswer: Number(answer.value.trim())
      }
    })
    step.value = 2
    notice.value = '验证码已发送到该账号绑定的邮箱，10 分钟内有效。'
  } catch (error) {
    serverError.value = error instanceof ApiError ? error.message : '发送失败，请稍后重试'
    await refresh()
  } finally {
    sending.value = false
  }
}

function validateCodeAndPassword(): boolean {
  errors.code = /^\d{6}$/.test(form.code.trim()) ? '' : '请输入 6 位数字验证码'
  errors.password = validatePassword(form.password)
  errors.confirm = validateConfirm(form.password, form.confirm)
  return !errors.code && !errors.password && !errors.confirm
}

async function submit() {
  serverError.value = ''
  if (!validateCodeAndPassword()) {
    return
  }
  submitting.value = true
  try {
    await http('/api/auth/reset-password', {
      body: {
        account: form.account.trim(),
        code: form.code.trim(),
        newPassword: form.password
      }
    })
    done.value = true
  } catch (error) {
    notice.value = ''
    serverError.value = error instanceof ApiError ? error.message : '重置失败，请稍后重试'
  } finally {
    submitting.value = false
  }
}

async function backToStepOne() {
  step.value = 1
  notice.value = ''
  serverError.value = ''
  form.code = ''
  await refresh()
}

onMounted(() => {
  void refresh()
})
</script>

<template>
  <AuthLayout
    kicker="安全重置"
    title="找回密码"
    subtitle="向账号绑定的邮箱发送验证码，验证后设置新密码。"
  >
    <template v-if="done">
      <p class="form-ok">密码已重置，请使用新密码登录。</p>
      <router-link class="submit as-link" :to="{ path: '/login', query: { redirect } }">
        前往登录
      </router-link>
    </template>

    <template v-else>
      <p v-if="serverError" class="form-alert" role="alert">{{ serverError }}</p>
      <p v-if="notice" class="form-ok">{{ notice }}</p>

      <form v-if="step === 1" novalidate @submit.prevent="sendCode">
        <div class="field" :class="{ invalid: errors.account }">
          <label for="account">账号</label>
          <input
            id="account"
            v-model="form.account"
            placeholder="用户名或邮箱"
            autocomplete="username"
            autofocus
            @input="errors.account = ''"
          />
          <p v-if="errors.account" class="error">{{ errors.account }}</p>
        </div>

        <CaptchaField
          v-model="answer"
          :question="question"
          :loading="captchaLoading"
          :error="errors.captcha"
          @update:model-value="errors.captcha = ''"
          @refresh="refresh"
        />

        <button class="submit" type="submit" :disabled="sending">
          {{ sending ? '发送中…' : '发送验证码' }}
        </button>
      </form>

      <form v-else novalidate @submit.prevent="submit">
        <div class="field">
          <label for="account-readonly">账号</label>
          <input id="account-readonly" :value="form.account" disabled />
        </div>

        <div class="field" :class="{ invalid: errors.code }">
          <label for="code">邮箱验证码</label>
          <input
            id="code"
            v-model="form.code"
            inputmode="numeric"
            maxlength="6"
            placeholder="6 位数字"
            autocomplete="one-time-code"
            autofocus
            @input="errors.code = ''"
          />
          <p v-if="errors.code" class="error">{{ errors.code }}</p>
        </div>

        <div class="field" :class="{ invalid: errors.password }">
          <label for="password">新密码</label>
          <input
            id="password"
            v-model="form.password"
            type="password"
            placeholder="至少 8 位，需含字母和数字"
            autocomplete="new-password"
            @input="errors.password = ''"
          />
          <p v-if="errors.password" class="error">{{ errors.password }}</p>
        </div>

        <div class="field" :class="{ invalid: errors.confirm }">
          <label for="confirm">确认新密码</label>
          <input
            id="confirm"
            v-model="form.confirm"
            type="password"
            placeholder="再次输入新密码"
            autocomplete="new-password"
            @input="errors.confirm = ''"
          />
          <p v-if="errors.confirm" class="error">{{ errors.confirm }}</p>
        </div>

        <button class="submit" type="submit" :disabled="submitting">
          {{ submitting ? '提交中…' : '重置密码' }}
        </button>
        <button class="resend" type="button" @click="backToStepOne">
          没收到？重新获取验证码
        </button>
      </form>
    </template>

    <template v-if="!done" #footer>
      想起密码了？
      <router-link class="link" :to="{ path: '/login', query: { redirect } }">返回登录</router-link>
    </template>
  </AuthLayout>
</template>

<style scoped>
.as-link {
  display: grid;
  place-items: center;
  text-decoration: none;
}

.resend {
  width: 100%;
  margin-top: 10px;
  padding: 9px 0;
  border: none;
  background: transparent;
  color: var(--text-secondary);
  font-size: 12.5px;
  cursor: pointer;
}

.resend:hover {
  color: var(--accent-gold-hi);
}

.field input:disabled {
  color: var(--text-muted);
  background: rgba(255, 255, 255, 0.03);
}
</style>
