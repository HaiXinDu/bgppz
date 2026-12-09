<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { WzIcon } from '@wz/ui'
import AuthLayout from '../components/AuthLayout.vue'
import CaptchaField from '../components/CaptchaField.vue'
import { http, ApiError } from '../lib/http'
import { saveSession, type Session } from '../lib/auth'
import { useCaptcha } from '../lib/captcha'
import { validateCaptcha } from '../lib/validate'
import { afterLogin } from '../lib/navigation'

const router = useRouter()
const route = useRoute()

const form = reactive({ account: '', password: '', remember: true })
const errors = reactive({ account: '', password: '', captcha: '' })
const serverError = ref('')
const submitting = ref(false)
const showPassword = ref(false)

const { captchaId, question, answer, loading: captchaLoading, refresh } = useCaptcha()
const redirect = computed(() => route.query.redirect)

function validate(): boolean {
  errors.account = form.account.trim() ? '' : '请输入用户名或邮箱'
  errors.password = form.password ? '' : '请输入密码'
  errors.captcha = validateCaptcha(answer.value)
  return !errors.account && !errors.password && !errors.captcha
}

async function submit() {
  serverError.value = ''
  if (!validate()) {
    return
  }
  submitting.value = true
  try {
    const session = await http<Session>('/api/auth/login', {
      body: {
        account: form.account.trim(),
        password: form.password,
        captchaId: captchaId.value,
        captchaAnswer: Number(answer.value.trim())
      }
    })
    saveSession(session, form.remember)
    await afterLogin(router, redirect.value)
  } catch (error) {
    serverError.value = error instanceof ApiError ? error.message : '登录失败，请稍后重试'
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
    kicker="欢迎回来"
    title="登录"
    subtitle="用户名或邮箱均可登录，「记住我」决定登录状态保留多久。"
  >
    <p v-if="serverError" class="form-alert" role="alert">{{ serverError }}</p>

    <form novalidate @submit.prevent="submit">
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

      <div class="field" :class="{ invalid: errors.password }">
        <label for="password">密码</label>
        <div class="input-wrap">
          <input
            id="password"
            v-model="form.password"
            :type="showPassword ? 'text' : 'password'"
            placeholder="请输入密码"
            autocomplete="current-password"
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
      </div>

      <CaptchaField
        v-model="answer"
        :question="question"
        :loading="captchaLoading"
        :error="errors.captcha"
        @update:model-value="errors.captcha = ''"
        @refresh="refresh"
      />

      <div class="form-row">
        <label class="checkbox">
          <input v-model="form.remember" type="checkbox" />
          记住我
        </label>
        <router-link class="link" :to="{ path: '/forgot', query: { redirect } }">忘记密码？</router-link>
      </div>

      <button class="submit" type="submit" :disabled="submitting">
        {{ submitting ? '登录中…' : '登录' }}
      </button>
    </form>

    <template #footer>
      还没有账号？
      <router-link class="link" :to="{ path: '/register', query: { redirect } }">前往注册</router-link>
    </template>
  </AuthLayout>
</template>
