import { useEffect, useState } from 'react'
import type { Job, ProductionScene } from '../types'

interface Props {
  job: Job
  busy: boolean
  onPrepare: () => void
  onHindi: () => void
  onImages: () => void
  onIllustratedVideo: () => void
  onOmniVoice: () => void
  onOmniVideo: () => void
  onVoice: (language: 'english' | 'hindi') => void
  onPublish: () => void
  onDownload: () => void
}

export default function ProductionStep({ job, busy, onPrepare, onHindi, onImages, onIllustratedVideo, onOmniVoice, onOmniVideo, onVoice, onPublish, onDownload }: Props) {
  const production = job.production
  const scenes = production?.scenes ?? []
  const [animating, setAnimating] = useState(false)
  const [sceneIndex, setSceneIndex] = useState(0)

  useEffect(() => {
    if (!animating || scenes.length < 2) return
    const timer = window.setInterval(() => setSceneIndex((current) => (current + 1) % scenes.length), 2500)
    return () => window.clearInterval(timer)
  }, [animating, scenes.length])

  function mediaUrl(base64: string | null, mimeType: string | null) {
    return base64 && mimeType ? `data:${mimeType};base64,${base64}` : undefined
  }

  function imageUrl(scene: ProductionScene) {
    return scene.illustration_base64 && scene.illustration_mime_type
      ? `data:${scene.illustration_mime_type};base64,${scene.illustration_base64}`
      : `data:image/svg+xml,${encodeURIComponent(scene.illustration_svg)}`
  }

  const hasRealImages = scenes.length > 0 && scenes.every((scene) => !!scene.illustration_base64)

  if (!production) {
    return (
      <section className="card">
        <h2>5 Production</h2>
        <p>Prepare the approved script for ElevenLabs voice, illustrations, animation and translation.</p>
        <button className="primary" disabled={busy} onClick={onPrepare}>Prepare production package</button>
      </section>
    )
  }

  const activeScene: ProductionScene | undefined = scenes[sceneIndex]
  const isPublished = !!production.published_at
  const videoUrl = mediaUrl(production.omni_video_base64, production.omni_video_mime_type)
  const illustratedVideoUrl = mediaUrl(production.illustrated_video_base64, production.illustrated_video_mime_type)
  const omniVoiceUrl = mediaUrl(production.omni_audio_base64, production.omni_audio_mime_type)

  return (
    <>
      <section className="card okcard">
        <div className="row-between">
          <div>
            <h2>5 Production workspace</h2>
            <p className="muted">The approved script is now being turned into a complete video package.</p>
          </div>
          <span className={`pill ${isPublished ? 'ok' : ''}`}>{isPublished ? 'Published' : 'In production'}</span>
        </div>
        <div className="production-progress">
          <span className={production.english_audio_base64 ? 'done' : ''}>{production.english_audio_base64 ? '✓' : '○'} English voice</span>
          <span className="done">✓ Illustrations</span>
          <span className="done">✓ Animation</span>
          <span className={production.hindi_narration ? 'done' : ''}>{production.hindi_narration ? '✓' : '○'} Hindi</span>
          <span className={isPublished ? 'done' : ''}>{isPublished ? '✓' : '○'} Publish</span>
        </div>
      </section>

      <section className="card">
        <div className="row-between"><h2>Your video</h2><span className="tag">About 60 seconds</span></div>
        {illustratedVideoUrl ? (
          <video className="main-video" controls playsInline src={illustratedVideoUrl} />
        ) : (
          <p className="muted">Shows each illustration while its part of the script is spoken, with a slow zoom, soft fades and the on-screen text. No AI video model is used.</p>
        )}
        <div className="actions">
          {illustratedVideoUrl && <a className="download-button" href={illustratedVideoUrl} download={`${job.id}-illustrated.mp4`}>Download MP4</a>}
          <button className={illustratedVideoUrl ? '' : 'primary'} disabled={busy} onClick={onIllustratedVideo}>{illustratedVideoUrl ? 'Make the video again' : 'Make 60-second video'}</button>
        </div>
        <p className="hint">The video is as long as the English voice. Missing illustrations or voice are created first, which uses Google or ElevenLabs credits; making the video itself is free. New illustrations or a new voice remove the current video.</p>
      </section>

      <section className="card">
        <div className="row-between"><h2>AI-animated video</h2><span className="tag">15-second MP4</span></div>
        {videoUrl ? (
          <video className="main-video" controls playsInline src={videoUrl} />
        ) : (
          <p className="muted">One click draws the scene illustrations if needed, voices a short narration with ElevenLabs, then animates the illustrations into an MP4 timed to that voice.</p>
        )}
        <div className="actions">
          {videoUrl && <a className="download-button" href={videoUrl} download={`${job.id}-15s.mp4`}>Download MP4</a>}
          <button disabled={busy} onClick={onOmniVideo}>{videoUrl ? 'Regenerate video' : 'Generate video'}</button>
          <button disabled={busy} onClick={onOmniVoice}>{omniVoiceUrl ? 'Regenerate voice' : 'Generate voice only'}</button>
        </div>
        <p className="hint">The video animates the scene illustrations below. Each generation uses ElevenLabs or Google credits. Regenerating the voice removes the current video.</p>
        {omniVoiceUrl && <div className="audio-result">
          <audio controls src={omniVoiceUrl} />
          <a href={omniVoiceUrl} download={`${job.id}-english-15s.mp3`}>Download voice</a>
        </div>}
        {production.omni_narration && <p className="hint">{production.omni_narration}</p>}
      </section>

      <section className="card">
        <div className="row-between"><h2>English voice</h2><span className="tag">ElevenLabs</span></div>
        <p>{production.english_narration}</p>
        <p className="hint">{production.english_voice_note}</p>
        <button className="primary" disabled={busy} onClick={() => onVoice('english')}>Generate English audio</button>
        {production.english_audio_base64 && (
          <div className="audio-result">
            <audio controls src={mediaUrl(production.english_audio_base64, production.english_audio_mime_type)} />
            <a href={mediaUrl(production.english_audio_base64, production.english_audio_mime_type)} download={`${job.id}-english.mp3`}>Download audio ({production.english_voice_model}, {production.english_voice_speaker})</a>
          </div>
        )}
      </section>

      <section className="card">
        <div className="row-between"><h2>Illustrations</h2><span className="hint">{hasRealImages ? 'Generated by Gemini' : 'Placeholder storyboard previews'}</span></div>
        {!hasRealImages && <div className="actions"><button className="primary" disabled={busy} onClick={onImages}>Generate real illustrations with Gemini</button><span className="hint">Uses the existing GEMINI_API_KEY; one image is generated for each scene.</span></div>}
        <div className="production-scenes">
          {scenes.map((scene) => (
            <article className="production-scene" key={scene.scene}>
              <img src={imageUrl(scene)} alt={`Illustration for scene ${scene.scene}`} />
              <h3>Scene {scene.scene}</h3>
              <p className="hint">{scene.image_prompt}</p>
            </article>
          ))}
        </div>
      </section>

      <section className="card">
        <div className="row-between"><h2>Animation preview</h2><span className="hint">{production.total_duration_seconds}s total</span></div>
        {activeScene && (
          <div className={`animation-preview ${animating ? 'playing' : ''}`}>
            <img src={imageUrl(activeScene)} alt={`Animated preview scene ${activeScene.scene}`} />
            <div>
              <strong>Scene {activeScene.scene}</strong>
              <p>{activeScene.narration}</p>
              <span className="hint">Duration: {activeScene.duration_seconds}s</span>
              {production.english_audio_base64 && <div className="preview-audio">
                <span className="hint">English narration track</span>
                <audio controls src={mediaUrl(production.english_audio_base64, production.english_audio_mime_type)} />
              </div>}
            </div>
          </div>
        )}
        <div className="actions">
          <button onClick={() => { setSceneIndex(0); setAnimating((value) => !value) }}>
            {animating ? '■ Stop preview' : '▶ Play animation preview'}
          </button>
          <span className="hint">A quick look at the scenes, without sound timing.</span>
        </div>
      </section>

      <section className="card">
        <div className="row-between"><h2>Hindi version</h2><span className="hint">Gemini translation of the approved English narration</span></div>
        {production.hindi_narration ? <p lang="hi">{production.hindi_narration}</p> : <p className="hint">Hindi narration has not been generated yet.</p>}
        <div className="actions">
          <button disabled={busy} onClick={onHindi}>{production.hindi_narration ? 'Regenerate Hindi' : 'Generate Hindi narration'}</button>
        </div>
        {production.hindi_narration && <button className="primary" disabled={busy} onClick={() => onVoice('hindi')}>Generate Hindi audio</button>}
        {production.hindi_audio_base64 && (
          <div className="audio-result">
            <audio controls src={mediaUrl(production.hindi_audio_base64, production.hindi_audio_mime_type)} />
            <a href={mediaUrl(production.hindi_audio_base64, production.hindi_audio_mime_type)} download={`${job.id}-hindi.mp3`}>Download audio ({production.hindi_voice_model}, {production.hindi_voice_speaker})</a>
          </div>
        )}
      </section>

      <section className="card">
        <h2>Publish</h2>
        <p className="muted">Publishing saves the complete English, Hindi, illustration, animation and audio package locally.</p>
        <div className="actions">
          <button className="primary" disabled={busy || !production.hindi_narration || !production.english_audio_base64 || !production.hindi_audio_base64 || !hasRealImages || isPublished} onClick={onPublish}>{isPublished ? 'Published' : 'Publish package'}</button>
          <button disabled={busy} onClick={onDownload}>Download production package</button>
        </div>
        {(!production.hindi_narration || !production.english_audio_base64 || !production.hindi_audio_base64 || !hasRealImages) && <p className="hint">Generate Hindi, both audio tracks and the real scene illustrations before publishing.</p>}
        {production.publish_url && <p className="hint">Package endpoint: {production.publish_url}</p>}
      </section>
    </>
  )
}
