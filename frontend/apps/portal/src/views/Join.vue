<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { WzButton, WzIcon } from '@wz/ui'
import { ApiError, http } from '../lib/http'
import { isLoggedIn } from '../lib/auth'
import { openTableWithHandoff } from '../lib/navigation'

interface JoinResponse {
  tableId: number
  roomCode: string
  seat: number
}

const route = useRoute()
const router = useRouter()
const error = ref('')
const joining = ref(false)
const code = computed(() =>
  String(Array.isArray(route.query.code) ? route.query.code[0] : route.query.code ?? '').trim()
)

let pending: AbortController | undefined

function cancelJoin() {
  pending?.abort()
  pending = undefined
  joining.value = false
}

onBeforeUnmount(cancelJoin)

async function tryJoin(roomCode: string) {
  cancelJoin()
  error.value = ''
  if (!/^\d{6}$/.test(roomCode)) {
    error.value = '邀请链接无效，请向房主确认 6 位房号'
    return
  }
  if (!isLoggedIn()) {
    await router.replace({ path: '/login', query: { redirect: `/join?code=${roomCode}` } })
    return
  }
  pending = new AbortController()
  const { signal } = pending
  joining.value = true
  try {
    const joined = await http<JoinResponse>('/api/tables/join-by-code', { body: { roomCode }, signal })
    if (!signal.aborted) await openTableWithHandoff(joined.tableId, signal)
  } catch (e) {
    if (signal.aborted) return
    error.value = e instanceof ApiError ? e.message : '加入牌桌失败，请稍后重试'
  } finally {
    if (!signal.aborted) {
      joining.value = false
      pending = undefined
    }
  }
}

onMounted(() => void tryJoin(code.value))
watch(code, (next, prev) => {
  if (next !== prev) {
    void tryJoin(next)
  }
})
</script>

<template>
  <section class="join-page">
    <div class="join-card">
      <div class="join-icon">
        <WzIcon name="spade" :size="22" />
      </div>
      <p class="eyebrow">ROOM INVITE</p>
      <h1>加入牌桌</h1>
      <p v-if="error" class="join-error" role="alert">{{ error }}</p>
      <p v-else class="join-hint">正在用房号 <strong class="tabular">{{ code }}</strong> 加入牌桌…</p>

      <div class="join-actions">
        <WzButton v-if="error && /^\d{6}$/.test(code)" variant="primary" :loading="joining" @click="tryJoin(code)">
          重试加入
        </WzButton>
        <router-link class="join-back" to="/">返回大厅</router-link>
      </div>
    </div>
  </section>
</template>

<style scoped>
.join-page {
  min-height: calc(100vh - 140px);
  display: grid;
  place-items: center;
  padding: 36px 16px;
  animation: wz-fade-up 220ms var(--ease-snappy);
}

.join-card {
  width: min(420px, 100%);
  padding: 34px 28px;
  border-radius: var(--radius-xl);
  border: 1px solid var(--border-default);
  background: linear-gradient(165deg, var(--bg-elevated), var(--bg-surface));
  box-shadow: var(--shadow-lg);
  text-align: center;
}

.join-icon {
  width: 48px;
  height: 48px;
  margin: 0 auto 14px;
  display: grid;
  place-items: center;
  border-radius: 14px;
  border: 1px solid var(--border-gold);
  background: rgba(245, 196, 105, 0.12);
  color: var(--accent-gold-hi);
}

.eyebrow {
  margin: 0 0 6px;
  font-size: 11px;
  font-weight: 700;
  letter-spacing: 0.2em;
  color: var(--accent-gold);
}

h1 {
  margin: 0 0 14px;
  font-size: 24px;
  font-weight: 700;
}

.join-hint {
  margin: 0 0 22px;
  color: var(--text-secondary);
  font-size: 13.5px;
}

.join-hint strong {
  color: var(--accent-gold-hi);
}

.join-error {
  margin: 0 0 22px;
  padding: 10px 12px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-loss);
  background: var(--accent-loss-soft);
  color: #ff9ba4;
  font-size: 13px;
}

.join-actions {
  display: flex;
  justify-content: center;
  gap: 10px;
  flex-wrap: wrap;
}

.join-back {
  display: inline-flex;
  align-items: center;
  height: 38px;
  padding: 0 18px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-default);
  color: var(--text-primary);
  font-size: 13px;
  font-weight: 600;
  text-decoration: none;
}

.join-back:hover {
  border-color: var(--border-gold);
  color: var(--accent-gold-hi);
}
</style>
