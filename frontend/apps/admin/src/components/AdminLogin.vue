<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { WzIcon } from '@wz/ui'
import type { AdminSession } from '../api'

const emit = defineEmits<{
  authenticated: [session: AdminSession]
}>()

const loginForm = reactive({ username: 'admin', password: '', captchaAnswer: '' })
const loginError = ref('')
const loginBusy = ref(false)
const captchaId = ref('')
const captchaQuestion = ref('')

async function loadCaptcha() {
  try {
    const response = await fetch('/api/auth/captcha')
    const payload = await response.json()
    if (payload.code === 0) {
      captchaId.value = payload.data.captchaId
      captchaQuestion.value = payload.data.question
      loginForm.captchaAnswer = ''
    }
  } catch {
    captchaQuestion.value = '加载失败'
  }
}

async function doLogin() {
  if (loginBusy.value) return
  loginError.value = ''
  loginBusy.value = true
  try {
    const response = await fetch('/api/auth/login', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        account: loginForm.username,
        password: loginForm.password,
        captchaId: captchaId.value,
        captchaAnswer: Number(loginForm.captchaAnswer)
      })
    })
    const payload = await response.json()
    if (payload.code !== 0) {
      loginError.value = payload.message ?? '登录失败'
      await loadCaptcha()
      return
    }
    const session = payload.data as AdminSession
    if (!session.admin) {
      loginError.value = '该账号没有后台权限'
      await loadCaptcha()
      return
    }
    emit('authenticated', session)
  } catch {
    loginError.value = '登录请求失败'
    await loadCaptcha()
  } finally {
    loginBusy.value = false
  }
}

onMounted(loadCaptcha)
</script>

<template>
  <div class="login-mask">
    <form class="login-box" @submit.prevent="doLogin">
      <div class="login-brand">
        <span class="brand-mark"><WzIcon name="shield" :size="18" /></span>
        <div>
          <strong>运营后台</strong>
          <small>拾光牌桌 · 策略 · 审计 · 复盘</small>
        </div>
      </div>

      <input v-model="loginForm.username" placeholder="管理员账号" autocomplete="username" />
      <input v-model="loginForm.password" type="password" placeholder="密码" autocomplete="current-password" />

      <div class="captcha-row">
        <span class="captcha-question tabular">{{ captchaQuestion || '加载中…' }}</span>
        <input
          v-model="loginForm.captchaAnswer"
          class="tabular"
          placeholder="答案"
          inputmode="numeric"
          @keyup.enter="doLogin"
        />
        <button type="button" class="btn" title="换一题" aria-label="换一题" @click="loadCaptcha">
          <WzIcon name="refresh" :size="14" />
        </button>
      </div>

      <p v-if="loginError" class="alert" role="alert">{{ loginError }}</p>

      <button class="btn primary block" type="submit" :disabled="loginBusy">
        {{ loginBusy ? '登录中…' : '登录' }}
      </button>
      <p class="tip">使用拥有后台权限的账号登录后方可访问运营功能。</p>
    </form>
  </div>
</template>

<style scoped>
.login-mask {
  min-height: 100vh;
  display: grid;
  place-items: center;
  padding: 20px;
  background:
    radial-gradient(640px 360px at 50% 24%, rgba(245, 196, 105, 0.08), transparent 70%),
    radial-gradient(560px 340px at 50% 70%, rgba(46, 229, 157, 0.05), transparent 72%);
}

.login-box {
  width: min(400px, 100%);
  padding: 32px 28px;
  border-radius: 24px;
  border: 1px solid var(--border-default);
  background: linear-gradient(168deg, var(--bg-elevated), var(--bg-surface));
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.06), var(--shadow-lg);
  display: flex;
  flex-direction: column;
  gap: 12px;
  animation: wz-fade-up 220ms var(--ease-snappy);
}

.login-brand {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 6px;
}

.brand-mark {
  width: 38px;
  height: 38px;
  display: grid;
  place-items: center;
  border-radius: 10px;
  border: 1px solid var(--border-gold);
  background: linear-gradient(135deg, var(--accent-gold-hi), var(--accent-gold-deep));
  color: var(--text-ink);
}

.login-brand strong {
  display: block;
  font-size: 18px;
}

.login-brand small {
  color: var(--text-secondary);
  font-size: 11.5px;
}

.login-box input {
  width: 100%;
  height: 40px;
  padding: 0 12px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-default);
  background: var(--bg-inset);
  color: var(--text-primary);
  font-size: 13.5px;
  outline: none;
}

.login-box input:focus {
  border-color: var(--accent-gold);
}

.captcha-row {
  display: flex;
  align-items: stretch;
  gap: 8px;
}

.captcha-question {
  flex: 1;
  display: grid;
  place-items: center;
  border-radius: var(--radius-sm);
  border: 1px dashed var(--border-gold);
  background: rgba(245, 196, 105, 0.08);
  color: var(--accent-gold-hi);
  font-size: 14px;
  font-weight: 700;
}

.captcha-row input {
  width: 90px;
  flex: none;
  text-align: center;
}

.captcha-row .btn {
  height: 40px;
}
</style>
