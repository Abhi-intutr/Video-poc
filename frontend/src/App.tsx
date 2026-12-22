import { useCallback, useEffect, useState } from 'react'
import { api } from './api'
import NewVideoForm from './components/NewVideoForm'
import VideoCard from './components/VideoCard'
import { STATUS_LABEL, isActive, videoStatus } from './status'
import type { Video } from './types'

export default function App() {
  const [videos, setVideos] = useState<Video[]>([])
  const [selectedId, setSelectedId] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [offline, setOffline] = useState(false)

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

  const selected = videos.find((v) => v.id === selectedId) ?? videos[0]

  return (
    <div className="app">
      <header className="topbar">
        <h1>Learning video maker</h1>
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
            onRetry={() => void act(() => api.retryVideo(selected.id))}
          />
        )}
        {videos.length > 1 && (
          <section className="card">
            <h2>Your videos</h2>
            <ul className="video-list">
              {videos.map((v) => (
                <li key={v.id}>
                  <button className={v.id === selected?.id ? 'selected' : ''} onClick={() => setSelectedId(v.id)}>
                    <span>
                      {v.learning_objective}
                      <br />
                      <span className="hint">{new Date(v.created_at).toLocaleString()}</span>
                    </span>
                    <span className={`pill status-${videoStatus(v)}`}>{STATUS_LABEL[videoStatus(v)]}</span>
                  </button>
                </li>
              ))}
            </ul>
          </section>
        )}
      </main>
    </div>
  )
}
