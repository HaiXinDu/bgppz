<script setup lang="ts">
import { computed, nextTick, onMounted, reactive, ref } from 'vue'
import { api, type RechargeApplicationPage, type RechargeApplicationRow } from '../api'
import { can } from '../composables/useAdminSession'
import { notify } from '../composables/useToast'
import { formatNumber, formatTime } from '../utils/format'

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
const reviewCardRef = ref<HTMLElement | null>(null)

const summary = computed(() => page.value.summary)

function money(fen: number): string {
  return (fen / 100).toFixed(2)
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

function statusTone(status: string): string {
  switch (status) {
    case 'PENDING': return 'warn'
    case 'APPROVED': return ''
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
  } catch (e) {
    notify(e instanceof Error ? e.message : String(e), 'error')
  } finally {
    loading.value = false
  }
}

function startReview(app: RechargeApplicationRow, action: 'approve' | 'reject'): void {
  reviewing.value = { app, action }
  reviewNote.value = ''
  void nextTick(() => {
    reviewCardRef.value?.scrollIntoView({ behavior: 'smooth', block: 'start' })
  })
}

function cancelReview(): void {
  if (busy.value) return
  reviewing.value = null
}

async function submitReview(): Promise<void> {
  if (!reviewing.value || busy.value) return
  const { app, action } = reviewing.value
  if (action === 'reject' && !reviewNote.value.trim()) {
    notify('请填写拒绝原因', 'error')
    return
  }
  busy.value = true
  try {
    if (action === 'approve') {
      await api(`/api/admin/recharge/applications/${encodeURIComponent(app.id)}/approve`, {
        method: 'POST',
        body: JSON.stringify({ remark: reviewNote.value.trim() || undefined })
      })
      notify(`已通过 ${app.applyNo}，发放 ${app.coin} 蛙币`)
    } else {
      await api(`/api/admin/recharge/applications/${encodeURIComponent(app.id)}/reject`, {
        method: 'POST',
        body: JSON.stringify({ reason: reviewNote.value.trim() })
      })
      notify(`已拒绝 ${app.applyNo}`)
    }
    reviewing.value = null
    await load(offset.value)
  } catch (e) {
    notify(e instanceof Error ? e.message : String(e), 'error')
  } finally {
    busy.value = false
  }
}

onMounted(() => load(0))
</script>

<template>
  <div class="tab-stack">
    <div class="kpis">
      <article class="kpi"><span>待审核申请</span><strong>{{ formatNumber(summary.pending) }}</strong></article>
      <article class="kpi win"><span>今日通过</span><strong>{{ formatNumber(summary.approvedToday) }}</strong></article>
      <article class="kpi loss"><span>今日拒绝</span><strong>{{ formatNumber(summary.rejectedToday) }}</strong></article>
      <article class="kpi"><span>今日发放蛙币</span><strong>{{ formatNumber(summary.coinToday) }}</strong></article>
    </div>

    <section v-if="reviewing" ref="reviewCardRef" class="card review-card">
      <header class="card-head">
        <h3>
          {{ reviewing.action === 'approve' ? '通过申请' : '拒绝申请' }} ·
          {{ reviewing.app.applyNo }}
        </h3>
        <button type="button" class="btn ghost mini" :disabled="busy" @click="cancelReview">取消</button>
      </header>

      <div class="review-grid">
        <div>
          <span>玩家</span>
          <strong>{{ reviewing.app.nickname || reviewing.app.username || '未知用户' }}</strong>
          <small class="tip">#{{ reviewing.app.userId }}</small>
        </div>
        <div>
          <span>档位</span>
          <strong>{{ reviewing.app.packageName }}</strong>
          <small class="tip">{{ reviewing.app.packageCode }}</small>
        </div>
        <div>
          <span>金额 / 到账</span>
          <strong class="tabular">¥{{ money(reviewing.app.amountFen) }} → {{ reviewing.app.coin }} 蛙币</strong>
        </div>
        <div>
          <span>协议版本</span>
          <strong>{{ reviewing.app.agreementVersion }}</strong>
          <small class="tip">{{ formatTime(reviewing.app.agreedAt) }} 同意</small>
        </div>
        <div>
          <span>提交时间</span>
          <strong>{{ formatTime(reviewing.app.createdAt) }}</strong>
        </div>
        <div>
          <span>当前状态</span>
          <strong>{{ statusLabel(reviewing.app.status) }}</strong>
        </div>
      </div>

      <p v-if="reviewing.app.remark" class="review-remark">
        玩家备注：{{ reviewing.app.remark }}
      </p>

      <label class="review-note">
        <span>{{ reviewing.action === 'approve' ? '审核备注（可选）' : '拒绝原因（必填）' }}</span>
        <textarea
          v-model="reviewNote"
          rows="3"
          maxlength="255"
          :placeholder="reviewing.action === 'approve' ? '可填写支付核对情况' : '请说明拒绝原因，玩家可在充值页看到'"
        ></textarea>
      </label>

      <div class="review-actions">
        <button
          type="button"
          class="btn"
          :class="reviewing.action === 'approve' ? 'primary' : 'danger'"
          :disabled="busy"
          @click="submitReview"
        >
          {{ busy ? '处理中…' : reviewing.action === 'approve' ? '确认通过并发放蛙币' : '确认拒绝' }}
        </button>
        <button type="button" class="btn ghost" :disabled="busy" @click="cancelReview">取消</button>
      </div>
    </section>

    <section class="card">
      <header class="card-head">
        <h3>充值申请</h3>
        <div class="filters">
          <select v-model="query.status" @change="load(0)">
            <option value="PENDING">待审核</option>
            <option value="APPROVED">已通过</option>
            <option value="REJECTED">已拒绝</option>
            <option value="">全部状态</option>
          </select>
          <input
            v-model="query.keyword"
            placeholder="搜索申请单号 / 用户名 / 昵称"
            @keyup.enter="load(0)"
          />
          <button type="button" class="btn primary" @click="load(0)">查询</button>
          <button type="button" class="btn ghost" :disabled="loading" @click="load(offset)">
            {{ loading ? '加载中…' : '刷新' }}
          </button>
        </div>
      </header>

      <div v-if="page.items.length" class="table-wrap">
        <table class="tabular">
          <thead>
            <tr>
              <th>申请单号</th>
              <th>玩家</th>
              <th>档位</th>
              <th>金额</th>
              <th>蛙币</th>
              <th>协议</th>
              <th>提交时间</th>
              <th>状态</th>
              <th>操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="app in page.items" :key="app.id">
              <td>
                <strong class="mono">{{ app.applyNo }}</strong>
                <small v-if="app.reviewRemark" class="tip">{{ app.reviewRemark }}</small>
              </td>
              <td>
                <strong>{{ app.nickname || app.username || '未知用户' }}</strong>
                <small class="tip">
                  {{ app.username ? '@' + app.username + ' · ' : '' }}#{{ app.userId }}
                </small>
              </td>
              <td>
                {{ app.packageName }}
                <small class="tip">{{ app.packageCode }}</small>
              </td>
              <td class="tabular">¥{{ money(app.amountFen) }}</td>
              <td class="tabular">{{ formatNumber(app.coin) }}</td>
              <td>{{ app.agreementVersion }}</td>
              <td>{{ formatTime(app.createdAt) }}</td>
              <td>
                <span class="tag" :class="statusTone(app.status)">{{ statusLabel(app.status) }}</span>
              </td>
              <td>
                <template v-if="app.status === 'PENDING' && can('recharge:manage')">
                  <button type="button" class="btn mini primary" @click="startReview(app, 'approve')">
                    通过
                  </button>
                  <button type="button" class="btn mini danger" @click="startReview(app, 'reject')">
                    拒绝
                  </button>
                </template>
                <span v-else class="tip">{{ app.reviewer ? '审核人 ' + app.reviewer : '—' }}</span>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <p v-else class="empty">{{ loading ? '正在加载充值申请…' : '没有匹配的充值申请' }}</p>

      <div v-if="page.total > 0" class="pager tabular">
        <button
          type="button"
          class="btn mini"
          :disabled="offset <= 0"
          @click="load(Math.max(0, offset - PAGE_SIZE))"
        >
          上一页
        </button>
        <span>{{ page.total ? offset + 1 : 0 }}–{{ Math.min(page.total, offset + PAGE_SIZE) }} / {{ page.total }}</span>
        <button
          type="button"
          class="btn mini"
          :disabled="offset + PAGE_SIZE >= page.total"
          @click="load(offset + PAGE_SIZE)"
        >
          下一页
        </button>
      </div>
    </section>
  </div>
</template>

<style scoped>
.tab-stack {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.review-card {
  border-color: var(--border-gold);
}

.review-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 12px;
}

.review-grid > div {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 10px 12px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-subtle);
  background: var(--bg-inset);
}

.review-grid span {
  color: var(--text-muted);
  font-size: 11px;
}

.review-grid strong {
  font-size: 13px;
}

.review-remark {
  margin: 12px 0 0;
  color: var(--text-secondary);
  font-size: 12px;
}

.review-note {
  display: flex;
  flex-direction: column;
  gap: 6px;
  margin-top: 14px;
  color: var(--text-secondary);
  font-size: 12px;
}

.review-note textarea {
  padding: 10px 12px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-default);
  background: var(--bg-inset);
  color: var(--text-primary);
  font: inherit;
  resize: vertical;
}

.review-actions {
  display: flex;
  gap: 10px;
  margin-top: 14px;
}

.btn.danger {
  border-color: var(--border-loss);
  background: var(--accent-loss-soft);
  color: #ff9fa4;
}

@media (max-width: 960px) {
  .review-grid {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>
