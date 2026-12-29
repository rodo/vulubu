// Every locale must have exactly the keys of the English source
// (same rule as tools/check_android_strings.py for the Android app).
import { readdirSync, readFileSync } from 'node:fs'
import { dirname, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'

const dir = resolve(dirname(fileURLToPath(import.meta.url)), '../src/locales')
const SOURCE = 'en.json'

function keys(value, prefix = '') {
  if (typeof value !== 'object' || value === null) return [prefix]
  return Object.entries(value).flatMap(([key, child]) =>
    keys(child, prefix ? `${prefix}.${key}` : key),
  )
}

const load = (file) => JSON.parse(readFileSync(resolve(dir, file), 'utf8'))
const source = new Set(keys(load(SOURCE)))
let failed = false
for (const file of readdirSync(dir).filter((name) => name.endsWith('.json') && name !== SOURCE)) {
  const translated = new Set(keys(load(file)))
  const missing = [...source].filter((key) => !translated.has(key))
  const extra = [...translated].filter((key) => !source.has(key))
  for (const key of missing) console.error(`${file}: missing ${key}`)
  for (const key of extra) console.error(`${file}: not in ${SOURCE}: ${key}`)
  if (missing.length || extra.length) failed = true
}
if (failed) process.exit(1)
console.log('Locales complete.')
