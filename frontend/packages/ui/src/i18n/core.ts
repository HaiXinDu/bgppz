import { ref } from 'vue'
import { EN_PHRASES } from './en'
import { S2T_PAIRS, ZH_TW_FULL, ZH_TW_PHRASES } from './zh-tw'

export const LOCALES = [
  { code: 'zh-CN', label: '简体中文', short: '简体中文', htmlLang: 'zh-CN' },
  { code: 'zh-TW', label: '繁體中文', short: '繁體中文', htmlLang: 'zh-TW' },
  { code: 'en', label: 'English', short: 'English', htmlLang: 'en' }
] as const

export type Locale = (typeof LOCALES)[number]['code']

const STORAGE_KEY = 'wz_locale'
const LOCALE_CODES: readonly string[] = LOCALES.map((item) => item.code)
const HAN_RE = /[\u3400-\u9fff]/

function readInitialLocale(): Locale {
  if (typeof window === 'undefined') return 'zh-CN'
  try {
    const saved = window.localStorage.getItem(STORAGE_KEY)
    if (saved && LOCALE_CODES.includes(saved)) return saved as Locale
  } catch {
    // Storage can be unavailable in private mode or sandboxed frames.
  }
  return 'zh-CN'
}

export const locale = ref<Locale>(readInitialLocale())

const enMap = new Map<string, string>(Object.entries(EN_PHRASES))
const enByFirst = new Map<string, string[]>()
for (const key of enMap.keys()) {
  const bucket = enByFirst.get(key[0]) ?? []
  bucket.push(key)
  enByFirst.set(key[0], bucket)
}
for (const bucket of enByFirst.values()) bucket.sort((a, b) => b.length - a.length)

const twFullMap = new Map<string, string>(Object.entries(ZH_TW_FULL))
const twPhraseMap = new Map<string, string>(Object.entries(ZH_TW_PHRASES))
const twPhraseByFirst = new Map<string, string[]>()
for (const key of twPhraseMap.keys()) {
  if (key.length < 2) continue
  const bucket = twPhraseByFirst.get(key[0]) ?? []
  bucket.push(key)
  twPhraseByFirst.set(key[0], bucket)
}
for (const bucket of twPhraseByFirst.values()) bucket.sort((a, b) => b.length - a.length)

const s2t = new Map<string, string>()
for (let i = 0; i + 1 < S2T_PAIRS.length; i += 2) {
  s2t.set(S2T_PAIRS[i], S2T_PAIRS[i + 1])
}

const EN_PUNCT: Record<string, string> = {
  '，': ', ',
  '。': '. ',
  '、': ', ',
  '；': '; ',
  '：': ': ',
  '！': '! ',
  '？': '? ',
  '（': ' (',
  '）': ') ',
  '【': ' [',
  '】': '] ',
  '「': '“',
  '」': '”',
  '《': '"',
  '》': '"',
  '％': '%',
  '～': '~',
  '－': '-'
}
const EN_PUNCT_RE = /[，。、；：！？（）【】「」《》％～－]/g

function polishEnglish(input: string): string {
  return input
    .replace(EN_PUNCT_RE, (mark) => EN_PUNCT[mark] ?? mark)
    .replace(/ +/g, ' ')
    .trim()
}

function translateEnglish(core: string): string {
  if (enMap.has(core)) return enMap.get(core)!
  let out = ''
  let i = 0
  while (i < core.length) {
    const bucket = enByFirst.get(core[i])
    let matched = false
    if (bucket) {
      for (const key of bucket) {
        if (!core.startsWith(key, i)) continue
        // Single-character words are only safe between non-Chinese boundaries,
        // e.g. "8 款" or "6 红 1 蓝", never inside a longer Chinese word.
        if (key.length === 1) {
          const before = i === 0 ? '' : core[i - 1]
          const after = i + 1 >= core.length ? '' : core[i + 1]
          if ((before && HAN_RE.test(before)) || (after && HAN_RE.test(after))) continue
        }
        out += enMap.get(key)!
        i += key.length
        matched = true
        break
      }
    }
    if (!matched) {
      out += core[i]
      i += 1
    }
  }
  return polishEnglish(out)
}

function translateTraditional(core: string): string {
  if (twFullMap.has(core)) return twFullMap.get(core)!
  let out = ''
  let i = 0
  while (i < core.length) {
    const bucket = twPhraseByFirst.get(core[i])
    let matched = false
    if (bucket) {
      for (const key of bucket) {
        if (core.startsWith(key, i)) {
          out += twPhraseMap.get(key)!
          i += key.length
          matched = true
          break
        }
      }
    }
    if (!matched) {
      const ch = core[i]
      out += s2t.get(ch) ?? ch
      i += 1
    }
  }
  return out
}

function translateCore(core: string, target: Locale): string {
  if (target === 'en') return translateEnglish(core)
  if (target === 'zh-TW') return translateTraditional(core)
  return core
}

/** Translate a plain string while keeping its leading/trailing whitespace. */
export function translate(raw: string, target: Locale = locale.value): string {
  if (target === 'zh-CN' || !raw) return raw
  const match = raw.match(/^(\s*)([\s\S]*?)(\s*)$/)
  if (!match) return raw
  const [, lead, body, trail] = match
  if (!body) return raw
  const core = body.replace(/\s+/g, ' ').trim()
  if (!core || !HAN_RE.test(core)) return raw
  const out = translateCore(core, target)
  if (out === core) return raw
  return lead + out + trail
}

/* ------------------------------------------------------------------ */
/* Runtime DOM localization                                            */
/* ------------------------------------------------------------------ */

const TRANSLATABLE_ATTRS = ['placeholder', 'title', 'aria-label', 'alt'] as const
type TranslatableAttr = (typeof TRANSLATABLE_ATTRS)[number]
const ATTR_SET = new Set<string>(TRANSLATABLE_ATTRS)
const SKIP_TAGS = new Set(['SCRIPT', 'STYLE', 'NOSCRIPT', 'TEMPLATE'])
const SKIP_SELECTOR = '[data-no-i18n], [translate="no"], .wz-lang-switch'

interface AttrState {
  orig: string
  applied: string
}

let observer: MutationObserver | null = null
let started = false
let busy = false

const origText = new WeakMap<Text, string>()
const appliedText = new WeakMap<Text, string>()
const touchedText = new Set<Text>()
const attrStates = new WeakMap<Element, Map<string, AttrState>>()
const touchedEls = new Set<Element>()

function isSkippedElement(el: Element): boolean {
  if (SKIP_TAGS.has(el.tagName.toUpperCase())) return true
  return el.closest(SKIP_SELECTOR) !== null
}

function parentIsSkipped(node: Text): boolean {
  const el = node.parentElement
  if (!el) return true
  if (SKIP_TAGS.has(el.tagName.toUpperCase())) return true
  return el.closest(SKIP_SELECTOR) !== null
}

function handleText(node: Text) {
  const target = locale.value
  if (target === 'zh-CN') return
  if (parentIsSkipped(node)) return
  const current = node.nodeValue ?? ''
  if (current === appliedText.get(node)) return
  const next = translate(current, target)
  if (next === current) {
    origText.set(node, current)
    if (appliedText.has(node)) {
      appliedText.delete(node)
      touchedText.delete(node)
    }
    return
  }
  origText.set(node, current)
  appliedText.set(node, next)
  touchedText.add(node)
  node.nodeValue = next
}

function handleAttr(el: Element, name: string) {
  const target = locale.value
  if (target === 'zh-CN') return
  if (!ATTR_SET.has(name)) return
  const current = el.getAttribute(name)
  if (current === null) return
  let state = attrStates.get(el)
  const prev = state?.get(name)
  if (prev && current === prev.applied) return
  if (isSkippedElement(el)) return
  const next = translate(current, target)
  if (next === current) {
    if (state && prev) {
      state.delete(name)
      if (!state.size) {
        attrStates.delete(el)
        touchedEls.delete(el)
      }
    }
    return
  }
  if (!state) {
    state = new Map()
    attrStates.set(el, state)
  }
  state.set(name, { orig: current, applied: next })
  touchedEls.add(el)
  el.setAttribute(name, next)
}

function processNode(node: Node) {
  if (node.nodeType === Node.TEXT_NODE) {
    handleText(node as Text)
    return
  }
  if (node.nodeType !== Node.ELEMENT_NODE) return
  const el = node as Element
  if (isSkippedElement(el)) return
  for (const name of TRANSLATABLE_ATTRS) {
    if (el.hasAttribute(name)) handleAttr(el, name)
  }
  for (let child = el.firstChild; child; child = child.nextSibling) {
    processNode(child)
  }
}

function restoreAll() {
  for (const node of touchedText) {
    const original = origText.get(node)
    if (original !== undefined && node.isConnected && node.nodeValue === appliedText.get(node)) {
      node.nodeValue = original
    }
    appliedText.delete(node)
  }
  touchedText.clear()
  for (const el of touchedEls) {
    const state = attrStates.get(el)
    if (!state) continue
    if (el.isConnected) {
      for (const [name, entry] of state) {
        if (el.getAttribute(name) === entry.applied) el.setAttribute(name, entry.orig)
      }
    }
    attrStates.delete(el)
  }
  touchedEls.clear()
}

function refreshDocument() {
  if (typeof document === 'undefined') return
  busy = true
  try {
    restoreAll()
    if (locale.value !== 'zh-CN') processNode(document.documentElement)
  } finally {
    observer?.takeRecords()
    busy = false
  }
  if (typeof document !== 'undefined') {
    const meta = LOCALES.find((item) => item.code === locale.value)
    if (meta) document.documentElement.lang = meta.htmlLang
  }
}

function onMutations(records: MutationRecord[]) {
  if (busy || locale.value === 'zh-CN') return
  busy = true
  try {
    for (const record of records) {
      if (record.type === 'characterData') {
        if (record.target.nodeType === Node.TEXT_NODE) handleText(record.target as Text)
      } else if (record.type === 'childList') {
        record.addedNodes.forEach(processNode)
      } else if (record.type === 'attributes' && record.attributeName) {
        handleAttr(record.target as Element, record.attributeName)
      }
    }
  } finally {
    observer?.takeRecords()
    busy = false
  }
}

function onStorage(event: StorageEvent) {
  if (event.key !== STORAGE_KEY || !event.newValue) return
  if (!LOCALE_CODES.includes(event.newValue) || event.newValue === locale.value) return
  locale.value = event.newValue as Locale
  refreshDocument()
}

/** Start the runtime DOM localization layer. Call once after mounting the app. */
export function initI18n() {
  if (typeof window === 'undefined' || typeof document === 'undefined') return
  if (started) {
    refreshDocument()
    return
  }
  started = true
  observer = new MutationObserver(onMutations)
  observer.observe(document.documentElement, {
    subtree: true,
    childList: true,
    characterData: true,
    attributes: true,
    attributeFilter: [...TRANSLATABLE_ATTRS]
  })
  window.addEventListener('storage', onStorage)
  refreshDocument()
}

export function setLocale(next: Locale) {
  if (!LOCALE_CODES.includes(next) || next === locale.value) return
  locale.value = next
  try {
    window.localStorage.setItem(STORAGE_KEY, next)
  } catch {
    // Ignore persistence failures; the switch still applies for this session.
  }
  if (started) refreshDocument()
  else {
    const meta = LOCALES.find((item) => item.code === next)
    if (meta && typeof document !== 'undefined') document.documentElement.lang = meta.htmlLang
  }
}

/** Exposed for tests: force a full retranslation of the current document. */
export function refreshI18n() {
  if (started) refreshDocument()
}
