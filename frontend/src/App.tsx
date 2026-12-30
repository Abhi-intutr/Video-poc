import { useCallback, useEffect, useState } from 'react'
import { api } from './api'
import { duration, money, totals } from './components/AuditPanel'
import NewVideoForm from './components/NewVideoForm'
import StepByStep from './components/StepByStep'
import VideoCard from './components/VideoCard'
import { isActive, videoLabel, videoStatus } from './status'
import type { Video } from './types'

export default function App() {
  const [videos, setVideos] = useState<Video[]>([])
  const [selectedId, setSelectedId] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [offline, setOffline] = useState(false)
  /** Set while the step-by-step screens are open; id is null for a new job. */
  const [steps, setSteps] = useState<{ id: string | null } | null>(null)

  const refresh = useCallback(async () => {
    try {
      setVideos(await api.listVideos())
      setOffline(false)
    } catch {
      setOffline(true)
    }
  }, [])

  const polling = offline || videos.some(isActive)
  useEffect(() => {
    void refresh()
    if (!polling) return
    const timer = setInterval(() => void refresh(), 2000)
    return () => clearInterval(timer)
  }, [refresh, polling])

  async function act(action: () => Promise<Video>): Promise<boolean> {
    setBusy(true)
    setError(null)
    try {
      const video = await action()
      setSelectedId(video.id)
      await refresh()
      return true
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e))
      return false
    } finally {
      setBusy(false)
    }
  }

  if (steps) {
    return (
      <StepByStep
        openId={steps.id}
        videos={videos}
        refreshVideos={refresh}
        onBack={() => setSteps(null)}
        onStarted={(id) => {
          setSelectedId(id)
          setSteps(null)
        }}
      />
    )
  }

  const selected = videos.find((v) => v.id === selectedId) ?? videos[0]

  return (
    <div className="app">
      <header className="topbar">
        <h1>Learning video maker</h1>
        <button onClick={() => setSteps({ id: null })}>Step by step</button>
      </header>
      {offline && <div className="banner error" role="alert">Can't reach the backend. Trying again…</div>}
      {error && <div className="banner error" role="alert">{error}</div>}
      <main>
        <NewVideoForm busy={busy} onGenerate={(input) => act(() => api.createVideo(input))} />
        {selected && (
          <VideoCard
            key={selected.id}
            video={selected}
            busy={busy}
            onRetry={() => void act(() => api.generateVideo(selected.id))}
            onOpen={() => setSteps({ id: selected.id })}
          />
        )}
        {videos.length > 1 && (
          <section className="card">
            <h2>Your videos</h2>
            <ul className="video-list">
              {videos.map((v) => {
                const { ms, cost } = totals(v, Date.now())
                return (
                  <li key={v.id}>
                    <button className={v.id === selected?.id ? 'selected' : ''} onClick={() => setSelectedId(v.id)}>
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
        )}
      </main>
    </div>
  )
}
