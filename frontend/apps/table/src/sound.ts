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
    osc.stop(now + duration + 0.015)
  } catch {
    // 浏览器未授权音频或无声卡时静默降级
  }
}

function noiseBurst(duration: number, filterFreq: number, gain = 0.05, delay = 0) {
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
    filter.frequency.value = filterFreq
    const amp = ctx.createGain()
    const now = ctx.currentTime + delay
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
    tone(740, 0.055, { type: 'sine', gain: 0.06, endFreq: 960 })
  } else {
    tone(560, 0.05, { type: 'sine', gain: 0.045, endFreq: 420 })
  }
}

export function sfxSweep(): void {
  const now = Date.now()
  if (now - lastSweepAt < 35) {
    return
  }
  lastSweepAt = now
  tone(860, 0.032, { type: 'triangle', gain: 0.035, endFreq: 980 })
}

export function sfxDeal(): void {
  for (let i = 0; i < 6; i++) {
    noiseBurst(0.04, 1500 + i * 160, 0.035, i * 0.045)
  }
  tone(523.25, 0.14, { type: 'triangle', gain: 0.055, delay: 0.28 })
}

export function sfxBid(score: number): void {
  if (score <= 0) {
    tone(240, 0.1, { type: 'triangle', gain: 0.06, endFreq: 185 })
    return
  }
  const base = score === 1 ? 523.25 : score === 2 ? 622.25 : 740
  tone(base, 0.12, { type: 'triangle', gain: 0.08 })
  tone(base * 1.25, 0.14, { type: 'sine', gain: 0.06, delay: 0.07 })
}

export function sfxPlay(playType: number): void {
  if (playType === 13) {
    tone(220, 0.24, { type: 'sawtooth', gain: 0.075, endFreq: 660 })
    tone(110, 0.42, { type: 'sine', gain: 0.14, delay: 0.18, endFreq: 38 })
    noiseBurst(0.32, 320, 0.11, 0.18)
    tone(520, 0.26, { type: 'triangle', gain: 0.07, delay: 0.24, endFreq: 160 })
    return
  }
  if (playType === 12) {
    tone(140, 0.34, { type: 'sine', gain: 0.13, endFreq: 42 })
    tone(240, 0.22, { type: 'sawtooth', gain: 0.06, endFreq: 72 })
    noiseBurst(0.24, 460, 0.09)
    return
  }
  if (playType >= 5 && playType <= 9) {
    tone(440, 0.09, { type: 'triangle', gain: 0.06 })
    tone(554.37, 0.09, { type: 'triangle', gain: 0.06, delay: 0.055 })
    tone(659.25, 0.12, { type: 'triangle', gain: 0.065, delay: 0.11 })
    noiseBurst(0.14, 1800, 0.04, 0.02)
    return
  }
  noiseBurst(0.05, 1400, 0.045)
  tone(380, 0.075, { type: 'triangle', gain: 0.065, endFreq: 250 })
}

export function sfxPass(): void {
  tone(330, 0.075, { type: 'sine', gain: 0.05, endFreq: 260 })
  tone(250, 0.09, { type: 'sine', gain: 0.04, delay: 0.06, endFreq: 200 })
}

export function sfxTurn(): void {
  tone(659.25, 0.09, { type: 'sine', gain: 0.055 })
  tone(880, 0.14, { type: 'sine', gain: 0.06, delay: 0.07 })
}

export function sfxUrgentTick(): void {
  tone(1046.5, 0.055, { type: 'square', gain: 0.03 })
}

export function sfxChat(): void {
  tone(784, 0.06, { type: 'sine', gain: 0.045, endFreq: 1046 })
}

export function sfxSettle(win: boolean): void {
  if (win) {
    tone(523.25, 0.16, { type: 'triangle', gain: 0.075, delay: 0 })
    tone(659.25, 0.16, { type: 'triangle', gain: 0.075, delay: 0.1 })
    tone(783.99, 0.18, { type: 'triangle', gain: 0.08, delay: 0.2 })
    tone(1046.5, 0.34, { type: 'sine', gain: 0.085, delay: 0.3 })
  } else {
    tone(392, 0.18, { type: 'sine', gain: 0.06, delay: 0 })
    tone(349.23, 0.18, { type: 'sine', gain: 0.055, delay: 0.13 })
    tone(293.66, 0.32, { type: 'sine', gain: 0.055, delay: 0.26 })
  }
}
