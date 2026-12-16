import { onMounted, onUnmounted, ref, watch } from 'vue'
import { authState, isLoggedIn, updateCoinBalance } from './auth'
import { ApiError, http } from './http'

interface Status { day: string; checkedIn: boolean; reward: number; credited: number; balance: number }

export function useDailyCheckin(notify: (text: string) => void) {
  const checkedInToday = ref(false)
  const claiming = ref(false)
  const reward = ref<number>()
  let request = 0
  async function sync(claim = false) {
    const id = authState.user?.userId
    if (!id || !isLoggedIn() || claiming.value) return
    const seq = ++request
    claiming.value = claim
    try {
      const result = await http<Status>('/api/wallet/checkin', { method: claim ? 'POST' : 'GET' })
      if (seq !== request || id !== authState.user?.userId) return
      checkedInToday.value = result.checkedIn
      reward.value = result.reward
      if (claim) {
        updateCoinBalance(result.balance)
        notify(result.credited ? '签到成功，已到账 ' + result.credited + ' 蛙币' : '今天已经领过奖励')
      }
    } catch (e) {
      if (claim) notify(e instanceof ApiError ? e.message : '签到结果暂时无法确认，请重试')
    } finally {
      if (seq === request) claiming.value = false
    }
  }
  watch(() => authState.user?.userId, () => {
    request++
    checkedInToday.value = false
    claiming.value = false
    reward.value = undefined
    void sync()
  }, { immediate: true })
  let lastCheckedDay = ''
  const refresh = () => {
    if (document.hidden) return
    const today = new Date().toLocaleDateString('sv-SE', { timeZone: 'Asia/Shanghai' })
    if (checkedInToday.value && lastCheckedDay === today) return
    lastCheckedDay = today
    void sync()
  }
  let timer: number
  onMounted(() => {
    timer = window.setInterval(refresh, 60_000)
    document.addEventListener('visibilitychange', refresh)
  })
  onUnmounted(() => {
    window.clearInterval(timer)
    document.removeEventListener('visibilitychange', refresh)
  })
  return { checkedInToday, claiming, reward, handleCheckin: () => sync(true) }
}
