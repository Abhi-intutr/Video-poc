import type { Fact } from './types'

/** Reads an uploaded fact sheet: a JSON array of facts, or an object with a "facts" array. */
export async function readFactSheet(file: File): Promise<Fact[]> {
  let parsed: unknown
  try {
    parsed = JSON.parse(await file.text())
  } catch {
    throw new Error(`${file.name} is not valid JSON.`)
  }
  const raw = Array.isArray(parsed) ? parsed : isRecord(parsed) && Array.isArray(parsed.facts) ? parsed.facts : null
  if (!raw) throw new Error('The JSON must be an array of facts or an object with a "facts" array.')
  if (raw.length === 0) throw new Error('The fact sheet is empty.')
  const facts = raw.map(normalizeFact)
  if (new Set(facts.map((f) => f.id)).size !== facts.length) {
    throw new Error('Two facts share the same id. Give each fact a unique id.')
  }
  return facts
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value)
}

function normalizeFact(value: unknown, index: number): Fact {
  if (typeof value === 'string' && value.trim()) {
    return { id: `F${index + 1}`, fact: value.trim(), source: null, status: 'draft' }
  }
  if (!isRecord(value)) {
    throw new Error(`Fact ${index + 1} must be an object or a non-empty string.`)
  }
  const wording = typeof value.fact === 'string' ? value.fact.trim() : typeof value.text === 'string' ? value.text.trim() : ''
  if (!wording) {
    throw new Error(`Fact ${index + 1} needs a non-empty "fact" value.`)
  }
  const rawStatus = value.status
  const status: Fact['status'] = rawStatus === 'approved' || rawStatus === 'rejected' ? rawStatus : 'draft'
  const rawSource = value.source
  const source = isRecord(rawSource)
    ? {
        title: typeof rawSource.title === 'string' ? rawSource.title : null,
        section: typeof rawSource.section === 'string' ? rawSource.section : null,
        url: typeof rawSource.url === 'string' ? rawSource.url : null,
      }
    : typeof rawSource === 'string'
      ? { title: rawSource, section: null, url: null }
      : null
  return {
    id: typeof value.id === 'string' && value.id.trim() ? value.id.trim() : `F${index + 1}`,
    fact: wording,
    source,
    status,
  }
}
