<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { WzIcon } from '@wz/ui'
import { api, type Policy, type PolicyHitStats } from '../api'
import PolicyEditorDrawer from '../components/PolicyEditorDrawer.vue'
import KpiStrip, { type KpiItem } from '../components/ui/KpiStrip.vue'
import StatusBadge from '../components/ui/StatusBadge.vue'
import { useAuthStore } from '../stores/auth'
import { useDashboardStore } from '../stores/dashboard'
import { useUiStore } from '../stores/ui'
import { formatFreqText, formatNumber, formatPolicyTarget, percent, policyModeLabel, toPct } from '../utils/format'

const auth = useAuthStore()
const dashboard = useDashboardStore()
const ui = useUiStore()

const policies = ref<Policy[]>([])
const statsByPolicy = ref<Record<number, PolicyHitStats>>({})
const statsLoaded = ref(false)
const loading = ref(false)
const expandedId = ref<number | null>(null)
const filter = reactive({
  keyword: '',
  status: 'ALL' as 'ALL' | 'ACTIVE' | 'PAUSED',
  mode: 'ALL' as 'ALL' | 'CLASSIC' | 'NO_SHUFFLE'
})

const drawerOpen = ref(false)
const editingPolicy = ref<Policy | null>(null)

const activeCount = computed(() => policies.value.filter((p) => p.active).length)
const pausedCount = computed(() => policies.value.length - activeCount.value)

const kpis = computed<KpiItem[]>(() => {
  const ks = dashboard.killSwitchEnabled
  return [
    { label: '策略总数', value: formatNumber(policies.value.length), sub: '按优先级数字从小到大匹配' },
    { label: '生效中', value: formatNumber(activeCount.value), tone: 'gold', sub: '满足条件自动参与调度' },
    { label: '已停用', value: formatNumber(pausedCount.value), sub: '保留配置但不触发' },
    {
      label: '平台总开关',
      value: ks === null ? '—' : ks ? '运行中' : '已暂停',
      tone: ks === null ? 'muted' : ks ? 'win' : 'loss',
      sub: ks === null ? '总开关状态同步中' : ks ? '正常执行发牌策略' : '全部干预策略已阻断'
    }
  ]
})

function normalizeMode(mode?: string | null): 'ALL' | 'CLASSIC' | 'NO_SHUFFLE' {
  if (mode === 'CLASSIC' || mode === 'NO_SHUFFLE') return mode
  return 'ALL'
}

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
    const matchMode = filter.mode === 'ALL' || normalizeMode(policy.gameMode) === filter.mode
    return matchKw && matchStatus && matchMode
  })
})

function statOf(policyId: number): PolicyHitStats | undefined {
  return statsByPolicy.value[policyId]
}

function toggleExpand(id: number) {
  expandedId.value = expandedId.value === id ? null : id
}

async function loadPolicies() {
  loading.value = true
  try {
    const [list, hitStats] = await Promise.all([
      api<Policy[]>('/api/admin/policies'),
      auth.can('stats:read')
        ? api<PolicyHitStats[]>('/api/admin/policies/stats').catch(() => null)
        : Promise.resolve(null)
    ])
    policies.value = list
    dashboard.badges.activePolicies = policies.value.filter((p) => p.active).length
    if (Array.isArray(hitStats)) {
      const next: Record<number, PolicyHitStats> = {}
      for (const s of hitStats) next[s.policyId] = s
      statsByPolicy.value = next
      statsLoaded.value = true
    } else {
      statsByPolicy.value = {}
      statsLoaded.value = false
    }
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
  if (!dashboard.stats && auth.can('policy:read')) {
    void dashboard.refreshKillSwitch()
  }
  if (!dashboard.policyPlayersLoaded) void dashboard.loadPolicyPlayers('')
})

defineExpose({
  reload: () => {
    if (!dashboard.stats && auth.can('policy:read')) {
      void dashboard.refreshKillSwitch()
    }
    return loadPolicies()
  }
})
</script>

<template>
  <div class="view-stack">
    <KpiStrip :items="kpis" :loading="loading && !policies.length" :skeleton-count="4" :columns="4" />

    <section class="card">
      <header class="card-head">
        <div>
          <h3>已配置的发牌规则</h3>
          <p class="card-sub">新局发牌时按优先级匹配第一条生效规则（数字越小优先级越高），支持抽屉式向导创建与编辑</p>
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

          <div class="seg-tabs" role="group" aria-label="适用模式筛选">
            <button type="button" class="seg-tab" :class="{ on: filter.mode === 'ALL' }" @click="filter.mode = 'ALL'">
              全部模式
            </button>
            <button type="button" class="seg-tab" :class="{ on: filter.mode === 'CLASSIC' }" @click="filter.mode = 'CLASSIC'">
              经典模式
            </button>
            <button type="button" class="seg-tab" :class="{ on: filter.mode === 'NO_SHUFFLE' }" @click="filter.mode = 'NO_SHUFFLE'">
              不洗牌模式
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
              <th>适用模式</th>
              <th>目标人群</th>
              <th>胜率目标 / 换牌上限</th>
              <th>今日命中 / 日配额</th>
              <th>近 7 天命中 / 命中实测胜率</th>
              <th class="num" title="数字越小优先级越高">优先级</th>
              <th>状态</th>
              <th>操作</th>
            </tr>
          </thead>
          <tbody>
            <template v-for="p in filteredPolicies" :key="p.id">
              <tr>
                <td>
                  <strong class="cell-main">{{ p.name }}</strong>
                  <span class="cell-sub mono">#{{ p.id }} · {{ p.gameCode }}</span>
                </td>
                <td>
                  <StatusBadge :tone="p.gameMode === 'NO_SHUFFLE' ? 'gold' : p.gameMode === 'CLASSIC' ? 'info' : 'muted'">
                    {{ policyModeLabel(p.gameMode) }}
                  </StatusBadge>
                </td>
                <td>{{ formatPolicyTarget(p, dashboard.policyPlayerCache) }}</td>
                <td>
                  <span class="cell-main">{{ toPct(p.targetWinrateMin) }}% ~ {{ toPct(p.targetWinrateMax) }}%</span>
                  <span class="cell-sub">单局最多换 {{ p.maxSwaps }} 张</span>
                </td>
                <td>
                  <span class="cell-main">
                    {{ auth.can('stats:read') && statsLoaded ? formatNumber(statOf(p.id)?.todayHits ?? 0) : '—' }}
                    / {{ formatNumber(p.dailyQuota) }}
                  </span>
                  <span class="cell-sub">{{ formatFreqText(p.cooldownWindow, p.cooldownMax) }}</span>
                </td>
                <td>
                  <template v-if="auth.can('stats:read') && statsLoaded">
                    <span class="cell-main">近 7 天 {{ formatNumber(statOf(p.id)?.sevenDayHits ?? 0) }} 次</span>
                    <span class="cell-sub">
                      <template v-if="statOf(p.id)?.actualWinrate !== null && statOf(p.id)?.actualWinrate !== undefined">
                        实测 {{ percent(statOf(p.id)!.actualWinrate!) }}（{{ formatNumber(statOf(p.id)!.settledHits) }} 局）
                      </template>
                      <template v-else>暂无结算样本</template>
                    </span>
                  </template>
                  <template v-else>
                    <span class="cell-main">—</span>
                    <span class="cell-sub">暂无统计权限</span>
                  </template>
                </td>
                <td class="num">
                  <strong class="cell-main">{{ p.priority }}</strong>
                  <span class="cell-sub">数字越小优先级越高</span>
                </td>
                <td>
                  <StatusBadge :tone="p.active ? 'win' : 'muted'" dot>
                    {{ p.active ? '启用中' : '已停用' }}
                  </StatusBadge>
                </td>
                <td>
                  <div class="row-actions">
                    <button type="button" class="btn mini ghost" @click="toggleExpand(p.id)">
                      {{ expandedId === p.id ? '收起' : '详情' }}
                    </button>
                    <template v-if="auth.can('policy:write')">
                      <button type="button" class="btn mini" @click="openEdit(p)">编辑</button>
                      <button
                        type="button"
                        class="btn mini"
                        :class="p.active ? 'danger' : 'win'"
                        @click="toggleStatus(p)"
                      >
                        {{ p.active ? '停用' : '启用' }}
                      </button>
                    </template>
                  </div>
                </td>
              </tr>
              <tr v-if="expandedId === p.id" class="expand-row">
                <td colspan="9">
                  <div class="policy-detail-grid">
                    <div>
                      <span class="detail-k">适用模式</span>
                      <strong>{{ policyModeLabel(p.gameMode) }}</strong>
                    </div>
                    <div>
                      <span class="detail-k">今日命中 / 日配额</span>
                      <strong>
                        {{ auth.can('stats:read') && statsLoaded ? formatNumber(statOf(p.id)?.todayHits ?? 0) : '—' }}
                        / {{ formatNumber(p.dailyQuota) }}（北京时间 00:00 重置）
                      </strong>
                    </div>
                    <div>
                      <span class="detail-k">近 7 天命中</span>
                      <strong>
                        {{ auth.can('stats:read') && statsLoaded ? `${formatNumber(statOf(p.id)?.sevenDayHits ?? 0)} 次` : '—' }}
                      </strong>
                    </div>
                    <div>
                      <span class="detail-k">命中实测胜率与样本数</span>
                      <strong>
                        <template v-if="auth.can('stats:read') && statsLoaded">
                          <template v-if="statOf(p.id)?.actualWinrate !== null && statOf(p.id)?.actualWinrate !== undefined">
                            {{ percent(statOf(p.id)!.actualWinrate!) }}（胜 {{ formatNumber(statOf(p.id)!.targetWins) }} / 结算 {{ formatNumber(statOf(p.id)!.settledHits) }} 局）
                          </template>
                          <template v-else>暂无结算样本</template>
                        </template>
                        <template v-else>—</template>
                      </strong>
                    </div>
                    <div>
                      <span class="detail-k">目标胜率区间</span>
                      <strong>{{ toPct(p.targetWinrateMin) }}% ~ {{ toPct(p.targetWinrateMax) }}%（单局最多换 {{ p.maxSwaps }} 张）</strong>
                    </div>
                    <div>
                      <span class="detail-k">冷却频控</span>
                      <strong>{{ formatFreqText(p.cooldownWindow, p.cooldownMax) }} · 触发概率 {{ toPct(p.hitRate ?? 1) }}%</strong>
                    </div>
                    <div class="detail-wide">
                      <span class="detail-k">优先级说明</span>
                      <strong>优先级 {{ p.priority }}（数字越小优先级越高，同优先级按策略 ID 升序匹配）</strong>
                    </div>
                  </div>
                </td>
              </tr>
            </template>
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

.expand-row td {
  background: var(--bg-inset) !important;
  padding: 12px 14px;
}

.policy-detail-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(220px, 1fr));
  gap: 10px 16px;
}

.policy-detail-grid > div {
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.policy-detail-grid .detail-wide {
  grid-column: 1 / -1;
}

.detail-k {
  font-size: 11px;
  color: var(--text-muted);
}

.policy-detail-grid strong {
  font-size: 12px;
  font-weight: 600;
  color: var(--text-primary);
}
</style>
