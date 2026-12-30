import { useEffect, useState } from 'react'
import { readFactSheet } from '../facts'
import type { Fact, FactStatus, Job } from '../types'

interface Props {
  job: Job
  busy: boolean
  onBuild: (sourceDocuments: string) => void
  onSample: () => void
  onSave: (facts: Fact[]) => void
  onWriteScript: () => void
}

export default function FactsStep({ job, busy, onBuild, onSample, onSave, onWriteScript }: Props) {
  const [facts, setFacts] = useState<Fact[]>(job.fact_sheet)
  const [docs, setDocs] = useState('')
  const [uploadError, setUploadError] = useState<string | null>(null)
  const [uploadName, setUploadName] = useState<string | null>(null)

  // Pick up the server's version whenever the job changes (build, sample, save).
  useEffect(() => {
    setFacts(job.fact_sheet)
  }, [job.id, job.updated_at]) // eslint-disable-line react-hooks/exhaustive-deps

  const dirty = JSON.stringify(facts) !== JSON.stringify(job.fact_sheet)
  const approvedCount = facts.filter((f) => f.status === 'approved').length

  const update = (i: number, patch: Partial<Fact>) =>
    setFacts(facts.map((f, idx) => (idx === i ? { ...f, ...patch } : f)))
  const updateSource = (i: number, patch: Partial<NonNullable<Fact['source']>>) =>
    update(i, { source: { title: null, section: null, url: null, ...facts[i].source, ...patch } })

  async function uploadFactSheet(file: File) {
    setUploadError(null)
    setUploadName(null)
    try {
      setFacts(await readFactSheet(file))
      setUploadName(file.name)
    } catch (error) {
      setUploadError(error instanceof Error ? error.message : 'Could not read that JSON file.')
    }
  }

  return (
    <>
      <section className="card">
        <h2>Build the fact sheet</h2>
        <p className="muted">
          The model drafts facts with sources. Nothing reaches the script until a person approves it. Leave the box empty
          to search the web, or paste your own source text and the model will use only that.
        </p>
        <details>
          <summary>Source documents (optional)</summary>
          <textarea
            rows={6}
            maxLength={60000}
            value={docs}
            onChange={(e) => setDocs(e.target.value)}
            placeholder="Paste the text of the Act, a circular or a policy…"
          />
        </details>
        <div className="actions">
          <button className="primary" disabled={busy} onClick={() => onBuild(docs)}>
            {job.fact_sheet.length ? 'Rebuild fact sheet' : 'Build fact sheet'}
          </button>
          <button disabled={busy} onClick={onSample} title="Seven POSH Act facts from the design doc's Appendix B">
            Load Appendix B sample facts
          </button>
        </div>
        <div className="upload-box">
          <label htmlFor="fact-sheet-upload">Or upload a JSON fact sheet</label>
          <input
            id="fact-sheet-upload"
            type="file"
            accept="application/json,.json"
            disabled={busy}
            onChange={(e) => {
              const file = e.target.files?.[0]
              if (file) void uploadFactSheet(file)
              e.currentTarget.value = ''
            }}
          />
          <p className="hint">Upload first, review the rows, then click <strong>Save facts</strong>. Uploaded JSON has no 40-fact limit and does not call Gemini.</p>
          {uploadName && <p className="hint okc">Loaded {uploadName}. Save the facts below to use them.</p>}
          {uploadError && <p className="hint badc">{uploadError}</p>}
        </div>
        {job.fact_sheet.length > 0 && (
          <p className="hint">Rebuilding replaces the facts below and throws away any script written from them.</p>
        )}
      </section>

      {job.fact_notes && (job.fact_notes.gaps.length > 0 || job.fact_notes.conflicts.length > 0 || job.fact_notes.notes_for_reviewer.length > 0) && (
        <section className="card warn">
          <h3>For the reviewer</h3>
          <NoteList title="Gaps: facts the model could not source" items={job.fact_notes.gaps} />
          <NoteList title="Conflicts" items={job.fact_notes.conflicts} />
          <NoteList title="Notes" items={job.fact_notes.notes_for_reviewer} />
          <p className="hint">Add a fact by hand below if you can source one of the gaps.</p>
        </section>
      )}

      {job.grounding_sources.length > 0 && (
        <section className="card">
          <h3>Pages the search used</h3>
          <p className="muted">
            Check each fact against its source before approving. The source URL on a fact comes from the model, so open
            it and confirm it. These links are what the search actually returned.
          </p>
          <ul className="sources">
            {job.grounding_sources.map((s) => (
              <li key={s.uri}>
                <a href={s.uri} target="_blank" rel="noreferrer">
                  {s.title}
                </a>
              </li>
            ))}
          </ul>
        </section>
      )}

      {facts.length > 0 && (
        <section className="card">
          <div className="row-between">
            <h2>Review facts</h2>
            <span className="muted">
              {approvedCount} of {facts.length} approved
            </span>
          </div>
          <table className="facts">
            <thead>
              <tr>
                <th>ID</th>
                <th>Fact</th>
                <th>Source</th>
                <th>Status</th>
                <th />
              </tr>
            </thead>
            <tbody>
              {facts.map((f, i) => (
                <tr key={f.id ?? `new-${i}`} className={`fact-${f.status}`}>
                  <td className="id">{f.id ?? 'new'}</td>
                  <td>
                    <textarea rows={3} value={f.fact} maxLength={1000} onChange={(e) => update(i, { fact: e.target.value })} />
                    {f.conditions && <p className="hint">Conditions: {f.conditions.join('; ')}</p>}
                    {f.in_force === 'no' && <p className="hint badc">Not current law (history or a proposal)</p>}
                    {f.in_force === 'unverified' && <p className="hint badc">Not verified as current law</p>}
                  </td>
                  <td className="src">
                    <input
                      placeholder="Title"
                      value={f.source?.title ?? ''}
                      onChange={(e) => updateSource(i, { title: e.target.value })}
                    />
                    <input
                      placeholder="Section"
                      value={f.source?.section ?? ''}
                      onChange={(e) => updateSource(i, { section: e.target.value })}
                    />
                    <input
                      placeholder="URL"
                      value={f.source?.url ?? ''}
                      onChange={(e) => updateSource(i, { url: e.target.value })}
                    />
                    {f.source?.url && /^https?:\/\//.test(f.source.url) && (
                      <a href={f.source.url} target="_blank" rel="noreferrer">
                        open source ↗
                      </a>
                    )}
                  </td>
                  <td>
                    <select value={f.status} onChange={(e) => update(i, { status: e.target.value as FactStatus })}>
                      <option value="draft">draft</option>
                      <option value="approved">approved</option>
                      <option value="rejected">rejected</option>
                    </select>
                  </td>
                  <td>
                    <button className="icon" title="Remove" onClick={() => setFacts(facts.filter((_, idx) => idx !== i))}>
                      ✕
                    </button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
          <div className="actions">
            <button
              onClick={() =>
                setFacts([...facts, { id: null, fact: '', source: { title: null, section: null, url: null }, status: 'draft', conditions: null, in_force: null }])
              }
            >
              Add a fact
            </button>
            <button onClick={() => setFacts(facts.map((f) => (f.status === 'draft' ? { ...f, status: 'approved' } : f)))}>
              Approve all drafts
            </button>
            <button className="primary" disabled={busy || !dirty || facts.some((f) => !f.fact.trim())} onClick={() => onSave(facts)}>
              Save facts
            </button>
          </div>
          <p className="hint">
            Approving all drafts is a shortcut for this PoC. In real use, check each fact against its source first.
            Changing any fact discards the current script.
          </p>
          <div className="actions">
            <button className="primary" disabled={busy || dirty || approvedCount === 0} onClick={onWriteScript}>
              Write script from {approvedCount} approved fact{approvedCount === 1 ? '' : 's'} →
            </button>
            {dirty && <span className="muted">Save your changes first.</span>}
          </div>
        </section>
      )}
    </>
  )
}

function NoteList({ title, items }: { title: string; items: string[] }) {
  if (items.length === 0) return null
  return (
    <>
      <h4>{title}</h4>
      <ul>
        {items.map((it, i) => (
          <li key={i}>{it}</li>
        ))}
      </ul>
    </>
  )
}
