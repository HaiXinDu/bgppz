<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { WzCoinBadge, WzComplianceNotice, WzIcon, type IconName } from '@wz/ui'
import { authState, clearSession, isLoggedIn } from './lib/auth'

const route = useRoute()
const router = useRouter()
const menuOpen = ref(false)
const gamesOpen = ref(false)
const navOpen = ref(false)

const loggedIn = computed(() => !!authState.user && isLoggedIn())
const isRules = computed(() => route.name === 'rules')
const isHistory = computed(() => route.name === 'history')

const GAME_ITEMS: { name: string; label: string; to: string; icon: IconName; tag: string }[] = [
  { name: 'slot', label: '幸运老虎机', to: '/games/slot', icon: 'slot', tag: '3×3 五线' },
  { name: 'lottery', label: '幸运双色球', to: '/games/lottery', icon: 'lottery', tag: '定时开奖' },
  { name: 'roulette', label: '幸运轮盘', to: '/games/roulette', icon: 'roulette', tag: '欧式单零' },
  { name: 'mahjong', label: '欢乐麻将', to: '/games/mahjong', icon: 'mahjong', tag: '四人推倒胡' },
  { name: 'blackjack', label: '经典 21 点', to: '/games/blackjack', icon: 'blackjack', tag: '可加倍' },
  { name: 'baccarat', label: '经典百家乐', to: '/games/baccarat', icon: 'baccarat', tag: '免佣路单' },
  { name: 'holdem', label: '德州扑克', to: '/games/holdem', icon: 'holdem', tag: '单挑庄家' }
]

const isGameRoute = computed(() => GAME_ITEMS.some((g) => g.name === route.name))
const activeGameLabel = computed(() => GAME_ITEMS.find((g) => g.name === route.name)?.label ?? '娱乐场馆')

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

function onDocClick(event: MouseEvent) {
  const target = event.target as HTMLElement | null
  if (!target?.closest('.games-dropdown')) gamesOpen.value = false
  if (!target?.closest('.user-dropdown')) menuOpen.value = false
}

watch(() => route.fullPath, closeAll)
onMounted(() => document.addEventListener('click', onDocClick))
onUnmounted(() => document.removeEventListener('click', onDocClick))
</script>

<template>
  <div class="shell">
    <nav class="nav" aria-label="主导航">
      <div class="nav-inner">
        <router-link class="brand" to="/" aria-label="拾光牌桌首页">
          <span class="mark"><WzIcon name="spade" :size="15" :stroke-width="2.2" /></span>
          <span class="wordmark">拾光牌桌</span>
        </router-link>

        <div class="links">
          <router-link to="/" :class="{ on: route.name === 'lobby' }">游戏大厅</router-link>

          <div class="games-dropdown">
            <button
              type="button"
              class="nav-trigger"
              :class="{ on: isGameRoute || gamesOpen }"
              :aria-expanded="gamesOpen"
              @click.stop="gamesOpen = !gamesOpen; menuOpen = false"
            >
              <span>{{ isGameRoute ? activeGameLabel : '娱乐场馆' }}</span>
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

          <router-link v-if="loggedIn" to="/history" :class="{ on: isHistory }">我的战绩</router-link>
          <router-link to="/rules" :class="{ on: isRules }">发牌规则</router-link>
        </div>

        <div class="nav-user">
          <template v-if="loggedIn">
            <WzCoinBadge
              class="nav-coin"
              :value="authState.user?.coin ?? 0"
              compact
              show-plus
              @recharge="router.push('/recharge')"
            />

            <div class="user-dropdown">
              <button
                class="user-chip"
                type="button"
                :aria-expanded="menuOpen"
                @click.stop="menuOpen = !menuOpen; gamesOpen = false"
              >
                <span class="user-avatar">{{ (authState.user?.nickname ?? '玩').slice(0, 1) }}</span>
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
                  <button type="button" class="menu-logout" @click="leave">
                    <WzIcon name="logout" :size="14" />
                    <span>退出登录</span>
                  </button>
                </div>
              </Transition>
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
            @click="navOpen = !navOpen"
          >
            <WzIcon :name="navOpen ? 'x' : 'menu'" :size="18" />
          </button>
        </div>
      </div>
    </nav>

    <Transition name="drop">
      <div v-if="navOpen" class="mobile-panel">
        <router-link to="/" :class="{ on: route.name === 'lobby' }" @click="closeAll">游戏大厅</router-link>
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
        <router-link v-if="loggedIn" to="/recharge" :class="{ on: route.name === 'recharge' }" @click="closeAll">蛙币充值</router-link>
        <router-link to="/rules" :class="{ on: isRules }" @click="closeAll">发牌规则</router-link>
        <div v-if="!loggedIn" class="mobile-auth">
          <router-link class="nav-btn" to="/login" @click="closeAll">登录</router-link>
          <router-link class="nav-btn solid" to="/register" @click="closeAll">注册</router-link>
        </div>
      </div>
    </Transition>

    <main class="shell-main">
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
  min-height: 100vh;
  display: flex;
  flex-direction: column;
}

.nav {
  position: sticky;
  top: 0;
  z-index: var(--z-sticky);
  height: 58px;
  border-bottom: 1px solid var(--border-subtle);
  background: var(--bg-glass);
  backdrop-filter: blur(20px);
  -webkit-backdrop-filter: blur(20px);
}

.nav-inner {
  width: min(1180px, 100%);
  height: 100%;
  margin: 0 auto;
  padding: 0 24px;
  display: flex;
  align-items: center;
  gap: 24px;
}

.shell-main {
  width: min(1180px, 100%);
  flex: 1;
  margin: 0 auto;
  padding: 0 24px calc(78px + env(safe-area-inset-bottom, 0px));
}

.brand {
  display: flex;
  align-items: center;
  gap: 9px;
  color: var(--text-primary);
  text-decoration: none;
  flex: none;
}

.mark {
  width: 29px;
  height: 29px;
  display: grid;
  place-items: center;
  border-radius: 8px;
  background: linear-gradient(135deg, var(--accent-gold-hi), var(--accent-gold-deep));
  color: var(--text-ink);
  box-shadow: 0 4px 12px rgba(245, 196, 105, 0.2);
}

.wordmark {
  font-size: 14.5px;
  font-weight: 700;
  letter-spacing: 0.05em;
}

.links {
  display: flex;
  align-items: center;
  gap: 4px;
}

.links > a,
.nav-trigger {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  height: 32px;
  padding: 0 12px;
  border-radius: var(--radius-pill);
  border: 1px solid transparent;
  background: transparent;
  color: var(--text-secondary);
  font-size: 13px;
  font-weight: 500;
  text-decoration: none;
  cursor: pointer;
  white-space: nowrap;
  transition: color var(--dur-fast) ease, background var(--dur-fast) ease;
}

.links > a:hover,
.nav-trigger:hover,
.links > a.on,
.nav-trigger.on {
  color: var(--text-primary);
  background: rgba(255, 255, 255, 0.06);
}

.links > a.on,
.nav-trigger.on {
  color: var(--accent-gold-hi);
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
  top: 42px;
  left: 0;
  z-index: var(--z-dropdown);
  width: 340px;
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 6px;
  padding: 10px;
  border-radius: var(--radius-lg);
  border: 1px solid var(--border-default);
  background: var(--bg-elevated);
  box-shadow: var(--shadow-lg);
}

.games-item {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 9px 10px;
  border-radius: var(--radius-sm);
  border: 1px solid transparent;
  text-decoration: none;
  transition: background var(--dur-fast) ease, border-color var(--dur-fast) ease;
}

.games-item:hover {
  background: rgba(255, 255, 255, 0.05);
}

.games-item.active {
  border-color: var(--border-gold);
  background: rgba(245, 196, 105, 0.1);
}

.games-icon {
  width: 28px;
  height: 28px;
  display: grid;
  place-items: center;
  flex: none;
  border-radius: var(--radius-sm);
  background: rgba(245, 196, 105, 0.08);
  color: var(--accent-gold-hi);
}

.games-text {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.games-text strong {
  font-size: 12.5px;
  font-weight: 600;
  color: var(--text-primary);
}

.games-text small {
  font-size: 10.5px;
  color: var(--text-muted);
}

.nav-user {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-left: auto;
}

.nav-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  height: 32px;
  padding: 0 14px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--border-default);
  color: var(--text-primary);
  font-size: 12.5px;
  font-weight: 600;
  text-decoration: none;
  transition: border-color var(--dur-fast) ease, background var(--dur-fast) ease;
}

.nav-btn:hover {
  border-color: var(--border-gold);
  background: rgba(245, 196, 105, 0.08);
}

.nav-btn.solid {
  border-color: var(--accent-gold);
  background: linear-gradient(135deg, var(--accent-gold-hi), var(--accent-gold));
  color: var(--text-ink);
  font-weight: 700;
}

.user-chip {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  height: 32px;
  padding: 0 10px 0 4px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--border-default);
  background: rgba(255, 255, 255, 0.035);
  color: var(--text-primary);
  font-size: 12.5px;
  font-weight: 600;
  cursor: pointer;
}

.user-avatar {
  width: 24px;
  height: 24px;
  display: grid;
  place-items: center;
  border-radius: 50%;
  background: var(--felt-mid);
  border: 1px solid var(--border-win);
  color: #dcfaec;
  font-size: 11.5px;
  font-weight: 700;
}

.user-name {
  max-width: 100px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.user-menu {
  position: absolute;
  top: 40px;
  right: 0;
  z-index: var(--z-dropdown);
  min-width: 192px;
  padding: 8px;
  border-radius: var(--radius-md);
  border: 1px solid var(--border-default);
  background: var(--bg-elevated);
  box-shadow: var(--shadow-lg);
}

.menu-mail {
  margin: 0 0 6px;
  padding: 6px 8px 8px;
  border-bottom: 1px solid var(--border-subtle);
  color: var(--text-muted);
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
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--text-secondary);
  font-size: 12.5px;
  text-decoration: none;
  text-align: left;
  cursor: pointer;
}

.menu-link:hover,
.menu-logout:hover {
  background: rgba(255, 255, 255, 0.06);
  color: var(--text-primary);
}

.burger {
  display: none;
  width: 32px;
  height: 32px;
  place-items: center;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-default);
  background: rgba(255, 255, 255, 0.03);
  color: var(--text-primary);
  cursor: pointer;
}

.mobile-panel {
  display: none;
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

/* 路由切换：短促淡出淡入，不拖慢进桌速度 */
.page-enter-active { transition: opacity 200ms ease, transform 220ms var(--ease-snappy); }
.page-leave-active { transition: opacity 120ms ease, transform 120ms ease; }
.page-enter-from { opacity: 0; transform: translateY(8px); }
.page-leave-to { opacity: 0; transform: translateY(-4px); }

@media (max-width: 820px) {
  .nav-inner, .shell-main { padding-left: 16px; padding-right: 16px; }
  .shell-main { padding-bottom: calc(84px + env(safe-area-inset-bottom, 0px)); }
  .links, .nav-user > .nav-btn { display: none; }
  .burger { display: grid; }
  .mobile-panel {
    display: flex; flex-direction: column; gap: 6px; padding: 12px 16px 18px;
    border-bottom: 1px solid var(--border-subtle); background: var(--bg-surface);
  }
  .mobile-panel > a {
    padding: 10px 12px; border-radius: var(--radius-sm);
    color: var(--text-secondary); font-size: 13.5px; font-weight: 600; text-decoration: none;
  }
  .mobile-panel > a.on { background: rgba(245, 196, 105, 0.1); color: var(--accent-gold-hi); }
  .mobile-group-label { margin: 4px 0 2px; padding: 0 12px; color: var(--text-muted); font-size: 11px; font-weight: 600; }
  .mobile-games { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 6px; }
  .mobile-games a {
    display: flex; align-items: center; gap: 8px; padding: 9px 10px;
    border-radius: var(--radius-sm); border: 1px solid var(--border-subtle);
    background: rgba(255, 255, 255, 0.025); color: var(--text-secondary); font-size: 12.5px; text-decoration: none;
  }
  .mobile-games a.on { border-color: var(--border-gold); color: var(--accent-gold-hi); }
  .mobile-auth { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 8px; margin-top: 6px; }
  .user-name { max-width: 80px; }
}
</style>
