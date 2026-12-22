import type { CreateVideoInput, Video } from './types'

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
  createVideo: (input: CreateVideoInput) => request<Video>('POST', '/videos', input),
  retryVideo: (id: string) => request<Video>('POST', `/videos/${id}/retry`),
  fileUrl: (video: Video) => `/api/videos/${video.id}/file?v=${encodeURIComponent(video.video_generated_at ?? '')}`,
}
