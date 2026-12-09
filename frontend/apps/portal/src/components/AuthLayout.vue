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

.auth-card {
  width: 100%;
  max-width: 416px;
  padding: 34px 30px 28px;
  border-radius: var(--radius-xl);
  border: 1px solid var(--border-default);
  background:
    radial-gradient(380px 180px at 80% -12%, rgba(245, 196, 105, 0.08), transparent 70%),
    linear-gradient(170deg, var(--bg-elevated), var(--bg-surface));
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.06), var(--shadow-lg);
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
  font-size: 26px;
  font-weight: 800;
  letter-spacing: -0.025em;
  color: var(--text-primary);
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
