import { useState } from 'react'
import { readFactSheet } from '../facts'
import type { CreateVideoInput, Fact } from '../types'

interface Props {
  busy: boolean
  /** Resolves to true when the video was started. */
  onGenerate: (input: CreateVideoInput) => Promise<boolean>
}

const EMPTY = { learning_objective: '', topic_description: '', role: 'employee' }

export default function NewVideoForm({ busy, onGenerate }: Props) {
  const [form, setForm] = useState(EMPTY)
  const [sheet, setSheet] = useState<{ name: string; facts: Fact[] } | null>(null)
  const [fileError, setFileError] = useState<string | null>(null)

  async function upload(file: File) {
    setSheet(null)
    setFileError(null)
    try {
      setSheet({ name: file.name, facts: await readFactSheet(file) })
    } catch (e) {
      setFileError(e instanceof Error ? e.message : 'Could not read that file.')
    }
  }

  const used = sheet?.facts.filter((f) => f.status !== 'rejected') ?? []
  const usable = used.length
  const notInForce = used.filter((f) => f.in_force === 'no').length
  const unverified = used.filter((f) => f.in_force === 'unverified').length
  const rejected = (sheet?.facts.length ?? 0) - usable
  const valid = form.learning_objective.trim() && form.topic_description.trim() && form.role.trim() && usable > 0

  return (
    <form
      className="card"
      onSubmit={async (e) => {
        e.preventDefault()
        if (!sheet || !valid || busy) return
        if (await onGenerate({ ...form, facts: sheet.facts })) {
          setForm(EMPTY)
          setSheet(null)
        }
      }}
    >
      <h2>New video</h2>
      <p className="muted">One learning object makes one video of about a minute, from illustrations and a voice.</p>
      <label>
        Learning objective
        <textarea
          rows={2}
          maxLength={500}
          value={form.learning_objective}
          onChange={(e) => setForm({ ...form, learning_objective: e.target.value })}
          placeholder="What the learner should be able to do after watching"
        />
      </label>
      <label>
        Description
        <textarea
          rows={3}
          maxLength={2000}
          value={form.topic_description}
          onChange={(e) => setForm({ ...form, topic_description: e.target.value })}
          placeholder="What the topic is about"
        />
      </label>
      <label>
        Role
        <input maxLength={100} value={form.role} onChange={(e) => setForm({ ...form, role: e.target.value })} />
      </label>
      <label>
        Fact sheet (JSON)
        <input
          type="file"
          accept="application/json,.json"
          onChange={(e) => {
            const file = e.target.files?.[0]
            e.target.value = ''
            if (file) void upload(file)
          }}
        />
      </label>
      {sheet && (
        <p className="hint" role="status">
          {sheet.name}: {usable} {usable === 1 ? 'fact' : 'facts'} will be used
          {rejected > 0 && `, ${rejected} marked rejected left out`}.
        </p>
      )}
      {(notInForce > 0 || unverified > 0) && (
        <p className="hint">
          {[
            notInForce > 0 && `${notInForce} not current law (used only as history or proposals)`,
            unverified > 0 && `${unverified} not verified as current (check them before you publish)`,
          ].filter(Boolean).join('; ')}
          .
        </p>
      )}
      {fileError && <p className="hint badc" role="alert">{fileError}</p>}
      <div className="actions">
        <button className="primary" type="submit" disabled={busy || !valid}>
          Generate video
        </button>
        <span className="hint">Approves these facts and uses Google and ElevenLabs credits.</span>
      </div>
    </form>
  )
}
