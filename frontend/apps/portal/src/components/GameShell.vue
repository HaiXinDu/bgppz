<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRouter } from 'vue-router'
import { WzBadge, WzCoinBadge, WzDrawer, WzIcon, type IconName } from '@wz/ui'
import { authState, isLoggedIn } from '../lib/auth'

const props = withDefaults(
  defineProps<{
    title: string
    subtitle?: string
    eyebrow?: string
    icon?: IconName
    enabled?: boolean
    comingSoon?: boolean
    error?: string
    notice?: string
    wsConnected?: boolean | null
    rulesTitle?: string
    historyTitle?: string
    maxWidth?: string
    compact?: boolean
  }>(),
  {
    subtitle: '',
    eyebrow: 'ARCADE TABLE',
    icon: 'spade',
    enabled: true,
    comingSoon: false,
    error: '',
    notice: '',
    wsConnected: null,
    rulesTitle: '规则与赔率',
    historyTitle: '记录与验算',
    maxWidth: '1040px',
    compact: false
  }
)

const router = useRouter()
const rulesOpen = ref(false)
const historyOpen = ref(false)
const loggedIn = computed(() => isLoggedIn() && !!authState.user)

const needsRechargeHint = computed(() => /不足|余额|蛙币/.test(props.error))
</script>

<template>
  <section class="cinema-shell" :class="{ 'is-compact': compact }" :style="{ maxWidth }">
    <header class="cinema-bar">
      <div class="cb-left">
        <router-link class="cb-back" to="/">
          <WzIcon name="arrow-left" :size="14" />
          <span>大厅</span>
        </router-link>

        <div class="cb-title">
          <div class="cb-title-row">
            <WzIcon :name="icon" :size="compact ? 16 : 18" class="cb-icon" />
            <h1>{{ title }}</h1>
            <WzBadge v-if="wsConnected === true" tone="win" dot pulse>实时</WzBadge>
            <WzBadge v-else-if="wsConnected === false" tone="neutral" dot>轮询</WzBadge>
            <WzBadge v-if="!enabled" tone="loss">维护中</WzBadge>
            <WzBadge v-else-if="comingSoon" tone="gold">即将上线</WzBadge>
          </div>
          <p v-if="subtitle && !compact" class="cb-sub">{{ subtitle }}</p>
        </div>
      </div>

      <div class="cb-right">
        <WzCoinBadge
          v-if="loggedIn"
          :value="authState.user?.coin ?? 0"
          compact
          show-plus
          @recharge="router.push('/recharge')"
        />
        <router-link v-else class="cb-login" :to="{ path: '/login', query: { redirect: $route.fullPath } }">
          登录后开玩
        </router-link>

        <button v-if="$slots.history" type="button" class="cb-btn" @click="historyOpen = true">
          <WzIcon name="history" :size="14" />
          <span>{{ historyTitle }}</span>
        </button>

        <button v-if="$slots.rules" type="button" class="cb-btn" @click="rulesOpen = true">
          <WzIcon name="book" :size="14" />
          <span>{{ rulesTitle }}</span>
        </button>
      </div>
    </header>

    <div v-if="!enabled" class="cb-banner is-warn" role="status">
      <WzIcon name="shield" :size="15" />
      <span>当前玩法正在维护升级，暂时暂停新局下注，已进行的对局不受影响。</span>
    </div>

    <div v-if="error" class="cb-banner is-error" role="alert">
      <span>{{ error }}</span>
      <router-link v-if="needsRechargeHint" class="cb-recharge" to="/recharge">去充值 ↗</router-link>
    </div>

    <div v-if="notice" class="cb-banner is-info" role="status">
      <span>{{ notice }}</span>
    </div>

    <div class="cinema-stage">
      <slot />
    </div>

    <WzDrawer
      v-if="$slots.history"
      :open="historyOpen"
      :title="historyTitle"
      :subtitle="title"
      width="460px"
      @close="historyOpen = false"
    >
      <slot name="history" />
    </WzDrawer>

    <WzDrawer
      v-if="$slots.rules"
      :open="rulesOpen"
      :title="rulesTitle"
      :subtitle="title"
      width="440px"
      @close="rulesOpen = false"
    >
      <slot name="rules" />
    </WzDrawer>
  </section>
</template>

<style scoped>
.cinema-shell {
  width: 100%;
  margin: 0 auto;
  padding: 20px 0 40px;
  display: flex;
  flex-direction: column;
  gap: 16px;
  animation: wz-fade-up 200ms var(--ease-snappy);
}

.cinema-shell.is-compact {
  padding: 6px 0 10px;
  gap: 8px;
}

.cinema-shell.is-compact .cinema-bar {
  padding: 6px 14px;
  border-radius: 14px;
}

.cinema-shell.is-compact h1 {
  font-size: 17px;
}

.cinema-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
  flex-wrap: wrap;
  padding: 10px 16px;
  border-radius: 18px;
  border: 1px solid #e0c59040;
  background: linear-gradient(110deg, #123c39, #0a201f 65%, #142923);
  backdrop-filter: blur(14px);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.04), 0 8px 24px rgba(0, 0, 0, 0.35);
}

.cb-left {
  display: flex;
  align-items: center;
  gap: 14px;
  min-width: 0;
}

.cb-back {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  height: 32px;
  padding: 0 12px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--border-default);
  background: var(--bg-surface);
  color: var(--text-secondary);
  font-size: 12px;
  font-weight: 600;
  text-decoration: none;
  flex: none;
}

.cb-back:hover {
  border-color: var(--border-gold);
  color: var(--accent-gold-hi);
}

.cb-title {
  min-width: 0;
}

.cb-title-row {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.cb-icon {
  color: var(--accent-gold-hi);
}

h1 {
  margin: 0;
  font-size: clamp(20px, 2.6vw, 24px);
  font-weight: 800;
  font-family: var(--display-type);
  color: #ffe4ac;
  letter-spacing: 0.04em;
}

.cb-sub {
  margin: 2px 0 0;
  color: var(--text-muted);
  font-size: 12px;
}

.cb-right {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.cb-btn,
.cb-login {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 32px;
  padding: 0 12px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--border-default);
  background: var(--bg-surface);
  color: var(--text-secondary);
  font-size: 12px;
  font-weight: 600;
  text-decoration: none;
  cursor: pointer;
}

.cb-btn:hover {
  border-color: var(--border-gold);
  color: var(--accent-gold-hi);
}

.cb-login {
  border-color: var(--accent-gold);
  background: linear-gradient(135deg, var(--accent-gold-hi), var(--accent-gold));
  color: var(--text-ink);
  font-weight: 700;
}

.cb-banner {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 10px 14px;
  border-radius: var(--radius-md);
  font-size: 12.5px;
  font-weight: 500;
}

.cb-banner.is-warn {
  border: 1px solid rgba(255, 180, 84, 0.36);
  background: var(--accent-warn-soft);
  color: var(--accent-warn);
  justify-content: flex-start;
}

.cb-banner.is-error {
  border: 1px solid var(--border-loss);
  background: var(--accent-loss-soft);
  color: #ff9ba4;
}

.cb-banner.is-info {
  border: 1px solid var(--border-win);
  background: var(--accent-win-soft);
  color: var(--accent-win);
}

.cb-recharge {
  padding: 3px 10px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--border-gold);
  background: rgba(245, 196, 105, 0.16);
  color: var(--accent-gold-hi);
  font-size: 11.5px;
  font-weight: 700;
  text-decoration: none;
  white-space: nowrap;
}

.cinema-stage {
  display: flex;
  flex-direction: column;
  gap: 16px;
}
</style>
