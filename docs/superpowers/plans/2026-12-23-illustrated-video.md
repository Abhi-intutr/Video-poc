# Illustrated Video Implementation Plan

**Goal:** a "Make 60-second video" button that renders the scene illustrations and ElevenLabs voice into an MP4 with the bundled ffmpeg.

**Spec:** docs/superpowers/specs/2026-12-23-illustrated-video-design.md

## Review Focus
- A scene boundary in the middle of a sentence: the picture still changes at the right moment.
- A very short or silent scene: it still gets at least 1 second.
- On-screen text with the rupee sign or long wording: drawn correctly and inside the frame.
- JPEG as well as PNG illustrations: both render.
- New pictures or a new voice: the old video is removed, never shown as current.

## Tasks
- [x] 1. `SceneTimer.starts(List<VoiceCue>, List<SceneAsset>)`: scene start times, matched by spoken characters. Test: `SceneTimerTest`.
- [x] 2. `IllustratedVideoRenderer.render(List<Slide>, voiceBase64, voiceSeconds)`: MP4 as base64. Test: `IllustratedVideoRendererTest` (real ffmpeg).
- [x] 3. English voice stores `englishVoiceCues`; `ProductionService.generateIllustratedVideo(Job)`; `POST /api/jobs/{id}/production/illustrated-video`.
- [x] 4. Production page: button, player, download.
- [x] 5. Word cap 120 -> 140 in the checker, prompt, page text and README.
- [x] 6. Render job e8b0547e and look at the frames.
