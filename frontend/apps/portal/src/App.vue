<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { authState, clearSession, isLoggedIn } from './lib/auth'
import coinIcon from './assets/coin.png'

const route = useRoute()
const router = useRouter()
const menuOpen = ref(false)
const navOpen = ref(false)

const loggedIn = computed(() => !!authState.user && isLoggedIn())
const isRules = computed(() => route.name === 'rules')
const isHistory = computed(() => route.name === 'history')

function leave() {
  clearSession()
  menuOpen.value = false
  navOpen.value = false
  router.push('/')
}

function closeNav() {
  navOpen.value = false
}
</script>

<template>
  <div class="shell">
    <nav class="nav" aria-label="主导航">
      <router-link class="brand" to="/" aria-label="拾光牌桌首页">
        <span class="mark"><i class="suit-mark"></i></span>
        <span class="wordmark">拾光牌桌</span>
      </router-link>

      <div class="links">
        <router-link to="/" :class="{ on: route.name === 'lobby' }">游戏大厅</router-link>
        <router-link to="/games/slot" :class="{ on: route.name === 'slot' }">幸运老虎机</router-link>
        <router-link to="/games/lottery" :class="{ on: route.name === 'lottery' }">幸运双色球</router-link>
        <router-link to="/games/roulette" :class="{ on: route.name === 'roulette' }">幸运轮盘</router-link>
        <router-link to="/games/mahjong" :class="{ on: route.name === 'mahjong' }">欢乐麻将</router-link>
        <router-link to="/games/blackjack" :class="{ on: route.name === 'blackjack' }">21点</router-link>
        <router-link to="/games/baccarat" :class="{ on: route.name === 'baccarat' }">百家乐</router-link>
        <router-link to="/games/holdem" :class="{ on: route.name === 'holdem' }">德州扑克</router-link>
        <router-link v-if="loggedIn" to="/history" :class="{ on: isHistory }">我的战绩</router-link>
        <router-link v-if="loggedIn" to="/recharge" :class="{ on: route.name === 'recharge' }">蛙币充值</router-link>
        <router-link to="/rules" :class="{ on: isRules }">发牌规则</router-link>
      </div>

      <div class="nav-user">
        <template v-if="loggedIn">
          <button class="user-chip" type="button" :aria-expanded="menuOpen" @click="menuOpen = !menuOpen">
            <span class="user-avatar">{{ (authState.user?.nickname ?? '玩').slice(0, 1) }}</span>
            <span class="user-name">{{ authState.user?.nickname }}</span>
            <span class="user-coin"><img :src="coinIcon" class="coin-icon" alt="" />蛙币 {{ authState.user?.coin ?? 0 }}</span>
            <span class="caret" :class="{ open: menuOpen }" aria-hidden="true">▾</span>
          </button>
          <div v-if="menuOpen" class="user-menu">
            <p class="menu-mail">{{ authState.user?.email ?? '未绑定邮箱' }}</p>
            <button type="button" @click="leave">退出登录</button>
          </div>
        </template>
        <template v-else>
          <router-link class="nav-btn" to="/login">登录</router-link>
          <router-link class="nav-btn solid" to="/register">注册</router-link>
        </template>
        <button
          class="burger"
          type="button"
          aria-label="菜单"
          :aria-expanded="navOpen"
          :class="{ open: navOpen }"
          @click="navOpen = !navOpen"
        >
          <i></i><i></i><i></i>
        </button>
      </div>
    </nav>

    <div v-if="navOpen" class="mobile-panel">
      <router-link to="/" :class="{ on: route.name === 'lobby' }" @click="closeNav">游戏大厅</router-link>
      <router-link to="/games/slot" :class="{ on: route.name === 'slot' }" @click="closeNav">幸运老虎机</router-link>
      <router-link to="/games/lottery" :class="{ on: route.name === 'lottery' }" @click="closeNav">幸运双色球</router-link>
      <router-link to="/games/roulette" :class="{ on: route.name === 'roulette' }" @click="closeNav">幸运轮盘</router-link>
      <router-link to="/games/mahjong" :class="{ on: route.name === 'mahjong' }" @click="closeNav">欢乐麻将</router-link>
      <router-link to="/games/blackjack" :class="{ on: route.name === 'blackjack' }" @click="closeNav">21点</router-link>
      <router-link to="/games/baccarat" :class="{ on: route.name === 'baccarat' }" @click="closeNav">百家乐</router-link>
      <router-link to="/games/holdem" :class="{ on: route.name === 'holdem' }" @click="closeNav">德州扑克</router-link>
      <router-link v-if="loggedIn" to="/history" :class="{ on: isHistory }" @click="closeNav">我的战绩</router-link>
      <router-link v-if="loggedIn" to="/recharge" :class="{ on: route.name === 'recharge' }" @click="closeNav">蛙币充值</router-link>
      <router-link to="/rules" :class="{ on: isRules }" @click="closeNav">发牌规则</router-link>
      <template v-if="!loggedIn">
        <router-link class="nav-btn" to="/login" @click="closeNav">登录</router-link>
        <router-link class="nav-btn solid" to="/register" @click="closeNav">注册</router-link>
      </template>
    </div>

    <router-view />
  </div>
</template>

<style>
:root {
  color-scheme: dark;
  --bg: #0b1016;
  --bg-deep: #080d12;
  --surface: #111a20;
  --surface-raised: #172229;
  --line: rgba(205, 222, 214, 0.12);
  --line-strong: rgba(205, 222, 214, 0.2);
  --text: #eaf1ec;
  --muted: #91a39d;
  --faint: #71827d;
  --gold: #e8bd70;
  --gold-hi: #f2d49a;
  --gold-deep: #b97d35;
  --felt: #174b3a;
  --felt-hi: #24664c;
  --mint: #82d5aa;
  --pink: #ff5ea8;
  --ice: #7cc7ff;
  --ink: #20170b;
  --radius: 14px;
}

* { box-sizing: border-box; }

html { min-width: 320px; background: var(--bg); }

body {
  margin: 0;
  min-height: 100vh;
  background:
    radial-gradient(700px 380px at 14% -8%, rgba(36, 102, 76, 0.16), transparent 68%),
    radial-gradient(720px 400px at 100% 5%, rgba(232, 189, 112, 0.06), transparent 70%),
    var(--bg);
  color: var(--text);
  font-family: 'Segoe UI', 'PingFang SC', 'Hiragino Sans GB', 'Microsoft YaHei', system-ui, sans-serif;
  -webkit-font-smoothing: antialiased;
}

button, input { font: inherit; }
button, a { -webkit-tap-highlight-color: transparent; }

:focus-visible {
  outline: 2px solid var(--gold-hi);
  outline-offset: 3px;
}

.shell {
  width: min(1240px, 100%);
  min-height: 100vh;
  margin: 0 auto;
  padding: 0 32px 64px;
}

.nav {
  position: sticky;
  top: 0;
  z-index: 50;
  display: flex;
  align-items: center;
  gap: 28px;
  margin: 0 -32px;
  padding: 15px 32px;
  border-bottom: 1px solid var(--line);
  background: rgba(11, 16, 22, 0.92);
  backdrop-filter: blur(18px);
  -webkit-backdrop-filter: blur(18px);
}

.brand { display: flex; align-items: center; gap: 11px; color: var(--text); text-decoration: none; }
.mark {
  width: 32px; height: 32px; display: grid; place-items: center;
  border: 1px solid rgba(232, 189, 112, 0.48); border-radius: 9px;
  background: linear-gradient(145deg, #f1d397, #c28b45); color: var(--ink);
}
.suit-mark { width: 11px; height: 11px; display: block; border-radius: 2px; background: currentColor; transform: rotate(45deg); }
.wordmark { font-size: 15px; font-weight: 700; letter-spacing: 0.08em; }
.links { display: flex; gap: 5px; margin-left: 12px; }
.links a {
  padding: 8px 13px; border-radius: 8px; color: var(--muted); font-size: 13px;
  text-decoration: none; transition: color 150ms ease, background 150ms ease;
}
.links a:hover, .links a.on { color: var(--text); background: rgba(205, 222, 214, 0.08); }
.links a.on { box-shadow: inset 0 -2px 0 var(--gold); }
.nav-user { position: relative; display: flex; align-items: center; gap: 9px; margin-left: auto; }
.nav-btn {
  padding: 8px 15px; border: 1px solid var(--line-strong); border-radius: 8px;
  color: #d2ddd7; font-size: 12.5px; text-decoration: none; transition: border-color 150ms ease, background 150ms ease;
}
.nav-btn:hover { border-color: rgba(232, 189, 112, 0.55); background: rgba(232, 189, 112, 0.06); }
.nav-btn.solid { border-color: var(--gold); background: var(--gold); color: var(--ink); font-weight: 700; }
.nav-btn.solid:hover { background: var(--gold-hi); }
.burger {
  display: none; width: 38px; height: 38px; flex-direction: column; justify-content: center; gap: 5px;
  padding: 8px; border: 1px solid var(--line-strong); border-radius: 9px; background: transparent; cursor: pointer;
}
.burger i { height: 2px; border-radius: 2px; background: #d2ddd7; transition: transform 160ms ease, opacity 160ms ease; }
.burger.open i:nth-child(1) { transform: translateY(7px) rotate(45deg); }
.burger.open i:nth-child(2) { opacity: 0; }
.burger.open i:nth-child(3) { transform: translateY(-7px) rotate(-45deg); }
.mobile-panel { display: none; }
.user-chip {
  display: flex; align-items: center; gap: 8px; padding: 5px 10px 5px 5px;
  border: 1px solid var(--line); border-radius: 9px; background: rgba(255, 255, 255, 0.035);
  color: #d6e0da; font-size: 12.5px; cursor: pointer;
}
.user-avatar {
  width: 26px; height: 26px; display: grid; place-items: center; border: 1px solid rgba(130, 213, 170, 0.32);
  border-radius: 7px; background: var(--felt); color: #d6f0df; font-size: 12px;
}
.user-coin {
  padding-left: 8px; border-left: 1px solid var(--line);
  color: var(--gold-hi); font-size: 11px; font-variant-numeric: tabular-nums; white-space: nowrap;
}
.coin-icon { width: 14px; height: 14px; margin-right: 4px; vertical-align: -2px; object-fit: contain; }
.caret { color: var(--faint); font-size: 9px; transition: transform 160ms ease; }
.caret.open { transform: rotate(180deg); }
.user-menu {
  position: absolute; top: 45px; right: 0; z-index: 20; min-width: 190px; padding: 8px;
  border: 1px solid var(--line-strong); border-radius: 10px; background: #172229; box-shadow: 0 18px 38px rgba(0, 0, 0, 0.38);
}
.menu-mail { margin: 0 0 6px; padding: 7px 9px; border-bottom: 1px solid var(--line); color: var(--faint); font-size: 11.5px; word-break: break-all; }
.user-menu button { width: 100%; padding: 9px; border: 0; border-radius: 7px; background: transparent; color: #d2ddd7; text-align: left; font-size: 12.5px; cursor: pointer; }
.user-menu button:hover { background: rgba(255, 255, 255, 0.06); }

/* Authentication pages share the same restrained portal language. */
.auth-page { display: grid; place-items: center; min-height: calc(100vh - 150px); padding: 40px 0; }
.auth-card {
  width: 100%; max-width: 430px; padding: 34px 32px 28px; border: 1px solid var(--line-strong);
  border-radius: 15px; background: linear-gradient(160deg, rgba(23, 34, 41, 0.98), rgba(15, 24, 29, 0.99));
  box-shadow: 0 28px 70px rgba(0, 0, 0, 0.32);
}
.auth-head { margin-bottom: 22px; }
.auth-head h1 { margin: 0; font-size: 25px; letter-spacing: -0.02em; }
.auth-head p { margin: 8px 0 0; color: var(--muted); font-size: 12.5px; line-height: 1.65; }
.field { margin-bottom: 14px; }
.field label { display: block; margin-bottom: 7px; color: #afbeb7; font-size: 12px; }
.field input {
  width: 100%; padding: 12px 13px; border: 1px solid var(--line); border-radius: 9px;
  background: rgba(7, 13, 17, 0.78); color: var(--text); font-size: 13.5px; outline: none;
  transition: border-color 140ms ease, box-shadow 140ms ease;
}
.field input::placeholder { color: #60716b; }
.field input:focus { border-color: rgba(232, 189, 112, 0.65); box-shadow: 0 0 0 3px rgba(232, 189, 112, 0.12); }
.field.invalid input { border-color: rgba(240, 133, 124, 0.7); }
.field .hint, .field .error { margin: 6px 0 0; font-size: 11.5px; }
.field .hint { color: var(--faint); }
.field .error { color: #f0857c; }
.captcha-row { display: flex; align-items: stretch; gap: 9px; }
.captcha-question {
  flex: 1; display: flex; align-items: center; justify-content: center; padding: 11px 12px;
  border: 1px dashed rgba(232, 189, 112, 0.4); border-radius: 9px; background: rgba(232, 189, 112, 0.07);
  color: var(--gold-hi); font-size: 15px; font-variant-numeric: tabular-nums; user-select: none;
}
.captcha-row input { width: 96px; flex: none; }
.captcha-refresh { width: 42px; border: 1px solid var(--line); border-radius: 9px; background: rgba(255, 255, 255, 0.04); color: #d2ddd7; cursor: pointer; }
.form-row { display: flex; align-items: center; justify-content: space-between; margin: 4px 0 18px; }
.checkbox { display: flex; align-items: center; gap: 8px; color: var(--muted); font-size: 12.5px; cursor: pointer; }
.checkbox input { width: 15px; height: 15px; accent-color: var(--gold-deep); }
.link { color: var(--gold); font-size: 12.5px; text-decoration: none; }
.link:hover { color: var(--gold-hi); text-decoration: underline; text-underline-offset: 3px; }
.submit {
  width: 100%; padding: 13px; border: 1px solid var(--gold); border-radius: 9px;
  background: var(--gold); color: var(--ink); font-size: 14px; font-weight: 700; cursor: pointer;
  transition: background 140ms ease, transform 140ms ease;
}
.submit:hover:not(:disabled) { background: var(--gold-hi); transform: translateY(-1px); }
.submit:disabled { opacity: 0.55; cursor: not-allowed; }
.auth-foot { margin: 18px 0 0; padding-top: 16px; border-top: 1px solid var(--line); color: var(--muted); text-align: center; font-size: 12.5px; }
.form-alert, .form-ok { margin: 0 0 16px; padding: 10px 13px; border-radius: 8px; font-size: 12.5px; }
.form-alert { border: 1px solid rgba(229, 83, 75, 0.34); background: rgba(180, 35, 24, 0.14); color: #f0857c; }
.form-ok { border: 1px solid rgba(130, 213, 170, 0.28); background: rgba(130, 213, 170, 0.08); color: var(--mint); }

@media (prefers-reduced-motion: reduce) {
  *, *::before, *::after { scroll-behavior: auto !important; animation-duration: 0.01ms !important; animation-iteration-count: 1 !important; transition-duration: 0.01ms !important; }
}

@media (max-width: 700px) {
  .shell { padding: 0 18px 40px; }
  .nav { gap: 12px; margin: 0 -18px; padding: 12px 18px; }
  .links { display: none; }
  .nav-user > .nav-btn { display: none; }
  .burger { display: flex; }
  .mobile-panel {
    display: flex; flex-direction: column; gap: 4px; margin: 0 -18px; padding: 11px 18px 16px;
    border-bottom: 1px solid var(--line); background: rgba(11, 16, 22, 0.97);
  }
  .mobile-panel > a { padding: 11px 12px; border-radius: 8px; color: #cbd7d1; font-size: 13.5px; text-decoration: none; }
  .mobile-panel > a.on { background: rgba(232, 189, 112, 0.08); color: var(--gold-hi); }
  .mobile-panel > a.nav-btn { border: 1px solid var(--line-strong); text-align: center; }
  .mobile-panel > a.solid { border-color: var(--gold); background: var(--gold); color: var(--ink); font-weight: 700; }
  .user-name { max-width: 90px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .auth-card { padding: 28px 22px 24px; }
}
</style>
