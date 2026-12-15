<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { WzIcon } from '@wz/ui'
import { api, type AuditPage, type AuditRecord } from '../api'
import StatusBadge from '../components/ui/StatusBadge.vue'
import { useAuthStore } from '../stores/auth'
import { useDashboardStore } from '../stores/dashboard'
import { useUiStore } from '../stores/ui'
import { auditActionLabel, formatTime } from '../utils/format'

const auth = useAuthStore()
const dashboard = useDashboardStore()
const ui = useUiStore()

const state = reactive({
  items: [] as AuditRecord[],
  total: 0,
  actions: [] as string[],
  action: '',
  keyword: '',
  offset: 0,
  limit: 18
})

const loading = ref(false)
const expandedId = ref<string | null>(null)

const visibleItems = computed(() => {
  const kw = state.keyword.trim().toLowerCase()
  if (!kw) return state.items
  return state.items.filter(
    (item) =>
      item.actor.toLowerCase().includes(kw) ||
      item.action.toLowerCase().includes(kw) ||
      auditActionLabel(item.action).toLowerCase().includes(kw) ||
      (item.detail ?? '').toLowerCase().includes(kw) ||
      String(item.user_id ?? '').includes(kw) ||
      String(item.hand_id ?? '').includes(kw) ||
      String(item.policy_id ?? '').includes(kw)
  )
})

async function loadAudit(offset = 0) {
  loading.value = true
  try {
    const query = new URLSearchParams({ limit: String(state.limit), offset: String(offset) })
    if (state.action) query.set('action', state.action)
    const page = await api<AuditPage>(`/api/admin/audits?${query.toString()}`)
    state.items = page.items
    state.total = page.total
    state.actions = page.actions
    state.offset = offset
  } catch (e) {
    ui.notify(e instanceof Error ? e.message : String(e), 'error')
  } finally {
    loading.value = false
  }
}

function actionTone(action: string): 'win' | 'warn' | 'danger' | 'info' | 'gold' | 'muted' {
  if (action.includes('DELETE') || action.includes('BANNED') || action.includes('DISSOLVE') || action.includes('REJECT')) {
    return 'danger'
  }
  if (action === 'KILL_SWITCH' || action.includes('PAUSED')) return 'warn'
  if (action.includes('APPROVE') || action.includes('ACTIVE') || action.includes('CREATE')) return 'win'
  if (action.includes('RULE') || action.includes('CONFIG') || action.includes('COIN')) return 'gold'
  return 'muted'
}

function formatDetail(raw: string | null): string {
  if (!raw) return '—'
  try {
    const parsed = JSON.parse(raw)
    return JSON.stringify(parsed, null, 2)
  } catch {
    return raw
  }
}

onMounted(() => loadAudit(0))

defineExpose({ reload: () => loadAudit(state.offset) })
</script>

<template>
  <section class="card">
    <header class="card-head">
      <div>
        <h3>操作审计流水</h3>
        <p class="card-sub">共 {{ state.total }} 条留痕记录 · 点击关联用户/局号/策略可直接跳转查验</p>
      </div>
      <div class="filters">
        <select v-model="state.action" class="select" @change="loadAudit(0)">
          <option value="">全部动作类型</option>
          <option v-for="act in state.actions" :key="act" :value="act">{{ auditActionLabel(act) }}</option>
        </select>
        <input v-model="state.keyword" class="input" placeholder="快筛当前页操作人 / 明细" />
        <button type="button" class="btn mini" :disabled="loading" @click="loadAudit(state.offset)">
          <WzIcon name="refresh" :size="13" />
        </button>
      </div>
    </header>

    <div v-if="visibleItems.length" class="table-wrap">
      <table class="tabular">
        <thead>
          <tr>
            <th>动作类型</th>
            <th>操作人</th>
            <th>关联对象</th>
            <th>操作明细</th>
            <th class="num">记录时间</th>
          </tr>
        </thead>
        <tbody>
          <template v-for="item in visibleItems" :key="item.id">
            <tr>
              <td>
                <StatusBadge :tone="actionTone(item.action)" :title="item.action">
                  {{ auditActionLabel(item.action) }}
                </StatusBadge>
              </td>
              <td><strong>{{ item.actor }}</strong></td>
              <td class="mono">
                <button
                  v-if="item.hand_id && auth.can('hand:replay')"
                  type="button"
                  class="link-chip"
                  @click="dashboard.openReplay(item.hand_id)"
                >
                  局 #{{ item.hand_id }} ↗
                </button>
                <button
                  v-else-if="item.user_id && auth.can('user:read')"
                  type="button"
                  class="link-chip"
                  @click="dashboard.openUserById(item.user_id)"
                >
                  用户 #{{ item.user_id }} ↗
                </button>
                <button
                  v-else-if="item.policy_id && auth.canTab('policy')"
                  type="button"
                  class="link-chip"
                  @click="auth.setTab('policy')"
                >
                  策略 #{{ item.policy_id }} ↗
                </button>
                <span v-else class="txt-muted">
                  {{ item.policy_id ? `策略 #${item.policy_id}` : item.hand_id ? `局 #${item.hand_id}` : item.user_id ? `用户 #${item.user_id}` : '—' }}
                </span>
              </td>
              <td class="detail-cell">
                <div class="detail-inline">
                  <span class="detail-preview">{{ item.detail || '—' }}</span>
                  <button
                    v-if="item.detail && item.detail.length > 42"
                    type="button"
                    class="btn mini ghost"
                    @click="expandedId = expandedId === item.id ? null : item.id"
                  >
                    {{ expandedId === item.id ? '收起' : '展开' }}
                  </button>
                </div>
              </td>
              <td class="num">{{ formatTime(item.created_at) }}</td>
            </tr>
            <tr v-if="expandedId === item.id" class="expand-row">
              <td colspan="5">
                <pre class="detail-pre mono">{{ formatDetail(item.detail) }}</pre>
              </td>
            </tr>
          </template>
        </tbody>
      </table>
    </div>
    <p v-else class="empty">{{ loading ? '正在加载审计流水…' : '暂无匹配的审计流水' }}</p>

    <div v-if="state.total > 0" class="pager tabular">
      <span>显示第 {{ state.offset + 1 }}–{{ Math.min(state.total, state.offset + state.limit) }} 条，共 {{ state.total }} 条</span>
      <div class="pager-actions">
        <button type="button" class="btn mini" :disabled="state.offset <= 0" @click="loadAudit(Math.max(0, state.offset - state.limit))">
          上一页
        </button>
        <button type="button" class="btn mini" :disabled="state.offset + state.limit >= state.total" @click="loadAudit(state.offset + state.limit)">
          下一页
        </button>
      </div>
    </div>
  </section>
</template>

<style scoped>
.filters {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.link-chip {
  padding: 2px 8px;
  border-radius: 6px;
  border: 1px solid var(--border-gold);
  background: var(--accent-gold-soft);
  color: var(--accent-gold-hi);
  font-size: 11.5px;
  font-weight: 600;
  cursor: pointer;
}

.link-chip:hover {
  filter: brightness(1.1);
}

.detail-cell {
  max-width: 380px;
}

.detail-inline {
  display: flex;
  align-items: center;
  gap: 8px;
}

.detail-preview {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--text-secondary);
}

.expand-row td {
  background: var(--bg-inset) !important;
  padding: 10px 14px;
}

.detail-pre {
  margin: 0;
  white-space: pre-wrap;
  word-break: break-all;
  font-size: 11.5px;
  color: var(--accent-win);
  line-height: 1.55;
}
</style>
