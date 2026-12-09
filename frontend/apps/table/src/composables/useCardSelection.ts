import { onMounted, onUnmounted, ref, type Ref } from 'vue'
import { game, toggleCard } from '../game'
import { sfxSelect, sfxSweep } from '../sound'
import { detectSmartCombo } from '../utils/tableHelpers'

/**
 * 封装手牌点击与指针拖拽滑选逻辑（含顺子/连对智能提取）。
 */
export function useCardSelection(sortedHand: Ref<string[]>) {
  const dragState = ref({
    active: false,
    pointerId: -1,
    startIdx: -1,
    endIdx: -1,
    moved: false
  })
  let suppressNextClick = false

  function isDragPreview(index: number): boolean {
    if (!dragState.value.active || !dragState.value.moved) return false
    const lo = Math.min(dragState.value.startIdx, dragState.value.endIdx)
    const hi = Math.max(dragState.value.startIdx, dragState.value.endIdx)
    return index >= lo && index <= hi
  }

  function onCardPointerDown(index: number, event: PointerEvent) {
    if (event.button !== 0) return
    dragState.value = {
      active: true,
      pointerId: event.pointerId,
      startIdx: index,
      endIdx: index,
      moved: false
    }
  }

  function onWindowPointerMove(event: PointerEvent) {
    if (!dragState.value.active || event.pointerId !== dragState.value.pointerId) return
    const target = document.elementFromPoint(event.clientX, event.clientY)?.closest('[data-card-index]') as HTMLElement | null
    if (!target) return
    const idx = Number(target.dataset.cardIndex)
    if (!Number.isInteger(idx) || idx < 0 || idx >= sortedHand.value.length) return
    if (idx !== dragState.value.endIdx) {
      dragState.value.endIdx = idx
      if (idx !== dragState.value.startIdx) {
        dragState.value.moved = true
        sfxSweep()
      }
    }
  }

  function onWindowPointerUp(event: PointerEvent) {
    if (!dragState.value.active || event.pointerId !== dragState.value.pointerId) return
    const { startIdx, endIdx, moved } = dragState.value
    dragState.value = { active: false, pointerId: -1, startIdx: -1, endIdx: -1, moved: false }
    if (!moved) return

    suppressNextClick = true
    window.setTimeout(() => {
      suppressNextClick = false
    }, 0)

    const lo = Math.min(startIdx, endIdx)
    const hi = Math.max(startIdx, endIdx)
    const rangeCodes = sortedHand.value.slice(lo, hi + 1)
    if (!rangeCodes.length) return

    const smartCombo = detectSmartCombo(game.selected.length, rangeCodes)
    if (smartCombo) {
      game.selected = smartCombo
    } else {
      for (const code of rangeCodes) {
        toggleCard(code)
      }
    }
    sfxSelect(game.selected.length > 0)
  }

  function onCardClick(code: string) {
    if (suppressNextClick) {
      suppressNextClick = false
      return
    }
    toggleCard(code)
    sfxSelect(game.selected.includes(code))
  }

  function clearSelection() {
    if (!game.selected.length) return
    game.selected = []
    sfxSelect(false)
  }

  onMounted(() => {
    window.addEventListener('pointermove', onWindowPointerMove)
    window.addEventListener('pointerup', onWindowPointerUp)
    window.addEventListener('pointercancel', onWindowPointerUp)
  })

  onUnmounted(() => {
    window.removeEventListener('pointermove', onWindowPointerMove)
    window.removeEventListener('pointerup', onWindowPointerUp)
    window.removeEventListener('pointercancel', onWindowPointerUp)
  })

  return {
    isDragPreview,
    onCardPointerDown,
    onCardClick,
    clearSelection
  }
}
