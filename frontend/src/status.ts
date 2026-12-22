import type { StepKey, StepStatus, Video } from './types'

export const STEP_LABEL: Record<StepKey, string> = {
  FACTS: 'Facts',
  SCRIPT: 'Script',
  CHECK: 'Check',
  ILLUSTRATIONS: 'Illustrations',
  VOICE: 'Voice',
  VIDEO: 'Video',
}

export const STATUS_LABEL: Record<StepStatus, string> = {
  WAITING: 'Waiting',
  RUNNING: 'Running',
  DONE: 'Done',
  FAILED: 'Failed',
}

/** Where the whole video stands: its first unfinished step decides. */
export function videoStatus(video: Video): StepStatus {
  const next = video.steps.find((s) => s.status !== 'DONE')
  if (!next) return 'DONE'
  if (next.status === 'WAITING' && video.steps.some((s) => s.status === 'DONE' && s.key !== 'FACTS')) return 'RUNNING'
  return next.status
}

export const isActive = (video: Video) => ['WAITING', 'RUNNING'].includes(videoStatus(video))
