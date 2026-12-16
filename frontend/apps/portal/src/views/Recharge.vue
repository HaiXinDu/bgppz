<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { WzBadge, WzButton, WzCoinBadge, WzEmpty, WzIcon, WzModal } from '@wz/ui'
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

interface ManualConfig {
  enabled: boolean
  agreementVersion: string
  agreementTitle: string
  agreementText: string
  customEnabled: boolean
  customMinFen: number
  customMaxFen: number
  packages: RechargePackage[]
}

interface RechargeSelection extends RechargePackage {
  custom?: boolean
}

interface RechargeApplication {
  applyNo: string
  packageCode: string
  packageName: string
  amountFen: number
  coin: number
  status: string
  remark: string | null
  reviewRemark: string | null
  reviewer: string | null
  reviewedAt: string | null
  createdAt: string | null
}

interface ApplyResult {
  applyNo: string
  packageName: string
  amountFen: number
  coin: number
  status: string
  createdAt: string | null
}

const config = ref<ManualConfig | null>(null)
const applications = ref<RechargeApplication[]>([])
const loading = ref(true)
const pageError = ref('')
const formError = ref('')
const notice = ref('')
const selected = ref<RechargeSelection | null>(null)
const modalOpen = ref(false)
const agreed = ref(false)
const remark = ref('')
const submitting = ref(false)
const customYuan = ref<number | null>(100)
const customError = ref('')

const loggedIn = computed(() => isLoggedIn() && !!authState.user)
const packages = computed(() => config.value?.packages ?? [])
const agreementLines = computed(() =>
  (config.value?.agreementText ?? '').split('\n').map((line) => line.trim()).filter(Boolean)
)
const customMinYuan = computed(() => Math.ceil((config.value?.customMinFen ?? 0) / 100))
const customMaxYuan = computed(() => Math.floor((config.value?.customMaxFen ?? 0) / 100))
const customFen = computed(() => {
  const yuan = Number(customYuan.value)
  return Number.isFinite(yuan) ? Math.round(yuan * 100) : 0
})
const customCoin = computed(() => customFen.value)
const customValid = computed(() => {
  const yuan = Number(customYuan.value)
  if (!Number.isFinite(yuan) || !Number.isInteger(yuan)) return false
  const fen = yuan * 100
  return fen >= (config.value?.customMinFen ?? 0) && fen <= (config.value?.customMaxFen ?? 0)
})
const quickAmounts = computed(() => {
  if (!config.value?.customEnabled) return []
  return [100, 200, 500, 1000].filter((amount) => amount >= customMinYuan.value && amount <= customMaxYuan.value)
})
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
const pendingCount = computed(() => applications.value.filter((item) => item.status === 'PENDING').length)

function money(fen: number): string {
  return (fen / 100).toFixed(2)
}

function formatTime(value: string | null): string {
  if (!value) return '—'
  return value.replace('T', ' ').slice(0, 19)
}

function statusLabel(status: string): string {
  switch (status) {
    case 'PENDING': return '待审核'
    case 'APPROVED': return '已通过'
    case 'REJECTED': return '已拒绝'
    case 'CANCELLED': return '已取消'
    default: return status
  }
}

function statusTone(status: string): 'win' | 'gold' | 'loss' | 'neutral' {
  switch (status) {
    case 'APPROVED': return 'win'
    case 'PENDING': return 'gold'
    case 'REJECTED': return 'loss'
    default: return 'neutral'
  }
}

async function load(): Promise<void> {
  loading.value = true
  pageError.value = ''
  try {
    const [manual, apps, me] = await Promise.all([
      http<ManualConfig>('/api/recharge/manual/config'),
      http<RechargeApplication[]>('/api/recharge/applications'),
      http<{ coin: number }>('/api/auth/me')
    ])
    config.value = manual
    applications.value = apps
    updateCoinBalance(me.coin)
    if (manual.customEnabled) {
      const min = Math.ceil(manual.customMinFen / 100)
      const max = Math.floor(manual.customMaxFen / 100)
      customYuan.value = Math.min(Math.max(100, min), max)
    }
  } catch (e) {
    pageError.value = e instanceof ApiError ? e.message : '加载充值信息失败'
  } finally {
    loading.value = false
  }
}

async function loadApplications(): Promise<void> {
  try {
    applications.value = await http<RechargeApplication[]>('/api/recharge/applications')
  } catch {
    // 保留旧列表，避免提交成功后整页报错。
  }
}

async function refresh(): Promise<void> {
  await loadApplications()
  try {
    const me = await http<{ coin: number }>('/api/auth/me')
    updateCoinBalance(me.coin)
  } catch {
    // 余额刷新失败不影响申请列表。
  }
}

function openApply(pkg: RechargePackage): void {
  selected.value = { ...pkg, custom: false }
  agreed.value = false
  remark.value = ''
  formError.value = ''
  notice.value = ''
  modalOpen.value = true
}

function openCustomApply(): void {
  if (!config.value?.customEnabled) return
  if (!customValid.value) {
    customError.value = `自定义金额需在 ${customMinYuan.value} 元到 ${customMaxYuan.value} 元之间，且为整数元`
    return
  }
  customError.value = ''
  const fen = customFen.value
  selected.value = {
    code: 'custom',
    name: '自定义充值',
    priceFen: fen,
    coin: fen,
    bonusCoin: 0,
    totalCoin: fen,
    custom: true
  }
  agreed.value = false
  remark.value = ''
  formError.value = ''
  notice.value = ''
  modalOpen.value = true
}

function closeApply(): void {
  if (submitting.value) return
  modalOpen.value = false
}

async function submitApply(): Promise<void> {
  if (!selected.value || submitting.value) return
  if (!agreed.value) {
    formError.value = `请先阅读并同意《${config.value?.agreementTitle ?? '蛙币充值协议'}》`
    return
  }
  submitting.value = true
  formError.value = ''
  try {
    const result = await http<ApplyResult>('/api/recharge/applications', {
      body: selected.value.custom
        ? {
            customAmountFen: selected.value.priceFen,
            agreed: true,
            remark: remark.value.trim() || undefined
          }
        : {
            packageCode: selected.value.code,
            agreed: true,
            remark: remark.value.trim() || undefined
          }
    })
    modalOpen.value = false
    notice.value = `申请已提交（${result.applyNo}），请等待管理员审核。`
    await loadApplications()
  } catch (e) {
    formError.value = e instanceof ApiError ? e.message : '提交充值申请失败'
  } finally {
    submitting.value = false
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
          <p class="lede">选择档位或填写自定义金额并同意充值协议，提交后由管理员人工审核，审核通过即到账。</p>
        </div>
        <WzCoinBadge :value="authState.user?.coin ?? 0" />
      </div>
    </header>

    <p v-if="loading" class="state-box">正在加载充值信息…</p>
    <p v-else-if="pageError" class="form-alert" role="alert">{{ pageError }}</p>
    <p v-if="notice" class="form-ok" role="status">{{ notice }}</p>

    <WzEmpty
      v-if="!loading && !loggedIn"
      icon="wallet"
      title="请先登录"
      description="登录后即可提交充值申请并查看审核进度。"
    />

    <WzEmpty
      v-else-if="!loading && config && !config.enabled"
      icon="wallet"
      title="充值暂未开放"
      description="管理员尚未开启手工充值，请稍后再试或联系客服。"
    />

    <template v-else-if="!loading && config && config.enabled">
      <section v-if="packages.length" class="package-section" aria-labelledby="package-title">
        <div class="section-head">
          <h2 id="package-title">选择充值档位</h2>
          <span>提交后由管理员人工审核</span>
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
              @click="openApply(pkg)"
            >
              申请充值
            </WzButton>
          </article>
        </div>
      </section>

      <section v-if="config.customEnabled" class="custom-section" aria-labelledby="custom-title">
        <div class="section-head">
          <h2 id="custom-title">自定义金额</h2>
          <span>1 元 = 100 蛙币</span>
        </div>
        <div class="custom-card">
          <div class="quick-amounts">
            <button
              v-for="amount in quickAmounts"
              :key="amount"
              type="button"
              class="quick-amount"
              :class="{ on: Number(customYuan) === amount }"
              @click="customYuan = amount"
            >
              {{ amount }} 元
            </button>
          </div>
          <label class="custom-input">
            <span>充值金额（元）</span>
            <input
              v-model.number="customYuan"
              type="number"
              :min="customMinYuan"
              :max="customMaxYuan"
              step="1"
              inputmode="numeric"
            />
          </label>
          <p class="custom-coin tabular">到账 <strong>{{ customCoin }}</strong> 蛙币</p>
          <WzButton variant="primary" :disabled="!customValid" @click="openCustomApply">
            申请充值
          </WzButton>
        </div>
        <p class="custom-hint">
          可输入 {{ customMinYuan }}–{{ customMaxYuan }} 元，整数元；提交后同样由管理员审核。
        </p>
        <p v-if="customError" class="form-alert" role="alert">{{ customError }}</p>
      </section>

      <section v-if="loggedIn" class="order-section" aria-labelledby="order-title">
        <div class="section-head">
          <h2 id="order-title">我的充值申请</h2>
          <div class="section-tools">
            <span>待审核 {{ pendingCount }} 笔</span>
            <WzButton size="sm" variant="ghost" @click="refresh">刷新</WzButton>
          </div>
        </div>
        <ul v-if="applications.length" class="order-list">
          <li v-for="app in applications" :key="app.applyNo">
            <div class="order-main">
              <span class="order-no tabular mono">{{ app.applyNo }}</span>
              <WzBadge :tone="statusTone(app.status)">{{ statusLabel(app.status) }}</WzBadge>
            </div>
            <div class="order-meta tabular">
              <span>¥{{ money(app.amountFen) }} · {{ app.coin }} 蛙币 · {{ app.packageName }}</span>
              <span>{{ formatTime(app.reviewedAt ?? app.createdAt) }}</span>
            </div>
            <p v-if="app.status === 'REJECTED' && app.reviewRemark" class="order-note">
              拒绝原因：{{ app.reviewRemark }}
            </p>
            <p v-else-if="app.status === 'APPROVED' && app.reviewer" class="order-note">
              审核人：{{ app.reviewer }}
            </p>
          </li>
        </ul>
        <WzEmpty v-else icon="history" title="还没有充值申请" />
      </section>

      <section class="notice-panel">
        <h2>充值说明</h2>
        <ul>
          <li>选择档位或填写自定义金额并同意《{{ config.agreementTitle }}》后提交申请；请按客服指引完成支付，并提供申请单号。</li>
          <li>管理员核对支付后审核；通过后蛙币自动发放到当前账号，拒绝时会显示原因。</li>
          <li>蛙币仅用于站内娱乐对局与排行榜展示，不支持提现或兑换实物。</li>
        </ul>
      </section>
    </template>

    <WzModal
      :open="modalOpen"
      :title="config?.agreementTitle ?? '确认充值申请'"
      max-width="560px"
      @close="closeApply"
    >
      <div v-if="selected" class="apply-modal">
        <div class="apply-summary">
          <div>
            <span class="apply-label">充值档位</span>
            <strong>{{ selected.name }}</strong>
          </div>
          <div>
            <span class="apply-label">应付金额</span>
            <strong class="tabular">¥{{ money(selected.priceFen) }}</strong>
          </div>
          <div>
            <span class="apply-label">到账蛙币</span>
            <strong class="tabular">{{ selected.totalCoin }}</strong>
          </div>
        </div>

        <div class="agreement-box" tabindex="0">
          <p class="agreement-version">版本 {{ config?.agreementVersion }}</p>
          <p v-for="(line, index) in agreementLines" :key="index">{{ line }}</p>
        </div>

        <label class="agreement-check">
          <input v-model="agreed" type="checkbox" />
          <span>我已阅读并同意《{{ config?.agreementTitle }}》</span>
        </label>

        <label class="apply-remark">
          <span>备注（可选）</span>
          <input v-model="remark" maxlength="255" placeholder="可填写支付账号、联系方式等，便于客服核对" />
        </label>

        <p v-if="formError" class="form-alert" role="alert">{{ formError }}</p>

        <p v-if="!agreed" class="agreement-hint" role="status">请先阅读并勾选《蛙币充值协议》</p>
        <div class="modal-actions">
          <WzButton variant="ghost" :disabled="submitting" @click="closeApply">取消</WzButton>
          <WzButton variant="primary" :loading="submitting" :disabled="!agreed" @click="submitApply">
            提交申请
          </WzButton>
        </div>
      </div>
    </WzModal>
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
.section-tools { display: flex; align-items: center; gap: 8px; align-self: center; }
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
.custom-section { margin-bottom: 32px; }
.custom-card {
  display: flex; flex-wrap: wrap; align-items: flex-end; gap: 14px;
  padding: 18px 20px; border-radius: var(--radius-lg);
  border: 1px solid var(--border-subtle); background: var(--bg-surface);
}
.quick-amounts { display: flex; flex-wrap: wrap; gap: 8px; }
.quick-amount {
  height: 34px; padding: 0 14px; border-radius: var(--radius-sm);
  border: 1px solid var(--border-default); background: rgba(255, 255, 255, 0.04);
  color: var(--text-secondary); font-size: 12.5px; font-weight: 600; cursor: pointer;
  transition: border-color var(--dur-fast) ease, color var(--dur-fast) ease, background var(--dur-fast) ease;
}
.quick-amount:hover { border-color: var(--border-strong); color: var(--text-primary); }
.quick-amount.on { border-color: var(--border-gold); background: rgba(245, 196, 105, 0.12); color: var(--accent-gold-hi); }
.custom-input { display: flex; flex-direction: column; gap: 6px; color: var(--text-secondary); font-size: 12px; }
.custom-input input {
  width: 160px; height: 36px; padding: 0 10px; border-radius: var(--radius-sm);
  border: 1px solid var(--border-default); background: var(--bg-inset); color: var(--text-primary);
}
.custom-coin { margin: 0 0 8px; color: var(--text-secondary); font-size: 12.5px; }
.custom-coin strong { color: var(--accent-win); font-size: 15px; }
.custom-hint { margin: 8px 0 0; color: var(--text-muted); font-size: 11.5px; }
.order-section { margin-bottom: 28px; }
.order-list { margin: 0; padding: 0; list-style: none; border-radius: var(--radius-md); border: 1px solid var(--border-subtle); background: var(--bg-surface); overflow: hidden; }
.order-list li { padding: 13px 16px; border-bottom: 1px solid var(--border-subtle); }
.order-list li:last-child { border-bottom: 0; }
.order-main { display: flex; align-items: center; justify-content: space-between; gap: 12px; }
.order-no { color: var(--text-primary); font-size: 12.5px; }
.order-meta { display: flex; justify-content: space-between; gap: 12px; margin-top: 6px; color: var(--text-muted); font-size: 11.5px; }
.order-note { margin: 6px 0 0; color: var(--text-muted); font-size: 11.5px; }
.notice-panel { padding: 18px 20px; border-radius: var(--radius-md); border: 1px solid var(--border-subtle); background: rgba(14, 20, 27, 0.55); }
.notice-panel h2 { margin: 0 0 8px; font-size: 14px; font-weight: 700; }
.notice-panel ul { margin: 0; padding-left: 18px; color: var(--text-secondary); font-size: 12.5px; line-height: 1.75; }
.apply-modal { display: flex; flex-direction: column; gap: 14px; }
.apply-summary {
  display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 10px;
  padding: 12px 14px; border: 1px solid var(--border-subtle); border-radius: var(--radius-md);
  background: var(--bg-inset);
}
.apply-summary > div { display: flex; flex-direction: column; gap: 4px; }
.apply-label { color: var(--text-muted); font-size: 11px; }
.apply-summary strong { font-size: 14px; }
.agreement-box {
  max-height: 220px; overflow-y: auto; padding: 12px 14px;
  border: 1px solid var(--border-subtle); border-radius: var(--radius-md);
  background: rgba(14, 20, 27, 0.55); color: var(--text-secondary);
  font-size: 12px; line-height: 1.7;
}
.agreement-box p { margin: 0 0 8px; }
.agreement-box p:last-child { margin-bottom: 0; }
.agreement-version { color: var(--text-muted); font-size: 11px; }
.agreement-check { display: flex; align-items: flex-start; gap: 8px; color: var(--text-secondary); font-size: 12.5px; cursor: pointer; }
.agreement-check input { margin-top: 2px; }
.apply-remark { display: flex; flex-direction: column; gap: 6px; color: var(--text-secondary); font-size: 12px; }
.apply-remark input {
  height: 36px; padding: 0 10px; border-radius: var(--radius-sm);
  border: 1px solid var(--border-default); background: var(--bg-inset); color: var(--text-primary);
}
.agreement-hint { margin: 0; color: var(--accent-gold-hi); font-size: 13px; text-align: right; }
.modal-actions { display: flex; justify-content: flex-end; gap: 10px; }

@media (max-width: 560px) {
  .apply-summary { grid-template-columns: 1fr; }
  .custom-card { align-items: stretch; }
  .custom-input input { width: 100%; }
}
</style>
