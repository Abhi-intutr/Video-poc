import type { Job, Scene } from '../types'

interface Props {
  job: Job
  busy: boolean
  onWrite: () => void
  onGoCheck: () => void
  onGoFacts: () => void
}

export default function ScriptStep({ job, busy, onWrite, onGoCheck, onGoFacts }: Props) {
  const script = job.script
  const approved = job.fact_sheet.filter((f) => f.status === 'approved').length
  const factText = (id: string) => job.fact_sheet.find((f) => f.id === id)?.fact ?? 'Not in the fact sheet'

  return (
    <>
      <section className="card">
        <h2>Write the script</h2>
        <p className="muted">
          Prompt 1 writes 75 to 140 words for a 30 to 60 second video over 4 to 12 scenes, using only the {approved} approved fact
          {approved === 1 ? '' : 's'}. If the code checks find problems, the script goes back to the model with the
          specific errors, at most twice.
        </p>
        <div className="actions">
          <button className="primary" disabled={busy || approved === 0} onClick={onWrite}>
            {script ? 'Write it again' : 'Write script'}
          </button>
          {approved === 0 && <span className="muted">Approve at least one fact first.</span>}
        </div>
      </section>

      {script?.status === 'insufficient_facts' && (
        <section className="card warn">
          <h2>The approved facts are not enough</h2>
          <p>The model would not guess. Answer these, add or approve the facts, then write again.</p>
          <ul>
            {(script.missing_facts ?? []).map((m, i) => (
              <li key={i}>{m}</li>
            ))}
          </ul>
          {(script.conflicts?.length ?? 0) > 0 && (
            <>
              <h4>Conflicts reported</h4>
              <ul>
                {script.conflicts!.map((c, i) => (
                  <li key={i}>{c}</li>
                ))}
              </ul>
            </>
          )}
          <Notes items={script.notes_for_reviewer} />
          <div className="actions">
            <button onClick={onGoFacts}>Back to the fact sheet</button>
          </div>
        </section>
      )}

      {script?.status === 'ok' && script.scenes && (
        <section className="card">
          <div className="row-between">
            <h2>{script.title}</h2>
            <span className="muted">
              {wordCount(script.scenes)} words · {script.scenes.length} scenes · written in {job.script_attempts} attempt
              {job.script_attempts === 1 ? '' : 's'}
            </span>
          </div>

          <div className="scenes">
            {script.scenes.map((s) => (
              <SceneCard key={s.scene} scene={s} factText={factText} />
            ))}
          </div>

          <Notes items={script.notes_for_reviewer} />
          {(script.conflicts?.length ?? 0) > 0 && (
            <div className="note">
              <strong>Conflicts reported by the writer</strong>
              <ul>
                {script.conflicts!.map((c, i) => (
                  <li key={i}>{c}</li>
                ))}
              </ul>
            </div>
          )}

          {job.check_report && !job.check_report.code_passed && (
            <div className="banner error">
              The script still fails {job.check_report.code_checks.filter((c) => !c.passed).length} code check(s) after the
              retries. See the Check tab, then write it again or fix the facts.
            </div>
          )}
          <div className="actions">
            <button className="primary" onClick={onGoCheck}>
              Go to the check →
            </button>
          </div>
        </section>
      )}
    </>
  )
}

function SceneCard({ scene, factText }: { scene: Scene; factText: (id: string) => string }) {
  return (
    <article className="scene">
      <header>
        <span className="scene-no">Scene {scene.scene}</span>
        <span className={`tag motion-${scene.motion}`}>{scene.motion === 'ai_clip' ? 'AI clip' : 'code motion'}</span>
        <span className="muted">{scene.camera}</span>
      </header>
      {scene.lines.map((l, i) => (
        <p className="line" key={i}>
          <span className={`tag type-${l.type}`}>{l.type}</span>
          {l.text}
          {(l.fact_ids ?? []).map((id) => (
            <span className="chip" key={id} title={factText(id)}>
              {id}
            </span>
          ))}
        </p>
      ))}
      {scene.on_screen_text?.text && (
        <p className="onscreen">
          On screen: <strong>{scene.on_screen_text.text}</strong>
          {(scene.on_screen_text.fact_ids ?? []).map((id) => (
            <span className="chip" key={id} title={factText(id)}>
              {id}
            </span>
          ))}
        </p>
      )}
      <p className="muted image">Picture: {scene.image_prompt}</p>
    </article>
  )
}

function Notes({ items }: { items: string[] | null }) {
  if (!items || items.length === 0) return null
  return (
    <div className="note">
      <strong>Notes from the writer</strong>
      <ul>
        {items.map((n, i) => (
          <li key={i}>{n}</li>
        ))}
      </ul>
    </div>
  )
}

function wordCount(scenes: Scene[]): number {
  return scenes
    .flatMap((s) => s.lines)
    .flatMap((l) => l.text.trim().split(/\s+/))
    .filter((t) => /[\p{L}\p{N}]/u.test(t)).length
}
