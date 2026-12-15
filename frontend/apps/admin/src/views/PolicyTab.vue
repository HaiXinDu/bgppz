<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { WzIcon } from '@wz/ui'
import { api, type Policy } from '../api'
import PolicyEditorDrawer from '../components/PolicyEditorDrawer.vue'
import KpiStrip, { type KpiItem } from '../components/ui/KpiStrip.vue'
import StatusBadge from '../components/ui/StatusBadge.vue'
import { useAuthStore } from '../stores/auth'
import { useDashboardStore } from '../stores/dashboard'
import { useUiStore } from '../stores/ui'
import { formatFreqText, formatNumber, formatPolicyTarget, toPct } from '../utils/format'

const auth = useAuthStore()
const dashboard = useDashboardStore()
const ui = useUiStore()

const policies = ref<Policy[]>([])
const loading = ref(false)
const filter = reactive({ keyword: '', status: 'ALL' as 'ALL' | 'ACTIVE' | 'PAUSED' })

const drawerOpen = ref(false)
const editingPolicy = ref<Policy | null>(null)

const activeCount = computed(() => policies.value.filter((p) => p.active).length)
const pausedCount = computed(() => policies.value.length - activeCount.value)

const kpis = computed<KpiItem[]>(() => [
  { label: '策略总数', value: formatNumber(policies.value.length), sub: '按优先级从高到低匹配' },
  { label: '生效中', value: formatNumber(activeCount.value), tone: 'gold', sub: '满足条件自动参与调度' },
  { label: '已停用', value: formatNumber(pausedCount.value), sub: '保留配置但不触发' },
  {
    label: '平台总开关',
    value: dashboard.stats?.killSwitchEnabled ? '已暂停' : '运行中',
    tone: dashboard.stats?.killSwitchEnabled ? 'loss' : 'win',
    sub: dashboard.stats?.killSwitchEnabled ? '全部干预策略当前被阻断' : '正常执行发牌策略'
  }
])

const filteredPolicies = computed(() => {
  const kw = filter.keyword.trim().toLowerCase()
  return policies.value.filter((policy) => {
    const matchKw =
      !kw ||
      policy.name.toLowerCase().includes(kw) ||
      String(policy.id).includes(kw) ||
      policy.targetValue.toLowerCase().includes(kw) ||
      formatPolicyTarget(policy, dashboard.policyPlayerCache).toLowerCase().includes(kw)
    const matchStatus =
      filter.status === 'ALL' || (filter.status === 'ACTIVE' ? policy.active : !policy.active)
    return matchKw && matchStatus
  })
})

async function loadPolicies() {
  loading.value = true
  try {
    policies.value = await api<Policy[]>('/api/admin/policies')
    dashboard.badges.activePolicies = policies.value.filter((p) => p.active).length
  } catch (e) {
    ui.notify(e instanceof Error ? e.message : String(e), 'error')
  } finally {
    loading.value = false
  }
}

function openCreate() {
  editingPolicy.value = null
  drawerOpen.value = true
}

function openEdit(policy: Policy) {
  editingPolicy.value = policy
  drawerOpen.value = true
}

async function toggleStatus(policy: Policy) {
  const nextStatus = policy.active ? 'PAUSED' : 'ACTIVE'
  if (policy.active) {
    const ok = await ui.confirm({
      title: `停用策略「${policy.name}」？`,
      message: '停用后该规则不再参与新局匹配，后续可随时重新启用。',
      confirmText: '确认停用',
      tone: 'warn'
    })
    if (!ok) return
  }
  try {
    await api(`/api/admin/policies/${policy.id}/status?status=${nextStatus}`, { method: 'POST' })
    ui.notify(`策略 #${policy.id} 已${nextStatus === 'ACTIVE' ? '启用' : '停用'}`)
    await loadPolicies()
    void dashboard.refreshStats()
  } catch (e) {
    ui.notify(e instanceof Error ? e.message : String(e), 'error')
  }
}

async function onSaved() {
  await loadPolicies()
  void dashboard.refreshStats()
}

onMounted(() => {
  void loadPolicies()
  if (!dashboard.policyPlayersLoaded) void dashboard.loadPolicyPlayers('')
})

defineExpose({ reload: loadPolicies })
</script>

<template>
  <div class="view-stack">
    <KpiStrip :items="kpis" :loading="loading && !policies.length" :skeleton-count="4" :columns="4" />

    <section class="card">
      <header class="card-head">
        <div>
          <h3>已配置的发牌规则</h3>
          <p class="card-sub">新局发牌时按优先级匹配第一条生效规则，支持抽屉式向导创建与编辑</p>
        </div>

        <div class="toolbar">
          <div class="seg-tabs">
            <button type="button" class="seg-tab" :class="{ on: filter.status === 'ALL' }" @click="filter.status = 'ALL'">
              全部 <span class="seg-count">{{ policies.length }}</span>
            </button>
            <button type="button" class="seg-tab" :class="{ on: filter.status === 'ACTIVE' }" @click="filter.status = 'ACTIVE'">
              启用中 <span class="seg-count">{{ activeCount }}</span>
            </button>
            <button type="button" class="seg-tab" :class="{ on: filter.status === 'PAUSED' }" @click="filter.status = 'PAUSED'">
              已停用
            </button>
          </div>

          <input v-model="filter.keyword" class="input" placeholder="搜索规则名 / ID / 玩家" />

          <button
            v-if="auth.canTab('preview')"
            type="button"
            class="btn mini"
            @click="auth.setTab('preview')"
          >
            <WzIcon name="eye" :size="13" />
            <span>命中试算</span>
          </button>

          <button
            v-if="auth.can('policy:write')"
            type="button"
            class="btn primary"
            @click="openCreate"
          >
            <WzIcon name="plus" :size="14" />
            <span>新建策略</span>
          </button>
        </div>
      </header>

      <div v-if="filteredPolicies.length" class="table-wrap">
        <table class="tabular">
          <thead>
            <tr>
              <th>规则名称</th>
              <th>目标人群</th>
              <th>胜率目标 / 换牌上限</th>
              <th>频控与日配额</th>
              <th class="num">优先级</th>
              <th>状态</th>
              <th v-if="auth.can('policy:write')">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="p in filteredPolicies" :key="p.id">
              <td>
                <strong class="cell-main">{{ p.name }}</strong>
                <span class="cell-sub mono">#{{ p.id }} · {{ p.gameCode }}</span>
              </td>
              <td>{{ formatPolicyTarget(p, dashboard.policyPlayerCache) }}</td>
              <td>
                <span class="cell-main">{{ toPct(p.targetWinrateMin) }}% ~ {{ toPct(p.targetWinrateMax) }}%</span>
                <span class="cell-sub">单局最多换 {{ p.maxSwaps }} 张</span>
              </td>
              <td>
                <span class="cell-main">{{ formatFreqText(p.cooldownWindow, p.cooldownMax) }}</span>
                <span class="cell-sub">日配额 {{ formatNumber(p.dailyQuota) }}</span>
              </td>
              <td class="num"><strong>{{ p.priority }}</strong></td>
              <td>
                <StatusBadge :tone="p.active ? 'win' : 'muted'" dot>
                  {{ p.active ? '启用中' : '已停用' }}
                </StatusBadge>
              </td>
              <td v-if="auth.can('policy:write')">
                <div class="row-actions">
                  <button type="button" class="btn mini" @click="openEdit(p)">编辑</button>
                  <button
                    type="button"
                    class="btn mini"
                    :class="p.active ? 'danger' : 'win'"
                    @click="toggleStatus(p)"
                  >
                    {{ p.active ? '停用' : '启用' }}
                  </button>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <p v-else class="empty">{{ policies.length ? '没有匹配的发牌规则' : '暂无发牌规则' }}</p>
    </section>

    <PolicyEditorDrawer
      v-if="auth.can('policy:write')"
      :open="drawerOpen"
      :policy="editingPolicy"
      @close="drawerOpen = false"
      @saved="onSaved"
    />
  </div>
</template>

<style scoped>
.toolbar {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
</style>
