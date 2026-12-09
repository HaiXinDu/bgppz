<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { WzIcon } from '@wz/ui'
import AuthLayout from '../components/AuthLayout.vue'
import CaptchaField from '../components/CaptchaField.vue'
import { http, ApiError } from '../lib/http'
import { saveSession, type Session } from '../lib/auth'
import { useCaptcha } from '../lib/captcha'
import {
  validateCaptcha,
  validateConfirm,
  validateEmail,
  validatePassword,
  validateUsername
} from '../lib/validate'
import { afterLogin } from '../lib/navigation'

const router = useRouter()
const route = useRoute()

const form = reactive({
  username: '',
  email: '',
  nickname: '',
  password: '',
  confirm: ''
})
const errors = reactive({ username: '', email: '', password: '', confirm: '', captcha: '' })
const serverError = ref('')
const submitting = ref(false)
const showPassword = ref(false)

const { captchaId, question, answer, loading: captchaLoading, refresh } = useCaptcha()
const redirect = computed(() => route.query.redirect)

function validate(): boolean {
  errors.username = validateUsername(form.username)
  errors.email = validateEmail(form.email)
  errors.password = validatePassword(form.password)
  errors.confirm = validateConfirm(form.password, form.confirm)
  errors.captcha = validateCaptcha(answer.value)
  return !errors.username && !errors.email && !errors.password && !errors.confirm && !errors.captcha
}

async function submit() {
  serverError.value = ''
  if (!validate()) {
    return
  }
  submitting.value = true
  try {
    const session = await http<Session>('/api/auth/register', {
      body: {
        username: form.username.trim(),
        email: form.email.trim(),
        nickname: form.nickname.trim(),
        password: form.password,
        captchaId: captchaId.value,
        captchaAnswer: Number(answer.value.trim())
      }
    })
    saveSession(session, true)
    await afterLogin(router, redirect.value)
  } catch (error) {
    serverError.value = error instanceof ApiError ? error.message : '注册失败，请稍后重试'
    await refresh()
  } finally {
    submitting.value = false
  }
}

onMounted(() => {
  void refresh()
})
</script>

<template>
  <AuthLayout
    kicker="注册即赠初始蛙币"
    title="注册"
    subtitle="邮箱用于找回密码，请填写真实地址。"
  >
    <p v-if="serverError" class="form-alert" role="alert">{{ serverError }}</p>

    <form novalidate @submit.prevent="submit">
      <div class="field" :class="{ invalid: errors.username }">
        <label for="username">用户名</label>
        <input
          id="username"
          v-model="form.username"
          placeholder="3~32 位字母、数字或下划线"
          autocomplete="username"
          autofocus
          @input="errors.username = ''"
        />
        <p v-if="errors.username" class="error">{{ errors.username }}</p>
      </div>

      <div class="field" :class="{ invalid: errors.email }">
        <label for="email">邮箱</label>
        <input
          id="email"
          v-model="form.email"
          type="email"
          placeholder="you@example.com"
          autocomplete="email"
          @input="errors.email = ''"
        />
        <p v-if="errors.email" class="error">{{ errors.email }}</p>
      </div>

      <div class="field">
        <label for="nickname">昵称<span class="optional">（可选）</span></label>
        <input id="nickname" v-model="form.nickname" placeholder="牌桌上显示的名字" />
      </div>

      <div class="field" :class="{ invalid: errors.password }">
        <label for="password">密码</label>
        <div class="input-wrap">
          <input
            id="password"
            v-model="form.password"
            :type="showPassword ? 'text' : 'password'"
            placeholder="至少 8 位，需含字母和数字"
            autocomplete="new-password"
            @input="errors.password = ''"
          />
          <button
            type="button"
            class="pwd-toggle"
            :aria-label="showPassword ? '隐藏密码' : '显示密码'"
            @click="showPassword = !showPassword"
          >
            <WzIcon :name="showPassword ? 'eye-off' : 'eye'" :size="15" />
          </button>
        </div>
        <p v-if="errors.password" class="error">{{ errors.password }}</p>
        <p v-else class="hint">8~64 位，同时包含字母和数字</p>
      </div>

      <div class="field" :class="{ invalid: errors.confirm }">
        <label for="confirm">确认密码</label>
        <input
          id="confirm"
          v-model="form.confirm"
          :type="showPassword ? 'text' : 'password'"
          placeholder="再次输入密码"
          autocomplete="new-password"
          @input="errors.confirm = ''"
        />
        <p v-if="errors.confirm" class="error">{{ errors.confirm }}</p>
      </div>

      <CaptchaField
        v-model="answer"
        :question="question"
        :loading="captchaLoading"
        :error="errors.captcha"
        @update:model-value="errors.captcha = ''"
        @refresh="refresh"
      />

      <button class="submit" type="submit" :disabled="submitting">
        {{ submitting ? '注册中…' : '注册并登录' }}
      </button>
    </form>

    <template #footer>
      已有账号？
      <router-link class="link" :to="{ path: '/login', query: { redirect } }">前往登录</router-link>
    </template>
  </AuthLayout>
</template>
