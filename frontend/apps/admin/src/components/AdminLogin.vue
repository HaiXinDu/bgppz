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
    if (!response.ok) {
      captchaQuestion.value = '加载失败'
      return
    }
    const payload = await response.json()
    if (payload.code === 0) {
      captchaId.value = payload.data.captchaId
      captchaQuestion.value = payload.data.question
      loginForm.captchaAnswer = ''
    } else {
      captchaQuestion.value = '加载失败'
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
  <div class="login-page">
    <WzLangSwitch class="login-lang" />

    <div class="login-shell">
      <section class="login-hero">
        <div class="hero-badge">
          <span class="brand-mark"><WzIcon name="spade" :size="18" /></span>
          <span>SHIGUANG OPERATIONS CONSOLE</span>
        </div>
        <h2>拾光牌桌<br />全平台运营指挥台</h2>
        <p>统一掌控多游戏盘面、实时牌桌场控、发牌策略风控、资金审核与 RBAC 细粒度权限治理。</p>

        <ul class="hero-pillars">
          <li>
            <WzIcon name="activity" :size="15" />
            <div>
              <strong>实时盘面与待办感知</strong>
              <small>全平台下注、派奖、净损益与待审队列一屏直达</small>
            </div>
          </li>
          <li>
            <WzIcon name="shield" :size="15" />
            <div>
              <strong>风控策略与全链路审计</strong>
              <small>发牌干预总开关、对局种子复盘与 KS 分布监控</small>
            </div>
          </li>
          <li>
            <WzIcon name="lock" :size="15" />
            <div>
              <strong>分级授权与操作留痕</strong>
              <small>敏感操作双重确认，全部动作实时写入审计流水</small>
            </div>
          </li>
        </ul>
      </section>

      <form class="login-box" @submit.prevent="doLogin">
        <div class="login-head">
          <span class="head-eyebrow">管理员身份核验</span>
          <h1>登录运营后台</h1>
        </div>

        <label class="login-field">
          <span>管理员账号</span>
          <input
            v-model="loginForm.username"
            placeholder="管理员账号"
            autocomplete="username"
          />
        </label>

        <label class="login-field">
          <span>登录密码</span>
          <input
            v-model="loginForm.password"
            type="password"
            placeholder="密码"
            autocomplete="current-password"
            autofocus
          />
        </label>

        <div class="login-field">
          <span>安全验证</span>
          <div class="captcha-row">
            <span class="captcha-question tabular">{{ captchaQuestion || '加载中…' }}</span>
            <input
              v-model="loginForm.captchaAnswer"
              class="tabular"
              placeholder="答案"
              inputmode="numeric"
              @keyup.enter="doLogin"
            />
            <button
              type="button"
              class="btn captcha-refresh"
              title="换一题"
              aria-label="换一题"
              @click="loadCaptcha"
            >
              <WzIcon name="refresh" :size="15" />
            </button>
          </div>
        </div>

        <p v-if="loginError" class="alert" role="alert">{{ loginError }}</p>

        <button class="btn primary block login-submit" type="submit" :disabled="loginBusy">
          {{ loginBusy ? '登录中…' : '登录' }}
        </button>

        <p class="tip">仅授权后台角色可访问；所有登录与敏感操作均会被审计记录。</p>
      </form>
    </div>
  </div>
</template>

<style scoped>
.login-page {
  position: relative;
  min-height: 100vh;
  display: grid;
  place-items: center;
  padding: 24px;
  overflow: hidden;
  background:
    radial-gradient(760px 460px at 22% 14%, rgba(226, 181, 102, 0.11), transparent 64%),
    radial-gradient(640px 420px at 86% 88%, rgba(56, 189, 248, 0.06), transparent 68%),
    #080a0d;
}

.login-page::before {
  content: '';
  position: absolute;
  inset: 0;
  background-image:
    linear-gradient(rgba(255, 255, 255, 0.025) 1px, transparent 1px),
    linear-gradient(90deg, rgba(255, 255, 255, 0.025) 1px, transparent 1px);
  background-size: 44px 44px;
  mask-image: radial-gradient(circle at 50% 45%, #000 0%, transparent 74%);
  -webkit-mask-image: radial-gradient(circle at 50% 45%, #000 0%, transparent 74%);
  pointer-events: none;
}

.login-lang {
  position: absolute;
  top: 20px;
  right: 22px;
  z-index: 2;
}

.login-shell {
  position: relative;
  z-index: 1;
  width: min(920px, 100%);
  display: grid;
  grid-template-columns: minmax(0, 1.1fr) minmax(0, 0.95fr);
  border-radius: 22px;
  border: 1px solid var(--border-default);
  background: rgba(15, 19, 25, 0.85);
  box-shadow: var(--shadow-lg);
  overflow: hidden;
  backdrop-filter: blur(16px);
}

.login-hero {
  padding: 40px 36px;
  background:
    radial-gradient(460px 320px at 10% 0%, rgba(226, 181, 102, 0.12), transparent 68%),
    linear-gradient(165deg, #131820 0%, #0d1016 100%);
  border-right: 1px solid var(--border-subtle);
  display: flex;
  flex-direction: column;
  justify-content: center;
  gap: 18px;
}

.hero-badge {
  display: inline-flex;
  align-items: center;
  gap: 10px;
  color: var(--accent-gold);
  font-size: 11px;
  font-weight: 700;
  letter-spacing: 0.14em;
}

.brand-mark {
  width: 34px;
  height: 34px;
  border-radius: 10px;
  display: grid;
  place-items: center;
  background: linear-gradient(145deg, var(--accent-gold-hi), var(--accent-gold) 48%, var(--accent-gold-deep));
  color: var(--text-ink);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.45);
}

.login-hero h2 {
  margin: 0;
  font-size: 28px;
  line-height: 1.25;
  font-weight: 800;
  letter-spacing: -0.02em;
  color: var(--text-primary);
}

.login-hero > p {
  margin: 0;
  color: var(--text-secondary);
  font-size: 13px;
  line-height: 1.65;
}

.hero-pillars {
  list-style: none;
  margin: 8px 0 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.hero-pillars li {
  display: flex;
  align-items: flex-start;
  gap: 11px;
  padding: 11px 13px;
  border-radius: var(--radius-md);
  border: 1px solid var(--border-subtle);
  background: rgba(255, 255, 255, 0.02);
  color: var(--accent-gold-hi);
}

.hero-pillars strong {
  display: block;
  font-size: 12.5px;
  color: var(--text-primary);
}

.hero-pillars small {
  display: block;
  margin-top: 2px;
  font-size: 11.5px;
  color: var(--text-muted);
}

.login-box {
  position: relative;
  padding: 38px 34px 32px;
  display: flex;
  flex-direction: column;
  justify-content: center;
  gap: 14px;
  background: linear-gradient(180deg, #141922 0%, #10141b 100%);
}

.login-head {
  margin-bottom: 4px;
}

.head-eyebrow {
  display: block;
  font-size: 11px;
  font-weight: 700;
  letter-spacing: 0.1em;
  color: var(--accent-gold);
  margin-bottom: 4px;
}

.login-head h1 {
  margin: 0;
  font-size: 22px;
  font-weight: 750;
  color: var(--text-primary);
}

.login-field {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.login-field > span {
  font-size: 12px;
  font-weight: 600;
  color: var(--text-secondary);
}

.login-box input {
  width: 100%;
  height: 42px;
  padding: 0 13px;
  border-radius: 10px;
  border: 1px solid var(--border-default);
  background: var(--bg-inset);
  color: var(--text-primary);
  font-size: 13.5px;
  outline: none;
  transition: border-color var(--dur-fast) ease, box-shadow var(--dur-fast) ease;
}

.login-box input:hover {
  border-color: var(--border-strong);
}

.login-box input:focus {
  border-color: var(--accent-gold);
  box-shadow: 0 0 0 3px rgba(226, 181, 102, 0.14);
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
  border: 1px solid rgba(226, 181, 102, 0.3);
  background: rgba(226, 181, 102, 0.08);
  color: var(--accent-gold-hi);
  font-family: var(--font-mono);
  font-size: 14px;
  font-weight: 700;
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
}

.login-submit {
  height: 44px;
  margin-top: 4px;
  border-radius: 10px;
  font-size: 13.5px;
  letter-spacing: 0.08em;
}

.login-box .alert {
  margin: 0;
}

.login-box .tip {
  text-align: center;
  font-size: 11.5px;
}

@media (max-width: 820px) {
  .login-shell {
    grid-template-columns: minmax(0, 1fr);
    max-width: 430px;
  }
  .login-hero {
    display: none;
  }
  .login-box {
    padding: 32px 24px 26px;
  }
}
</style>
