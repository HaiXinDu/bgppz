import type { SwapView, TableView } from './game'

export type DdzzGameMode = 'CLASSIC' | 'NO_SHUFFLE'

export interface DealVerificationReport {
  ok: boolean
  tableId: number
  roundNo: number
  gameMode: DdzzGameMode
  seedCommit: string
  serverSeed: string
  computedCommit: string
  commitValid: boolean
  preLockedCommit: string | null
  preLockedMatch: boolean | null
  bottomMatch: boolean
  allSeatsMatch: boolean
  seatMatches: boolean[]
  recomputedHands: string[][]
  recomputedBottom: string[]
  swaps: SwapView[]
  error?: string
}

const SUITS = ['S', 'H', 'C', 'D'] as const
const RANKS = ['3', '4', '5', '6', '7', '8', '9', '10', 'J', 'Q', 'K', 'A', '2'] as const
const NO_SHUFFLE_CHUNK_MIN = 4
const NO_SHUFFLE_CHUNK_MAX = 6
const NO_SHUFFLE_LIGHT_SWAPS = 10

const SHA256_K = new Uint32Array([
  0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5,
  0xd807aa98, 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174,
  0xe49b69c1, 0xefbe4786, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
  0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7, 0xc6e00bf3, 0xd5a79147, 0x06ca6351, 0x14292967,
  0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85,
  0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3, 0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070,
  0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
  0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208, 0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2
])

const SHA256_H0 = new Uint32Array([
  0x6a09e667, 0xbb67ae85, 0x3c6ef372, 0xa54ff53a,
  0x510e527f, 0x9b05688c, 0x1f83d9ab, 0x5be0cd19
])

function rotr(value: number, bits: number): number {
  return (value >>> bits) | (value << (32 - bits))
}

export function sha256(data: Uint8Array): Uint8Array {
  const bitLen = data.length * 8
  const paddedLen = Math.ceil((data.length + 9) / 64) * 64
  const padded = new Uint8Array(paddedLen)
  padded.set(data, 0)
  padded[data.length] = 0x80
  const view = new DataView(padded.buffer)
  view.setUint32(paddedLen - 8, Math.floor(bitLen / 0x100000000), false)
  view.setUint32(paddedLen - 4, bitLen >>> 0, false)

  const h = new Uint32Array(SHA256_H0)
  const w = new Uint32Array(64)

  for (let offset = 0; offset < paddedLen; offset += 64) {
    for (let i = 0; i < 16; i++) {
      w[i] = view.getUint32(offset + i * 4, false)
    }
    for (let i = 16; i < 64; i++) {
      const s0 = rotr(w[i - 15], 7) ^ rotr(w[i - 15], 18) ^ (w[i - 15] >>> 3)
      const s1 = rotr(w[i - 2], 17) ^ rotr(w[i - 2], 19) ^ (w[i - 2] >>> 10)
      w[i] = (w[i - 16] + s0 + w[i - 7] + s1) >>> 0
    }

    let a = h[0]
    let b = h[1]
    let c = h[2]
    let d = h[3]
    let e = h[4]
    let f = h[5]
    let g = h[6]
    let hh = h[7]

    for (let i = 0; i < 64; i++) {
      const s1 = rotr(e, 6) ^ rotr(e, 11) ^ rotr(e, 25)
      const ch = (e & f) ^ (~e & g)
      const temp1 = (hh + s1 + ch + SHA256_K[i] + w[i]) >>> 0
      const s0 = rotr(a, 2) ^ rotr(a, 13) ^ rotr(a, 22)
      const maj = (a & b) ^ (a & c) ^ (b & c)
      const temp2 = (s0 + maj) >>> 0

      hh = g
      g = f
      f = e
      e = (d + temp1) >>> 0
      d = c
      c = b
      b = a
      a = (temp1 + temp2) >>> 0
    }

    h[0] = (h[0] + a) >>> 0
    h[1] = (h[1] + b) >>> 0
    h[2] = (h[2] + c) >>> 0
    h[3] = (h[3] + d) >>> 0
    h[4] = (h[4] + e) >>> 0
    h[5] = (h[5] + f) >>> 0
    h[6] = (h[6] + g) >>> 0
    h[7] = (h[7] + hh) >>> 0
  }

  const out = new Uint8Array(32)
  const outView = new DataView(out.buffer)
  for (let i = 0; i < 8; i++) {
    outView.setUint32(i * 4, h[i], false)
  }
  return out
}

export function hmacSha256(key: Uint8Array, message: Uint8Array): Uint8Array {
  const blockSize = 64
  const normalizedKey = key.length > blockSize ? sha256(key) : key
  const oPad = new Uint8Array(blockSize)
  const iPad = new Uint8Array(blockSize)
  for (let i = 0; i < blockSize; i++) {
    const k = i < normalizedKey.length ? normalizedKey[i] : 0
    oPad[i] = k ^ 0x5c
    iPad[i] = k ^ 0x36
  }
  const inner = new Uint8Array(blockSize + message.length)
  inner.set(iPad, 0)
  inner.set(message, blockSize)
  const innerHash = sha256(inner)

  const outer = new Uint8Array(blockSize + innerHash.length)
  outer.set(oPad, 0)
  outer.set(innerHash, blockSize)
  return sha256(outer)
}

export function hexToBytes(hex: string): Uint8Array {
  const clean = hex.trim()
  if (clean.length === 0 || clean.length % 2 !== 0 || !/^[0-9a-fA-F]+$/.test(clean)) {
    throw new Error('种子格式非法')
  }
  const out = new Uint8Array(clean.length / 2)
  for (let i = 0; i < out.length; i++) {
    out[i] = parseInt(clean.slice(i * 2, i * 2 + 2), 16)
  }
  return out
}

export function bytesToHex(bytes: Uint8Array): string {
  return Array.from(bytes, (b) => b.toString(16).padStart(2, '0')).join('')
}

class DeterministicRandom {
  private readonly seed: Uint8Array
  private counter = 0
  private block: Uint8Array = new Uint8Array(32)
  private offset = 32

  constructor(seed: Uint8Array) {
    this.seed = seed.slice()
  }

  private refill() {
    const input = new Uint8Array(this.seed.length + 8)
    input.set(this.seed, 0)
    const view = new DataView(input.buffer)
    view.setBigUint64(this.seed.length, BigInt(this.counter++), false)
    this.block = sha256(input)
    this.offset = 0
  }

  private nextInt32(): number {
    if (this.offset + 4 > 32) {
      this.refill()
    }
    const view = new DataView(this.block.buffer, this.block.byteOffset + this.offset, 4)
    this.offset += 4
    return view.getInt32(0, false)
  }

  nextInt(bound: number): number {
    if (bound <= 0) {
      throw new Error('bound must be positive')
    }
    let bits = 0
    let value = 0
    do {
      bits = this.nextInt32() >>> 1
      value = bits % bound
    } while (((bits - value + (bound - 1)) | 0) < 0)
    return value
  }
}

function cardOrder(code: string): number {
  if (code === 'JB') return 16 * 1000 + 'J'.charCodeAt(0)
  if (code === 'JR') return 17 * 1000 + 'J'.charCodeAt(0)
  const suit = code.charCodeAt(0)
  const rankText = code.slice(1)
  const rankMap: Record<string, number> = { J: 11, Q: 12, K: 13, A: 14, '2': 15 }
  const rank = rankMap[rankText] ?? Number(rankText)
  return rank * 1000 + suit
}

function sortCards(cards: string[]): string[] {
  return [...cards].sort((a, b) => cardOrder(a) - cardOrder(b))
}

function sameMultiset(a: string[], b: string[]): boolean {
  if (a.length !== b.length) return false
  const sa = [...a].sort()
  const sb = [...b].sort()
  return sa.every((val, idx) => val === sb[idx])
}

function fisherYates<T>(arr: T[], rng: DeterministicRandom): void {
  for (let i = arr.length - 1; i > 0; i--) {
    const j = rng.nextInt(i + 1)
    ;[arr[i], arr[j]] = [arr[j], arr[i]]
  }
}

export function shuffleNoShuffle(rng: DeterministicRandom): string[] {
  const ordered: string[] = []
  for (const rank of RANKS) {
    const group = SUITS.map((s) => `${s}${rank}`)
    fisherYates(group, rng)
    ordered.push(...group)
  }
  const jokers = ['JB', 'JR']
  fisherYates(jokers, rng)
  ordered.push(...jokers)

  const chunks: string[][] = []
  let idx = 0
  while (idx < ordered.length) {
    const rem = ordered.length - idx
    const size =
      rem <= NO_SHUFFLE_CHUNK_MAX
        ? rem
        : NO_SHUFFLE_CHUNK_MIN + rng.nextInt(NO_SHUFFLE_CHUNK_MAX - NO_SHUFFLE_CHUNK_MIN + 1)
    chunks.push(ordered.slice(idx, idx + size))
    idx += size
  }

  fisherYates(chunks, rng)
  const flat = chunks.flat()

  const cut = rng.nextInt(flat.length)
  const deck: string[] = new Array(flat.length)
  for (let i = 0; i < flat.length; i++) {
    deck[i] = flat[(cut + i) % flat.length]
  }

  for (let k = 0; k < NO_SHUFFLE_LIGHT_SWAPS; k++) {
    const a = rng.nextInt(deck.length)
    const b = rng.nextInt(deck.length)
    ;[deck[a], deck[b]] = [deck[b], deck[a]]
  }
  return deck
}

export function replayDeal(
  serverSeedHex: string,
  tableId: number,
  roundNo: number,
  swaps: SwapView[] = [],
  gameMode: DdzzGameMode = 'CLASSIC'
): { computedCommit: string; hands: string[][]; bottom: string[] } {
  const seedBytes = hexToBytes(serverSeedHex)
  const computedCommit = bytesToHex(sha256(seedBytes))
  const deckSeed = hmacSha256(seedBytes, new TextEncoder().encode(`${tableId}:${roundNo}`))

  const rng = new DeterministicRandom(deckSeed)
  let deck: string[]
  if (gameMode === 'NO_SHUFFLE') {
    deck = shuffleNoShuffle(rng)
  } else {
    deck = []
    for (const suit of SUITS) {
      for (const rank of RANKS) {
        deck.push(`${suit}${rank}`)
      }
    }
    deck.push('JB', 'JR')
    fisherYates(deck, rng)
  }

  const hands = [deck.slice(0, 17), deck.slice(17, 34), deck.slice(34, 51)]
  const bottom = deck.slice(51, 54)

  for (const swap of swaps) {
    const target = hands[swap.targetSeat]
    const outIdx = target ? target.indexOf(swap.targetOut) : -1
    if (outIdx < 0) {
      throw new Error(`复盘失败：座位 ${swap.targetSeat} 缺少 ${swap.targetOut}`)
    }
    target.splice(outIdx, 1, swap.donorIn)

    const donorPool = swap.donorSeat >= 0 ? hands[swap.donorSeat] : bottom
    const inIdx = donorPool ? donorPool.indexOf(swap.donorIn) : -1
    if (inIdx < 0) {
      throw new Error(`复盘失败：置换来源缺少 ${swap.donorIn}`)
    }
    donorPool.splice(inIdx, 1, swap.targetOut)
  }

  return {
    computedCommit,
    hands: hands.map(sortCards),
    bottom: sortCards(bottom)
  }
}

export function verifyTableDeal(
  view: TableView,
  preLockedCommit: string | null = null
): DealVerificationReport {
  const seedCommit = view.seedCommit ?? ''
  const serverSeed = view.serverSeed ?? ''
  const roundNo = view.roundNo ?? 1
  const swaps = view.swaps ?? []
  const gameMode: DdzzGameMode = view.gameMode === 'NO_SHUFFLE' ? 'NO_SHUFFLE' : 'CLASSIC'

  if (!seedCommit || !serverSeed) {
    return {
      ok: false,
      tableId: view.tableId,
      roundNo,
      gameMode,
      seedCommit,
      serverSeed,
      computedCommit: '',
      commitValid: false,
      preLockedCommit,
      preLockedMatch: preLockedCommit ? false : null,
      bottomMatch: false,
      allSeatsMatch: false,
      seatMatches: [false, false, false],
      recomputedHands: [[], [], []],
      recomputedBottom: [],
      swaps,
      error: '当前对局尚未揭示发牌种子，请在结算后核验'
    }
  }

  try {
    const replayed = replayDeal(serverSeed, view.tableId, roundNo, swaps, gameMode)
    const commitValid = replayed.computedCommit.toLowerCase() === seedCommit.trim().toLowerCase()
    const preLockedMatch = preLockedCommit
      ? preLockedCommit.trim().toLowerCase() === seedCommit.trim().toLowerCase()
      : null
    const bottomMatch = sameMultiset(replayed.bottom, view.bottomCards ?? [])

    const seatMatches = [0, 1, 2].map((seat) => {
      const expected = [...replayed.hands[seat]]
      if (seat === view.landlordSeat) {
        expected.push(...replayed.bottom)
      }
      const actual = [...(view.seats[seat]?.cards ?? [])]
      for (const action of view.actions ?? []) {
        if (action.type === 'PLAY' && action.seat === seat) {
          actual.push(...action.cards)
        }
      }
      return sameMultiset(expected, actual)
    })

    const allSeatsMatch = seatMatches.every(Boolean)
    const ok = commitValid && (preLockedMatch ?? true) && bottomMatch && allSeatsMatch

    return {
      ok,
      tableId: view.tableId,
      roundNo,
      gameMode,
      seedCommit,
      serverSeed,
      computedCommit: replayed.computedCommit,
      commitValid,
      preLockedCommit,
      preLockedMatch,
      bottomMatch,
      allSeatsMatch,
      seatMatches,
      recomputedHands: replayed.hands,
      recomputedBottom: replayed.bottom,
      swaps
    }
  } catch (err) {
    return {
      ok: false,
      tableId: view.tableId,
      roundNo,
      gameMode,
      seedCommit,
      serverSeed,
      computedCommit: '',
      commitValid: false,
      preLockedCommit,
      preLockedMatch: preLockedCommit ? preLockedCommit.trim().toLowerCase() === seedCommit.trim().toLowerCase() : null,
      bottomMatch: false,
      allSeatsMatch: false,
      seatMatches: [false, false, false],
      recomputedHands: [[], [], []],
      recomputedBottom: [],
      swaps,
      error: err instanceof Error ? err.message : String(err)
    }
  }
}
