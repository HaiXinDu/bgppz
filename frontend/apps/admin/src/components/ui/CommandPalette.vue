<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import { WzIcon, type IconName } from '@wz/ui'
import { useAuthStore, type Tab } from '../../stores/auth'
import { useDashboardStore } from '../../stores/dashboard'
import { useUiStore } from '../../stores/ui'

interface CommandEntry {
  id: string
  group: string
  label: string
  hint: string
  icon: IconName
  action: () => void
}

const auth = useAuthStore()
const dashboard = useDashboardStore()
const ui = useUiStore()

const query = ref('')
const activeIdx = ref(0)
const inputRef = ref<HTMLInputElement | null>(null)

const entries = computed<CommandEntry[]>(() => {
  const kw = query.value.trim().toLowerCase()
  const list: CommandEntry[] = []

  // Direct hand ID replay shortcut: #12345 or numeric ID
  const numeric = kw.replace(/^#/, '')
  if (/^\d{1,18}$/.test(numeric) && auth.can('hand:replay') && auth.canTab('replay')) {
    list.push({
      id: `replay:${numeric}`,
      group: '直达检索',
      label: `复盘对局 #${numeric}`,
      hint: '跳转至对局复盘并加载',
      icon: 'history',
      action: () => dashboard.openReplay(numeric)
    })
  }
  if (/^\d{1,18}$/.test(numeric) && auth.can('user:read')) {
    list.push({
      id: `user:${numeric}`,
      group: '直达检索',
      label: `查看用户 #${numeric}`,
      hint: '打开用户详情抽屉',
      icon: 'users',
      action: () => void dashboard.openUserById(numeric)
    })
  }

  for (const item of auth.visibleNavItems) {
    const matched =
      !kw ||
      item.label.toLowerCase().includes(kw) ||
      item.description.toLowerCase().includes(kw) ||
      item.key.includes(kw) ||
      item.keywords.some((k) => k.toLowerCase().includes(kw))
    if (matched) {
      list.push({
        id: `nav:${item.key}`,
        group: '页面导航',
        label: item.label,
        hint: item.description,
        icon: item.icon,
        action: () => {
          auth.setTab(item.key as Tab)
        }
      })
    }
  }

  const actions: CommandEntry[] = [
    {
      id: 'act:refresh',
      group: '快捷操作',
      label: '刷新全局数据与待办计数',
      hint: '立即同步最新运营状态',
      icon: 'refresh',
      action: () => {
        void dashboard.refreshBadges()
        ui.notify('已触发全局数据刷新')
      }
    }
  ]

  if (auth.can('system:config') && dashboard.stats) {
    actions.push({
      id: 'act:killswitch',
      group: '快捷操作',
      label: dashboard.stats.killSwitchEnabled ? '一键暂停干预' : '恢复发牌干预',
      hint: dashboard.stats.killSwitchEnabled
        ? '暂停全部发牌干预策略，新开对局恢复纯随机发牌'
        : '恢复已启用的发牌干预策略调度',
      icon: 'zap',
      action: () => void dashboard.toggleKillSwitch()
    })
  }

  for (const act of actions) {
    if (!kw || act.label.toLowerCase().includes(kw) || act.hint.toLowerCase().includes(kw)) {
      list.push(act)
    }
  }

  return list
})

watch(
  () => ui.commandPaletteOpen,
  async (open) => {
    if (open) {
      query.value = ''
      activeIdx.value = 0
      await nextTick()
      inputRef.value?.focus()
    }
  }
)

watch(entries, () => {
  if (activeIdx.value >= entries.value.length) activeIdx.value = 0
})

function runEntry(entry?: CommandEntry) {
  if (!entry) return
  ui.closeCommandPalette()
  entry.action()
}

function onGlobalKeydown(e: KeyboardEvent) {
  if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'k') {
    e.preventDefault()
    if (ui.commandPaletteOpen) ui.closeCommandPalette()
    else ui.openCommandPalette()
    return
  }
  if (!ui.commandPaletteOpen) return
  if (e.key === 'Escape') {
    e.preventDefault()
    ui.closeCommandPalette()
  } else if (e.key === 'ArrowDown') {
    e.preventDefault()
    if (entries.value.length) activeIdx.value = (activeIdx.value + 1) % entries.value.length
  } else if (e.key === 'ArrowUp') {
    e.preventDefault()
    if (entries.value.length) activeIdx.value = (activeIdx.value - 1 + entries.value.length) % entries.value.length
  } else if (e.key === 'Enter') {
    e.preventDefault()
    runEntry(entries.value[activeIdx.value])
  }
}

onMounted(() => window.addEventListener('keydown', onGlobalKeydown))
onUnmounted(() => window.removeEventListener('keydown', onGlobalKeydown))
</script>

<template>
  <Teleport to="body">
    <Transition name="cp-fade">
      <div
        v-if="ui.commandPaletteOpen"
        class="cp-mask"
        @click.self="ui.closeCommandPalette()"
      >
        <div class="cp-box" role="dialog" aria-modal="true" aria-label="快捷命令面板">
          <div class="cp-search">
            <WzIcon name="eye" :size="15" />
            <input
              ref="inputRef"
              v-model="query"
              placeholder="跳转页面、输入局号 #ID 复盘，或输入用户 ID…"
              autocomplete="off"
            />
            <kbd>ESC</kbd>
          </div>

          <div class="cp-list">
            <template v-if="entries.length">
              <button
                v-for="(item, idx) in entries"
                :key="item.id"
                type="button"
                class="cp-item"
                :class="{ active: idx === activeIdx }"
                @mouseenter="activeIdx = idx"
                @click="runEntry(item)"
              >
                <span class="cp-item-icon"><WzIcon :name="item.icon" :size="15" /></span>
                <span class="cp-item-text">
                  <strong>{{ item.label }}</strong>
                  <small>{{ item.hint }}</small>
                </span>
                <span class="cp-item-group">{{ item.group }}</span>
              </button>
            </template>
            <p v-else class="cp-empty">未找到匹配的页面或快捷指令</p>
          </div>

          <footer class="cp-foot">
            <span><kbd>↑</kbd><kbd>↓</kbd> 选择</span>
            <span><kbd>↵</kbd> 执行</span>
            <span><kbd>Ctrl</kbd>+<kbd>K</kbd> 随时唤起</span>
          </footer>
        </div>
      </div>
    </Transition>
  </Teleport>
</template>

<style scoped>
.cp-mask {
  position: fixed;
  inset: 0;
  z-index: calc(var(--z-modal) + 5);
  display: flex;
  justify-content: center;
  align-items: flex-start;
  padding: 12vh 16px 24px;
  background: rgba(5, 7, 11, 0.72);
  backdrop-filter: blur(6px);
}

.cp-box {
  width: min(560px, 100%);
  border-radius: var(--radius-lg);
  border: 1px solid var(--border-default);
  background: linear-gradient(180deg, #171c24 0%, #11151c 100%);
  box-shadow: var(--shadow-lg);
  overflow: hidden;
  display: flex;
  flex-direction: column;
}

.cp-search {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 13px 16px;
  border-bottom: 1px solid var(--border-subtle);
  color: var(--text-muted);
}

.cp-search input {
  flex: 1;
  min-width: 0;
  border: 0;
  background: transparent;
  color: var(--text-primary);
  font-size: 13.5px;
  outline: none;
}

.cp-search kbd,
.cp-foot kbd {
  padding: 2px 6px;
  border-radius: 5px;
  border: 1px solid var(--border-default);
  background: rgba(255, 255, 255, 0.05);
  color: var(--text-secondary);
  font-family: var(--font-mono);
  font-size: 10.5px;
}

.cp-list {
  max-height: 360px;
  overflow-y: auto;
  padding: 8px;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.cp-item {
  width: 100%;
  display: flex;
  align-items: center;
  gap: 11px;
  padding: 9px 11px;
  border-radius: 9px;
  border: 1px solid transparent;
  background: transparent;
  color: var(--text-primary);
  text-align: left;
  cursor: pointer;
}

.cp-item.active {
  border-color: rgba(226, 181, 102, 0.28);
  background: rgba(226, 181, 102, 0.1);
}

.cp-item-icon {
  width: 30px;
  height: 30px;
  flex: none;
  display: grid;
  place-items: center;
  border-radius: 8px;
  background: rgba(255, 255, 255, 0.045);
  color: var(--accent-gold-hi);
}

.cp-item-text {
  flex: 1;
  min-width: 0;
}

.cp-item-text strong {
  display: block;
  font-size: 13px;
  font-weight: 600;
}

.cp-item-text small {
  display: block;
  margin-top: 1px;
  color: var(--text-muted);
  font-size: 11.5px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.cp-item-group {
  flex: none;
  font-size: 10.5px;
  color: var(--text-muted);
  padding: 2px 7px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.04);
}

.cp-empty {
  margin: 0;
  padding: 28px 16px;
  text-align: center;
  color: var(--text-muted);
  font-size: 12.5px;
}

.cp-foot {
  display: flex;
  align-items: center;
  gap: 16px;
  padding: 9px 14px;
  border-top: 1px solid var(--border-subtle);
  background: rgba(0, 0, 0, 0.18);
  color: var(--text-muted);
  font-size: 11px;
}

.cp-foot span {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

.cp-fade-enter-active,
.cp-fade-leave-active {
  transition: opacity 140ms ease;
}

.cp-fade-enter-from,
.cp-fade-leave-to {
  opacity: 0;
}
</style>
