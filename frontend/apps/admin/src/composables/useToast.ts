import { reactive } from 'vue'

export const toast = reactive({
  text: '',
  kind: 'ok' as 'ok' | 'error'
})

let toastTimer: number | undefined

export function notify(text: string, kind: 'ok' | 'error' = 'ok') {
  toast.text = text
  toast.kind = kind
  if (toastTimer) window.clearTimeout(toastTimer)
  toastTimer = window.setTimeout(() => {
    toast.text = ''
  }, 3200)
}

export function clearToastTimer() {
  if (toastTimer) {
    window.clearTimeout(toastTimer)
    toastTimer = undefined
  }
}
