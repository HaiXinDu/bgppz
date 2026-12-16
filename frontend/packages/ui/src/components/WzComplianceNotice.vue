<script setup lang="ts">
// 平台合规声明：玩家端固定展示，不提供关闭入口，请勿移除或改为可配置。
import { onBeforeUnmount, onMounted, ref } from 'vue'
import WzIcon from './WzIcon.vue'

const notice = ref<HTMLElement>()
let observer: ResizeObserver | undefined

onMounted(() => {
  const el = notice.value!
  // The measured border box already includes the device safe area.
  const measure = () => document.documentElement.style.setProperty(
    '--wz-compliance-h', Math.ceil(el.getBoundingClientRect().height) + 'px'
  )
  measure()
  observer = new ResizeObserver(measure)
  observer.observe(el, { box: 'border-box' })
})

onBeforeUnmount(() => {
  observer?.disconnect()
  document.documentElement.style.removeProperty('--wz-compliance-h')
})
</script>

<template>
  <aside ref="notice" class="wz-compliance" role="note" aria-label="平台公益科普提示">
    <p class="wz-compliance-text">
      <span class="wz-compliance-badge">
        <WzIcon name="shield" :size="15" />
      </span>
      <span>本平台仅用于公益科普，所有游戏的胜率均可在后台调整。</span>{{ ' ' }}<strong>请理性参与，切勿沉迷。</strong>
    </p>
  </aside>
</template>

<style scoped>
.wz-compliance {
  position: fixed;
  left: 0;
  right: 0;
  bottom: 0;
  z-index: 70;
  display: flex;
  justify-content: center;
  padding: 11px 20px calc(11px + env(safe-area-inset-bottom, 0px));
  border-top: 2px solid rgba(245, 196, 105, 0.5);
  background: linear-gradient(180deg, rgba(48, 36, 18, 0.98) 0%, rgba(14, 11, 7, 0.99) 100%);
  box-shadow: inset 0 1px 0 rgba(255, 227, 166, 0.14), 0 -14px 36px rgba(0, 0, 0, 0.5);
}

.wz-compliance-text {
  display: block;
  margin: 0;
  max-width: 1180px;
  color: var(--text-primary);
  font-size: 15px;
  font-weight: 500;
  line-height: 1.6;
  text-align: center;
}

.wz-compliance-badge {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 26px;
  height: 26px;
  margin-right: 9px;
  vertical-align: -7px;
  border-radius: 50%;
  border: 1px solid rgba(245, 196, 105, 0.45);
  background: rgba(245, 196, 105, 0.14);
  color: var(--accent-gold-hi);
}

.wz-compliance-text strong {
  margin-left: 4px;
  color: var(--accent-gold-hi);
  font-weight: 700;
}

@media (max-width: 480px) {
  .wz-compliance {
    padding: 9px 10px calc(9px + env(safe-area-inset-bottom, 0px));
  }

  .wz-compliance-text {
    font-size: 12px;
  }

  .wz-compliance-badge {
    width: 22px;
    height: 22px;
    margin-right: 6px;
    vertical-align: -5px;
  }
}
</style>
