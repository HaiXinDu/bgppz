import { reactive, ref } from 'vue'
import { api, type PolicyPlayerOption } from '../api'
import { can } from './useAdminSession'
import { notify } from './useToast'

export const policyPlayers = ref<PolicyPlayerOption[]>([])
export const policyPlayerCache = reactive<Record<string, PolicyPlayerOption>>({})
export const policyPlayersLoading = ref(false)
export const policyPlayersLoaded = ref(false)

export async function loadPolicyPlayers(keyword = ''): Promise<PolicyPlayerOption[]> {
  if (!can('policy:read')) return []
  policyPlayersLoading.value = true
  try {
    const query = new URLSearchParams({ limit: '60' })
    if (keyword.trim()) {
      query.set('keyword', keyword.trim())
    }
    const list = await api<PolicyPlayerOption[]>(`/api/admin/players?${query.toString()}`)
    policyPlayers.value = list
    for (const player of list) {
      policyPlayerCache[player.id] = player
    }
    policyPlayersLoaded.value = true
    return list
  } catch (e) {
    notify(e instanceof Error ? e.message : String(e), 'error')
    return []
  } finally {
    policyPlayersLoading.value = false
  }
}
