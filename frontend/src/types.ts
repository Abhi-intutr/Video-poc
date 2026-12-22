// Mirrors the backend JSON (snake_case).

export interface Fact {
  id: string | null
  fact: string
  source: { title: string | null; section: string | null; url: string | null } | null
  status: 'draft' | 'approved' | 'rejected'
}

export type StepKey = 'FACTS' | 'SCRIPT' | 'CHECK' | 'ILLUSTRATIONS' | 'VOICE' | 'VIDEO'
export type StepStatus = 'WAITING' | 'RUNNING' | 'DONE' | 'FAILED'

export interface RunStep {
  key: StepKey
  status: StepStatus
  started_at: string | null
  finished_at: string | null
  detail: string | null
  error: string | null
  input_tokens: number
  output_tokens: number
  characters: number
  cost_usd: number
}

export interface Video {
  id: string
  learning_objective: string
  topic_description: string
  role: string
  created_at: string
  /** Empty for videos made with the older step-by-step screens. */
  steps: RunStep[]
  video_ready: boolean
  video_generated_at: string | null
  script: string | null
  log: string[]
}

export interface CreateVideoInput {
  topic_description: string
  learning_objective: string
  role: string
  facts: Fact[]
}
