import { defineStore } from 'pinia'
import { reactive, ref } from 'vue'

export type ConfirmTone = 'primary' | 'warn' | 'danger'

export interface ConfirmOptions {
  title: string
  message: string
  detail?: string
  confirmText?: string
  cancelText?: string
  tone?: ConfirmTone
}

const COLLAPSE_KEY = 'wz_admin_sidebar_collapsed'

export const useUiStore = defineStore('admin-ui', () => {
  const sidebarCollapsed = ref(localStorage.getItem(COLLAPSE_KEY) === '1')
  const mobileNavOpen = ref(false)
  const commandPaletteOpen = ref(false)

  const toast = reactive({
    text: '',
    kind: 'ok' as 'ok' | 'error'
  })

  let toastTimer: number | undefined

  function notify(text: string, kind: 'ok' | 'error' = 'ok') {
    toast.text = text
    toast.kind = kind
    if (toastTimer) window.clearTimeout(toastTimer)
    toastTimer = window.setTimeout(() => {
      toast.text = ''
    }, 3400)
  }

  function clearToast() {
    if (toastTimer) {
      window.clearTimeout(toastTimer)
      toastTimer = undefined
    }
    toast.text = ''
  }

  function toggleSidebar() {
    sidebarCollapsed.value = !sidebarCollapsed.value
    localStorage.setItem(COLLAPSE_KEY, sidebarCollapsed.value ? '1' : '0')
  }

  function openMobileNav() {
    mobileNavOpen.value = true
  }

  function closeMobileNav() {
    mobileNavOpen.value = false
  }

  function openCommandPalette() {
    commandPaletteOpen.value = true
  }

  function closeCommandPalette() {
    commandPaletteOpen.value = false
  }

  // Global Confirm Dialog replacing native window.confirm
  const confirmState = reactive({
    open: false,
    title: '',
    message: '',
    detail: '',
    confirmText: '确认',
    cancelText: '取消',
    tone: 'danger' as ConfirmTone
  })

  let confirmResolver: ((result: boolean) => void) | null = null

  function confirm(options: ConfirmOptions): Promise<boolean> {
    if (confirmResolver) {
      confirmResolver(false)
      confirmResolver = null
    }
    confirmState.title = options.title
    confirmState.message = options.message
    confirmState.detail = options.detail ?? ''
    confirmState.confirmText = options.confirmText ?? '确认执行'
    confirmState.cancelText = options.cancelText ?? '取消'
    confirmState.tone = options.tone ?? 'danger'
    confirmState.open = true

    return new Promise<boolean>((resolve) => {
      confirmResolver = resolve
    })
  }

  function resolveConfirm(result: boolean) {
    confirmState.open = false
    const resolver = confirmResolver
    confirmResolver = null
    resolver?.(result)
  }

  return {
    sidebarCollapsed,
    mobileNavOpen,
    commandPaletteOpen,
    toast,
    confirmState,
    notify,
    clearToast,
    toggleSidebar,
    openMobileNav,
    closeMobileNav,
    openCommandPalette,
    closeCommandPalette,
    confirm,
    resolveConfirm
  }
})
