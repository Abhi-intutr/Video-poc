import type { CreateJobInput, CreateVideoInput, Fact, Job, Video } from './types'

async function request<T>(method: string, path: string, body?: unknown): Promise<T> {
  const res = await fetch(`/api${path}`, {
    method,
    headers: body !== undefined ? { 'Content-Type': 'application/json' } : undefined,
    body: body !== undefined ? JSON.stringify(body) : undefined,
  })
  if (!res.ok) {
    let detail = `Request failed (${res.status})`
    try {
      const problem = await res.json()
      detail = problem.detail || problem.title || detail
    } catch {
      /* not JSON, keep the status text */
    }
    throw new Error(detail)
  }
  return (await res.json()) as T
}

export const api = {
  listVideos: () => request<Video[]>('GET', '/videos'),
  /** Creates a job from the form and its fact sheet, and starts its video. */
  createVideo: (input: CreateVideoInput) => request<Video>('POST', '/videos', input),
  /** Starts, retries or remakes a video in the background. */
  generateVideo: (id: string) => request<Video>('POST', `/videos/${id}/generate`),
  /** The date makes the browser load a remade video instead of the cached one. */
  fileUrl: (v: Video) => `/api/videos/${v.id}/file?v=${encodeURIComponent(v.video_generated_at ?? '')}`,
  listJobs: () => request<Job[]>('GET', '/jobs'),
  getJob: (id: string) => request<Job>('GET', `/jobs/${id}`),
  createJob: (input: CreateJobInput) => request<Job>('POST', '/jobs', input),
  buildFacts: (id: string, sourceDocuments: string) =>
    request<Job>('POST', `/jobs/${id}/facts/build`, { source_documents: sourceDocuments }),
  loadSampleFacts: (id: string) => request<Job>('POST', `/jobs/${id}/facts/sample`),
  saveFacts: (id: string, facts: Fact[]) => request<Job>('PUT', `/jobs/${id}/facts`, facts),
  writeScript: (id: string, useCheckFeedback: boolean) =>
    request<Job>('POST', `/jobs/${id}/script`, { use_check_feedback: useCheckFeedback }),
  checkScript: (id: string) => request<Job>('POST', `/jobs/${id}/check`),
  approveScript: (id: string) => request<Job>('POST', `/jobs/${id}/script/approve`),
  prepareProduction: (id: string) => request<Job>('POST', `/jobs/${id}/production/prepare`),
  generateHindi: (id: string) => request<Job>('POST', `/jobs/${id}/production/hindi`),
  generateImages: (id: string) => request<Job>('POST', `/jobs/${id}/production/images`),
  generateIllustratedVideo: (id: string) => request<Job>('POST', `/jobs/${id}/production/illustrated-video`),
  generateOmniVideo: (id: string) => request<Job>('POST', `/jobs/${id}/production/omni-video`),
  generateOmniVoice: (id: string) => request<Job>('POST', `/jobs/${id}/production/omni-voice`),
  generateVoice: (id: string, language: 'english' | 'hindi') =>
    request<Job>('POST', `/jobs/${id}/production/voice`, { language }),
  publishProduction: (id: string) => request<Job>('POST', `/jobs/${id}/production/publish`),
  getProductionPackage: (id: string) => request<Job>('GET', `/jobs/${id}/production/package`),
}
