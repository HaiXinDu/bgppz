<script setup lang="ts">
import { WzIcon } from '@wz/ui'

defineProps<{
  title: string
  subtitle: string
  kicker?: string
}>()
</script>

<template>
  <section class="auth-page">
    <div class="auth-frame">
      <div class="auth-card">
        <header class="auth-head">
          <div v-if="kicker" class="auth-kicker">
            <WzIcon name="spade" :size="12" />
            <span>{{ kicker }}</span>
          </div>
          <h1>{{ title }}</h1>
          <p>{{ subtitle }}</p>
        </header>

        <slot />

        <footer v-if="$slots.footer" class="auth-foot">
          <slot name="footer" />
        </footer>
      </div>
      <div class="auth-scene" aria-hidden="true"></div>
    </div>
  </section>
</template>

<style scoped>
.auth-page {
  display: grid;
  place-items: center;
  min-height: calc(100vh - 130px);
  padding: 36px 0;
  animation: wz-fade-up 220ms var(--ease-snappy);
}

.auth-frame {
  width: min(100%, 1000px);
  display: grid;
  grid-template-columns: 44% 1fr;
  border-radius: 20px;
  border: 1px solid #edc67b50;
  background: linear-gradient(140deg, #123937, #071f20 60%);
  box-shadow: 0 30px 80px #020c1199;
  overflow: hidden;
}

.auth-scene {
  background: url('../assets/lobby/hero/moonlit-ddzz.webp') 84% center / cover;
  mask-image: linear-gradient(90deg, transparent, #000 25%);
}

.auth-card {
  min-width: 0;
  padding: 34px 32px;
}

@media (max-width: 880px) {
  .auth-frame { width: min(100%, 430px); grid-template-columns: minmax(0, 1fr); }
  .auth-scene { display: none; }
  .auth-card {
    background: radial-gradient(ellipse at 95% 0%, #edc67b19, transparent 45%);
  }
}

.auth-kicker {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  margin-bottom: 12px;
  padding: 4px 10px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--border-gold);
  background: rgba(245, 196, 105, 0.08);
  color: var(--accent-gold-hi);
  font-size: 11px;
  font-weight: 600;
}

.auth-head {
  margin-bottom: 22px;
}

.auth-head h1 {
  margin: 0;
  font: 800 30px var(--display-type);
  letter-spacing: .06em;
  color: #ffe7af;
}

.auth-head p {
  margin: 8px 0 0;
  color: var(--text-secondary);
  font-size: 13px;
  line-height: 1.6;
}

.auth-foot {
  margin-top: 20px;
  padding-top: 16px;
  border-top: 1px solid var(--border-subtle);
  color: var(--text-secondary);
  text-align: center;
  font-size: 12.5px;
}

@media (max-width: 520px) {
  .auth-card {
    padding: 26px 20px 22px;
  }
}
</style>
