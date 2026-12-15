import { computed, onUnmounted, watch, type ComputedRef, type Ref } from 'vue'
import { useServerClock } from '@wz/ui'
import { http } from '../../lib/http'
import { useStompChannel } from '../../lib/stomp'
import type { MahjongTableView, WaitingTableSummary } from './types'

export interface UseMahjongChannelOptions {
  loggedIn: ComputedRef<boolean>
  table: Ref<MahjongTableView | null>
  waitingTables: Ref<WaitingTableSummary[]>
  onTableUpdate: (next: MahjongTableView | null) => void
}

/**
 * 负责欢乐麻将的 STOMP 订阅/重连、服务端时钟同步与断线轮询兜底。
 */
export function useMahjongChannel(options: UseMahjongChannelOptions) {
  const { loggedIn, table, waitingTables, onTableUpdate } = options

  const clock = useServerClock(500)
  let pollTimer: number | undefined

  const stomp = useStompChannel<MahjongTableView>('/user/queue/mahjong', onTableUpdate)
  const turnRemainSec = computed(() => clock.remainSeconds(table.value?.turnDeadlineMs))

  async function pollStep() {
    if (document.hidden) return
    if (table.value && !stomp.connected.value) {
      try {
        onTableUpdate(await http<MahjongTableView>(`/api/mahjong/tables/${table.value.tableId}`))
      } catch {
        // ignore polling error
      }
    } else if (!table.value) {
      try {
        waitingTables.value = await http<WaitingTableSummary[]>('/api/mahjong/tables')
      } catch {
        // ignore
      }
    }
  }

  watch(loggedIn, (val) => {
    if (val) stomp.connect()
    else stomp.disconnect()
  })

  function start() {
    if (loggedIn.value) stomp.connect()
    clock.start()
    if (!pollTimer) {
      pollTimer = window.setInterval(pollStep, 1500)
    }
  }

  function stop() {
    clock.stop()
    if (pollTimer) {
      window.clearInterval(pollTimer)
      pollTimer = undefined
    }
  }

  onUnmounted(stop)

  return {
    connected: stomp.connected,
    turnRemainSec,
    syncServerTime: clock.syncServerTime,
    start,
    stop
  }
}
