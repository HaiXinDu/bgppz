<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { WzDrawer, WzIcon } from '@wz/ui'
import { api, type RechargeApplicationPage, type RechargeApplicationRow } from '../api'
import CopyChip from '../components/ui/CopyChip.vue'
import KpiStrip, { type KpiItem } from '../components/ui/KpiStrip.vue'
import StatusBadge from '../components/ui/StatusBadge.vue'
import { useAuthStore } from '../stores/auth'
import { useDashboardStore } from '../stores/dashboard'
import { useUiStore } from '../stores/ui'
import { formatNumber, formatTime } from '../utils/format'

const auth = useAuthStore()
const dashboard = useDashboardStore()
const ui = useUiStore()

const PAGE_SIZE = 15

const page = ref<RechargeApplicationPage>({
  items: [],
  total: 0,
  summary: { pending: 0, approvedToday: 0, rejectedToday: 0, coinToday: 0, total: 0 }
})
const query = reactive({ status: 'PENDING', keyword: '' })
const offset = ref(0)
const loading = ref(false)
const busy = ref(false)
const reviewing = ref<{ app: RechargeApplicationRow; action: 'approve' | 'reject' } | null>(null)
const reviewNote = ref('')

const rejectPresets = [
  '未查询到对应转账记录',
  '实付金额与申请档位不符',
  '付款凭证信息不完整，请补充后重新提交',
  '重复提交的充值申请'
]

const summary = computed(() => page.value.summary)

const kpis = computed<KpiItem[]>(() => [
  {
    label: '待审核申请',
    value: formatNumber(summary.value.pending),
    tone: summary.value.pending > 0 ? 'warn' : 'win',
    sub: '审核通过后立即到账蛙币'
  },
  { label: '今日通过', value: formatNumber(summary.value.approvedToday), tone: 'win', sub: '已完成人工核对放款' },
  { label: '今日拒绝', value: formatNumber(summary.value.rejectedToday), tone: 'loss', sub: '已退回并通知玩家' },
  { label: '今日发放蛙币', value: formatNumber(summary.value.coinToday), tone: 'gold', sub: `累计申请 ${formatNumber(summary.value.total)} 笔` }
])

function money(fen: number): string {
  return (fen / 100).toFixed(2)
}

function statusText(status: string): string {
  switch (status) {
    case 'PENDING': return '待审核'
    case 'APPROVED': return '已通过'
    case 'REJECTED': return '已拒绝'
    case 'CANCELLED': return '已取消'
    default: return status
  }
}

function statusTone(status: string): 'warn' | 'win' | 'danger' | 'muted' {
  switch (status) {
    case 'PENDING': return 'warn'
    case 'APPROVED': return 'win'
    case 'REJECTED': return 'danger'
    default: return 'muted'
  }
}

async function load(nextOffset = 0): Promise<void> {
  loading.value = true
  try {
    const params = new URLSearchParams({ limit: String(PAGE_SIZE), offset: String(nextOffset) })
    if (query.status) params.set('status', query.status)
    if (query.keyword.trim()) params.set('keyword', query.keyword.trim())
    page.value = await api<RechargeApplicationPage>(
      `/api/admin/recharge/applications?${params.toString()}`
    )
    offset.value = nextOffset
    dashboard.badges.pendingRecharge = page.value.summary.pending
  } catch (e) {
    ui.notify(e instanceof Error ? e.message : String(e), 'error')
  } finally {
    loading.value = false
  }
}

function switchStatus(status: string) {
  query.status = status
  void load(0)
}

function startReview(app: RechargeApplicationRow, action: 'approve' | 'reject') {
  reviewing.value = { app, action }
  reviewNote.value = ''
}

function cancelReview() {
  if (busy.value) return
  reviewing.value = null
}

async function submitReview() {
  if (!reviewing.value || busy.value) return
  const { app, action } = reviewing.value
  if (action === 'reject' && !reviewNote.value.trim()) {
    ui.notify('请填写拒绝原因', 'error')
    return
  }
  busy.value = true
  try {
    if (action === 'approve') {
      await api(`/api/admin/recharge/applications/${encodeURIComponent(app.id)}/approve`, {
        method: 'POST',
        body: JSON.stringify({ remark: reviewNote.value.trim() || undefined })
      })
      ui.notify(`已通过 ${app.applyNo}，发放 ${formatNumber(app.coin)} 蛙币`)
    } else {
      await api(`/api/admin/recharge/applications/${encodeURIComponent(app.id)}/reject`, {
        method: 'POST',
        body: JSON.stringify({ reason: reviewNote.value.trim() })
      })
      ui.notify(`已拒绝 ${app.applyNo}`)
    }
    reviewing.value = null
    await load(offset.value)
  } catch (e) {
    ui.notify(e instanceof Error ? e.message : String(e), 'error')
  } finally {
    busy.value = false
  }
}

onMounted(() => load(0))

defineExpose({ reload: () => load(offset.value) })
</script>

<template>
  <div class="view-stack">
    <KpiStrip :items="kpis" :loading="loading && !page.items.length && !summary.total" :skeleton-count="4" :columns="4" />

    <section class="card">
      <header class="card-head">
        <div class="seg-tabs" role="tablist">
          <button type="button" class="seg-tab" :class="{ on: query.status === 'PENDING' }" @click="switchStatus('PENDING')">
            待审核 <span class="seg-count">{{ summary.pending }}</span>
          </button>
          <button type="button" class="seg-tab" :class="{ on: query.status === 'APPROVED' }" @click="switchStatus('APPROVED')">
            已通过
          </button>
          <button type="button" class="seg-tab" :class="{ on: query.status === 'REJECTED' }" @click="switchStatus('REJECTED')">
            已拒绝
          </button>
          <button type="button" class="seg-tab" :class="{ on: query.status === '' }" @click="switchStatus('')">
            全部状态
          </button>
        </div>

        <div class="toolbar">
          <input
            v-model="query.keyword"
            class="input"
            placeholder="搜索申请单号 / 用户名 / 昵称"
            @keyup.enter="load(0)"
          />
          <button type="button" class="btn primary" @click="load(0)">查询</button>
          <button type="button" class="btn mini" :disabled="loading" @click="load(offset)">
            <WzIcon name="refresh" :size="13" />
          </button>
        </div>
      </header>

      <div v-if="page.items.length" class="table-wrap">
        <table class="tabular">
          <thead>
            <tr>
              <th>申请单号</th>
              <th>玩家</th>
              <th>套餐档位</th>
              <th class="num">金额 / 蛙币</th>
              <th>协议版本</th>
              <th>提交时间</th>
              <th>状态</th>
              <th>操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="app in page.items" :key="app.id">
              <td>
                <CopyChip :value="app.applyNo" label="申请单号" />
                <span v-if="app.reviewRemark" class="cell-sub">{{ app.reviewRemark }}</span>
              </td>
              <td>
                <button
                  v-if="auth.can('user:read')"
                  type="button"
                  class="user-link"
                  @click="dashboard.openUserById(app.userId)"
                >
                  <strong>{{ app.nickname || app.username || '未知用户' }}</strong>
                  <span class="cell-sub">{{ app.username ? '@' + app.username + ' · ' : '' }}#{{ app.userId }}</span>
                </button>
                <template v-else>
                  <strong class="cell-main">{{ app.nickname || app.username || '未知用户' }}</strong>
                  <span class="cell-sub">#{{ app.userId }}</span>
                </template>
              </td>
              <td>
                <span class="cell-main">{{ app.packageName }}</span>
                <span class="cell-sub mono">{{ app.packageCode }}</span>
              </td>
              <td class="num">
                <span class="cell-main">¥{{ money(app.amountFen) }}</span>
                <span class="cell-sub txt-gold">+{{ formatNumber(app.coin) }} 蛙币</span>
              </td>
              <td class="mono">{{ app.agreementVersion }}</td>
              <td>{{ formatTime(app.createdAt) }}</td>
              <td>
                <StatusBadge :tone="statusTone(app.status)" dot>
                  {{ statusText(app.status) }}
                </StatusBadge>
              </td>
              <td>
                <div v-if="app.status === 'PENDING' && auth.can('recharge:manage')" class="row-actions">
                  <button type="button" class="btn mini primary" @click="startReview(app, 'approve')">通过</button>
                  <button type="button" class="btn mini danger" @click="startReview(app, 'reject')">拒绝</button>
                </div>
                <span v-else class="tip">{{ app.reviewer ? `审核人 ${app.reviewer}` : '—' }}</span>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <p v-else class="empty">{{ loading ? '正在加载充值申请…' : '当前筛选下暂无充值申请' }}</p>

      <div v-if="page.total > 0" class="pager tabular">
        <span>显示第 {{ offset + 1 }}–{{ Math.min(page.total, offset + PAGE_SIZE) }} 条，共 {{ page.total }} 条</span>
        <div class="pager-actions">
          <button type="button" class="btn mini" :disabled="offset <= 0" @click="load(Math.max(0, offset - PAGE_SIZE))">
            上一页
          </button>
          <button type="button" class="btn mini" :disabled="offset + PAGE_SIZE >= page.total" @click="load(offset + PAGE_SIZE)">
            下一页
          </button>
        </div>
      </div>
    </section>

    <!-- Review Drawer -->
    <WzDrawer
      :open="!!reviewing"
      :title="reviewing?.action === 'approve' ? '审核通过并发放蛙币' : '拒绝充值申请'"
      :subtitle="reviewing ? `申请单号 ${reviewing.app.applyNo}` : ''"
      width="500px"
      @close="cancelReview"
    >
      <div v-if="reviewing" class="review-drawer">
        <div class="amount-hero tabular">
          <div>
            <span>实付金额</span>
            <strong>¥{{ money(reviewing.app.amountFen) }}</strong>
          </div>
          <WzIcon name="arrow-right" :size="18" class="hero-arrow" />
          <div>
            <span>到账蛙币</span>
            <strong class="txt-gold">{{ formatNumber(reviewing.app.coin) }}</strong>
          </div>
        </div>

        <div class="review-meta">
          <div><span>申请玩家</span><strong>{{ reviewing.app.nickname || reviewing.app.username }} (#{{ reviewing.app.userId }})</strong></div>
          <div><span>套餐档位</span><strong>{{ reviewing.app.packageName }} ({{ reviewing.app.packageCode }})</strong></div>
          <div><span>提交时间</span><strong>{{ formatTime(reviewing.app.createdAt) }}</strong></div>
          <div><span>协议版本</span><strong>{{ reviewing.app.agreementVersion }} · {{ formatTime(reviewing.app.agreedAt) }}</strong></div>
        </div>

        <div v-if="reviewing.app.remark" class="player-note">
          <span>玩家附言</span>
          <p>{{ reviewing.app.remark }}</p>
        </div>

        <div v-if="reviewing.action === 'reject'" class="preset-box">
          <span class="tip">快捷拒绝理由</span>
          <div class="preset-row">
            <button
              v-for="text in rejectPresets"
              :key="text"
              type="button"
              class="preset-chip"
              @click="reviewNote = text"
            >
              {{ text }}
            </button>
          </div>
        </div>

        <label class="note-field">
          <span>{{ reviewing.action === 'approve' ? '审核备注（可选）' : '拒绝原因（必填，玩家可见）' }}</span>
          <textarea
            v-model="reviewNote"
            class="textarea"
            rows="4"
            maxlength="255"
            :placeholder="reviewing.action === 'approve' ? '可填写支付核对流水号或备注' : '请清晰说明拒绝原因'"
          ></textarea>
        </label>

        <div class="drawer-actions">
          <button type="button" class="btn ghost" :disabled="busy" @click="cancelReview">取消</button>
          <button
            type="button"
            class="btn"
            :class="reviewing.action === 'approve' ? 'primary' : 'danger'"
            :disabled="busy"
            @click="submitReview"
          >
            {{ busy ? '处理中…' : reviewing.action === 'approve' ? '确认通过并立即放款' : '确认拒绝申请' }}
          </button>
        </div>
      </div>
    </WzDrawer>
  </div>
</template>

<style scoped>
.toolbar {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.user-link {
  padding: 0;
  border: 0;
  background: transparent;
  text-align: left;
  cursor: pointer;
}

.user-link strong {
  display: block;
  color: var(--text-primary);
}

.user-link:hover strong {
  color: var(--accent-gold-hi);
}

.review-drawer {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.amount-hero {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 16px 18px;
  border-radius: var(--radius-md);
  border: 1px solid var(--border-gold);
  background: linear-gradient(135deg, rgba(226, 181, 102, 0.12), rgba(226, 181, 102, 0.03));
}

.amount-hero span {
  display: block;
  font-size: 11px;
  color: var(--text-muted);
}

.amount-hero strong {
  display: block;
  margin-top: 4px;
  font-size: 22px;
  font-weight: 800;
}

.hero-arrow {
  color: var(--accent-gold);
}

.review-meta {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px;
}

.review-meta > div {
  padding: 10px 12px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-subtle);
  background: var(--bg-inset);
}

.review-meta span {
  display: block;
  font-size: 11px;
  color: var(--text-muted);
}

.review-meta strong {
  display: block;
  margin-top: 3px;
  font-size: 12.5px;
  word-break: break-all;
}

.player-note {
  padding: 11px 13px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-info);
  background: var(--accent-info-soft);
}

.player-note span {
  display: block;
  font-size: 11px;
  color: var(--accent-info);
  font-weight: 700;
}

.player-note p {
  margin: 4px 0 0;
  font-size: 12.5px;
  color: var(--text-primary);
}

.preset-box {
  display: flex;
  flex-direction: column;
  gap: 7px;
}

.preset-row {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.preset-chip {
  padding: 5px 10px;
  border-radius: 999px;
  border: 1px solid var(--border-default);
  background: var(--bg-inset);
  color: var(--text-secondary);
  font-size: 11.5px;
  cursor: pointer;
}

.preset-chip:hover {
  border-color: var(--border-gold);
  color: var(--accent-gold-hi);
}

.note-field {
  display: flex;
  flex-direction: column;
  gap: 6px;
  font-size: 12px;
  font-weight: 600;
  color: var(--text-secondary);
}

.drawer-actions {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
  padding-top: 12px;
  border-top: 1px solid var(--border-subtle);
}
</style>
