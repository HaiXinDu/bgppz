#!/usr/bin/env node
/**
 * i18n dictionary integrity checker for @wz/ui.
 * Verifies:
 *  1. No duplicate keys in EN_PHRASES, ZH_TW_FULL, ZH_TW_PHRASES.
 *  2. No empty or whitespace-only keys/values across all dictionaries.
 *  3. Exact 1-to-1 key parity between EN_PHRASES (en.ts) and ZH_TW_FULL (zh-tw.ts).
 *  4. Every key in ZH_TW_PHRASES has length >= 2 and exists in EN_PHRASES & ZH_TW_FULL.
 *  5. S2T_PAIRS has even length with no duplicate source characters.
 *  6. core.ts LOCALES registers zh-CN, zh-TW, and en.
 */
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import { createRequire } from 'node:module'

const __dirname = path.dirname(fileURLToPath(import.meta.url))
const frontendDir = path.resolve(__dirname, '..')
const i18nDir = path.join(frontendDir, 'packages', 'ui', 'src', 'i18n')
const require = createRequire(path.join(frontendDir, 'package.json'))
const ts = require('typescript')

const enFile = path.join(i18nDir, 'en.ts')
const twFile = path.join(i18nDir, 'zh-tw.ts')
const coreFile = path.join(i18nDir, 'core.ts')

const errors = []

function findDuplicateKeys(filePath) {
  const src = fs.readFileSync(filePath, 'utf8')
  const sf = ts.createSourceFile(filePath, src, ts.ScriptTarget.Latest, true)
  const dupes = []

  function visit(node) {
    if (ts.isVariableDeclaration(node) && ts.isIdentifier(node.name) && node.initializer && ts.isObjectLiteralExpression(node.initializer)) {
      const seen = new Set()
      for (const prop of node.initializer.properties) {
        if (ts.isPropertyAssignment(prop) && (ts.isStringLiteral(prop.name) || ts.isNoSubstitutionTemplateLiteral(prop.name))) {
          const key = prop.name.text
          if (seen.has(key)) {
            dupes.push(`${node.name.text}[${JSON.stringify(key)}]`)
          }
          seen.add(key)
        }
      }
    }
    ts.forEachChild(node, visit)
  }

  visit(sf)
  return dupes
}

function loadTsExports(filePath) {
  const src = fs.readFileSync(filePath, 'utf8')
  const js = ts.transpileModule(src, {
    compilerOptions: { module: ts.ModuleKind.CommonJS, target: ts.ScriptTarget.ES2022 }
  }).outputText
  const mod = { exports: {} }
  new Function('exports', 'module', js)(mod.exports, mod)
  return mod.exports
}

function checkDictValues(name, dict) {
  if (!dict || typeof dict !== 'object') {
    errors.push(`${name}: missing or not an object`)
    return
  }
  for (const [k, v] of Object.entries(dict)) {
    if (typeof k !== 'string' || k.trim().length === 0) {
      errors.push(`${name}: contains empty key ${JSON.stringify(k)}`)
    }
    if (typeof v !== 'string' || v.trim().length === 0) {
      errors.push(`${name}: key ${JSON.stringify(k)} has empty value ${JSON.stringify(v)}`)
    }
  }
}

// 1. Duplicate key checks
for (const [label, filePath] of [['en.ts', enFile], ['zh-tw.ts', twFile]]) {
  const dupes = findDuplicateKeys(filePath)
  if (dupes.length) {
    errors.push(`${label} has ${dupes.length} duplicate key(s): ${dupes.slice(0, 10).join(', ')}`)
  }
}

// 2. Load exported dictionaries
const enMod = loadTsExports(enFile)
const twMod = loadTsExports(twFile)

const enPhrases = enMod.EN_PHRASES
const twFull = twMod.ZH_TW_FULL
const twPhrases = twMod.ZH_TW_PHRASES
const s2tPairs = twMod.S2T_PAIRS

checkDictValues('EN_PHRASES', enPhrases)
checkDictValues('ZH_TW_FULL', twFull)
checkDictValues('ZH_TW_PHRASES', twPhrases)

// 3. Key parity between EN_PHRASES and ZH_TW_FULL
const enKeys = Object.keys(enPhrases ?? {})
const twKeys = Object.keys(twFull ?? {})
const enSet = new Set(enKeys)
const twSet = new Set(twKeys)

const missingInTw = enKeys.filter((k) => !twSet.has(k))
const extraInTw = twKeys.filter((k) => !enSet.has(k))

if (missingInTw.length) {
  errors.push(
    `ZH_TW_FULL is missing ${missingInTw.length} key(s) present in EN_PHRASES: ${missingInTw.slice(0, 10).map((k) => JSON.stringify(k)).join(', ')}`
  )
}
if (extraInTw.length) {
  errors.push(
    `EN_PHRASES is missing ${extraInTw.length} key(s) present in ZH_TW_FULL: ${extraInTw.slice(0, 10).map((k) => JSON.stringify(k)).join(', ')}`
  )
}

// 4. ZH_TW_PHRASES consistency with core.ts & master key set
for (const k of Object.keys(twPhrases ?? {})) {
  if (k.length < 2) {
    errors.push(`ZH_TW_PHRASES key ${JSON.stringify(k)} has length < 2 (ignored by core.ts; put single chars in S2T_PAIRS)`)
  }
  if (!enSet.has(k)) {
    errors.push(`ZH_TW_PHRASES key ${JSON.stringify(k)} is missing from EN_PHRASES`)
  }
  if (!twSet.has(k)) {
    errors.push(`ZH_TW_PHRASES key ${JSON.stringify(k)} is missing from ZH_TW_FULL`)
  }
}

// 5. S2T_PAIRS integrity
if (typeof s2tPairs !== 'string' || s2tPairs.length === 0) {
  errors.push('S2T_PAIRS must be a non-empty string')
} else {
  if (s2tPairs.length % 2 !== 0) {
    errors.push(`S2T_PAIRS must have even length (got ${s2tPairs.length})`)
  }
  const seenSrc = new Set()
  for (let i = 0; i + 1 < s2tPairs.length; i += 2) {
    const srcChar = s2tPairs[i]
    if (seenSrc.has(srcChar)) {
      errors.push(`S2T_PAIRS has duplicate source character ${JSON.stringify(srcChar)}`)
    }
    seenSrc.add(srcChar)
  }
}

// 6. Verify core.ts declares expected locales
const coreSrc = fs.readFileSync(coreFile, 'utf8')
for (const code of ['zh-CN', 'zh-TW', 'en']) {
  if (!coreSrc.includes(`code: '${code}'`) && !coreSrc.includes(`code: "${code}"`)) {
    errors.push(`core.ts LOCALES is missing locale ${code}`)
  }
}

if (errors.length > 0) {
  console.error(`[check-i18n] FAILED with ${errors.length} issue(s):`)
  for (const err of errors) {
    console.error(`  - ${err}`)
  }
  process.exit(1)
}

console.log(
  `[check-i18n] OK: ${enKeys.length} aligned keys (EN_PHRASES === ZH_TW_FULL), ` +
    `${Object.keys(twPhrases).length} ZH_TW_PHRASES, ${s2tPairs.length / 2} S2T pairs, 0 empty values.`
)
