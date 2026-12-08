<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ApiError, http } from '../lib/http'

interface HandHistory {
  handId: number
  tableId: number
  baseScore: number
  multiplier: number
  landlordSeat: number
  seat: number
  won: boolean
  finalScore: number | null
  role: 'LANDLORD' | 'FARMER'
  startedAt: string | null
  endedAt: string | null
}

type Filter = 'ALL' | 'LANDLORD' | 'FARMER'

const rows = ref<HandHistory[]>([])
const loading = ref(true)
const error = ref('')
const filter = ref<Filter>('ALL')

const filtered = computed(() => {
  if (filter.value === 'ALL') return rows.value
  return rows.value.filter((row) => row.role === filter.value)
})

const total = computed(() => rows.value.length)
const wins = computed(() => rows.value.filter((row) => row.won).length)
const winRate = computed(() => (total.value ? Math.round((wins.value / total.value) * 100) : 0))
const bestMultiplier = computed(() => rows.value.reduce((best, row) => Math.max(best, row.multiplier), 1))
const netScore = computed(() => rows.value.reduce((sum, row) => sum + (row.finalScore ?? 0), 0))

const filters: { key: Filter; label: string }[] = [
  { key: 'ALL', label: '全部' },
  { key: 'LANDLORD', label: '地主' },
  { key: 'FARMER', label: '农民' }
]

async function load() {
  loading.value = true
  error.value = ''
  try {
    rows.value = await http<HandHistory[]>('/api/hands/recent?limit=40')
  } catch (e) {
    error.value = e instanceof ApiError ? e.message : '战绩加载失败，请稍后重试'
  } finally {
    loading.value = false
  }
}

function roleLabel(row: HandHistory) {
  return row.role === 'LANDLORD' ? '地主' : '农民'
}

function formatDate(value: string | null) {
  if (!value) return '—'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) {
    return value.replace('T', ' ').slice(5, 16)
  }
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}`
}

onMounted(load)
</script>

<template>
  <section class="history">
    <header class="head">
      <div>
        <p class="eyebrow">RECENT HANDS</p>
        <h1>我的战绩</h1>
        <p class="lede">只统计已经结算的牌局，数据来自每局的落库记录。</p>
      </div>
      <router-link class="back" to="/">返回大厅</router-link>
    </header>

    <div class="stats">
      <article>
        <span>总局数</span>
        <b>{{ total }}</b>
      </article>
      <article>
        <span>胜率</span>
        <b>{{ winRate }}%</b>
        <small>{{ wins }} 胜</small>
      </article>
      <article>
        <span>最高倍数</span>
        <b>×{{ bestMultiplier }}</b>
      </article>
      <article>
        <span>累计增减</span>
        <b :class="{ minus: netScore < 0 }">{{ netScore > 0 ? '+' : '' }}{{ netScore }}</b>
      </article>
    </div>

    <div class="toolbar">
      <div class="tabs" role="tablist" aria-label="战绩筛选">
        <button
          v-for="item in filters"
          :key="item.key"
          type="button"
          role="tab"
          :aria-selected="filter === item.key"
          :class="{ active: filter === item.key }"
          @click="filter = item.key"
        >
          {{ item.label }}
        </button>
      </div>
      <button class="refresh" type="button" :disabled="loading" @click="load">刷新</button>
    </div>

    <p v-if="loading" class="state">正在读取战绩…</p>
    <p v-else-if="error" class="state error">{{ error }}</p>
    <p v-else-if="!filtered.length" class="state">
      {{ rows.length ? '这个筛选下还没有记录。' : '还没有已结算的牌局，先回大厅打一局。' }}
    </p>
    <ul v-else class="list">
      <li v-for="row in filtered" :key="row.handId">
        <span class="date">{{ formatDate(row.endedAt ?? row.startedAt) }}</span>
        <span class="role-tag" :class="{ landlord: row.role === 'LANDLORD' }">{{ roleLabel(row) }}</span>
        <span class="result" :class="{ win: row.won }">{{ row.won ? '胜' : '负' }}</span>
        <span class="meta">底分 {{ row.baseScore }} · 倍数 ×{{ row.multiplier }}</span>
        <span class="delta" :class="{ minus: (row.finalScore ?? 0) < 0 }">
          {{ (row.finalScore ?? 0) > 0 ? '+' : '' }}{{ row.finalScore ?? 0 }}
        </span>
      </li>
    </ul>
  </section>
</template>

<style scoped>
.history {
  max-width: 980px;
  margin: 0 auto;
  padding: 52px 0 24px;
}

.head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 20px;
  margin-bottom: 26px;
}

.eyebrow {
  margin: 0 0 10px;
  color: var(--gold);
  font-size: 10px;
  letter-spacing: 0.22em;
}

h1 {
  margin: 0;
  font-size: clamp(32px, 4.4vw, 44px);
  font-weight: 650;
  letter-spacing: -0.045em;
}

.lede {
  margin: 10px 0 0;
  color: var(--muted);
  font-size: 12.5px;
  line-height: 1.7;
}

.back {
  flex: none;
  padding: 8px 14px;
  border: 1px solid var(--line-strong);
  border-radius: 8px;
  color: #cfdad4;
  font-size: 11.5px;
  text-decoration: none;
}

.back:hover {
  border-color: var(--gold);
  color: var(--gold-hi);
}

.stats {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  border: 1px solid var(--line);
  border-radius: 12px;
  background: rgba(17, 26, 32, 0.82);
  overflow: hidden;
}

.stats article {
  min-width: 0;
  padding: 16px 18px;
  border-right: 1px solid var(--line);
}

.stats article:last-child {
  border-right: 0;
}

.stats span {
  display: block;
  color: var(--faint);
  font-size: 10px;
}

.stats b {
  display: inline-block;
  margin-top: 6px;
  color: #e8eee9;
  font-size: 23px;
  font-weight: 650;
  font-variant-numeric: tabular-nums;
  letter-spacing: -0.02em;
}

.stats b.minus {
  color: #f0857c;
}

.stats small {
  margin-left: 6px;
  color: var(--faint);
  font-size: 10px;
}

.toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin: 22px 0 10px;
}

.tabs {
  display: flex;
  gap: 4px;
}

.tabs button,
.refresh {
  padding: 6px 12px;
  border: 1px solid transparent;
  border-radius: 7px;
  background: transparent;
  color: var(--muted);
  font-size: 11px;
  cursor: pointer;
}

.tabs button:hover,
.refresh:hover:not(:disabled) {
  color: var(--text);
  background: rgba(205, 222, 214, 0.07);
}

.tabs button.active {
  border-color: rgba(232, 189, 112, 0.32);
  background: rgba(232, 189, 112, 0.1);
  color: var(--gold-hi);
}

.refresh:disabled {
  opacity: 0.5;
  cursor: wait;
}

.state {
  margin: 0;
  padding: 40px 16px;
  border: 1px dashed var(--line-strong);
  border-radius: 10px;
  color: var(--muted);
  text-align: center;
  font-size: 12px;
}

.state.error {
  color: #f0857c;
  border-color: rgba(240, 133, 124, 0.3);
}

.list {
  margin: 0;
  padding: 0;
  border: 1px solid var(--line);
  border-radius: 12px;
  background: rgba(17, 26, 32, 0.82);
  list-style: none;
  overflow: hidden;
}

.list li {
  display: grid;
  grid-template-columns: 86px 52px 34px minmax(0, 1fr) auto;
  align-items: center;
  gap: 10px;
  padding: 12px 16px;
  border-bottom: 1px solid rgba(205, 222, 214, 0.06);
  font-size: 12px;
}

.list li:last-child {
  border-bottom: 0;
}

.date {
  color: var(--faint);
  font-size: 11px;
  font-variant-numeric: tabular-nums;
}

.role-tag {
  justify-self: start;
  padding: 2px 7px;
  border: 1px solid rgba(130, 213, 170, 0.24);
  border-radius: 5px;
  color: #a9dcc2;
  font-size: 10px;
}

.role-tag.landlord {
  border-color: rgba(232, 189, 112, 0.4);
  color: var(--gold-hi);
  background: rgba(232, 189, 112, 0.08);
}

.result {
  justify-self: start;
  color: #f0857c;
  font-size: 12px;
  font-weight: 700;
}

.result.win {
  color: var(--mint);
}

.meta {
  color: var(--muted);
  font-size: 11px;
  font-variant-numeric: tabular-nums;
}

.delta {
  color: var(--mint);
  font-size: 13px;
  font-weight: 650;
  font-variant-numeric: tabular-nums;
}

.delta.minus {
  color: #f0857c;
}

@media (max-width: 720px) {
  .history {
    padding-top: 34px;
  }

  .head {
    align-items: flex-start;
    flex-direction: column;
  }

  .stats {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .stats article:nth-child(2) {
    border-right: 0;
  }

  .stats article:nth-child(1),
  .stats article:nth-child(2) {
    border-bottom: 1px solid var(--line);
  }

  .list li {
    grid-template-columns: 1fr auto;
    row-gap: 4px;
    padding: 12px 14px;
  }

  .date {
    grid-column: 1;
  }

  .role-tag {
    grid-column: 1;
  }

  .result {
    grid-column: 2;
    grid-row: 1;
  }

  .meta {
    grid-column: 1;
  }

  .delta {
    grid-column: 2;
    grid-row: 2 / span 2;
    align-self: end;
  }
}
</style>
