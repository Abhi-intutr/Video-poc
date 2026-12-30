import { useEffect, useState } from 'react'
import { STATUS_LABEL, STEP_LABEL } from '../status'
import type { RunStep, Video } from '../types'

export default function AuditPanel({ video }: { video: Video }) {
  const running = video.steps.some((s) => s.status === 'RUNNING')
  const [now, setNow] = useState(Date.now())
  useEffect(() => {
    if (!running) return
    const timer = setInterval(() => setNow(Date.now()), 1000)
    return () => clearInterval(timer)
  }, [running])

  const { ms: totalMs, cost: totalCost } = totals(video, now)

  return (
    <div className="audit">
      {video.steps.length === 0 ? (
        <p className="muted">This video was made before steps were recorded, so only its activity log was kept.</p>
      ) : (
        <div className="table-scroll">
          <table>
            <thead>
              <tr>
                <th>Step</th>
                <th>Status</th>
                <th>What happened</th>
                <th className="num">Time</th>
                <th className="num">Usage</th>
                <th className="num">Est. cost</th>
              </tr>
            </thead>
            <tbody>
              {video.steps.map((s) => (
                <tr key={s.key}>
                  <td>{STEP_LABEL[s.key]}</td>
                  <td><span className={`pill status-${s.status}`}>{STATUS_LABEL[s.status]}</span></td>
                  <td className="what">
                    {s.error ? <span className="badc">{s.error}</span> : s.detail}
                  </td>
                  <td className="num">{duration(elapsed(s, now))}</td>
                  <td className="num">{usage(s)}</td>
                  <td className="num">{s.cost_usd > 0 ? money(s.cost_usd) : ''}</td>
                </tr>
              ))}
            </tbody>
            <tfoot>
              <tr>
                <td colSpan={3}>Total</td>
                <td className="num">{duration(totalMs)}</td>
                <td />
                <td className="num">{money(totalCost)}</td>
              </tr>
            </tfoot>
          </table>
        </div>
      )}
      {video.script && (
        <details>
          <summary>Approved script</summary>
          <p>{video.script}</p>
        </details>
      )}
      <details>
        <summary>Activity log</summary>
        <ul className="log">
          {video.log.map((line, i) => <li key={i}>{line}</li>)}
        </ul>
      </details>
    </div>
  )
}

export function totals(video: Video, now: number) {
  return {
    ms: video.steps.reduce((sum, s) => sum + (elapsed(s, now) ?? 0), 0),
    cost: video.steps.reduce((sum, s) => sum + s.cost_usd, 0),
  }
}

function elapsed(s: RunStep, now: number): number | null {
  if (!s.started_at) return null
  return Math.max(0, (s.finished_at ? Date.parse(s.finished_at) : now) - Date.parse(s.started_at))
}

export function duration(ms: number | null) {
  if (ms === null) return ''
  const seconds = Math.round(ms / 1000)
  return seconds < 60 ? `${seconds}s` : `${Math.floor(seconds / 60)}m ${seconds % 60}s`
}

function usage(s: RunStep) {
  const tokens = s.input_tokens + s.output_tokens
  return [tokens > 0 && `${tokens.toLocaleString()} tokens`, s.characters > 0 && `${s.characters.toLocaleString()} characters`]
    .filter(Boolean)
    .join(', ')
}

export const money = (usd: number) => (usd > 0 && usd < 0.01 ? '<$0.01' : `$${usd.toFixed(2)}`)
