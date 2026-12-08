<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { authState, isLoggedIn } from '../lib/auth'
import { http, ApiError } from '../lib/http'
import coinIcon from '../assets/coin.png'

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

function money(fen: number): string {
  return (fen / 100).toFixed(2)
}

function formatTime(value: string | null): string {
  if (!value) return '—'
  return value.replace('T', ' ').slice(0, 19)
}

function statusLabel(status: string): string {
  switch (status) {
    case 'PAID':
      return '已到账'
    case 'CREATED':
      return '待支付'
    case 'FAILED':
      return '失败'
    case 'CLOSED':
      return '已取消'
    default:
      return status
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
    if (authState.user) {
      authState.user.coin = me.coin
    }
  } catch (e) {
    error.value = e instanceof ApiError ? e.message : '加载充值信息失败'
  } finally {
    loading.value = false
  }
}

async function buy(pkg: RechargePackage): Promise<void> {
  if (creating.value) {
    return
  }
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
  if (loggedIn.value) {
    void load()
  }
})
</script>

<template>
  <section class="recharge-page">
    <header class="recharge-head">
      <router-link class="back" to="/">← 返回大厅</router-link>
      <div class="head-main">
        <div>
          <p class="eyebrow">COIN RECHARGE</p>
          <h1>蛙币充值</h1>
          <p class="lede">通过合作方充值平台完成支付，到账后自动加入蛙币余额。</p>
        </div>
        <span class="coin-chip">
          <img :src="coinIcon" class="coin-icon" alt="" />
          蛙币 {{ authState.user?.coin ?? 0 }}
        </span>
      </div>
    </header>

    <p v-if="loading" class="state">正在加载充值信息…</p>
    <p v-else-if="error" class="state error" role="alert">{{ error }}</p>
    <p v-if="notice" class="state notice">{{ notice }}</p>

    <section v-if="!loading && !packages.length" class="empty-panel">
      <h2>充值暂未开放</h2>
      <p>合作方充值通道还没有配置完成，请稍后再试或联系管理员。</p>
    </section>

    <section v-if="packages.length" class="package-section" aria-labelledby="package-title">
      <div class="section-head">
        <h2 id="package-title">选择充值档位</h2>
        <span>支付完成后蛙币自动到账</span>
      </div>
      <div class="package-grid">
        <article v-for="pkg in packages" :key="pkg.code" class="package-card">
          <p class="package-name">{{ pkg.name }}</p>
          <p class="package-price"><small>¥</small>{{ money(pkg.priceFen) }}</p>
          <p class="package-coin">
            <img :src="coinIcon" class="coin-icon" alt="" />
            {{ pkg.totalCoin }} 蛙币
          </p>
          <p v-if="pkg.bonusCoin > 0" class="package-bonus">含赠送 {{ pkg.bonusCoin }} 蛙币</p>
          <button class="buy-btn" type="button" :disabled="!!creating" @click="buy(pkg)">
            {{ creating === pkg.code ? '正在创建订单…' : '立即充值' }}
          </button>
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
            <span class="order-no">{{ order.orderNo }}</span>
            <span class="order-status" :class="order.status.toLowerCase()">{{ statusLabel(order.status) }}</span>
          </div>
          <div class="order-meta">
            <span>¥{{ money(order.amountFen) }} · {{ order.coin }} 蛙币</span>
            <span>{{ formatTime(order.paidAt ?? order.createdAt) }}</span>
          </div>
        </li>
      </ul>
      <p v-else class="state">还没有充值订单。</p>
    </section>

    <section class="notice-panel">
      <h2>说明</h2>
      <ul>
        <li>支付过程由合作方充值平台处理，本站不保存银行卡或支付账户信息。</li>
        <li>支付成功后平台会回调本站发放蛙币，通常几秒内到账；若未到账请稍后刷新。</li>
        <li>蛙币仅用于站内对局与排名，不支持提现或兑换实物。</li>
      </ul>
    </section>
  </section>
</template>

<style scoped>
.recharge-page {
  max-width: 960px;
  margin: 0 auto;
  padding: 44px 0 80px;
}
.recharge-head { margin-bottom: 30px; }
.back { color: var(--faint); font-size: 12px; text-decoration: none; }
.back:hover { color: var(--gold-hi); }
.head-main { display: flex; align-items: flex-end; justify-content: space-between; gap: 20px; margin-top: 18px; }
.eyebrow { margin: 0 0 8px; color: var(--mint); font-size: 11px; letter-spacing: 0.14em; }
h1 { margin: 0; color: var(--text); font-size: clamp(32px, 4.5vw, 48px); font-weight: 680; letter-spacing: -0.04em; }
.lede { max-width: 480px; margin: 12px 0 0; color: var(--muted); font-size: 13px; line-height: 1.8; }
.coin-chip {
  display: inline-flex; align-items: center; flex: none; padding: 9px 14px;
  border: 1px solid rgba(232, 189, 112, 0.28); border-radius: 999px;
  background: rgba(232, 189, 112, 0.08); color: var(--gold-hi);
  font-size: 13px; font-variant-numeric: tabular-nums; white-space: nowrap;
}
.coin-icon { width: 16px; height: 16px; margin-right: 5px; vertical-align: -3px; object-fit: contain; }
.section-head { display: flex; align-items: baseline; justify-content: space-between; gap: 14px; margin-bottom: 14px; }
.section-head h2 { margin: 0; color: var(--text); font-size: 17px; font-weight: 600; }
.section-head span { color: var(--faint); font-size: 11px; }
.package-section { margin-bottom: 36px; }
.package-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(190px, 1fr)); gap: 14px; }
.package-card {
  position: relative; padding: 20px; border: 1px solid var(--line-strong); border-radius: 13px;
  background: linear-gradient(150deg, rgba(24, 42, 34, 0.92), rgba(16, 27, 31, 0.92));
  box-shadow: 0 14px 30px rgba(0, 0, 0, 0.18);
}
.package-card:hover { border-color: rgba(232, 189, 112, 0.42); }
.package-name { margin: 0; color: #c8d3cd; font-size: 13px; }
.package-price { margin: 12px 0 6px; color: var(--gold-hi); font-size: 32px; font-weight: 650; letter-spacing: -0.03em; }
.package-price small { margin-right: 2px; font-size: 15px; font-weight: 500; }
.package-coin { display: flex; align-items: center; margin: 0; color: var(--mint); font-size: 13px; }
.package-bonus { margin: 7px 0 0; color: var(--faint); font-size: 11px; }
.buy-btn {
  width: 100%; margin-top: 18px; padding: 9px 12px; border: 1px solid rgba(232, 189, 112, 0.5);
  border-radius: 8px; background: rgba(232, 189, 112, 0.13); color: var(--gold-hi);
  font-size: 12px; cursor: pointer;
}
.buy-btn:hover:not(:disabled) { background: rgba(232, 189, 112, 0.24); }
.buy-btn:disabled { opacity: 0.55; cursor: default; }
.state { margin: 14px 0; color: var(--muted); font-size: 12px; }
.state.error { color: #f0857c; }
.state.notice { color: var(--mint); }
.empty-panel, .notice-panel {
  padding: 22px; border: 1px solid var(--line); border-radius: 12px;
  background: rgba(17, 26, 32, 0.5);
}
.empty-panel h2, .notice-panel h2 { margin: 0 0 8px; color: var(--text); font-size: 15px; }
.empty-panel p, .notice-panel li { margin: 0; color: var(--muted); font-size: 12px; line-height: 1.8; }
.order-section { margin-bottom: 32px; }
.order-list { display: grid; gap: 8px; margin: 0; padding: 0; list-style: none; }
.order-list li {
  padding: 13px 15px; border: 1px solid var(--line); border-radius: 10px;
  background: rgba(17, 26, 32, 0.48);
}
.order-main { display: flex; align-items: center; justify-content: space-between; gap: 12px; }
.order-no { color: #c8d3cd; font-size: 12px; font-variant-numeric: tabular-nums; }
.order-status { padding: 2px 7px; border-radius: 5px; background: rgba(232, 189, 112, 0.1); color: var(--gold-hi); font-size: 10px; }
.order-status.paid { background: rgba(130, 213, 170, 0.1); color: var(--mint); }
.order-status.failed, .order-status.closed { background: rgba(240, 133, 124, 0.1); color: #f0857c; }
.order-meta { display: flex; justify-content: space-between; gap: 12px; margin-top: 6px; color: var(--faint); font-size: 10px; }
.notice-panel ul { margin: 8px 0 0; padding-left: 18px; }
@media (max-width: 720px) {
  .recharge-page { padding-top: 28px; }
  .head-main { align-items: flex-start; flex-direction: column; }
  .package-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
}
@media (max-width: 440px) {
  .package-grid { grid-template-columns: 1fr; }
}
</style>
