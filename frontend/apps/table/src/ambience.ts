import { ref, watch } from 'vue'
import { soundMuted } from './sound'

export const scenes = ['月下江南', '竹林雅境', '长安夜市', '雪落梅庄', '桃源春色']
export const cast = ['小青', '桃花蛙', '青山先生', '蛙掌柜']
const saved = Number(localStorage.getItem('ddzz-scene'))
export const scene = ref(scenes[saved] ? saved : 0)
export const voices = ref(localStorage.getItem('ddzz-voices') === '1')
watch(scene, value => localStorage.setItem('ddzz-scene', String(value)))
watch(voices, value => localStorage.setItem('ddzz-voices', value ? '1' : '0'))

// 只读固定台词，使用本机中文语音，不发送玩家信息。
export function speak(actor: number, line: string) {
  if (!voices.value || soundMuted.value || !window.speechSynthesis) return
  const voicesCN = speechSynthesis.getVoices().filter(v => v.localService && /^zh[-_]CN/i.test(v.lang))
  if (!voicesCN.length) return
  const speech = new SpeechSynthesisUtterance(line)
  speech.voice = voicesCN[actor % voicesCN.length]
  speech.lang = 'zh-CN'
  speech.pitch = [1.14, 1.38, .78, .94][actor]
  speech.rate = [1.24, 1.12, .91, 1.04][actor]
  speech.volume = .72
  speechSynthesis.cancel()
  speechSynthesis.speak(speech)
}
watch([voices, soundMuted], () => window.speechSynthesis?.cancel())
