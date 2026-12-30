import { useState } from 'react'
import type { CreateJobInput, Job } from '../types'

interface Props {
  job: Job | null
  busy: boolean
  onCreate: (input: CreateJobInput) => void
  onNew: () => void
  /** One click from topic to MP4: with a new topic, or for the open job. */
  onGenerate: (input?: CreateJobInput) => void
}

const SAMPLE: CreateJobInput = {
  topic_description:
    'How employees can work out whether the POSH Act applies to their organisation, and which committee handles complaints.',
  learning_objective: 'Decide whether your workplace needs an Internal Committee or relies on the Local Committee.',
  role: 'employee',
}

export default function InputsStep({ job, busy, onCreate, onNew, onGenerate }: Props) {
  const [form, setForm] = useState<CreateJobInput>({ topic_description: '', learning_objective: '', role: 'employee' })

  if (job) {
    return (
      <section className="card">
        <h2>Job {job.id}</h2>
        <dl className="kv">
          <dt>Learning objective</dt>
          <dd>{job.learning_objective}</dd>
          <dt>Description</dt>
          <dd>{job.topic_description}</dd>
          <dt>Role (audience)</dt>
          <dd>{job.role}</dd>
        </dl>
        <details>
          <summary>Activity log</summary>
          <ul className="log">
            {job.log.map((l, i) => (
              <li key={i}>{l}</li>
            ))}
          </ul>
        </details>
        <div className="actions">
          <button className="primary" disabled={busy} onClick={() => onGenerate()}>
            Generate video
          </button>
          <button onClick={onNew}>Start a new job</button>
        </div>
      </section>
    )
  }

  const valid = form.topic_description.trim() && form.learning_objective.trim() && form.role.trim()

  return (
    <section className="card">
      <h2>What should the video teach?</h2>
      <p className="muted">One video is made per learning objective.</p>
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
          placeholder="The topic, for context and audience only. It is not a source of facts."
        />
      </label>
      <label>
        Role
        <input
          maxLength={100}
          value={form.role}
          onChange={(e) => setForm({ ...form, role: e.target.value })}
          placeholder="employee"
        />
      </label>
      <div className="actions">
        <button className="primary" disabled={busy || !valid} onClick={() => onGenerate(form)}>
          Generate video
        </button>
        <button disabled={busy || !valid} onClick={() => onCreate(form)}>
          Go step by step
        </button>
        <button disabled={busy} onClick={() => setForm(SAMPLE)}>
          Fill in the POSH Act sample
        </button>
      </div>
      <p className="hint">
        “Generate video” does everything in one go and uses Google and ElevenLabs credits. It approves the facts by itself, so
        check the video before you share it. “Go step by step” lets you review the facts and the script first.
      </p>
    </section>
  )
}
