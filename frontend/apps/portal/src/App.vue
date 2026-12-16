<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import { games, loadCatalog } from './lib/gameCatalog'
import { http } from './lib/http'
import { useRoute, useRouter } from 'vue-router'
import { WzComplianceNotice, WzIcon, WzLangSwitch } from '@wz/ui'
import { authState, clearSession, isLoggedIn } from './lib/auth'
import { lobbySearch, pendingLobbySection } from './lib/lobbyState'

const route = useRoute()
const router = useRouter()
const menuOpen = ref(false)
const gamesOpen = ref(false)
const navOpen = ref(false)
const activeSection = ref<'lobby' | 'live' | 'rank'>('lobby')

const loggedIn = computed(() => !!authState.user && isLoggedIn())
const isLobby = computed(() => route.name === 'lobby')
const isRules = computed(() => route.name === 'rules')
const isHistory = computed(() => route.name === 'history')
const isRecharge = computed(() => route.name === 'recharge')

const GAME_ITEMS = computed(() => games.value
  .filter(g => g.code !== 'ddzz' && g.status === 'ON')
  .map(g => ({ name: g.code, label: g.name, to: g.route, icon: g.icon, tag: g.minBet + ' 蛙币起' })))
const isGameRoute = computed(() => GAME_ITEMS.value.some(g => g.name === route.name))

function reportPresence() {
  if (document.hidden || !loggedIn.value || !isGameRoute.value) return
  void http('/api/lobby/presence?gameCode=' + encodeURIComponent(String(route.name)), { method: 'POST' })
    .catch(() => undefined)
}
let presenceTimer: number
watch([isGameRoute, () => route.name, loggedIn], reportPresence)

const formattedCoin = computed(() => (authState.user?.coin ?? 0).toLocaleString('zh-CN'))

function goHome() {
  closeAll()
  activeSection.value = 'lobby'
  lobbySearch.value = ''
  window.scrollTo({ top: 0, behavior: 'smooth' })
}

function leave() {
  clearSession()
  menuOpen.value = false
  navOpen.value = false
  router.push('/')
}

function closeAll() {
  menuOpen.value = false
  gamesOpen.value = false
  navOpen.value = false
}

async function goLobbySection(section: 'lobby' | 'live' | 'rank' | 'records') {
  closeAll()
  if (section !== 'records') {
    activeSection.value = section
  }
  if (route.name !== 'lobby') {
    pendingLobbySection.value = section
    await router.push('/')
    return
  }
  await nextTick()
  const el = document.getElementById(section)
  if (el) {
    el.scrollIntoView({ behavior: 'smooth', block: 'start' })
  } else if (section === 'lobby') {
    window.scrollTo({ top: 0, behavior: 'smooth' })
  }
}

async function onSearchInput(event: Event) {
  const val = (event.target as HTMLInputElement).value
  lobbySearch.value = val
  if (val.trim() && route.name !== 'lobby') {
    pendingLobbySection.value = 'lobby'
    await router.push('/')
  }
}

function onDocClick(event: MouseEvent) {
  const target = event.target as HTMLElement | null
  if (!target?.closest('.games-dropdown')) gamesOpen.value = false
  if (!target?.closest('.user-dropdown')) menuOpen.value = false
}

watch(
  () => route.fullPath,
  () => {
    closeAll()
    if (route.name === 'lobby' && !pendingLobbySection.value) {
      activeSection.value = 'lobby'
    }
  }
)
onMounted(() => {
  document.addEventListener('click', onDocClick)
  if (!games.value.length) void loadCatalog()
  reportPresence()
  presenceTimer = window.setInterval(reportPresence, 30_000)
})
onUnmounted(() => {
  document.removeEventListener('click', onDocClick)
  window.clearInterval(presenceTimer)
})
</script>

<template>
  <div class="shell" :class="{ 'shell--lobby': isLobby }">
    <header class="topbar">
      <div class="topbar__inner">
        <router-link class="brand" to="/" aria-label="拾光牌桌首页" @click="goHome">
          <span class="brand__logo" aria-hidden="true"></span>
          <span class="brand__text">
            <strong>拾光牌桌</strong>
            <small>SHIGUANG · TABLE</small>
          </span>
        </router-link>

        <nav class="nav" aria-label="主导航">
          <a
            class="nav__item"
            :class="{ 'is-active': isLobby && activeSection === 'lobby' }"
            href="#/"
            @click.prevent="goLobbySection('lobby')"
          >
            大厅
          </a>
          <a
            class="nav__item"
            :class="{ 'is-active': isLobby && activeSection === 'live' }"
            href="#/"
            @click.prevent="goLobbySection('live')"
          >
            实时开奖
          </a>
          <a
            class="nav__item"
            :class="{ 'is-active': isLobby && activeSection === 'rank' }"
            href="#/"
            @click.prevent="goLobbySection('rank')"
          >
            排行榜
          </a>
          <router-link
            v-if="loggedIn"
            class="nav__item"
            :class="{ 'is-active': isHistory }"
            to="/history"
          >
            战绩
          </router-link>
          <a
            v-else
            class="nav__item"
            href="#/"
            @click.prevent="goLobbySection('records')"
          >
            战绩
          </a>
          <router-link
            class="nav__item"
            :class="{ 'is-active': isRecharge }"
            :to="loggedIn ? '/recharge' : '/login?redirect=/recharge'"
          >
            钱包
          </router-link>

          <div v-if="!isLobby" class="games-dropdown">
            <button
              type="button"
              class="nav__item nav__trigger"
              :class="{ 'is-active': isGameRoute || gamesOpen }"
              :aria-expanded="gamesOpen"
              @click.stop="gamesOpen = !gamesOpen; menuOpen = false"
            >
              <span>场馆</span>
              <WzIcon name="chevron-down" :size="13" class="caret-icon" :class="{ open: gamesOpen }" />
            </button>

            <Transition name="drop">
              <div v-if="gamesOpen" class="games-menu" role="menu">
                <router-link
                  v-for="item in GAME_ITEMS"
                  :key="item.name"
                  :to="item.to"
                  class="games-item"
                  :class="{ active: route.name === item.name }"
                  @click="gamesOpen = false"
                >
                  <span class="games-icon"><WzIcon :name="item.icon" :size="15" /></span>
                  <span class="games-text">
                    <strong>{{ item.label }}</strong>
                    <small>{{ item.tag }}</small>
                  </span>
                </router-link>
              </div>
            </Transition>
          </div>
        </nav>

        <div class="topbar__right">
          <label class="search">
            <svg viewBox="0 0 24 24" aria-hidden="true">
              <circle cx="11" cy="11" r="7" />
              <path d="m20 20-3.5-3.5" />
            </svg>
            <input
              id="searchInput"
              aria-label="搜索游戏 / 编码"
              :value="lobbySearch"
              type="search"
              placeholder="搜索游戏 / 编码"
              autocomplete="off"
              @input="onSearchInput"
            />
          </label>

          <WzLangSwitch class="topbar-lang" />

          <template v-if="loggedIn">
            <div class="wallet" id="wallet">
              <span class="coin" aria-hidden="true"></span>
              <span class="wallet__num" id="walletBalance">{{ formattedCoin }}</span>
              <span class="wallet__unit">蛙币</span>
              <button
                type="button"
                class="wz-btn wz-btn--gold wz-btn--sm"
                @click="router.push('/recharge')"
              >
                充值
              </button>
            </div>

            <div class="user-dropdown">
              <button
                class="avatar-chip"
                type="button"
                aria-label="个人中心"
                :aria-expanded="menuOpen"
                @click.stop="menuOpen = !menuOpen; gamesOpen = false"
              >
                <span class="avatar-circle">
                  <img
                    alt=""
                    class="avatar-img"
                    src="data:image/svg+xml;utf8,<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 40 40'><rect width='40' height='40' fill='%23214b3c'/><circle cx='20' cy='16' r='7' fill='%23e8c27a'/><path d='M6 38c2-9 8-13 14-13s12 4 14 13' fill='%23e8c27a'/></svg>"
                  />
                  <i class="avatar__dot"></i>
                </span>
                <span class="user-name">{{ authState.user?.nickname }}</span>
                <WzIcon name="chevron-down" :size="12" class="caret" :class="{ open: menuOpen }" />
              </button>

              <Transition name="drop">
                <div v-if="menuOpen" class="user-menu">
                  <p class="menu-mail">{{ authState.user?.email ?? '未绑定邮箱' }}</p>
                  <router-link to="/history" class="menu-link" @click="menuOpen = false">
                    <WzIcon name="history" :size="14" />
                    <span>战绩与流水</span>
                  </router-link>
                  <router-link to="/recharge" class="menu-link" @click="menuOpen = false">
                    <WzIcon name="wallet" :size="14" />
                    <span>蛙币充值</span>
                  </router-link>
                  <router-link to="/rules" class="menu-link" @click="menuOpen = false">
                    <WzIcon name="shield" :size="14" />
                    <span>发牌规则</span>
                  </router-link>
                  <button type="button" class="menu-logout" @click="leave">
                    <WzIcon name="logout" :size="14" />
                    <span>退出登录</span>
                  </button>
                </div>
              </Transition>
            </div>
          </template>

          <template v-else>
            <router-link class="wz-btn wz-btn--ghost wz-btn--sm auth-nav-btn" to="/login">登录</router-link>
            <router-link class="wz-btn wz-btn--gold wz-btn--sm auth-nav-btn" to="/register">注册领币</router-link>
          </template>

          <button
            class="burger"
            type="button"
            aria-label="菜单"
            :aria-expanded="navOpen"
            @click="navOpen = !navOpen"
          >
            <WzIcon :name="navOpen ? 'x' : 'menu'" :size="18" />
          </button>
        </div>
      </div>
    </header>

    <Transition name="drop">
      <div v-if="navOpen" class="mobile-panel">
        <a href="#/" :class="{ on: isLobby && activeSection === 'lobby' }" @click.prevent="goLobbySection('lobby')">大厅</a>
        <a href="#/" :class="{ on: isLobby && activeSection === 'live' }" @click.prevent="goLobbySection('live')">实时开奖</a>
        <a href="#/" :class="{ on: isLobby && activeSection === 'rank' }" @click.prevent="goLobbySection('rank')">排行榜</a>
        <div class="mobile-group-label">娱乐场馆</div>
        <div class="mobile-games">
          <router-link
            v-for="item in GAME_ITEMS"
            :key="item.name"
            :to="item.to"
            :class="{ on: route.name === item.name }"
            @click="closeAll"
          >
            <WzIcon :name="item.icon" :size="14" />
            <span>{{ item.label }}</span>
          </router-link>
        </div>
        <router-link v-if="loggedIn" to="/history" :class="{ on: isHistory }" @click="closeAll">我的战绩</router-link>
        <router-link v-if="loggedIn" to="/recharge" :class="{ on: isRecharge }" @click="closeAll">蛙币充值</router-link>
        <router-link to="/rules" :class="{ on: isRules }" @click="closeAll">发牌规则</router-link>
        <div v-if="!loggedIn" class="mobile-auth">
          <router-link class="wz-btn wz-btn--ghost wz-btn--sm" to="/login" @click="closeAll">登录</router-link>
          <router-link class="wz-btn wz-btn--gold wz-btn--sm" to="/register" @click="closeAll">注册领币</router-link>
        </div>
      </div>
    </Transition>

    <main class="shell-main" :class="{ 'shell-main--lobby': isLobby }">
      <router-view v-slot="{ Component }">
        <Transition name="page" mode="out-in">
          <component :is="Component" />
        </Transition>
      </router-view>
    </main>

    <WzComplianceNotice />
  </div>
</template>

<style>
.shell {
  --display-type: 'STSong', 'Songti SC', 'SimSun', 'Noto Serif CJK SC', serif;
  min-height: 100vh;
  display: flex;
  flex-direction: column;
  overflow-x: clip;
}

.shell--lobby, .shell:has(.auth-page) {
  background:
    radial-gradient(ellipse 75% 760px at 50% 0, #12534e, transparent 90%),
    radial-gradient(ellipse 70% 600px at 0% 54%, #0a302e, transparent),
    #061819;
}

/* ---------- 顶栏（对齐 wz-lobby） ---------- */
.topbar {
  position: sticky;
  top: 0;
  z-index: 50;
  background: #061b1bed;
  backdrop-filter: blur(14px) saturate(140%);
  -webkit-backdrop-filter: blur(14px) saturate(140%);
  border-bottom: 1px solid rgba(255, 255, 255, 0.06);
}

.topbar::after {
  content: '';
  position: absolute;
  left: 0;
  right: 0;
  bottom: -1px;
  height: 1px;
  pointer-events: none;
  background: linear-gradient(90deg, transparent, rgba(232, 194, 122, 0.55), transparent);
}

.topbar__inner {
  max-width: 1440px;
  margin: 0 auto;
  height: 64px;
  padding: 0 24px;
  display: flex;
  align-items: center;
  gap: 28px;
}

.brand {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-shrink: 0;
  text-decoration: none;
}

.brand__logo {
  width: 42px;
  height: 42px;
  border-radius: 50%;
  background: url('./assets/lobby/wabi.png') center / cover no-repeat;
  filter: drop-shadow(0 3px 10px rgba(232, 194, 122, 0.45));
  transition: transform 0.6s cubic-bezier(0.3, 1.6, 0.5, 1);
}

.brand:hover .brand__logo {
  transform: rotate(-12deg) scale(1.08);
}

.brand__text strong {
  display: block;
  font-family: var(--display-type);
  font-size: 22px;
  font-weight: 800;
  letter-spacing: 2px;
  line-height: 1.15;
  background: linear-gradient(180deg, #ffe3a3, #e8c27a);
  -webkit-background-clip: text;
  background-clip: text;
  color: transparent;
}

.brand__text small {
  display: block;
  font-size: 9px;
  letter-spacing: 2px;
  color: #94b8ab;
  line-height: 1.2;
}

.nav {
  display: flex;
  align-items: center;
  gap: 4px;
}

.nav__item {
  position: relative;
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 8px 14px;
  border-radius: 10px;
  border: 0;
  background: transparent;
  color: #a9b8b0;
  font-size: 15px;
  font-weight: 500;
  text-decoration: none;
  cursor: pointer;
  white-space: nowrap;
  transition: 0.2s;
}

.nav__item:hover {
  color: #eef2ee;
  background: rgba(255, 255, 255, 0.05);
}

.nav__item.is-active {
  color: #ffdd94;
  background: linear-gradient(0deg, #e8c27a19, transparent);
}

.nav__item.is-active::after {
  content: '';
  position: absolute;
  left: 50%;
  bottom: -12px;
  width: 26px;
  height: 2px;
  margin-left: -13px;
  box-shadow: 0 -2px 10px #e8c27a80;
  border-radius: 3px;
  background: #e8c27a;
}

.topbar__right {
  margin-left: auto;
  display: flex;
  align-items: center;
  gap: 14px;
}

.search {
  display: flex;
  align-items: center;
  gap: 8px;
  height: 38px;
  padding: 0 14px;
  width: 220px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.05);
  border: 1px solid rgba(255, 255, 255, 0.06);
  transition: 0.2s;
}

.search:focus-within {
  border-color: #e8c27a;
  background: rgba(255, 255, 255, 0.08);
}

.search svg {
  width: 16px;
  height: 16px;
  fill: none;
  stroke: #6d8077;
  stroke-width: 2;
  flex-shrink: 0;
}

.search input {
  flex: 1;
  min-width: 0;
  border: 0;
  outline: 0;
  background: none;
  color: #eef2ee;
  font-size: 14px;
}

.search input::placeholder {
  color: #97b5ad;
}

.wallet {
  display: flex;
  align-items: center;
  gap: 8px;
  height: 40px;
  padding: 0 5px 0 12px;
  border-radius: 999px;
  background: linear-gradient(90deg, rgba(232, 194, 122, 0.12), rgba(232, 194, 122, 0.04));
  border: 1px solid rgba(232, 194, 122, 0.14);
}

.coin {
  display: inline-block;
  flex-shrink: 0;
  vertical-align: -5px;
  width: 22px;
  height: 22px;
  aspect-ratio: 1;
  border-radius: 50%;
  background: url('./assets/lobby/wabi.png') center / cover no-repeat;
  box-shadow: 0 0 0 1px rgba(122, 84, 24, 0.45), 0 2px 8px rgba(232, 194, 122, 0.35);
}

.wallet .coin {
  width: 28px;
  height: 28px;
  margin-left: -6px;
}

.wallet:hover .coin {
  animation: wz-coinflip 0.8s;
}

@keyframes wz-coinflip {
  to {
    transform: rotateY(360deg);
  }
}

.wallet__num {
  font-family: var(--font-mono);
  font-variant-numeric: tabular-nums;
  font-weight: 700;
  font-size: 15px;
  background: linear-gradient(180deg, #fff3cf, #e8c27a);
  -webkit-background-clip: text;
  background-clip: text;
  color: transparent;
}

.wallet__unit {
  font-size: 12px;
  color: #6d8077;
}

.wz-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  height: 40px;
  padding: 0 18px;
  border-radius: 999px;
  border: 0;
  font-weight: 600;
  text-decoration: none;
  cursor: pointer;
  white-space: nowrap;
  transition: transform 0.15s, box-shadow 0.2s, background 0.2s;
}

.wz-btn:active {
  transform: scale(0.97);
}

.wz-btn--gold {
  position: relative;
  overflow: hidden;
  color: #3d2706;
  background: linear-gradient(180deg, #ffe3a3, #e8c27a 45%, #c8913a);
  box-shadow: 0 4px 14px rgba(232, 194, 122, 0.28), inset 0 1px 0 rgba(255, 255, 255, 0.6);
}

.wz-btn--gold::after {
  content: '';
  position: absolute;
  top: 0;
  bottom: 0;
  left: -60%;
  width: 40%;
  background: linear-gradient(100deg, transparent, rgba(255, 255, 255, 0.7), transparent);
  transform: skewX(-20deg);
  transition: left 0.6s;
}

.wz-btn--gold:hover::after {
  left: 130%;
}

.wz-btn--gold:hover {
  box-shadow: 0 6px 22px rgba(232, 194, 122, 0.45), inset 0 1px 0 rgba(255, 255, 255, 0.6);
}

.wz-btn--ghost {
  border: 1px solid rgba(255, 255, 255, 0.25);
  background: rgba(255, 255, 255, 0.04);
  color: #eef2ee;
}

.wz-btn--ghost:hover {
  background: rgba(255, 255, 255, 0.1);
}

.wz-btn--sm {
  height: 30px;
  padding: 0 14px;
  font-size: 13px;
}

.avatar-chip {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  height: 40px;
  padding: 0 10px 0 4px;
  border-radius: 999px;
  border: 1px solid rgba(232, 194, 122, 0.22);
  background: rgba(255, 255, 255, 0.04);
  color: #eef2ee;
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
  transition: border-color 0.2s, background 0.2s;
}

.avatar-chip:hover {
  border-color: rgba(232, 194, 122, 0.55);
  background: rgba(255, 255, 255, 0.08);
}

.avatar-circle {
  position: relative;
  width: 32px;
  height: 32px;
  border-radius: 50%;
  display: grid;
  place-items: center;
  background: linear-gradient(145deg, #214b3c, #112a21);
  border: 2px solid #e8c27a;
  color: #ffe3a3;
  font-size: 13px;
  font-weight: 800;
}

.avatar-img {
  width: 100%;
  height: 100%;
  border-radius: 50%;
  display: block;
}

.avatar__dot {
  position: absolute;
  right: -2px;
  bottom: -2px;
  width: 10px;
  height: 10px;
  border-radius: 50%;
  background: #30c27a;
  border: 2px solid #08110e;
}

.user-name {
  max-width: 96px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.games-dropdown,
.user-dropdown {
  position: relative;
}

.caret-icon,
.caret {
  transition: transform 160ms ease;
}

.caret-icon.open,
.caret.open {
  transform: rotate(180deg);
}

.games-menu {
  position: absolute;
  top: 46px;
  left: 0;
  z-index: var(--z-dropdown);
  width: 340px;
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 6px;
  padding: 10px;
  border-radius: 16px;
  border: 1px solid rgba(232, 194, 122, 0.22);
  background: #0f201a;
  box-shadow: 0 20px 50px rgba(0, 0, 0, 0.55);
}

.games-item {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 9px 10px;
  border-radius: 10px;
  border: 1px solid transparent;
  text-decoration: none;
  transition: background 0.15s ease, border-color 0.15s ease;
}

.games-item:hover {
  background: rgba(255, 255, 255, 0.05);
}

.games-item.active {
  border-color: rgba(232, 194, 122, 0.45);
  background: rgba(232, 194, 122, 0.1);
}

.games-icon {
  width: 28px;
  height: 28px;
  display: grid;
  place-items: center;
  flex: none;
  border-radius: 8px;
  background: rgba(232, 194, 122, 0.1);
  color: #ffe3a3;
}

.games-text {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.games-text strong {
  font-size: 12.5px;
  font-weight: 600;
  color: #eef2ee;
}

.games-text small {
  font-size: 10.5px;
  color: #6d8077;
}

.user-menu {
  position: absolute;
  top: 48px;
  right: 0;
  z-index: var(--z-dropdown);
  min-width: 196px;
  padding: 8px;
  border-radius: 14px;
  border: 1px solid rgba(232, 194, 122, 0.22);
  background: #0f201a;
  box-shadow: 0 20px 50px rgba(0, 0, 0, 0.55);
}

.menu-mail {
  margin: 0 0 6px;
  padding: 6px 8px 8px;
  border-bottom: 1px solid rgba(255, 255, 255, 0.06);
  color: #6d8077;
  font-size: 11.5px;
  word-break: break-all;
}

.menu-link,
.menu-logout {
  width: 100%;
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px 10px;
  border: 0;
  border-radius: 8px;
  background: transparent;
  color: #a9b8b0;
  font-size: 13px;
  text-decoration: none;
  text-align: left;
  cursor: pointer;
}

.menu-link:hover,
.menu-logout:hover {
  background: rgba(255, 255, 255, 0.06);
  color: #eef2ee;
}

.burger {
  display: none;
  width: 36px;
  height: 36px;
  place-items: center;
  border-radius: 10px;
  border: 1px solid rgba(255, 255, 255, 0.12);
  background: rgba(255, 255, 255, 0.04);
  color: #eef2ee;
  cursor: pointer;
}

.mobile-panel {
  display: none;
}

.shell-main {
  width: min(1180px, 100%);
  flex: 1;
  margin: 0 auto;
  padding: 0 24px calc(var(--wz-compliance-h, calc(88px + env(safe-area-inset-bottom, 0px))) + 12px);
}

.shell-main--lobby {
  width: 100%;
  padding: 0 0 calc(var(--wz-compliance-h, calc(88px + env(safe-area-inset-bottom, 0px))) + 12px);
}

/* Shared Auth Form Controls */
.field { margin-bottom: 14px; }
.field label { display: block; margin-bottom: 6px; color: var(--text-secondary); font-size: 12px; font-weight: 600; }
.field .optional { margin-left: 4px; color: var(--text-muted); font-weight: 400; }
.field input {
  width: 100%; height: 42px; padding: 0 13px; border-radius: var(--radius-sm);
  border: 1px solid var(--border-default); background: var(--bg-inset);
  color: var(--text-primary); font-size: 13.5px; outline: none;
  transition: border-color var(--dur-fast) ease, box-shadow var(--dur-fast) ease;
}
.field input::placeholder { color: var(--text-muted); }
.field input:focus { border-color: var(--accent-gold); box-shadow: 0 0 0 3px rgba(245, 196, 105, 0.14); }
.field.invalid input { border-color: var(--border-loss); }
.field .hint, .field .error { margin: 5px 0 0; font-size: 11.5px; }
.field .hint { color: var(--text-muted); }
.field .error { color: #ff9ba4; }
.input-wrap { position: relative; }
.input-wrap input { padding-right: 40px; }
.pwd-toggle {
  position: absolute; top: 50%; right: 6px; transform: translateY(-50%);
  width: 30px; height: 30px; display: grid; place-items: center;
  border: 0; border-radius: 6px; background: transparent; color: var(--text-muted); cursor: pointer;
}
.pwd-toggle:hover { color: var(--text-primary); }
.form-row { display: flex; align-items: center; justify-content: space-between; margin: 4px 0 18px; }
.checkbox { display: flex; align-items: center; gap: 8px; color: var(--text-secondary); font-size: 12.5px; cursor: pointer; }
.checkbox input { width: 15px; height: 15px; accent-color: var(--accent-gold); }
.link { color: var(--accent-gold); font-size: 12.5px; font-weight: 600; text-decoration: none; }
.link:hover { color: var(--accent-gold-hi); text-decoration: underline; text-underline-offset: 3px; }
.submit {
  width: 100%; height: 44px; border: 1px solid var(--accent-gold); border-radius: var(--radius-sm);
  background: linear-gradient(135deg, var(--accent-gold-hi), var(--accent-gold));
  color: var(--text-ink); font-size: 14px; font-weight: 700; cursor: pointer; box-shadow: var(--shadow-gold);
}
.submit:hover:not(:disabled) { filter: brightness(1.05); }
.submit:disabled { opacity: 0.52; cursor: not-allowed; }

.drop-enter-active, .drop-leave-active { transition: opacity 150ms ease, transform 150ms var(--ease-snappy); }
.drop-enter-from, .drop-leave-to { opacity: 0; transform: translateY(-6px); }

.page-enter-active { transition: opacity 200ms ease, transform 220ms var(--ease-snappy); }
.page-leave-active { transition: opacity 120ms ease, transform 120ms ease; }
.page-enter-from { opacity: 0; transform: translateY(8px); }
.page-leave-to { opacity: 0; transform: translateY(-4px); }

/* English labels are wider: tighten desktop chrome before the nav collapses. */
@media (min-width: 1201px) {
  :root:lang(en) .nav__item {
    padding: 8px 10px;
    font-size: 14px;
  }
  :root:lang(en) .search {
    width: 160px;
  }
  :root:lang(en) .topbar__right {
    gap: 8px;
  }
  :root:lang(en) .brand {
    gap: 8px;
  }
  :root:lang(en) .brand__text strong {
    font-size: 18px;
  }
}

@media (max-width: 1280px) {
  .search {
    width: 160px;
  }
  :root:lang(en) .brand__text strong {
    font-size: 17px;
  }
  :root:lang(en) .brand__text small {
    display: none;
  }
}

@media (max-width: 1460px) {
  .shell--lobby:lang(en) .nav { display: none; }
  .shell--lobby:lang(en) .burger { display: grid; }
}

@media (max-width: 1200px) {
  .nav {
    display: none;
  }
  .burger {
    display: grid;
  }
}
@media (max-width: 1460px) {
  .mobile-panel {
    position: sticky;
    top: 64px;
    z-index: 45;
    max-height: calc(100dvh - 160px);
    overflow-y: auto;
    display: flex;
    flex-direction: column;
    gap: 6px;
    padding: 12px 16px 18px;
    border-bottom: 1px solid rgba(255, 255, 255, 0.06);
    background: rgba(13, 26, 21, 0.96);
    backdrop-filter: blur(12px);
  }
  .mobile-panel > a {
    padding: 10px 12px;
    border-radius: 10px;
    color: #a9b8b0;
    font-size: 14px;
    font-weight: 600;
    text-decoration: none;
  }
  .mobile-panel > a.on {
    background: rgba(232, 194, 122, 0.12);
    color: #ffe3a3;
  }
  .mobile-group-label {
    margin: 4px 0 2px;
    padding: 0 12px;
    color: #6d8077;
    font-size: 11px;
    font-weight: 600;
  }
  .mobile-games {
    display: grid;
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: 6px;
  }
  .mobile-games a {
    display: flex;
    align-items: center;
    gap: 8px;
    padding: 9px 10px;
    border-radius: 10px;
    border: 1px solid rgba(255, 255, 255, 0.06);
    background: rgba(255, 255, 255, 0.03);
    color: #a9b8b0;
    font-size: 12.5px;
    text-decoration: none;
  }
  .mobile-games a.on {
    border-color: rgba(232, 194, 122, 0.45);
    color: #ffe3a3;
  }
  .mobile-auth {
    display: grid;
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: 8px;
    margin-top: 6px;
  }
}

@media (max-width: 720px) {
  .topbar__inner {
    padding: 0 14px;
    gap: 12px;
  }
  .brand__logo {
    width: 34px;
    height: 34px;
  }
  .brand__text small,
  .search,
  .wallet__unit,
  .avatar-chip .user-name,
  .avatar-chip .caret {
    display: none;
  }
  .topbar__right { gap: 8px; }
  .topbar-lang :deep(.wz-lang-btn) {
    height: 32px;
    padding: 0 8px;
    font-size: 12px;
  }
  .auth-nav-btn { padding: 0 10px; }
  .avatar-chip {
    padding: 0;
    border: 0;
    background: transparent;
  }
  .shell-main:not(.shell-main--lobby) {
    padding-left: 16px;
    padding-right: 16px;
    padding-bottom: calc(var(--wz-compliance-h, calc(88px + env(safe-area-inset-bottom, 0px))) + 12px);
  }
}
@media (min-width: 1201px) and (max-width: 1320px) {
  .shell--lobby .topbar__inner { gap: 14px; }
  .shell--lobby .topbar__right { gap: 8px; }
  .shell--lobby .avatar-chip .user-name { display: none; }
}
@media (max-width: 1020px) {
  .shell--lobby .topbar__inner { gap: 12px; }
  .shell--lobby .topbar__right { gap: 8px; }
  .shell--lobby .avatar-chip .user-name, .shell--lobby .wallet__unit { display: none; }
  .shell--lobby .wallet > .wz-btn { display: none; }
  .shell--lobby .wallet { padding-right: 10px; }
}
@media (min-width: 721px) and (max-width: 930px) {
  .shell--lobby .brand__text { display: none; }
}
@media (max-width: 640px) {
  .brand__text {
    display: none;
  }
}
@media (max-width: 720px) {
  .shell--lobby .topbar__inner { height: 56px; gap: 6px; padding-inline: 12px; }
  .shell--lobby .brand { gap: 6px; }
  .shell--lobby .brand__text { display: block; }
  .shell--lobby .brand__text strong { font-size: 17px; letter-spacing: 1px; }
  .shell--lobby .topbar__right { gap: 6px; }
  .shell--lobby .auth-nav-btn { padding-inline: 9px; }
  .shell--lobby .mobile-panel { top: 56px; }
  .shell--lobby:lang(en) .brand__text { display: none; }
  .shell--lobby .wallet__num { max-width: 18vw; overflow: hidden; text-overflow: ellipsis; }
}
@media (max-width: 430px) {
  .shell--lobby .wallet { display: none; }
}
@media (max-width: 380px) {
  .shell--lobby:lang(en) .auth-nav-btn.wz-btn--gold { display: none; }
}
@media (max-width: 360px) {
  .topbar__inner {
    padding: 0 10px;
    gap: 8px;
  }
}
@media (max-width: 480px) {
  .wallet {
    gap: 6px;
    padding-right: 8px;
  }
  .wallet > .wz-btn {
    display: none;
  }
}
@media (max-width: 374px) {
  .auth-nav-btn.wz-btn--gold { display: none; }
}
</style>
