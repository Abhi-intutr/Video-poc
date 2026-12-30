import type { StepKey, StepStatus, Video } from './types'

export const STEP_LABEL: Record<StepKey, string> = {
  FACTS: 'Facts',
  SCRIPT: 'Script',
  CHECK: 'Check',
  ILLUSTRATIONS: 'Illustrations',
  VOICE: 'Voice',
  VIDEO: 'Video',
  HINDI: 'Hindi version',
  AI_CLIP: '15-second AI clip',
}

export const STATUS_LABEL: Record<StepStatus, string> = {
  NOT_STARTED: 'Not started',
  WAITING: 'Waiting',
  RUNNING: 'Running',
  DONE: 'Done',
  FAILED: 'Failed',
}

/** Extra versions a person can add; they don't decide whether the video is finished. */
const OPTIONAL: StepKey[] = ['HINDI', 'AI_CLIP']

export const nextStep = (video: Video) => video.steps.find((s) => s.status !== 'DONE' && !OPTIONAL.includes(s.key))

/** Where the whole video stands: its first unfinished step decides. */
export function videoStatus(video: Video): StepStatus {
  const next = nextStep(video)
  if (!next) return 'DONE'
  if (next.status === 'WAITING' && video.steps.some((s) => s.status === 'DONE' && s.key !== 'FACTS')) return 'RUNNING'
  return next.status
}

export function videoLabel(video: Video) {
  const status = videoStatus(video)
  return status === 'NOT_STARTED' ? 'Not finished' : STATUS_LABEL[status]
}

/** Made with the step-by-step buttons, so the page must not offer to finish it automatically. */
export const isByHand = (video: Video) => video.steps.some((s) => s.status === 'NOT_STARTED')

export const isActive = (video: Video) => ['WAITING', 'RUNNING'].includes(videoStatus(video))
