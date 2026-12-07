<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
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
const code = computed(() =>
  String(Array.isArray(route.query.code) ? route.query.code[0] : route.query.code ?? '').trim()
)

async function tryJoin(roomCode: string) {
  error.value = ''
  if (!/^\d{6}$/.test(roomCode)) {
    error.value = '邀请链接无效，请向房主确认 6 位房号'
    return
  }
  if (!isLoggedIn()) {
    await router.replace({ path: '/login', query: { redirect: `/join?code=${roomCode}` } })
    return
  }
  try {
    const joined = await http<JoinResponse>('/api/tables/join-by-code', { body: { roomCode } })
    await openTableWithHandoff(joined.tableId)
  } catch (e) {
    error.value = e instanceof ApiError ? e.message : '加入牌桌失败，请稍后重试'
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
      <p class="eyebrow">ROOM INVITE</p>
      <h1>加入牌桌</h1>
      <p v-if="error" class="join-error">{{ error }}</p>
      <p v-else class="join-hint">正在用房号 {{ code }} 加入牌桌…</p>
      <router-link class="join-back" to="/">返回大厅</router-link>
    </div>
  </section>
</template>

<style scoped>
.join-page {
  min-height: 60vh;
  display: grid;
  place-items: center;
  padding: 40px 20px;
}

.join-card {
  width: min(420px, 100%);
  padding: 36px 30px;
  border-radius: 20px;
  background: rgba(18, 24, 32, 0.82);
  border: 1px solid rgba(255, 255, 255, 0.08);
  box-shadow: 0 30px 70px rgba(0, 0, 0, 0.45);
  text-align: center;
}

.eyebrow {
  margin: 0 0 8px;
  font-size: 11px;
  letter-spacing: 0.28em;
  color: rgba(230, 181, 102, 0.8);
}

h1 {
  margin: 0 0 18px;
  font-size: 26px;
}

.join-hint {
  margin: 0 0 22px;
  color: #8f9dad;
  font-size: 13px;
}

.join-error {
  margin: 0 0 22px;
  color: #f0857c;
  font-size: 13px;
}

.join-back {
  display: inline-block;
  padding: 10px 22px;
  border-radius: 11px;
  border: 1px solid rgba(230, 181, 102, 0.45);
  color: #f3d49a;
  font-size: 13px;
  text-decoration: none;
}

.join-back:hover {
  background: rgba(230, 181, 102, 0.1);
}
</style>
