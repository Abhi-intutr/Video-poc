// Mirrors the backend JSON (snake_case, as in the design doc's data contracts).

export type JobStatus = 'draft' | 'facts_review' | 'needs_facts' | 'script_review' | 'producing' | 'published' | 'failed'
export type FactStatus = 'draft' | 'approved' | 'rejected'

export interface FactSource {
  title: string | null
  section: string | null
  url: string | null
}

export interface Fact {
  id: string | null
  fact: string
  source: FactSource | null
  status: FactStatus
  conditions: string[] | null
  /** Whether it is current law; "no" is history or a proposal. Null when the sheet doesn't say. */
  in_force: 'yes' | 'no' | 'unverified' | null
}

export interface Line {
  text: string
  type: 'fact' | 'example' | 'link'
  fact_ids: string[] | null
}

export interface Scene {
  scene: number
  lines: Line[]
  on_screen_text: { text: string; fact_ids: string[] | null } | null
  image_prompt: string
  camera: string
  motion: string
}

export interface Script {
  status: 'ok' | 'insufficient_facts'
  title: string | null
  scenes: Scene[] | null
  word_count: number | null
  facts_used: string[] | null
  facts_not_used: string[] | null
  missing_facts: string[] | null
  conflicts: string[] | null
  notes_for_reviewer: string[] | null
}

export interface CheckResult {
  name: string
  passed: boolean
  details: string[]
}

export interface LineResult {
  scene: number | null
  location: string | null
  text: string | null
  result: string | null
  reason: string | null
  suggested_fix: string | null
}

export interface FairnessIssue {
  scene: number | null
  location: string | null
  issue: string | null
  suggested_fix: string | null
}

export interface Prompt2Result {
  verdict: string | null
  lines: LineResult[] | null
  objective_taught: boolean | null
  fairness_issues: FairnessIssue[] | null
}

export interface CheckReport {
  code_checks: CheckResult[]
  code_passed: boolean
  prompt2: Prompt2Result | null
  prompt2_passed: boolean | null
  passed: boolean
  checked_at: string
}

export interface ProductionScene {
  scene: number
  narration: string
  image_prompt: string
  illustration_svg: string
  duration_seconds: number
  illustration_base64: string | null
  illustration_mime_type: string | null
}

export interface Production {
  english_narration: string | null
  english_voice_note: string | null
  english_audio_base64: string | null
  english_audio_mime_type: string | null
  english_voice_speaker: string | null
  english_voice_model: string | null
  english_audio_generated_at: string | null
  illustrated_video_base64: string | null
  illustrated_video_mime_type: string | null
  illustrated_video_generated_at: string | null
  scenes: ProductionScene[] | null
  total_duration_seconds: number
  hindi_narration: string | null
  hindi_audio_base64: string | null
  hindi_audio_mime_type: string | null
  hindi_voice_speaker: string | null
  hindi_voice_model: string | null
  hindi_audio_generated_at: string | null
  hindi_generated_at: string | null
  omni_video_base64: string | null
  omni_video_mime_type: string | null
  omni_video_model: string | null
  omni_video_generated_at: string | null
  omni_narration: string | null
  omni_audio_base64: string | null
  omni_audio_mime_type: string | null
  omni_voice_speaker: string | null
  omni_voice_model: string | null
  omni_audio_generated_at: string | null
  prepared_at: string | null
  published_at: string | null
  publish_url: string | null
}

export interface GroundingSource {
  title: string
  uri: string
}

export interface FactNotes {
  conflicts: string[]
  gaps: string[]
  notes_for_reviewer: string[]
}

export interface Job {
  id: string
  status: JobStatus
  topic_description: string
  learning_objective: string
  role: string
  fact_sheet: Fact[]
  fact_notes: FactNotes | null
  grounding_sources: GroundingSource[]
  script: Script | null
  script_attempts: number
  check_report: CheckReport | null
  production: Production | null
  error: string | null
  log: string[]
  created_at: string
  updated_at: string
  approved_at: string | null
}

export type StepKey = 'FACTS' | 'SCRIPT' | 'CHECK' | 'ILLUSTRATIONS' | 'VOICE' | 'VIDEO' | 'HINDI' | 'AI_CLIP'
/** WAITING is queued in a background run; NOT_STARTED waits for a person to press its button. */
export type StepStatus = 'NOT_STARTED' | 'WAITING' | 'RUNNING' | 'DONE' | 'FAILED'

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

/** A job without its media, as polled by the front page. */
export interface Video {
  id: string
  learning_objective: string
  topic_description: string
  role: string
  created_at: string
  /** Empty for videos made before the audit was added. */
  steps: RunStep[]
  video_ready: boolean
  video_generated_at: string | null
  script: string | null
  log: string[]
}

export interface CreateVideoInput extends CreateJobInput {
  facts: Fact[]
}

export interface CreateJobInput {
  topic_description: string
  learning_objective: string
  role: string
}
