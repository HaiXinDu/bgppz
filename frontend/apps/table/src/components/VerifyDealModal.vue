<script setup lang="ts">
import type { SeatView } from '../game'
import type { DealVerificationReport } from '../verifyDeal'
import { swapLabel } from '../utils/tableHelpers'
import PlayingCard from './PlayingCard.vue'

defineProps<{
  open: boolean
  report: DealVerificationReport | null
  seats: SeatView[]
  landlordSeat: number
}>()

const emit = defineEmits<{
  close: []
  copyParams: []
}>()
</script>

<template>
  <div v-if="open && report" class="tbl-overlay" @click.self="emit('close')">
    <div class="tbl-modal verify-modal">
      <p class="eyebrow">PROVABLY FAIR · DEAL VERIFICATION</p>
      <h2>本局发牌验证</h2>

      <div class="verify-banner" :class="{ ok: report.ok, fail: !report.ok }">
        <span class="verify-dot"></span>
        <b>
          {{
            report.ok
              ? '验证通过 · 发牌承诺与整局牌面 100% 吻合'
              : report.error || '核验存在差异，请检查下方明细'
          }}
        </b>
      </div>

      <ul class="verify-checks">
        <li class="pass">
          <span>发牌模式</span>
          <em>{{ report.gameMode === 'NO_SHUFFLE' ? '不洗牌模式 · 聚簇切块洗牌' : '经典模式 · 标准 Fisher-Yates 洗牌' }}</em>
        </li>
        <li :class="{ pass: report.commitValid }">
          <span>SHA-256 种子承诺校验</span>
          <em>
            {{ report.commitValid ? '验证通过' : '验证失败' }}
            <template v-if="report.preLockedMatch === true"> · 开局事前锁定一致</template>
            <template v-else-if="report.preLockedMatch === false"> · 与开局锁定不一致</template>
          </em>
        </li>
        <li :class="{ pass: report.bottomMatch }">
          <span>底牌 3 张一致性核对</span>
          <em>{{ report.bottomMatch ? '完全一致' : '不一致' }}</em>
        </li>
        <li :class="{ pass: report.allSeatsMatch }">
          <span>三家 54 张发牌与出牌流水核对</span>
          <em>{{ report.allSeatsMatch ? '全部吻合' : '存在差异' }}</em>
        </li>
        <li class="pass">
          <span>置换日志透明度</span>
          <em>
            {{
              report.swaps.length === 0
                ? '纯随机发牌（0 次策略换牌）'
                : `共 ${report.swaps.length} 次置换`
            }}
          </em>
        </li>
      </ul>

      <div v-if="report.swaps.length" class="verify-swaps">
        <p class="verify-sub">置换记录明细</p>
        <div class="swap-tags">
          <span v-for="(swap, idx) in report.swaps" :key="idx">{{ swapLabel(swap) }}</span>
        </div>
      </div>

      <div class="verify-replay">
        <p class="verify-sub tabular">客户端本地重算初始牌面（第 {{ report.roundNo }} 局 · 桌号 {{ report.tableId }}）</p>
        <div v-for="(cards, sIdx) in report.recomputedHands" :key="sIdx" class="verify-hand-row">
          <span class="verify-seat">
            {{ seats[sIdx]?.nickname ?? `座位 ${sIdx + 1}` }}
            <em v-if="sIdx === landlordSeat">地主</em>
          </span>
          <div class="verify-cards">
            <PlayingCard v-for="code in cards" :key="code" :code="code" small />
          </div>
        </div>
        <div class="verify-hand-row">
          <span class="verify-seat">底牌</span>
          <div class="verify-cards">
            <PlayingCard v-for="code in report.recomputedBottom" :key="code" :code="code" small />
          </div>
        </div>
      </div>

      <div class="verify-params">
        <div><span>Commit</span><code class="mono">{{ report.seedCommit }}</code></div>
        <div><span>ServerSeed</span><code class="mono">{{ report.serverSeed }}</code></div>
      </div>

      <div class="verify-actions">
        <button class="tbl-btn ghost" type="button" @click="emit('copyParams')">复制验牌参数</button>
        <button class="tbl-btn primary" type="button" @click="emit('close')">关闭</button>
      </div>
    </div>
  </div>
</template>

<style scoped>
.verify-modal {
  width: min(680px, 100%);
  text-align: left;
}

.verify-banner {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 11px 14px;
  margin-bottom: 14px;
  border-radius: var(--radius-md);
  font-size: 13px;
}

.verify-banner.ok {
  border: 1px solid var(--border-win);
  background: var(--accent-win-soft);
  color: var(--accent-win);
}

.verify-banner.fail {
  border: 1px solid var(--border-loss);
  background: var(--accent-loss-soft);
  color: #ff9ba4;
}

.verify-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: currentColor;
}

.verify-checks {
  margin: 0 0 14px;
  padding: 0;
  list-style: none;
  border-radius: var(--radius-md);
  border: 1px solid var(--border-subtle);
  background: var(--bg-inset);
}

.verify-checks li {
  display: flex;
  justify-content: space-between;
  gap: 10px;
  padding: 10px 14px;
  border-bottom: 1px solid var(--border-subtle);
  font-size: 12.5px;
}

.verify-checks li:last-child {
  border-bottom: 0;
}

.verify-checks li em {
  font-style: normal;
  color: var(--accent-loss);
  font-weight: 600;
}

.verify-checks li.pass em {
  color: var(--accent-win);
}

.verify-sub {
  margin: 0 0 8px;
  color: var(--text-secondary);
  font-size: 12px;
  font-weight: 600;
}

.verify-swaps {
  margin-bottom: 14px;
}

.swap-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.swap-tags span {
  padding: 3px 9px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--border-gold);
  background: rgba(245, 196, 105, 0.12);
  color: var(--accent-gold-hi);
  font-size: 11.5px;
}

.verify-replay {
  display: flex;
  flex-direction: column;
  gap: 10px;
  margin-bottom: 14px;
}

.verify-hand-row {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 10px 12px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-subtle);
  background: var(--bg-inset);
}

.verify-seat {
  font-size: 12px;
  font-weight: 700;
  color: var(--text-primary);
}

.verify-seat em {
  margin-left: 6px;
  font-style: normal;
  color: var(--accent-gold);
}

.verify-cards {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
}

.verify-params {
  display: flex;
  flex-direction: column;
  gap: 6px;
  margin-bottom: 16px;
  padding: 10px 12px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-subtle);
  background: var(--bg-inset);
  font-size: 11.5px;
}

.verify-params div {
  display: flex;
  gap: 8px;
}

.verify-params span {
  width: 80px;
  flex: none;
  color: var(--text-muted);
}

.verify-params code {
  flex: 1;
  min-width: 0;
  word-break: break-all;
  color: var(--text-secondary);
}

.verify-actions {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
}
</style>
