import type { Job } from '../types'

interface Props {
  job: Job
  busy: boolean
  onCheck: () => void
  onRewrite: () => void
  onApprove: () => void
}

const OK = new Set(['supported', 'ok_link', 'ok_example'])

export default function CheckStep({ job, busy, onCheck, onRewrite, onApprove }: Props) {
  const report = job.check_report
  const hasScript = job.script?.status === 'ok'
  const p2 = report?.prompt2

  return (
    <>
      <section className="card">
        <h2>Check the script</h2>
        <p className="muted">
          Code checks run first because they need no model. Only if they pass does a second, separate model call try to
          fail the script line by line. A person approves last.
        </p>
        <div className="actions">
          <button className="primary" disabled={busy || !hasScript} onClick={onCheck}>
            {p2 ? 'Run the check again' : 'Run checks'}
          </button>
          {!hasScript && <span className="muted">Write a script first.</span>}
        </div>
      </section>

      {report && (
        <section className="card">
          <div className="row-between">
            <h2>Code checks</h2>
            <span className={`pill ${report.code_passed ? 'ok' : 'bad'}`}>{report.code_passed ? 'passed' : 'failed'}</span>
          </div>
          <ul className="checks">
            {report.code_checks.map((c) => (
              <li key={c.name} className={c.passed ? 'pass' : 'fail'}>
                <span className="mark">{c.passed ? '✓' : '✗'}</span>
                <div>
                  <div>{c.name}</div>
                  {c.details.length > 0 && (
                    <ul className="details">
                      {c.details.map((d, i) => (
                        <li key={i}>{d}</li>
                      ))}
                    </ul>
                  )}
                </div>
              </li>
            ))}
          </ul>
          {!report.code_passed && <p className="hint">Prompt 2 is skipped until the code checks pass.</p>}
        </section>
      )}

      {report && p2 && (
        <section className="card">
          <div className="row-between">
            <h2>Prompt 2: line-by-line review</h2>
            <span className={`pill ${report.prompt2_passed ? 'ok' : 'bad'}`}>
              {report.prompt2_passed ? 'passed' : 'failed'} · verdict {p2.verdict}
            </span>
          </div>
          <p>
            Teaches the learning objective:{' '}
            <strong className={p2.objective_taught ? 'okc' : 'badc'}>{p2.objective_taught ? 'yes' : 'no'}</strong>
          </p>
          <table className="p2">
            <thead>
              <tr>
                <th>Scene</th>
                <th>Where</th>
                <th>Text</th>
                <th>Result</th>
                <th>Why</th>
              </tr>
            </thead>
            <tbody>
              {(p2.lines ?? []).map((l, i) => (
                <tr key={i} className={OK.has(l.result ?? '') ? '' : 'rowbad'}>
                  <td>{l.scene}</td>
                  <td>{l.location === 'on_screen_text' ? 'on screen' : l.location}</td>
                  <td>{l.text}</td>
                  <td>
                    <span className={`tag res-${l.result}`}>{l.result}</span>
                  </td>
                  <td>
                    {l.reason}
                    {l.suggested_fix && (
                      <div className="fix">
                        Fix: {l.suggested_fix}
                      </div>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
          {(p2.fairness_issues?.length ?? 0) > 0 && (
            <>
              <h3>Fairness issues</h3>
              <ul className="details">
                {p2.fairness_issues!.map((f, i) => (
                  <li key={i}>
                    Scene {f.scene} ({f.location}): {f.issue}
                    {f.suggested_fix && <div className="fix">Fix: {f.suggested_fix}</div>}
                  </li>
                ))}
              </ul>
            </>
          )}
        </section>
      )}

      {report && (
        <section className={`card ${report.passed ? 'okcard' : ''}`}>
          {job.status === 'producing' ? (
            <>
              <h2>Script approved</h2>
              <p>
                The script is signed off. Open the Production tab to create the English voice, illustrations, animation,
                Hindi version and publish package.
              </p>
            </>
          ) : report.passed ? (
            <>
              <h2>All checks passed</h2>
              <p>A person has the last word. Read the script once more, then approve it.</p>
              <div className="actions">
                <button className="primary" disabled={busy} onClick={onApprove}>
                  Approve script
                </button>
              </div>
            </>
          ) : (
            <>
              <h2>Not ready to approve</h2>
              <p>
                {report.code_passed && !p2
                  ? 'The code checks passed. Run the check to send the script to Prompt 2.'
                  : 'Send the failures back to the writer, or change the facts and write the script again.'}
              </p>
              {(!report.code_passed || (p2 && !report.prompt2_passed)) && (
                <div className="actions">
                  <button disabled={busy} onClick={onRewrite}>
                    Write again using this feedback
                  </button>
                </div>
              )}
            </>
          )}
        </section>
      )}
    </>
  )
}
