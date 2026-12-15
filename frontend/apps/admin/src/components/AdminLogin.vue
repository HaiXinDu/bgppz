<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { WzIcon, WzLangSwitch } from '@wz/ui'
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
    <WzLangSwitch class="login-lang" />
    <form class="login-box" @submit.prevent="doLogin">
      <div class="login-brand">
        <span class="brand-mark"><WzIcon name="shield" :size="19" /></span>
        <div>
          <span class="brand-eyebrow">拾光牌桌 · 运营控制台</span>
          <strong>运营后台</strong>
        </div>
      </div>

      <input v-model="loginForm.username" placeholder="管理员账号" autocomplete="username" />
      <input v-model="loginForm.password" type="password" placeholder="密码" autocomplete="current-password" autofocus />

      <div class="captcha-row">
        <span class="captcha-question tabular">{{ captchaQuestion || '加载中…' }}</span>
        <input
          v-model="loginForm.captchaAnswer"
          class="tabular"
          placeholder="答案"
          inputmode="numeric"
          @keyup.enter="doLogin"
        />
        <button type="button" class="btn captcha-refresh" title="换一题" aria-label="换一题" @click="loadCaptcha">
          <WzIcon name="refresh" :size="15" />
        </button>
      </div>

      <p v-if="loginError" class="alert" role="alert">{{ loginError }}</p>

      <button class="btn primary block login-submit" type="submit" :disabled="loginBusy">
        {{ loginBusy ? '登录中…' : '登录' }}
      </button>
      <p class="tip">使用拥有后台权限的账号登录后方可访问运营功能。</p>
    </form>
  </div>
</template>

<style scoped>
.login-mask {
  position: relative;
  min-height: 100vh;
  display: grid;
  place-items: center;
  padding: 24px;
  overflow: hidden;
  background:
    radial-gradient(720px 420px at 50% 8%, rgba(226, 181, 102, 0.1), transparent 64%),
    radial-gradient(640px 420px at 84% 92%, rgba(127, 176, 208, 0.045), transparent 70%),
    #090a0c;
}

.login-mask::before {
  content: '';
  position: absolute;
  inset: 0;
  background-image:
    linear-gradient(rgba(255, 255, 255, 0.028) 1px, transparent 1px),
    linear-gradient(90deg, rgba(255, 255, 255, 0.028) 1px, transparent 1px);
  background-size: 46px 46px;
  mask-image: radial-gradient(circle at 50% 42%, #000 0%, transparent 72%);
  -webkit-mask-image: radial-gradient(circle at 50% 42%, #000 0%, transparent 72%);
  pointer-events: none;
}

.login-lang {
  position: absolute;
  top: 20px;
  right: 22px;
  z-index: 2;
}

.login-box {
  position: relative;
  z-index: 1;
  width: min(408px, 100%);
  padding: 34px 30px 26px;
  border-radius: 20px;
  border: 1px solid rgba(255, 255, 255, 0.09);
  background: linear-gradient(180deg, #16191e 0%, #101216 100%);
  box-shadow: 0 32px 80px rgba(0, 0, 0, 0.55), inset 0 1px 0 rgba(255, 255, 255, 0.055);
  display: flex;
  flex-direction: column;
  gap: 13px;
  animation: wz-fade-up 260ms var(--ease-snappy);
}

.login-box::before {
  content: '';
  position: absolute;
  top: 0;
  left: 30px;
  right: 30px;
  height: 1px;
  background: linear-gradient(90deg, transparent, rgba(226, 181, 102, 0.7), transparent);
}

.login-brand {
  display: flex;
  align-items: center;
  gap: 13px;
  margin-bottom: 8px;
}

.brand-mark {
  width: 44px;
  height: 44px;
  flex: none;
  display: grid;
  place-items: center;
  border-radius: 13px;
  border: 1px solid rgba(255, 255, 255, 0.16);
  background: linear-gradient(145deg, var(--accent-gold-hi), var(--accent-gold) 48%, var(--accent-gold-deep));
  color: var(--text-ink);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.4), 0 8px 22px rgba(0, 0, 0, 0.35);
}

.brand-eyebrow {
  display: block;
  margin-bottom: 3px;
  color: var(--accent-gold);
  font-size: 10px;
  font-weight: 600;
  letter-spacing: 0.14em;
  opacity: 0.9;
}

.login-brand strong {
  display: block;
  font-size: 20px;
  font-weight: 750;
  line-height: 1.2;
  letter-spacing: -0.01em;
}

.login-box input {
  width: 100%;
  height: 42px;
  padding: 0 13px;
  border-radius: 10px;
  border: 1px solid var(--border-default);
  background: #0b0d10;
  color: var(--text-primary);
  font-size: 13.5px;
  outline: none;
  transition: border-color var(--dur-fast) ease, box-shadow var(--dur-fast) ease;
}

.login-box input:hover {
  border-color: var(--border-strong);
}

.login-box input:focus,
.login-box input:focus-visible {
  outline: none;
  border-color: var(--accent-gold);
  box-shadow: 0 0 0 3px rgba(226, 181, 102, 0.12);
}

.login-box .alert {
  margin: 0;
}

.captcha-row {
  display: flex;
  align-items: stretch;
  gap: 8px;
}

.captcha-question {
  flex: 1;
  height: 42px;
  display: grid;
  place-items: center;
  border-radius: 10px;
  border: 1px solid rgba(226, 181, 102, 0.26);
  background: rgba(226, 181, 102, 0.07);
  color: var(--accent-gold-hi);
  font-family: var(--font-mono);
  font-size: 14px;
  font-weight: 600;
  letter-spacing: 0.04em;
}

.captcha-row input {
  width: 86px;
  flex: none;
  padding: 0;
  text-align: center;
}

.captcha-refresh {
  width: 42px;
  height: 42px;
  flex: none;
  padding: 0;
  border-radius: 10px;
  color: var(--text-secondary);
}

.login-submit {
  height: 44px;
  margin-top: 4px;
  border-radius: 10px;
  font-size: 13.5px;
  letter-spacing: 0.08em;
}

.login-box .tip {
  margin-top: 2px;
  text-align: center;
  font-size: 11.5px;
  line-height: 1.55;
  color: var(--text-muted);
}
</style>
