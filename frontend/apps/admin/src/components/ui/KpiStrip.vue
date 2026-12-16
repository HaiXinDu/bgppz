<script setup lang="ts">
export interface KpiItem {
  label: string
  value: string
  sub?: string
  delta?: string
  deltaTone?: 'win' | 'loss' | 'muted'
  tone?: 'default' | 'muted' | 'gold' | 'win' | 'loss' | 'warn' | 'info'
  clickable?: boolean
}

withDefaults(
  defineProps<{
    items: KpiItem[]
    loading?: boolean
    skeletonCount?: number
    columns?: number
  }>(),
  {
    loading: false,
    skeletonCount: 4,
    columns: 0
  }
)

const emit = defineEmits<{
  select: [index: number, item: KpiItem]
}>()
</script>

<template>
  <div v-if="loading" class="kpi-strip" :style="columns ? { '--kpi-cols': columns } : undefined">
    <div v-for="n in skeletonCount" :key="n" class="kpi-cell">
      <div class="skeleton sk-label"></div>
      <div class="skeleton sk-value"></div>
      <div class="skeleton sk-sub"></div>
    </div>
  </div>

  <div v-else class="kpi-strip" :style="columns ? { '--kpi-cols': columns } : undefined">
    <component
      :is="item.clickable ? 'button' : 'article'"
      v-for="(item, idx) in items"
      :key="item.label"
      :type="item.clickable ? 'button' : undefined"
      class="kpi-cell"
      :class="[item.tone ? `tone-${item.tone}` : '', { clickable: item.clickable }]"
      @click="item.clickable ? emit('select', idx, item) : undefined"
    >
      <div class="kpi-top">
        <span class="kpi-label">{{ item.label }}</span>
        <span v-if="item.delta" class="kpi-delta tabular" :class="`d-${item.deltaTone || 'muted'}`">
          {{ item.delta }}
        </span>
      </div>
      <strong class="kpi-value tabular">{{ item.value }}</strong>
      <small v-if="item.sub" class="kpi-sub tabular">{{ item.sub }}</small>
    </component>
  </div>
</template>

<style scoped>
.kpi-strip {
  display: grid;
  grid-template-columns: repeat(var(--kpi-cols, 4), minmax(0, 1fr));
  gap: 1px;
  border-radius: var(--radius-lg);
  border: 1px solid var(--border-subtle);
  background: var(--border-subtle);
  box-shadow: var(--shadow-sm);
  overflow: hidden;
}

.kpi-cell {
  position: relative;
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  text-align: left;
  border: 0;
  padding: 16px 18px 15px;
  background: linear-gradient(180deg, rgba(255, 255, 255, 0.022), transparent 62%), var(--bg-surface);
  transition: background var(--dur-base) ease;
}

.kpi-cell.clickable {
  cursor: pointer;
}

.kpi-cell:hover {
  background: linear-gradient(180deg, rgba(255, 255, 255, 0.042), transparent 72%), var(--bg-elevated);
}

.kpi-top {
  width: 100%;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.kpi-label {
  color: var(--text-secondary);
  font-size: 11.5px;
  font-weight: 600;
  letter-spacing: 0.02em;
}

.kpi-delta {
  padding: 1px 7px;
  border-radius: 999px;
  font-size: 10.5px;
  font-weight: 700;
}

.kpi-delta.d-win {
  background: var(--accent-win-soft);
  color: var(--accent-win);
}

.kpi-delta.d-loss {
  background: var(--accent-loss-soft);
  color: var(--accent-loss-hi);
}

.kpi-delta.d-muted {
  background: rgba(255, 255, 255, 0.05);
  color: var(--text-muted);
}

.kpi-value {
  display: block;
  margin-top: 8px;
  color: var(--text-primary);
  font-size: 24px;
  line-height: 1.15;
  font-weight: 750;
  letter-spacing: -0.03em;
}

.kpi-sub {
  display: block;
  margin-top: 6px;
  color: var(--text-muted);
  font-size: 11.5px;
  line-height: 1.4;
}

.kpi-cell.tone-gold {
  background: linear-gradient(180deg, rgba(226, 181, 102, 0.09), transparent 68%), var(--bg-surface);
}
.kpi-cell.tone-gold .kpi-value { color: var(--accent-gold-hi); }

.kpi-cell.tone-win .kpi-value { color: var(--accent-win); }
.kpi-cell.tone-loss .kpi-value { color: var(--accent-loss-hi); }
.kpi-cell.tone-warn .kpi-value { color: var(--accent-warn); }
.kpi-cell.tone-info .kpi-value { color: var(--accent-info); }

.sk-label { width: 64px; height: 12px; }
.sk-value { width: 108px; height: 26px; margin-top: 10px; }
.sk-sub { width: 120px; height: 11px; margin-top: 8px; }

@media (max-width: 1180px) {
  .kpi-strip {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }
}

@media (max-width: 760px) {
  .kpi-strip {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 480px) {
  .kpi-strip {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>
