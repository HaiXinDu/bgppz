<script setup lang="ts">
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import { WzIcon } from '@wz/ui'
import { catalog, catalogError } from '../lib/gameCatalog'

const route = useRoute()
const current = computed(() => catalog.value.find(game => game.routePath === route.path))
</script>

<template>
  <section class="soon-page">
    <div class="soon-card">
      <div class="soon-icon">
        <WzIcon name="sparkle" :size="22" />
      </div>
      <p class="eyebrow">UPCOMING GAME · UNIFIED WALLET</p>
      <h1 v-if="current">{{ current.name }}</h1>
      <h1 v-else>暂不可用</h1>
      <p v-if="catalogError" class="form-alert" role="alert">游戏目录加载失败，请稍后重试</p>
      <p v-else>{{ current?.comingSoon ? '即将上线' : '当前暂未开放' }}</p>
      <p class="desc">
        {{ current?.description ?? '该玩法正在建设调试中，上线后将直接共用当前账号与蛙币余额。' }}
      </p>
      <div v-if="current" class="meta-grid tabular">
        <div><span>游戏编码</span><strong>{{ current.gameCode }}</strong></div>
        <div><span>预设限额</span><strong>{{ current.minBet }} ~ {{ current.maxBet }} 蛙币</strong></div>
        <div><span>单局封顶</span><strong>{{ current.maxPayout }} 蛙币</strong></div>
      </div>
      <div class="actions">
        <router-link class="btn" to="/">返回平台大厅</router-link>
      </div>
    </div>
  </section>
</template>

<style scoped>
.soon-page {
  display: grid;
  place-items: center;
  min-height: calc(100vh - 160px);
  padding: 36px 0;
  animation: wz-fade-up 220ms var(--ease-snappy);
}

.soon-card {
  width: 100%;
  max-width: 540px;
  padding: 32px 28px;
  border-radius: var(--radius-xl);
  border: 1px solid var(--border-default);
  background: linear-gradient(160deg, var(--bg-elevated), var(--bg-surface));
  box-shadow: var(--shadow-lg);
}

.soon-icon {
  width: 44px;
  height: 44px;
  display: grid;
  place-items: center;
  margin-bottom: 14px;
  border-radius: 12px;
  border: 1px solid var(--border-gold);
  background: rgba(245, 196, 105, 0.12);
  color: var(--accent-gold-hi);
}

.eyebrow {
  margin: 0 0 8px;
  color: var(--accent-gold);
  font-size: 10.5px;
  font-weight: 700;
  letter-spacing: 0.18em;
}

h1 {
  margin: 0;
  font-size: 30px;
  font-weight: 700;
}

.desc {
  margin: 12px 0 22px;
  color: var(--text-secondary);
  font-size: 13.5px;
  line-height: 1.75;
}

.meta-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 10px;
  margin-bottom: 24px;
  padding: 14px;
  border-radius: var(--radius-md);
  border: 1px solid var(--border-subtle);
  background: var(--bg-inset);
}

.meta-grid span {
  display: block;
  color: var(--text-muted);
  font-size: 11px;
}

.meta-grid strong {
  display: block;
  margin-top: 4px;
  color: var(--accent-gold-hi);
  font-size: 13px;
}

.actions {
  display: flex;
  gap: 10px;
  flex-wrap: wrap;
}

.btn {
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

.btn.primary {
  border-color: var(--accent-gold);
  background: linear-gradient(135deg, var(--accent-gold-hi), var(--accent-gold));
  color: var(--text-ink);
  font-weight: 700;
}

@media (max-width: 520px) {
  .meta-grid {
    grid-template-columns: 1fr;
  }
}
</style>
