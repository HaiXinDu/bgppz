<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { WzDrawer, WzIcon } from '@wz/ui'
import { api, type UserDetail } from '../api'
import CopyChip from './ui/CopyChip.vue'
import StatusBadge from './ui/StatusBadge.vue'
import { useAuthStore } from '../stores/auth'
import { useDashboardStore } from '../stores/dashboard'
import { useUiStore } from '../stores/ui'
import { coinSourceLabel, formatNumber, formatTime, statusLabel } from '../utils/format'

const props = defineProps<{
  detail: UserDetail | null
}>()

const emit = defineEmits<{
  close: []
}>()

const auth = useAuthStore()
const dashboard = useDashboardStore()
const ui = useUiStore()

type DrawerTab = 'account' | 'roles' | 'ledger' | 'hands'
const activeTab = ref<DrawerTab>('account')
const editingRoles = ref<string[]>([])
const coinDelta = ref(0)
const coinRemark = ref('')
const resetNotice = ref('')
const busy = ref(false)

const coinPresets = [100, 500, 1000, -100, -500]

const user = computed(() => props.detail?.user ?? null)

watch(
  () => props.detail,
  (val, prev) => {
    editingRoles.value = [...(val?.user.roles ?? [])]
    coinDelta.value = 0
    coinRemark.value = ''
    resetNotice.value = ''
    if (val && val.user.id !== prev?.user.id) {
      activeTab.value = 'account'
    }
  },
  { immediate: true }
)

async function toggleBan() {
  if (!user.value) return
  const ban = user.value.status !== 'BANNED'
  const ok = await ui.confirm({
    title: ban ? `封禁账号「${user.value.nickname}」？` : `解除账号「${user.value.nickname}」封禁？`,
    message: ban
      ? `封禁后 @${user.value.username} 将无法登录和进入游戏牌桌。`
      : `解封后 @${user.value.username} 将立即恢复正常访问。`,
    confirmText: ban ? '确认封禁' : '确认解封',
    tone: ban ? 'danger' : 'primary'
  })
  if (!ok) return
  busy.value = true
  try {
    await api(`/api/sys/users/${encodeURIComponent(user.value.id)}/status?status=${ban ? 'BANNED' : 'ACTIVE'}`, {
      method: 'POST'
    })
    ui.notify(ban ? '已封禁该账号' : '已解封该账号')
    await dashboard.refreshUserDetail()
  } catch (e) {
    ui.notify(e instanceof Error ? e.message : String(e), 'error')
  } finally {
    busy.value = false
  }
}

async function saveRoles() {
  if (!user.value) return
  const next = editingRoles.value.length ? [...editingRoles.value] : ['PLAYER']
  busy.value = true
  try {
    await api(`/api/sys/users/${encodeURIComponent(user.value.id)}/roles`, {
      method: 'PUT',
      body: JSON.stringify({ roles: next })
    })
    ui.notify('用户角色已更新')
    await dashboard.refreshUserDetail()
  } catch (e) {
    ui.notify(e instanceof Error ? e.message : String(e), 'error')
  } finally {
    busy.value = false
  }
}

async function saveCoin() {
  if (!user.value) return
  const delta = Math.trunc(Number(coinDelta.value))
  if (!Number.isFinite(delta) || delta === 0) {
    ui.notify('请输入非零的蛙币增减值', 'error')
    return
  }
  const ok = await ui.confirm({
    title: `确认调整「${user.value.nickname}」蛙币？`,
    message: `本次变动 ${delta > 0 ? '+' : ''}${formatNumber(delta)} 蛙币，调整后余额预计为 ${formatNumber(user.value.coin + delta)}。`,
    detail: coinRemark.value.trim() ? `备注：${coinRemark.value.trim()}` : '将写入管理员调账流水与操作审计',
    confirmText: '确认调账',
    tone: delta < 0 ? 'warn' : 'primary'
  })
  if (!ok) return
  busy.value = true
  try {
    const params = new URLSearchParams({ delta: String(delta) })
    if (coinRemark.value.trim()) params.set('remark', coinRemark.value.trim())
    await api(`/api/sys/users/${encodeURIComponent(user.value.id)}/coin?${params.toString()}`, { method: 'POST' })
    ui.notify('蛙币余额已更新')
    coinDelta.value = 0
    coinRemark.value = ''
    await dashboard.refreshUserDetail()
  } catch (e) {
    ui.notify(e instanceof Error ? e.message : String(e), 'error')
  } finally {
    busy.value = false
  }
}

async function resetPassword() {
  if (!user.value) return
  const ok = await ui.confirm({
    title: '发送密码重置邮件？',
    message: `将向 ${user.value.nickname} 的绑定邮箱发送一次性密码重置链接。`,
    confirmText: '确认发送',
    tone: 'warn'
  })
  if (!ok) return
  busy.value = true
  try {
    const result = await api<{ emailSent: boolean; maskedEmail: string }>(
      `/api/sys/users/${encodeURIComponent(user.value.id)}/reset-password`,
      { method: 'POST' }
    )
    resetNotice.value = result.emailSent
      ? `重置邮件已发送至 ${result.maskedEmail}，请通知玩家查收。`
      : '重置邮件发送失败，请稍后重试'
    ui.notify('密码重置邮件已发送')
  } catch (e) {
    ui.notify(e instanceof Error ? e.message : String(e), 'error')
  } finally {
    busy.value = false
  }
}

function jumpReplay(handId: string) {
  dashboard.openReplay(handId)
  emit('close')
}
</script>

<template>
  <WzDrawer
    :open="!!detail"
    :title="user?.nickname ?? '用户详情'"
    :subtitle="user ? `@${user.username} · #${user.id}` : ''"
    width="540px"
    @close="emit('close')"
  >
    <div v-if="detail && user" class="ud-stack">
      <!-- Identity Summary Card -->
      <section class="id-card">
        <div class="id-top">
          <div class="id-main">
            <span class="id-avatar">{{ (user.nickname || user.username).slice(0, 1).toUpperCase() }}</span>
            <div>
              <div class="id-name-row">
                <strong>{{ user.nickname }}</strong>
                <StatusBadge :tone="user.status === 'BANNED' ? 'danger' : 'win'" dot>
                  {{ statusLabel(user.status) }}
                </StatusBadge>
              </div>
              <div class="id-sub-row">
                <CopyChip :value="user.id" label="用户 ID">#{{ user.id }}</CopyChip>
                <span class="mono tip">@{{ user.username }}</span>
              </div>
            </div>
          </div>

          <button
            v-if="auth.can('user:write')"
            type="button"
            class="btn mini"
            :class="user.status === 'BANNED' ? 'win' : 'danger'"
            :disabled="busy"
            @click="toggleBan"
          >
            {{ user.status === 'BANNED' ? '解除封禁' : '封禁账号' }}
          </button>
        </div>

        <div class="id-metrics tabular">
          <div>
            <span>当前蛙币</span>
            <strong class="txt-gold">{{ formatNumber(user.coin) }}</strong>
          </div>
          <div>
            <span>历史对局</span>
            <strong>{{ formatNumber(detail.sessions) }}</strong>
          </div>
          <div>
            <span>分布告警</span>
            <strong :class="detail.alerts > 0 ? 'txt-loss' : ''">{{ formatNumber(detail.alerts) }}</strong>
          </div>
        </div>
      </section>

      <!-- Drawer Sub-navigation -->
      <div class="seg-tabs" role="tablist">
        <button type="button" class="seg-tab" :class="{ on: activeTab === 'account' }" @click="activeTab = 'account'">
          账户与资金
        </button>
        <button type="button" class="seg-tab" :class="{ on: activeTab === 'roles' }" @click="activeTab = 'roles'">
          角色 ({{ user.roles.length || 1 }})
        </button>
        <button type="button" class="seg-tab" :class="{ on: activeTab === 'ledger' }" @click="activeTab = 'ledger'">
          蛙币流水 ({{ detail.coinLedger.length }})
        </button>
        <button type="button" class="seg-tab" :class="{ on: activeTab === 'hands' }" @click="activeTab = 'hands'">
          近期对局 ({{ detail.recentHands.length }})
        </button>
      </div>

      <!-- Tab 1: Account & Coin Adjustment -->
      <template v-if="activeTab === 'account'">
        <div class="meta-grid tabular">
          <div><span>绑定邮箱</span><strong>{{ user.email || '未绑定' }}</strong></div>
          <div><span>主角色</span><strong>{{ auth.roleLabel(user.role) }}</strong></div>
          <div><span>注册时间</span><strong>{{ formatTime(user.createdAt) }}</strong></div>
          <div><span>最近登录</span><strong>{{ formatTime(user.lastLoginAt) }}</strong></div>
        </div>

        <section v-if="auth.can('user:write')" class="block">
          <div class="block-head">
            <h4>蛙币余额调账</h4>
            <span class="coin-now tabular"><WzIcon name="coin" :size="14" /> 当前 {{ formatNumber(user.coin) }}</span>
          </div>

          <div class="preset-row">
            <button
              v-for="p in coinPresets"
              :key="p"
              type="button"
              class="btn mini"
              @click="coinDelta = p"
            >
              {{ p > 0 ? `+${p}` : p }}
            </button>
          </div>

          <div class="coin-form">
            <input v-model.number="coinDelta" class="input tabular" type="number" placeholder="增减值（如 500 或 -200）" />
            <input v-model="coinRemark" class="input" placeholder="调账备注（可选）" />
            <button type="button" class="btn primary" :disabled="busy" @click="saveCoin">执行</button>
          </div>
          <p v-if="coinDelta !== 0" class="tip tabular">
            预计变动后余额：<strong class="txt-gold">{{ formatNumber(user.coin + Math.trunc(Number(coinDelta) || 0)) }}</strong> 蛙币
          </p>
        </section>

        <section v-if="auth.can('user:reset')" class="block">
          <div class="block-head">
            <div>
              <h4>安全与凭证</h4>
              <small class="tip">向绑定邮箱下发一次性重置链接</small>
            </div>
            <button type="button" class="btn mini" :disabled="busy" @click="resetPassword">
              发送重置邮件
            </button>
          </div>
          <p v-if="resetNotice" class="ok" style="margin: 0">{{ resetNotice }}</p>
        </section>
      </template>

      <!-- Tab 2: Roles -->
      <section v-else-if="activeTab === 'roles'" class="block">
        <div class="block-head">
          <h4>角色授权配置</h4>
          <span class="tip">不勾选则自动回落为普通玩家角色</span>
        </div>

        <div class="roles-grid">
          <label
            v-for="r in auth.roleOptions"
            :key="r.code"
            class="role-card"
            :class="{ checked: editingRoles.includes(r.code) }"
          >
            <input
              v-model="editingRoles"
              type="checkbox"
              :value="r.code"
              :disabled="!auth.can('user:role') || busy"
            />
            <div>
              <strong>{{ auth.roleLabel(r.code) }}</strong>
              <small class="mono">{{ r.code }}</small>
            </div>
          </label>
        </div>

        <button
          v-if="auth.can('user:role')"
          type="button"
          class="btn primary"
          style="align-self: flex-start"
          :disabled="busy"
          @click="saveRoles"
        >
          保存角色配置
        </button>
      </section>

      <!-- Tab 3: Coin Ledger -->
      <section v-else-if="activeTab === 'ledger'" class="block">
        <h4>近期蛙币流水（最近 20 笔）</h4>
        <div v-if="detail.coinLedger.length" class="mini-list">
          <div v-for="item in detail.coinLedger" :key="item.id" class="mini-row tabular">
            <div>
              <strong>{{ coinSourceLabel(item.source) }}</strong>
              <small>{{ item.remark || formatTime(item.createdAt) }}</small>
            </div>
            <div class="right-col">
              <strong :class="item.delta >= 0 ? 'txt-win' : 'txt-loss'">
                {{ item.delta > 0 ? '+' : '' }}{{ formatNumber(item.delta) }}
              </strong>
              <small>余 {{ formatNumber(item.balanceAfter) }}</small>
            </div>
          </div>
        </div>
        <p v-else class="empty">暂无蛙币流水记录</p>
      </section>

      <!-- Tab 4: Recent Hands -->
      <section v-else class="block">
        <h4>近期斗地主对局（点击直达复盘）</h4>
        <div v-if="detail.recentHands.length" class="mini-list">
          <button
            v-for="h in detail.recentHands"
            :key="h.id"
            type="button"
            class="mini-row clickable tabular"
            @click="jumpReplay(h.id)"
          >
            <div>
              <strong>#{{ h.id }} · 第 {{ h.round_no }} 局</strong>
              <small>{{ formatTime(h.started_at) }}</small>
            </div>
            <div class="right-col">
              <StatusBadge :tone="h.is_synthetic ? 'warn' : 'muted'">
                {{ h.is_synthetic ? '命中策略' : '纯随机' }}
              </StatusBadge>
              <small>×{{ h.multiplier }} · {{ statusLabel(h.status) }}</small>
            </div>
          </button>
        </div>
        <p v-else class="empty">暂无近期对局</p>
      </section>
    </div>
  </WzDrawer>
</template>

<style scoped>
.ud-stack {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.id-card {
  padding: 14px;
  border-radius: var(--radius-md);
  border: 1px solid var(--border-gold);
  background: linear-gradient(180deg, rgba(226, 181, 102, 0.09) 0%, var(--bg-inset) 100%);
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.id-top {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 10px;
}

.id-main {
  display: flex;
  align-items: center;
  gap: 11px;
}

.id-avatar {
  width: 40px;
  height: 40px;
  flex: none;
  border-radius: 12px;
  display: grid;
  place-items: center;
  border: 1px solid var(--border-gold);
  background: rgba(226, 181, 102, 0.16);
  color: var(--accent-gold-hi);
  font-size: 16px;
  font-weight: 800;
}

.id-name-row,
.id-sub-row {
  display: flex;
  align-items: center;
  gap: 7px;
  flex-wrap: wrap;
}

.id-sub-row {
  margin-top: 4px;
}

.id-metrics {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 8px;
  padding-top: 10px;
  border-top: 1px solid var(--border-subtle);
}

.id-metrics span {
  display: block;
  font-size: 11px;
  color: var(--text-muted);
}

.id-metrics strong {
  display: block;
  margin-top: 2px;
  font-size: 16px;
  font-weight: 800;
}

.meta-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px;
}

.meta-grid > div {
  padding: 10px 12px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-subtle);
  background: var(--bg-inset);
}

.meta-grid span {
  display: block;
  font-size: 11px;
  color: var(--text-muted);
}

.meta-grid strong {
  display: block;
  margin-top: 3px;
  font-size: 12.5px;
  word-break: break-all;
}

.block {
  padding: 14px;
  border-radius: var(--radius-md);
  border: 1px solid var(--border-subtle);
  background: var(--bg-inset);
  display: flex;
  flex-direction: column;
  gap: 11px;
}

.block h4 {
  margin: 0;
  font-size: 13px;
  color: var(--accent-gold-hi);
}

.block-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.coin-now {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  color: var(--accent-gold-hi);
  font-size: 12.5px;
  font-weight: 700;
}

.preset-row {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.coin-form {
  display: grid;
  grid-template-columns: 1fr 1fr auto;
  gap: 8px;
}

.roles-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px;
}

.role-card {
  display: flex;
  align-items: center;
  gap: 9px;
  padding: 9px 11px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-subtle);
  background: var(--bg-surface);
  cursor: pointer;
}

.role-card.checked {
  border-color: var(--border-gold);
  background: var(--accent-gold-soft);
}

.role-card input {
  accent-color: var(--accent-gold);
}

.role-card strong {
  display: block;
  font-size: 12.5px;
}

.role-card small {
  display: block;
  font-size: 10.5px;
  color: var(--text-muted);
}

.mini-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.mini-row {
  width: 100%;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 9px 11px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-subtle);
  background: var(--bg-surface);
  text-align: left;
  font-size: 12px;
}

.mini-row.clickable {
  cursor: pointer;
}

.mini-row.clickable:hover {
  border-color: var(--border-gold);
}

.mini-row strong {
  display: block;
}

.mini-row small {
  display: block;
  margin-top: 2px;
  color: var(--text-muted);
  font-size: 11px;
}

.right-col {
  text-align: right;
}
</style>
