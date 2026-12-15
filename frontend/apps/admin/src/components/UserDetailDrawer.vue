<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { WzDrawer, WzIcon } from '@wz/ui'
import { api, type RoleOption, type SysUser, type UserDetail } from '../api'
import { can, roleLabel } from '../composables/useAdminSession'
import { notify } from '../composables/useToast'
import { coinSourceLabel, formatNumber, formatTime, statusLabel } from '../utils/format'

const props = defineProps<{
  detail: UserDetail | null
  roleOptions: RoleOption[]
}>()

const emit = defineEmits<{
  close: []
  updated: []
  openReplay: [handId: string]
}>()

const editingRoles = ref<string[]>([])
const coinDelta = ref(0)
const coinRemark = ref('')
const resetNotice = ref('')
const busy = ref(false)

const user = computed(() => props.detail?.user ?? null)

watch(
  () => props.detail,
  (val) => {
    editingRoles.value = [...(val?.user.roles ?? [])]
    coinDelta.value = 0
    coinRemark.value = ''
    resetNotice.value = ''
  },
  { immediate: true }
)

async function toggleBan() {
  if (!user.value) return
  const ban = user.value.status !== 'BANNED'
  if (ban && !window.confirm(`确认封禁 ${user.value.nickname}（${user.value.username}）？封禁后无法登录与进桌。`)) {
    return
  }
  busy.value = true
  try {
    await api(`/api/sys/users/${user.value.id}/status?status=${ban ? 'BANNED' : 'ACTIVE'}`, { method: 'POST' })
    notify(ban ? '已封禁该账号' : '已解封该账号')
    emit('updated')
  } catch (e) {
    notify(e instanceof Error ? e.message : String(e), 'error')
  } finally {
    busy.value = false
  }
}

async function saveRoles() {
  if (!user.value) return
  const next = editingRoles.value.length ? [...editingRoles.value] : ['PLAYER']
  busy.value = true
  try {
    await api(`/api/sys/users/${user.value.id}/roles`, {
      method: 'PUT',
      body: JSON.stringify({ roles: next })
    })
    notify('角色已更新')
    emit('updated')
  } catch (e) {
    notify(e instanceof Error ? e.message : String(e), 'error')
  } finally {
    busy.value = false
  }
}

async function saveCoin() {
  if (!user.value) return
  const delta = Math.trunc(Number(coinDelta.value))
  if (!Number.isFinite(delta) || delta === 0) {
    notify('请输入非零的蛙币增减值', 'error')
    return
  }
  busy.value = true
  try {
    const params = new URLSearchParams({ delta: String(delta) })
    if (coinRemark.value.trim()) {
      params.set('remark', coinRemark.value.trim())
    }
    await api(`/api/sys/users/${user.value.id}/coin?${params.toString()}`, { method: 'POST' })
    notify('蛙币已更新')
    emit('updated')
  } catch (e) {
    notify(e instanceof Error ? e.message : String(e), 'error')
  } finally {
    busy.value = false
  }
}

async function resetPassword() {
  if (!user.value) return
  if (!window.confirm(`确认向 ${user.value.nickname} 的绑定邮箱发送密码重置邮件？`)) {
    return
  }
  busy.value = true
  try {
    const result = await api<{ emailSent: boolean; maskedEmail: string }>(
      `/api/sys/users/${user.value.id}/reset-password`,
      { method: 'POST' }
    )
    resetNotice.value = result.emailSent
      ? `重置邮件已发送至 ${result.maskedEmail}，请让玩家查收并完成重置。`
      : '重置邮件发送失败，请稍后重试'
    notify('密码重置邮件已发送')
  } catch (e) {
    notify(e instanceof Error ? e.message : String(e), 'error')
  } finally {
    busy.value = false
  }
}

function jumpReplay(handId: string) {
  emit('openReplay', handId)
  emit('close')
}
</script>

<template>
  <WzDrawer
    :open="!!detail"
    :title="user?.nickname ?? '用户详情'"
    :subtitle="user ? `@${user.username} · #${user.id}` : ''"
    width="480px"
    @close="emit('close')"
  >
    <div v-if="detail && user" class="drawer-stack">
      <div class="meta-grid tabular">
        <div><span>对局数</span><strong>{{ detail.sessions }}</strong></div>
        <div><span>分布告警</span><strong>{{ detail.alerts }}</strong></div>
        <div><span>状态</span><strong :class="user.status === 'BANNED' ? 'danger-txt' : 'ok-txt'" :title="user.status">{{ statusLabel(user.status) }}</strong></div>
        <div><span>邮箱</span><strong>{{ user.email || '未绑定' }}</strong></div>
        <div><span>注册时间</span><strong>{{ formatTime(user.createdAt) }}</strong></div>
        <div><span>最近登录</span><strong>{{ formatTime(user.lastLoginAt) }}</strong></div>
      </div>

      <section class="block">
        <div class="block-head">
          <h4>角色与封禁</h4>
          <button
            v-if="can('user:write')"
            type="button"
            class="btn mini"
            :class="user.status === 'BANNED' ? 'primary' : 'danger'"
            :disabled="busy"
            @click="toggleBan"
          >
            {{ user.status === 'BANNED' ? '解除封禁' : '封禁账号' }}
          </button>
        </div>

        <div class="roles-wrap">
          <label v-for="r in roleOptions" :key="r.code" class="role-check">
            <input
              v-model="editingRoles"
              type="checkbox"
              :value="r.code"
              :disabled="!can('user:role') || busy"
            />
            <span>{{ roleLabel(r.code) }}</span>
          </label>
        </div>

        <button
          v-if="can('user:role')"
          type="button"
          class="btn mini primary"
          :disabled="busy"
          @click="saveRoles"
        >
          保存角色
        </button>
      </section>

      <section class="block">
        <div class="block-head">
          <h4>蛙币余额调整</h4>
          <span class="coin-now tabular"><WzIcon name="coin" :size="14" /> 当前 {{ formatNumber(user.coin) }}</span>
        </div>

        <div class="coin-form">
          <input v-model.number="coinDelta" type="number" placeholder="增减值（如 500 或 -200）" />
          <input v-model="coinRemark" placeholder="备注（可选）" />
          <button v-if="can('user:write')" type="button" class="btn primary" :disabled="busy" @click="saveCoin">
            调整
          </button>
        </div>
        <p v-if="coinDelta !== 0" class="tip tabular">
          调整后预计余额：{{ formatNumber(user.coin + Math.trunc(Number(coinDelta) || 0)) }} 蛙币
        </p>
      </section>

      <section v-if="can('user:reset')" class="block">
        <div class="block-head">
          <h4>安全操作</h4>
          <button type="button" class="btn mini" :disabled="busy" @click="resetPassword">
            发送密码重置邮件
          </button>
        </div>
        <p v-if="resetNotice" class="ok">{{ resetNotice }}</p>
      </section>

      <section class="block">
        <h4>近期蛙币流水</h4>
        <div v-if="detail.coinLedger.length" class="mini-list">
          <div v-for="item in detail.coinLedger.slice(0, 10)" :key="item.id" class="mini-row tabular">
            <div>
              <strong>{{ coinSourceLabel(item.source) }}</strong>
              <small>{{ item.remark || formatTime(item.createdAt) }}</small>
            </div>
            <span :class="item.delta >= 0 ? 'ok-txt' : 'danger-txt'">
              {{ item.delta > 0 ? '+' : '' }}{{ formatNumber(item.delta) }} (余 {{ formatNumber(item.balanceAfter) }})
            </span>
          </div>
        </div>
        <p v-else class="tip">暂无流水记录</p>
      </section>

      <section class="block">
        <h4>近期斗地主对局（点击复盘）</h4>
        <div v-if="detail.recentHands.length" class="mini-list">
          <button
            v-for="h in detail.recentHands.slice(0, 10)"
            :key="h.id"
            type="button"
            class="mini-row clickable tabular"
            @click="jumpReplay(h.id)"
          >
            <div>
              <strong>#{{ h.id }} · 第 {{ h.round_no }} 局</strong>
              <small>{{ formatTime(h.started_at) }}</small>
            </div>
            <span :title="h.status">×{{ h.multiplier }} · {{ statusLabel(h.status) }}</span>
          </button>
        </div>
        <p v-else class="tip">暂无近期对局</p>
      </section>
    </div>
  </WzDrawer>
</template>

<style scoped>
.drawer-stack {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.meta-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px;
}

.meta-grid div {
  padding: 10px 12px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-subtle);
  background: var(--bg-inset);
}

.meta-grid span {
  display: block;
  color: var(--text-muted);
  font-size: 11px;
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
  gap: 10px;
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

.roles-wrap {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
}

.role-check {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 12.5px;
  color: var(--text-primary);
}

.role-check input {
  accent-color: var(--accent-gold);
}

.coin-now {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  color: var(--accent-gold-hi);
  font-size: 12.5px;
  font-weight: 700;
}

.coin-form {
  display: grid;
  grid-template-columns: 1fr 1fr auto;
  gap: 8px;
}

.coin-form input {
  min-width: 0;
  height: 34px;
  padding: 0 10px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-default);
  background: var(--bg-surface);
  color: var(--text-primary);
  font-size: 12px;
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
  gap: 8px;
  padding: 8px 10px;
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
  color: var(--text-muted);
  font-size: 11px;
}

.ok-txt { color: var(--accent-win); font-weight: 700; }
.danger-txt { color: var(--accent-loss); font-weight: 700; }
</style>
