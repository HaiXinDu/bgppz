<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { http } from '../lib/http'

interface GameItem {
  gameCode: string
  name: string
  category: string
  routePath: string
  description: string
  enabled: boolean
  comingSoon: boolean
  minBet: number
  maxBet: number
  maxPayout: number
}

const route = useRoute()
const games = ref<GameItem[]>([])
const loading = ref(true)

const current = computed(() => {
  const code = String(route.params.code ?? '').toLowerCase()
  return games.value.find((g) => g.gameCode === code) ?? null
})

onMounted(async () => {
  try {
    games.value = await http<GameItem[]>('/api/games')
  } catch {
    games.value = []
  } finally {
    loading.value = false
  }
})
</script>

<template>
  <section class="soon-page">
    <div class="soon-card">
      <p class="eyebrow">UPCOMING GAME · UNIFIED WALLET</p>
      <h1 v-if="current">{{ current.name }}</h1>
      <h1 v-else>{{ loading ? '加载中…' : '即将上线' }}</h1>
      <p class="desc">
        {{ current?.description ?? '该玩法正在按平台规划阶段建设中，上线后将直接共用当前账号与蛙币余额。' }}
      </p>
      <div v-if="current" class="meta-grid">
        <div><span>游戏编码</span><strong>{{ current.gameCode }}</strong></div>
        <div><span>预设限额</span><strong>{{ current.minBet }} ~ {{ current.maxBet }} 蛙币</strong></div>
        <div><span>单局封顶</span><strong>{{ current.maxPayout }} 蛙币</strong></div>
      </div>
      <div class="actions">
        <router-link class="btn primary" to="/games/slot">先玩幸运老虎机</router-link>
        <router-link class="btn" to="/">返回平台大厅</router-link>
      </div>
    </div>
  </section>
</template>

<style scoped>
.soon-page { display: grid; place-items: center; min-height: calc(100vh - 180px); padding: 40px 0; }
.soon-card {
  width: 100%; max-width: 560px; padding: 34px 30px; border: 1px solid var(--line-strong);
  border-radius: 16px; background: linear-gradient(155deg, rgba(23, 34, 41, 0.96), rgba(13, 21, 27, 0.98));
}
.eyebrow { margin: 0 0 10px; color: var(--gold); font-size: 10px; letter-spacing: 0.2em; }
h1 { margin: 0; font-size: 32px; }
.desc { margin: 12px 0 22px; color: var(--muted); font-size: 13.5px; line-height: 1.75; }
.meta-grid {
  display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 10px; margin-bottom: 24px;
  padding: 14px; border: 1px solid var(--line); border-radius: 10px; background: rgba(255, 255, 255, 0.02);
}
.meta-grid span { display: block; color: var(--faint); font-size: 11px; }
.meta-grid strong { display: block; margin-top: 4px; color: var(--gold-hi); font-size: 13px; }
.actions { display: flex; gap: 10px; flex-wrap: wrap; }
.btn {
  padding: 10px 16px; border: 1px solid var(--line-strong); border-radius: 9px;
  color: var(--text); font-size: 13px; text-decoration: none;
}
.btn.primary { border-color: var(--gold); background: var(--gold); color: var(--ink); font-weight: 700; }
</style>
