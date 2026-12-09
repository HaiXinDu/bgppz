<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { WzBadge, WzButton, WzCoinBadge, WzEmpty, WzIcon } from '@wz/ui'
import { authState, isLoggedIn, updateCoinBalance } from '../lib/auth'
import { http, ApiError } from '../lib/http'

interface RechargePackage {
  code: string
  name: string
  priceFen: number
  coin: number
  bonusCoin: number
  totalCoin: number
}

interface RechargeOrder {
  orderNo: string
  packageCode: string
  amountFen: number
  coin: number
  status: string
  createdAt: string | null
  paidAt: string | null
}

interface CreateOrderResult {
  orderNo: string
  payUrl: string
  priceFen: number
  coin: number
}

const packages = ref<RechargePackage[]>([])
const orders = ref<RechargeOrder[]>([])
const loading = ref(true)
const creating = ref('')
const error = ref('')
const notice = ref('')

const loggedIn = computed(() => isLoggedIn() && !!authState.user)
const bestBonusCode = computed(() => {
  let best = ''
  let maxBonus = 0
  for (const p of packages.value) {
    if (p.bonusCoin > maxBonus) {
      maxBonus = p.bonusCoin
      best = p.code
    }
  }
  return best
})

function money(fen: number): string {
  return (fen / 100).toFixed(2)
}

function formatTime(value: string | null): string {
  if (!value) return '—'
  return value.replace('T', ' ').slice(0, 19)
}

function statusLabel(status: string): string {
  switch (status) {
    case 'PAID': return '已到账'
    case 'CREATED': return '待支付'
    case 'FAILED': return '失败'
    case 'CLOSED': return '已取消'
    default: return status
  }
}

function statusTone(status: string): 'win' | 'gold' | 'loss' | 'neutral' {
  switch (status) {
    case 'PAID': return 'win'
    case 'CREATED': return 'gold'
    case 'FAILED':
    case 'CLOSED': return 'loss'
    default: return 'neutral'
  }
}

async function load(): Promise<void> {
  loading.value = true
  error.value = ''
  try {
    const [pkgs, myOrders, me] = await Promise.all([
      http<RechargePackage[]>('/api/recharge/packages'),
      http<RechargeOrder[]>('/api/recharge/orders'),
      http<{ coin: number }>('/api/auth/me')
    ])
    packages.value = pkgs
    orders.value = myOrders
    updateCoinBalance(me.coin)
  } catch (e) {
    error.value = e instanceof ApiError ? e.message : '加载充值信息失败'
  } finally {
    loading.value = false
  }
}

async function buy(pkg: RechargePackage): Promise<void> {
  if (creating.value) return
  error.value = ''
  notice.value = ''
  creating.value = pkg.code
  try {
    const result = await http<CreateOrderResult>('/api/recharge/orders', {
      body: { packageCode: pkg.code }
    })
    notice.value = '正在跳转充值平台…'
    window.location.href = result.payUrl
  } catch (e) {
    error.value = e instanceof ApiError ? e.message : '创建充值订单失败'
    creating.value = ''
  }
}

onMounted(() => {
  if (loggedIn.value) void load()
  else loading.value = false
})
</script>

<template>
  <section class="recharge-page">
    <header class="recharge-head">
      <router-link class="back-link" to="/">
        <WzIcon name="arrow-left" :size="14" />
        <span>返回大厅</span>
      </router-link>
      <div class="head-main">
        <div>
          <p class="eyebrow">COIN RECHARGE</p>
          <h1>蛙币充值</h1>
          <p class="lede">选择档位并跳转安全支付，支付完成后蛙币自动秒级到账。</p>
        </div>
        <WzCoinBadge :value="authState.user?.coin ?? 0" />
      </div>
    </header>

    <p v-if="loading" class="state-box">正在加载充值信息…</p>
    <p v-else-if="error" class="form-alert" role="alert">{{ error }}</p>
    <p v-if="notice" class="form-ok" role="status">{{ notice }}</p>

    <WzEmpty
      v-if="!loading && !error && !packages.length"
      icon="wallet"
      title="充值暂未开放"
      description="合作方充值通道尚未启用或配置完成，请稍后再试或联系管理员。"
    />

    <section v-if="packages.length" class="package-section" aria-labelledby="package-title">
      <div class="section-head">
        <h2 id="package-title">选择充值档位</h2>
        <span>支付完成后自动到账</span>
      </div>
      <div class="package-grid">
        <article
          v-for="pkg in packages"
          :key="pkg.code"
          class="package-card"
          :class="{ featured: pkg.code === bestBonusCode }"
        >
          <div class="package-top">
            <span class="package-name">{{ pkg.name }}</span>
            <WzBadge v-if="pkg.code === bestBonusCode" tone="gold">超值推荐</WzBadge>
            <WzBadge v-else-if="pkg.bonusCoin > 0" tone="win">赠 {{ pkg.bonusCoin }}</WzBadge>
          </div>
          <p class="package-price tabular"><small>¥</small>{{ money(pkg.priceFen) }}</p>
          <p class="package-coin tabular">
            <WzIcon name="coin" :size="15" />
            <span>{{ pkg.totalCoin }} 蛙币</span>
          </p>
          <WzButton
            :variant="pkg.code === bestBonusCode ? 'primary' : 'secondary'"
            block
            :loading="creating === pkg.code"
            :disabled="!!creating"
            @click="buy(pkg)"
          >
            {{ creating === pkg.code ? '正在创建订单…' : '立即充值' }}
          </WzButton>
        </article>
      </div>
    </section>

    <section v-if="loggedIn" class="order-section" aria-labelledby="order-title">
      <div class="section-head">
        <h2 id="order-title">我的充值订单</h2>
        <span>最近 20 条</span>
      </div>
      <ul v-if="orders.length" class="order-list">
        <li v-for="order in orders" :key="order.orderNo">
          <div class="order-main">
            <span class="order-no tabular mono">{{ order.orderNo }}</span>
            <WzBadge :tone="statusTone(order.status)">{{ statusLabel(order.status) }}</WzBadge>
          </div>
          <div class="order-meta tabular">
            <span>¥{{ money(order.amountFen) }} · {{ order.coin }} 蛙币</span>
            <span>{{ formatTime(order.paidAt ?? order.createdAt) }}</span>
          </div>
        </li>
      </ul>
      <WzEmpty v-else icon="history" title="还没有充值订单" />
    </section>

    <section class="notice-panel">
      <h2>充值说明</h2>
      <ul>
        <li>支付过程由合作方充值平台处理，本站不保存任何银行卡或支付账户信息。</li>
        <li>支付成功后平台会回调本站发放蛙币，通常几秒内到账；若未及时更新请点击刷新。</li>
        <li>蛙币仅用于站内娱乐对局与排行榜展示，不支持提现或兑换实物。</li>
      </ul>
    </section>
  </section>
</template>

<style scoped>
.recharge-page { max-width: 960px; margin: 0 auto; padding: 28px 0 64px; animation: wz-fade-up 220ms var(--ease-snappy); }
.recharge-head { margin-bottom: 26px; }
.back-link { display: inline-flex; align-items: center; gap: 6px; color: var(--text-secondary); font-size: 12.5px; font-weight: 600; text-decoration: none; }
.back-link:hover { color: var(--accent-gold-hi); }
.head-main { display: flex; align-items: flex-end; justify-content: space-between; gap: 18px; margin-top: 14px; flex-wrap: wrap; }
.eyebrow { margin: 0 0 6px; color: var(--accent-win); font-size: 11px; font-weight: 700; letter-spacing: 0.16em; }
h1 { margin: 0; font-size: clamp(28px, 4vw, 38px); font-weight: 800; letter-spacing: -0.03em; }
.lede { margin: 8px 0 0; color: var(--text-secondary); font-size: 13px; }
.state-box { padding: 24px; border-radius: var(--radius-md); border: 1px dashed var(--border-default); color: var(--text-secondary); text-align: center; font-size: 13px; }
.section-head { display: flex; align-items: baseline; justify-content: space-between; gap: 12px; margin-bottom: 14px; }
.section-head h2 { margin: 0; font-size: 16px; font-weight: 700; }
.section-head span { color: var(--text-muted); font-size: 11.5px; }
.package-section { margin-bottom: 32px; }
.package-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(205px, 1fr)); gap: 14px; }
.package-card {
  display: flex; flex-direction: column; gap: 12px; padding: 20px; border-radius: var(--radius-lg);
  border: 1px solid var(--border-subtle); background: var(--bg-surface);
  transition: transform var(--dur-fast) var(--ease-snappy), border-color var(--dur-fast) ease;
}
.package-card:hover { transform: translateY(-2px); border-color: var(--border-strong); }
.package-card.featured {
  border-color: var(--border-gold);
  background: radial-gradient(280px 140px at 80% 0%, rgba(245, 196, 105, 0.1), transparent 70%), linear-gradient(165deg, var(--bg-elevated), var(--bg-surface));
  box-shadow: var(--shadow-gold);
}
.package-top { display: flex; align-items: center; justify-content: space-between; gap: 8px; }
.package-name { color: var(--text-secondary); font-size: 13px; font-weight: 600; }
.package-price { margin: 2px 0 0; color: var(--accent-gold-hi); font-size: 32px; font-weight: 800; letter-spacing: -0.03em; line-height: 1.1; }
.package-price small { margin-right: 2px; font-size: 16px; font-weight: 600; }
.package-coin { display: flex; align-items: center; gap: 6px; margin: 0 0 6px; color: var(--accent-win); font-size: 13.5px; font-weight: 600; }
.order-section { margin-bottom: 28px; }
.order-list { margin: 0; padding: 0; list-style: none; border-radius: var(--radius-md); border: 1px solid var(--border-subtle); background: var(--bg-surface); overflow: hidden; }
.order-list li { padding: 13px 16px; border-bottom: 1px solid var(--border-subtle); }
.order-list li:last-child { border-bottom: 0; }
.order-main { display: flex; align-items: center; justify-content: space-between; gap: 12px; }
.order-no { color: var(--text-primary); font-size: 12.5px; }
.order-meta { display: flex; justify-content: space-between; gap: 12px; margin-top: 6px; color: var(--text-muted); font-size: 11.5px; }
.notice-panel { padding: 18px 20px; border-radius: var(--radius-md); border: 1px solid var(--border-subtle); background: rgba(14, 20, 27, 0.55); }
.notice-panel h2 { margin: 0 0 8px; font-size: 14px; font-weight: 700; }
.notice-panel ul { margin: 0; padding-left: 18px; color: var(--text-secondary); font-size: 12.5px; line-height: 1.75; }
</style>
