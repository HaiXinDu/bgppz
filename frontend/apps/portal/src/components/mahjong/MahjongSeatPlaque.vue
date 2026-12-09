<script setup lang="ts">
export interface SeatSummary {
  seat: number
  occupied: boolean
  nickname: string | null
  robot: boolean
  score: number
  handSize: number
}

withDefaults(
  defineProps<{
    seat: SeatSummary | null
    wind: string
    isDealer: boolean
    active: boolean
    align?: 'left' | 'right' | 'center'
  }>(),
  {
    align: 'left'
  }
)
</script>

<template>
  <div class="seat-plaque" :class="[`align-${align}`, { active }]">
    <div class="avatar-ring">
      <span class="avatar-char">{{ seat?.occupied ? (seat.nickname ?? '牌').slice(0, 1) : '空' }}</span>
      <span v-if="isDealer" class="dealer-seal">庄</span>
    </div>

    <div class="plaque-info">
      <div class="plaque-top">
        <span class="wind-chip">{{ wind }}</span>
        <strong class="nick">{{ seat?.nickname ?? '等待入座' }}</strong>
        <span v-if="seat?.robot" class="bot-chip">AI</span>
      </div>
      <div class="plaque-sub tabular">
        <span class="score-val">{{ seat?.score ?? 0 }} 分</span>
        <span class="sep">·</span>
        <span>余 {{ seat?.handSize ?? 0 }} 张</span>
      </div>
    </div>
  </div>
</template>

<style scoped>
.seat-plaque {
  display: inline-flex;
  align-items: center;
  gap: 9px;
  padding: 6px 12px 6px 7px;
  border-radius: 999px;
  border: 1px solid rgba(255, 255, 255, 0.1);
  background: rgba(6, 15, 11, 0.72);
  backdrop-filter: blur(8px);
  box-shadow: 0 4px 14px rgba(0, 0, 0, 0.35);
  transition: border-color 160ms ease, box-shadow 160ms ease, background 160ms ease;
}

.seat-plaque.active {
  border-color: rgba(245, 196, 105, 0.72);
  background: radial-gradient(circle at 20% 50%, rgba(245, 196, 105, 0.18), rgba(10, 26, 19, 0.86));
  box-shadow: 0 0 22px rgba(245, 196, 105, 0.28);
}

.avatar-ring {
  position: relative;
  width: 34px;
  height: 34px;
  display: grid;
  place-items: center;
  border-radius: 50%;
  border: 1.5px solid rgba(245, 196, 105, 0.45);
  background: linear-gradient(155deg, #1b382b, #0c1b14);
  flex: none;
}

.seat-plaque.active .avatar-ring {
  border-color: var(--accent-gold-hi);
  box-shadow: 0 0 12px rgba(245, 196, 105, 0.45);
}

.avatar-char {
  font-size: 13.5px;
  font-weight: 800;
  color: var(--text-primary);
}

.dealer-seal {
  position: absolute;
  right: -3px;
  bottom: -3px;
  width: 15px;
  height: 15px;
  display: grid;
  place-items: center;
  border-radius: 50%;
  background: linear-gradient(135deg, #f5c469, #c8402e);
  color: #fff;
  font-size: 9px;
  font-weight: 900;
  border: 1px solid rgba(255, 255, 255, 0.65);
}

.plaque-info {
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.plaque-top {
  display: flex;
  align-items: center;
  gap: 5px;
}

.wind-chip {
  padding: 0 5px;
  border-radius: 4px;
  background: rgba(245, 196, 105, 0.16);
  color: var(--accent-gold-hi);
  font-size: 10px;
  font-weight: 800;
  line-height: 1.45;
}

.nick {
  max-width: 86px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: 12.5px;
  font-weight: 700;
  color: var(--text-primary);
}

.bot-chip {
  padding: 0 4px;
  border-radius: 4px;
  border: 1px solid rgba(91, 184, 255, 0.35);
  background: rgba(91, 184, 255, 0.12);
  color: #8dd0ff;
  font-size: 9px;
  font-weight: 700;
}

.plaque-sub {
  display: flex;
  align-items: center;
  gap: 5px;
  color: var(--text-muted);
  font-size: 11px;
}

.score-val {
  color: var(--accent-gold-hi);
  font-weight: 700;
}
</style>
