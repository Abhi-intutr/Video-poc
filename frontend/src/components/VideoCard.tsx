import { useState } from 'react'
import { api } from '../api'
import { STATUS_LABEL, STEP_LABEL, isActive, videoStatus } from '../status'
import type { Video } from '../types'
import AuditPanel from './AuditPanel'

interface Props {
  video: Video
  busy: boolean
  onRetry: () => void
}

export default function VideoCard({ video, busy, onRetry }: Props) {
  const [showAudit, setShowAudit] = useState(false)
  const status = videoStatus(video)
  const current = video.steps.find((s) => s.status !== 'DONE')

  return (
    <section className="card">
      <div className="row-between">
        <h2>{video.learning_objective}</h2>
        <span className={`pill status-${status}`}>{STATUS_LABEL[status]}</span>
      </div>
      {isActive(video) && current && (
        <p className="banner busy" role="status">
          <span className="spinner" />
          {status === 'WAITING'
            ? 'Waiting for its turn. Videos are made one at a time.'
            : `Working on: ${STEP_LABEL[current.key]}. You can close this page and come back.`}
        </p>
      )}
      {status === 'FAILED' && current && (
        <p className="banner error" role="alert">
          {STEP_LABEL[current.key]} failed: {current.error}
        </p>
      )}
      {video.video_ready && <video className="main-video" controls src={api.fileUrl(video)} />}
      <div className="actions">
        {video.video_ready && (
          <a className="download-button" href={api.fileUrl(video)} download={`${video.id}.mp4`}>Download video</a>
        )}
        {status === 'FAILED' && (
          <button className="primary" disabled={busy} onClick={onRetry}>Retry</button>
        )}
        <button aria-expanded={showAudit} onClick={() => setShowAudit(!showAudit)}>
          {showAudit ? 'Hide audit' : 'Audit'}
        </button>
      </div>
      {showAudit && <AuditPanel video={video} />}
    </section>
  )
}
