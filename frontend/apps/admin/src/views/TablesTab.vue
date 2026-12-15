<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { api, type OnlineTable } from '../api'
import { can } from '../composables/useAdminSession'
import { notify } from '../composables/useToast'
import { statusLabel } from '../utils/format'

const onlineTables = ref<OnlineTable[]>([])
const query = reactive({ keyword: '' })
const offset = ref(0)
const loading = ref(false)
const PAGE_SIZE = 20

watch(
  () => query.keyword,
  () => {
    offset.value = 0
  }
)

const filtered = computed(() => {
  const kw = query.keyword.trim().toLowerCase()
  if (!kw) return onlineTables.value
  return onlineTables.value.filter(
    (t) => t.roomCode.toLowerCase().includes(kw) || t.seats.some((s) => (s.nickname ?? '').toLowerCase().includes(kw))
  )
})

const paged = computed(() => filtered.value.slice(offset.value, offset.value + PAGE_SIZE))

async function loadTables() {
  loading.value = true
  try {
    onlineTables.value = await api<OnlineTable[]>('/api/sys/tables')
    offset.value = 0
  } catch (e) {
    notify(e instanceof Error ? e.message : String(e), 'error')
  } finally {
    loading.value = false
  }
}

async function dissolveTable(table: OnlineTable) {
  if (!window.confirm(`确认解散牌桌 ${table.roomCode}？桌内玩家会被立即请出。`)) return
  try {
    await api(`/api/sys/tables/${table.id}/dissolve`, { method: 'POST' })
    notify('牌桌已解散')
    await loadTables()
  } catch (e) {
    notify(e instanceof Error ? e.message : String(e), 'error')
  }
}

onMounted(loadTables)
</script>

<template>
  <section class="card">
    <header class="card-head">
      <h3>在线斗地主牌桌（{{ filtered.length }}）</h3>
      <div class="filters">
        <input v-model="query.keyword" placeholder="搜索房号 / 玩家昵称" />
        <button type="button" class="btn mini" @click="loadTables">刷新</button>
      </div>
    </header>

    <div v-if="paged.length" class="table-wrap">
      <table class="tabular">
        <thead>
          <tr><th>房号</th><th>状态</th><th>轮次 / 底分</th><th>座位情况</th><th>操作</th></tr>
        </thead>
        <tbody>
          <tr v-for="t in paged" :key="t.id">
            <td class="mono"><strong>{{ t.roomCode }}</strong></td>
            <td><span class="tag muted" :title="t.status">{{ statusLabel(t.status) }}</span></td>
            <td>第 {{ t.roundNo }} 局 · 底分 {{ t.baseScore }}</td>
            <td>
              <div class="seats-wrap">
                <span v-for="s in t.seats" :key="s.seat" class="tag" :class="s.occupied ? (s.online ? '' : 'warn') : 'muted'">
                  {{ s.occupied ? `${s.nickname} (${s.score})${s.online ? '' : ' · 离线'}` : '空位' }}
                </span>
              </div>
            </td>
            <td>
              <button v-if="can('table:dissolve')" type="button" class="btn mini danger" @click="dissolveTable(t)">
                解散
              </button>
            </td>
          </tr>
        </tbody>
      </table>
    </div>
    <p v-else class="empty">{{ loading ? '正在加载在线牌桌…' : '当前没有在线牌桌' }}</p>

    <div v-if="filtered.length > 0" class="pager tabular">
      <button type="button" class="btn mini" :disabled="offset <= 0" @click="offset = Math.max(0, offset - PAGE_SIZE)">
        上一页
      </button>
      <span>{{ offset + 1 }}–{{ Math.min(filtered.length, offset + PAGE_SIZE) }} / {{ filtered.length }}</span>
      <button type="button" class="btn mini" :disabled="offset + PAGE_SIZE >= filtered.length" @click="offset += PAGE_SIZE">
        下一页
      </button>
    </div>
  </section>
</template>

<style scoped>
.seats-wrap {
  display: flex;
  flex-wrap: wrap;
  gap: 5px;
}
</style>
