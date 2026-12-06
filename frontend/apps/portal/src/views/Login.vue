<script setup lang="ts">
import { computed, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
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

const { captchaId, question, answer, refresh } = useCaptcha()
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

refresh()
</script>

<template>
  <section class="auth-page">
    <div class="auth-card">
      <header class="auth-head">
        <h1>登录</h1>
        <p>用户名或邮箱均可登录，「记住我」决定登录状态保留多久。</p>
      </header>

      <p v-if="serverError" class="form-alert">{{ serverError }}</p>

      <form novalidate @submit.prevent="submit">
        <div class="field" :class="{ invalid: errors.account }">
          <label for="account">账号</label>
          <input
            id="account"
            v-model="form.account"
            placeholder="用户名或邮箱"
            autocomplete="username"
            autofocus
          />
          <p v-if="errors.account" class="error">{{ errors.account }}</p>
        </div>

        <div class="field" :class="{ invalid: errors.password }">
          <label for="password">密码</label>
          <input
            id="password"
            v-model="form.password"
            type="password"
            placeholder="请输入密码"
            autocomplete="current-password"
          />
          <p v-if="errors.password" class="error">{{ errors.password }}</p>
        </div>

        <div class="field" :class="{ invalid: errors.captcha }">
          <label for="captcha">验证码</label>
          <div class="captcha-row">
            <span class="captcha-question">{{ question || '加载中…' }}</span>
            <input
              id="captcha"
              v-model="answer"
              inputmode="numeric"
              placeholder="答案"
              autocomplete="off"
            />
            <button class="captcha-refresh" type="button" title="换一题" @click="refresh">↻</button>
          </div>
          <p v-if="errors.captcha" class="error">{{ errors.captcha }}</p>
        </div>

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

      <p class="auth-foot">
        还没有账号？
        <router-link class="link" :to="{ path: '/register', query: { redirect } }">前往注册</router-link>
      </p>
    </div>
  </section>
</template>
