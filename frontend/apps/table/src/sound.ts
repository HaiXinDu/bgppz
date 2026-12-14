import { ref } from 'vue'

const SOUND_MUTED_KEY = 'wz_sound_muted'

export const soundMuted = ref(localStorage.getItem(SOUND_MUTED_KEY) === '1')

let audioCtx: AudioContext | null = null
let lastSweepAt = 0

function context(): AudioContext | null {
  if (soundMuted.value || typeof window === 'undefined') {
    return null
  }
  try {
    const AudioCtor = window.AudioContext
      ?? (window as unknown as { webkitAudioContext?: typeof AudioContext }).webkitAudioContext
    if (!AudioCtor) {
      return null
    }
    if (!audioCtx) {
      audioCtx = new AudioCtor()
    }
    if (audioCtx.state === 'suspended') {
      void audioCtx.resume().catch(() => {})
    }
    return audioCtx
  } catch {
    return null
  }
}

function tone(
  freq: number,
  duration: number,
  options: {
    type?: OscillatorType
    gain?: number
    delay?: number
    endFreq?: number
  } = {}
) {
  try {
    const ctx = context()
    if (!ctx) return
    const now = ctx.currentTime + (options.delay ?? 0)
    const osc = ctx.createOscillator()
    const amp = ctx.createGain()
    osc.type = options.type ?? 'triangle'
    osc.frequency.setValueAtTime(freq, now)
    if (options.endFreq && options.endFreq !== freq) {
      osc.frequency.exponentialRampToValueAtTime(Math.max(20, options.endFreq), now + duration)
    }
    const peak = options.gain ?? 0.08
    amp.gain.setValueAtTime(0.0001, now)
    amp.gain.exponentialRampToValueAtTime(peak, now + 0.01)
    amp.gain.exponentialRampToValueAtTime(0.0001, now + duration)
    osc.connect(amp)
    amp.connect(ctx.destination)
    osc.start(now)
    osc.stop(now + duration + 0.02)
  } catch {
    // 浏览器未授权音频或无声卡时静默降级
  }
}

function noiseBurst(duration: number, filterFreq: number, gain = 0.05, delay = 0, endFilterFreq?: number) {
  try {
    const ctx = context()
    if (!ctx) return
    const length = Math.max(1, Math.floor(ctx.sampleRate * duration))
    const buffer = ctx.createBuffer(1, length, ctx.sampleRate)
    const data = buffer.getChannelData(0)
    for (let i = 0; i < length; i++) {
      data[i] = (Math.random() * 2 - 1) * (1 - i / length)
    }
    const source = ctx.createBufferSource()
    source.buffer = buffer
    const filter = ctx.createBiquadFilter()
    filter.type = 'bandpass'
    const now = ctx.currentTime + delay
    filter.frequency.setValueAtTime(filterFreq, now)
    if (endFilterFreq && endFilterFreq !== filterFreq) {
      filter.frequency.exponentialRampToValueAtTime(Math.max(60, endFilterFreq), now + duration)
    }
    const amp = ctx.createGain()
    amp.gain.setValueAtTime(gain, now)
    amp.gain.exponentialRampToValueAtTime(0.0001, now + duration)
    source.connect(filter)
    filter.connect(amp)
    amp.connect(ctx.destination)
    source.start(now)
  } catch {
    // 静默降级
  }
}

export function toggleSound(): void {
  soundMuted.value = !soundMuted.value
  try {
    localStorage.setItem(SOUND_MUTED_KEY, soundMuted.value ? '1' : '0')
  } catch {
    // 忽略存储异常
  }
  if (!soundMuted.value) {
    sfxSelect(true)
  }
}

export function sfxSelect(selected: boolean): void {
  if (selected) {
    tone(760, 0.055, { type: 'sine', gain: 0.058, endFreq: 1020 })
  } else {
    tone(540, 0.05, { type: 'sine', gain: 0.042, endFreq: 390 })
  }
}

export function sfxSweep(): void {
  const now = Date.now()
  if (now - lastSweepAt < 35) {
    return
  }
  lastSweepAt = now
  tone(880, 0.032, { type: 'triangle', gain: 0.035, endFreq: 1040 })
}

export function sfxDeal(): void {
  for (let i = 0; i < 8; i++) {
    noiseBurst(0.038, 1400 + i * 140, 0.032, i * 0.04)
  }
  tone(523.25, 0.14, { type: 'triangle', gain: 0.05, delay: 0.34 })
  tone(659.25, 0.16, { type: 'sine', gain: 0.05, delay: 0.42 })
}

export function sfxBid(score: number): void {
  if (score <= 0) {
    tone(240, 0.1, { type: 'triangle', gain: 0.055, endFreq: 180 })
    return
  }
  const base = score === 1 ? 523.25 : score === 2 ? 622.25 : 740
  tone(base, 0.12, { type: 'triangle', gain: 0.08 })
  tone(base * 1.25, 0.16, { type: 'sine', gain: 0.065, delay: 0.07 })
  if (score === 3) {
    tone(base * 1.5, 0.22, { type: 'sine', gain: 0.07, delay: 0.14 })
  }
}

export function sfxLandlord(): void {
  tone(523.25, 0.11, { type: 'triangle', gain: 0.07, delay: 0 })
  tone(659.25, 0.11, { type: 'triangle', gain: 0.07, delay: 0.08 })
  tone(783.99, 0.14, { type: 'triangle', gain: 0.08, delay: 0.16 })
  tone(1046.5, 0.3, { type: 'sine', gain: 0.085, delay: 0.24 })
}

export function sfxAlert(): void {
  tone(920, 0.09, { type: 'sawtooth', gain: 0.04, delay: 0, endFreq: 1180 })
  tone(920, 0.11, { type: 'sawtooth', gain: 0.045, delay: 0.14, endFreq: 1240 })
}

export function sfxSpring(): void {
  const notes = [523.25, 587.33, 659.25, 783.99, 880, 1046.5, 1318.5]
  notes.forEach((n, idx) => {
    tone(n, 0.18, { type: 'sine', gain: 0.055, delay: idx * 0.055 })
  })
}

export function sfxPlay(playType: number): void {
  // 王炸：升空啸叫 + 重低音冲击 + 爆裂残响
  if (playType === 13) {
    tone(200, 0.28, { type: 'sawtooth', gain: 0.075, endFreq: 920 })
    noiseBurst(0.24, 900, 0.06, 0, 2600)
    tone(125, 0.52, { type: 'sine', gain: 0.16, delay: 0.2, endFreq: 32 })
    noiseBurst(0.42, 340, 0.13, 0.2, 120)
    tone(620, 0.3, { type: 'triangle', gain: 0.075, delay: 0.26, endFreq: 150 })
    return
  }
  // 炸弹：低音炮 + 气浪冲击
  if (playType === 12) {
    tone(150, 0.4, { type: 'sine', gain: 0.15, endFreq: 38 })
    tone(260, 0.24, { type: 'sawtooth', gain: 0.07, endFreq: 68 })
    noiseBurst(0.32, 480, 0.11, 0, 140)
    return
  }
  // 飞机：引擎呼啸掠过 + 金属和弦
  if (playType >= 7 && playType <= 9) {
    noiseBurst(0.42, 520, 0.075, 0, 2200)
    tone(330, 0.14, { type: 'sawtooth', gain: 0.045, delay: 0.02, endFreq: 520 })
    tone(523.25, 0.14, { type: 'triangle', gain: 0.065, delay: 0.12 })
    tone(659.25, 0.16, { type: 'triangle', gain: 0.07, delay: 0.2 })
    tone(783.99, 0.22, { type: 'sine', gain: 0.07, delay: 0.28 })
    return
  }
  // 顺子 / 连对：清脆上升琶音
  if (playType === 5 || playType === 6) {
    const scale = playType === 6 ? [440, 523.25, 659.25, 783.99, 880] : [440, 493.88, 587.33, 659.25, 783.99]
    scale.forEach((f, i) => {
      tone(f, 0.1, { type: 'triangle', gain: 0.06, delay: i * 0.045 })
    })
    noiseBurst(0.16, 1900, 0.04, 0.02)
    return
  }
  // 四带二 / 四带两对
  if (playType === 10 || playType === 11) {
    noiseBurst(0.1, 1200, 0.06)
    tone(360, 0.12, { type: 'triangle', gain: 0.075, endFreq: 520 })
    tone(540, 0.14, { type: 'sine', gain: 0.06, delay: 0.07 })
    return
  }
  // 普通出牌：清脆拍桌声
  noiseBurst(0.055, 1450, 0.05)
  tone(390, 0.075, { type: 'triangle', gain: 0.065, endFreq: 240 })
}

export function sfxPass(): void {
  tone(330, 0.075, { type: 'sine', gain: 0.05, endFreq: 255 })
  tone(245, 0.09, { type: 'sine', gain: 0.04, delay: 0.06, endFreq: 195 })
}

export function sfxTurn(): void {
  tone(659.25, 0.09, { type: 'sine', gain: 0.055 })
  tone(880, 0.14, { type: 'sine', gain: 0.06, delay: 0.07 })
}

export function sfxUrgentTick(): void {
  tone(1046.5, 0.055, { type: 'square', gain: 0.032 })
}

export function sfxChat(): void {
  tone(784, 0.06, { type: 'sine', gain: 0.045, endFreq: 1046 })
}

export function sfxSettle(win: boolean): void {
  if (win) {
    tone(523.25, 0.16, { type: 'triangle', gain: 0.075, delay: 0 })
    tone(659.25, 0.16, { type: 'triangle', gain: 0.075, delay: 0.1 })
    tone(783.99, 0.18, { type: 'triangle', gain: 0.08, delay: 0.2 })
    tone(1046.5, 0.36, { type: 'sine', gain: 0.09, delay: 0.3 })
    tone(1318.5, 0.38, { type: 'sine', gain: 0.06, delay: 0.38 })
  } else {
    tone(392, 0.18, { type: 'sine', gain: 0.06, delay: 0 })
    tone(349.23, 0.18, { type: 'sine', gain: 0.055, delay: 0.13 })
    tone(293.66, 0.34, { type: 'sine', gain: 0.055, delay: 0.26 })
  }
}
