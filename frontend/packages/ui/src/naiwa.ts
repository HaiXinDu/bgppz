import like from './assets/naiwa/like.webp'
import think from './assets/naiwa/think.webp'
import thinkStill from './assets/naiwa/think-still.webp'
import shrug from './assets/naiwa/shrug.webp'
import shrugStill from './assets/naiwa/shrug-still.webp'
import laugh from './assets/naiwa/laugh.webp'
import laughStill from './assets/naiwa/laugh-still.webp'
import idle from './assets/naiwa/idle.webp'

// Only the stable ID travels over the wire. Media URLs always come from this bundle.
export const NAIWA_STICKERS = [
  { id: 'naiwa_like', label: '点赞', src: like, still: like, duration: 3000 },
  { id: 'naiwa_think', label: '思考', src: think, still: thinkStill, duration: 3600 },
  { id: 'naiwa_shrug', label: '摊手', src: shrug, still: shrugStill, duration: 3600 },
  { id: 'naiwa_laugh', label: '捧腹大笑', src: laugh, still: laughStill, duration: 15400 },
  { id: 'naiwa_idle', label: '发呆', src: idle, still: idle, duration: 3000 }
] as const

export type NaiwaSticker = typeof NAIWA_STICKERS[number]

export function findSticker(id: string) {
  return NAIWA_STICKERS.find(sticker => sticker.id === id)
}
