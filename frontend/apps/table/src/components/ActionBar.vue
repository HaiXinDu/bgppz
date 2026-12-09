<script setup lang="ts">
import { WzIcon } from '@wz/ui'

defineProps<{
  phase: string
  canReady: boolean
  isReady: boolean
  isTrustee: boolean
  waitingForBid: boolean
  canActNow: boolean
  selectedCount: number
  hasLastPlay: boolean
  highestBid: number
  currentActorName: string
  remaining: number
}>()

const emit = defineEmits<{
  toggleCounter: []
  toggleChat: []
  askTrustee: []
  toggleReady: []
  cancelTrustee: []
  bid: [score: number]
  clearSelection: []
  requestHint: []
  pass: []
  playSelected: []
}>()
</script>

<template>
  <div class="action-bar">
    <div class="utilities">
      <button class="tool" type="button" @click="emit('toggleCounter')">
        <WzIcon name="cards" :size="13" />
        <span>记牌器</span>
      </button>
      <button class="tool" type="button" @click="emit('toggleChat')">
        <WzIcon name="chat" :size="13" />
        <span>快捷语</span>
      </button>
      <button v-if="phase === 'PLAYING' && !isTrustee" class="tool" type="button" @click="emit('askTrustee')">
        <WzIcon name="bot" :size="13" />
        <span>托管</span>
      </button>
      <span v-if="isTrustee" class="tool on">托管中</span>
    </div>

    <div class="controls">
      <button v-if="canReady" class="tbl-btn primary" type="button" @click="emit('toggleReady')">
        {{ isReady ? '取消准备' : '准备' }}
      </button>

      <template v-if="isTrustee">
        <button class="tbl-btn primary" type="button" @click="emit('cancelTrustee')">结束托管</button>
        <span class="hint">系统正在替你出牌</span>
      </template>

      <template v-else>
        <template v-if="waitingForBid">
          <button class="tbl-btn ghost" type="button" @click="emit('bid', 0)">不叫</button>
          <button class="tbl-btn" type="button" :disabled="highestBid >= 1" @click="emit('bid', 1)">1 分</button>
          <button class="tbl-btn" type="button" :disabled="highestBid >= 2" @click="emit('bid', 2)">2 分</button>
          <button class="tbl-btn primary" type="button" :disabled="highestBid >= 3" @click="emit('bid', 3)">3 分</button>
        </template>

        <template v-else-if="canActNow">
          <button v-if="selectedCount > 0" class="tbl-btn ghost" type="button" @click="emit('clearSelection')">重选</button>
          <button class="tbl-btn ghost" type="button" @click="emit('requestHint')">提示</button>
          <button class="tbl-btn ghost" type="button" :disabled="!hasLastPlay" @click="emit('pass')">不要</button>
          <button class="tbl-btn primary" type="button" :disabled="selectedCount === 0" @click="emit('playSelected')">
            出牌
          </button>
        </template>

        <template v-else-if="phase === 'PLAYING'">
          <span class="hint tabular">等待 {{ currentActorName }} 出牌<span v-if="remaining"> · {{ remaining }}s</span></span>
        </template>

        <template v-else-if="phase === 'BIDDING'">
          <span class="hint tabular">等待 {{ currentActorName }} 叫分<span v-if="remaining"> · {{ remaining }}s</span></span>
        </template>
      </template>
    </div>
  </div>
</template>

<style scoped>
.action-bar {
  grid-area: bar;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  padding: 12px 14px 2px;
  border-top: 1px solid rgba(245, 196, 105, 0.12);
}

.utilities,
.controls {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.controls {
  margin-left: auto;
}

.tool {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  height: 32px;
  padding: 0 12px;
  border-radius: var(--radius-pill);
  border: 1px solid rgba(255, 255, 255, 0.1);
  background: rgba(6, 16, 12, 0.52);
  color: var(--text-secondary);
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
  transition: border-color var(--dur-fast) ease, color var(--dur-fast) ease;
}

.tool:hover {
  border-color: var(--border-gold);
  color: var(--accent-gold-hi);
}

.tool.on {
  border-color: var(--border-gold);
  background: rgba(245, 196, 105, 0.14);
  color: var(--accent-gold-hi);
  cursor: default;
}

.hint {
  color: var(--text-secondary);
  font-size: 12.5px;
}

@media (max-width: 720px) {
  .action-bar {
    flex-direction: column-reverse;
    align-items: stretch;
  }
  .controls {
    margin-left: 0;
    justify-content: center;
  }
  .utilities {
    justify-content: center;
  }
}
</style>
