import { useState } from 'react'
import { videoLabel, videoStatus } from '../status'
import type { Video } from '../types'
import { duration, money, totals } from './AuditPanel'
import VideoCard from './VideoCard'

interface Props {
  videos: Video[]
  currentId: string | undefined
  busy: boolean
  onRetry: (id: string) => void
  onOpen: (id: string) => void
}

export default function HistoryStep({ videos, currentId, busy, onRetry, onOpen }: Props) {
  const [selectedId, setSelectedId] = useState(currentId)
  const selected = videos.find((v) => v.id === selectedId) ?? videos[0]
  if (!selected) {
    return <section className="card"><h2>History</h2><p className="muted">No videos generated yet.</p></section>
  }
  return (
    <>
      <VideoCard key={selected.id} video={selected} busy={busy} onRetry={() => onRetry(selected.id)} onOpen={() => onOpen(selected.id)} />
      <section className="card">
        <h2>Your videos</h2>
        <ul className="video-list">
          {videos.map((v) => {
            const { ms, cost } = totals(v, Date.now())
            return (
              <li key={v.id}>
                <button className={v.id === selected.id ? 'selected' : ''} onClick={() => setSelectedId(v.id)}>
                  <span>
                    {v.learning_objective}
                    <br />
                    <span className="hint">
                      {new Date(v.created_at).toLocaleString()}
                      {v.steps.length > 0 && ` · ${duration(ms)} · ${money(cost)}`}
                    </span>
                  </span>
                  <span className={`pill status-${videoStatus(v)}`}>{videoLabel(v)}</span>
                </button>
              </li>
            )
          })}
        </ul>
        <p className="hint">Costs are estimates from list prices and include every retry.</p>
      </section>
    </>
  )
}
