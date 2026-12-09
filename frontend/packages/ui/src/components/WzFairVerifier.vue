<script setup lang="ts">
import { ref, watch } from 'vue'
import WzIcon from './WzIcon.vue'

const props = withDefaults(
  defineProps<{
    seedCommit?: string | null
    serverSeed?: string | null
    encoding: 'hex' | 'utf8'
    title?: string
  }>(),
  {
    seedCommit: '',
    serverSeed: '',
    title: '可验证公平校验'
  }
)

type VerifyStatus = 'idle' | 'pass' | 'fail' | 'unsupported'

const status = ref<VerifyStatus>('idle')
const message = ref('')
const copiedKey = ref<'commit' | 'seed' | ''>('')

watch(
  () => [props.seedCommit, props.serverSeed],
  () => {
    status.value = 'idle'
    message.value = ''
  }
)

function hexToBytes(hex: string): Uint8Array | null {
  const clean = hex.trim()
  if (!clean || clean.length % 2 !== 0 || !/^[0-9a-fA-F]+$/.test(clean)) {
    return null
  }
  const bytes = new Uint8Array(clean.length / 2)
  for (let i = 0; i < clean.length; i += 2) {
    bytes[i / 2] = parseInt(clean.slice(i, i + 2), 16)
  }
  return bytes
}

async function verify() {
  if (!props.seedCommit || !props.serverSeed) {
    status.value = 'fail'
    message.value = '缺少承诺或服务端种子，暂无法校验'
    return
  }
  if (!window.crypto?.subtle) {
    status.value = 'unsupported'
    message.value = '当前浏览器环境不支持 WebCrypto SHA-256（需 HTTPS 或 localhost）'
    return
  }
  try {
    let payload: Uint8Array
    if (props.encoding === 'hex') {
      const parsed = hexToBytes(props.serverSeed)
      if (!parsed) {
        status.value = 'fail'
        message.value = '服务端种子不是有效的十六进制格式'
        return
      }
      payload = parsed
    } else {
      payload = new TextEncoder().encode(props.serverSeed)
    }
    const digest = await window.crypto.subtle.digest('SHA-256', new Uint8Array(payload))
    const actualHex = Array.from(new Uint8Array(digest))
      .map((b) => b.toString(16).padStart(2, '0'))
      .join('')
    if (actualHex.toLowerCase() === props.seedCommit.trim().toLowerCase()) {
      status.value = 'pass'
      message.value = 'SHA-256 承诺核验通过，服务端开奖前未篡改种子'
    } else {
      status.value = 'fail'
      message.value = 'SHA-256 承诺校验不一致！'
    }
  } catch {
    status.value = 'unsupported'
    message.value = '无法执行本地 SHA-256 验算'
  }
}

async function copyText(key: 'commit' | 'seed', val?: string | null) {
  if (!val) return
  try {
    await navigator.clipboard?.writeText(val)
    copiedKey.value = key
    window.setTimeout(() => {
      if (copiedKey.value === key) copiedKey.value = ''
    }, 1500)
  } catch {
    // ignore clipboard rejection
  }
}
</script>

<template>
  <div class="wz-fair">
    <div class="wz-fair-head">
      <span class="wz-fair-title">
        <WzIcon name="shield" :size="14" />
        {{ title }}
      </span>
      <button
        type="button"
        class="wz-fair-btn"
        :disabled="!seedCommit || !serverSeed"
        @click="verify"
      >
        本地 SHA-256 验算
      </button>
    </div>

    <div class="wz-fair-rows">
      <div class="wz-fair-row">
        <span class="wz-fair-k">Commit</span>
        <code class="wz-fair-v mono">{{ seedCommit || '待生成' }}</code>
        <button
          v-if="seedCommit"
          type="button"
          class="wz-fair-copy"
          :title="copiedKey === 'commit' ? '已复制' : '复制 Commit'"
          @click="copyText('commit', seedCommit)"
        >
          <WzIcon :name="copiedKey === 'commit' ? 'check' : 'copy'" :size="12" />
        </button>
      </div>
      <div class="wz-fair-row">
        <span class="wz-fair-k">Seed</span>
        <code class="wz-fair-v mono">{{ serverSeed || '开奖/结算后公开' }}</code>
        <button
          v-if="serverSeed"
          type="button"
          class="wz-fair-copy"
          :title="copiedKey === 'seed' ? '已复制' : '复制 Seed'"
          @click="copyText('seed', serverSeed)"
        >
          <WzIcon :name="copiedKey === 'seed' ? 'check' : 'copy'" :size="12" />
        </button>
      </div>
    </div>

    <p v-if="status !== 'idle'" class="wz-fair-result" :class="`is-${status}`" role="status">
      {{ message }}
    </p>
  </div>
</template>

<style scoped>
.wz-fair {
  padding: 13px 15px;
  border-radius: var(--radius-md);
  border: 1px solid var(--border-subtle);
  background: var(--bg-inset);
}

.wz-fair-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 10px;
}

.wz-fair-title {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  color: var(--text-secondary);
  font-size: 12px;
  font-weight: 600;
}

.wz-fair-btn {
  padding: 5px 10px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-gold);
  background: rgba(245, 196, 105, 0.1);
  color: var(--accent-gold-hi);
  font-size: 11.5px;
  font-weight: 600;
  cursor: pointer;
}

.wz-fair-btn:hover:not(:disabled) {
  background: rgba(245, 196, 105, 0.2);
}

.wz-fair-btn:disabled {
  opacity: 0.45;
  cursor: not-allowed;
}

.wz-fair-rows {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.wz-fair-row {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 11.5px;
}

.wz-fair-k {
  width: 54px;
  flex: none;
  color: var(--text-muted);
}

.wz-fair-v {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--text-secondary);
  font-size: 11px;
}

.wz-fair-copy {
  width: 24px;
  height: 24px;
  display: grid;
  place-items: center;
  flex: none;
  border-radius: 6px;
  border: 1px solid var(--border-subtle);
  background: rgba(255, 255, 255, 0.04);
  color: var(--text-secondary);
  cursor: pointer;
}

.wz-fair-copy:hover {
  color: var(--text-primary);
}

.wz-fair-result {
  margin: 10px 0 0;
  padding: 7px 10px;
  border-radius: var(--radius-sm);
  font-size: 12px;
  font-weight: 600;
}

.wz-fair-result.is-pass {
  border: 1px solid var(--border-win);
  background: var(--accent-win-soft);
  color: var(--accent-win);
}

.wz-fair-result.is-fail {
  border: 1px solid var(--border-loss);
  background: var(--accent-loss-soft);
  color: #ff9ba4;
}

.wz-fair-result.is-unsupported {
  border: 1px solid rgba(255, 180, 84, 0.4);
  background: var(--accent-warn-soft);
  color: var(--accent-warn);
}
</style>
