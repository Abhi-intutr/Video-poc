import { useCallback, useEffect, useState } from 'react'
import { api } from './api'
import type { CreateJobInput, Fact, Job, JobStatus } from './types'
import InputsStep from './components/InputsStep'
import FactsStep from './components/FactsStep'
import ScriptStep from './components/ScriptStep'
import CheckStep from './components/CheckStep'
import ProductionStep from './components/ProductionStep'

type Tab = 'inputs' | 'facts' | 'script' | 'check' | 'production'

const STATUS_LABEL: Record<JobStatus, string> = {
  draft: 'Draft',
  facts_review: 'Facts in review',
  needs_facts: 'Needs facts',
  script_review: 'Script in review',
  producing: 'Production in progress',
  published: 'Published',
  failed: 'Failed',
}

export default function App() {
  const [jobs, setJobs] = useState<Job[]>([])
  const [job, setJob] = useState<Job | null>(null)
  const [tab, setTab] = useState<Tab>('inputs')
  const [busy, setBusy] = useState<string | null>(null)
  const [error, setError] = useState<string | null>(null)

  const refreshJobs = useCallback(async () => {
    try {
      setJobs(await api.listJobs())
    } catch {
      /* the backend may still be starting; the next action will show a real error */
    }
  }, [])

  useEffect(() => {
    void refreshJobs()
  }, [refreshJobs])

  /** Runs one pipeline step: shows what is happening, stores the returned job, shows any error. */
  async function act(label: string, fn: () => Promise<Job>, goTo?: Tab) {
    setBusy(label)
    setError(null)
    try {
      const updated = await fn()
      setJob(updated)
      if (goTo) setTab(goTo)
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e))
      // The server may have recorded a failure on the job; pick that up.
      if (job) {
        try {
          setJob(await api.getJob(job.id))
        } catch {
          /* keep what we have */
        }
      }
    } finally {
      setBusy(null)
      void refreshJobs()
    }
  }

  const open = (id: string) => {
    const found = jobs.find((j) => j.id === id)
    if (!found) return
    setJob(found)
    setError(null)
    setTab(found.status === 'producing' || found.status === 'published' ? 'production' : found.script ? 'script' : found.fact_sheet.length ? 'facts' : 'inputs')
  }

  const tabs: { id: Tab; label: string; enabled: boolean }[] = [
    { id: 'inputs', label: '1  Inputs', enabled: true },
    { id: 'facts', label: '2  Fact sheet', enabled: !!job },
    { id: 'script', label: '3  Script', enabled: !!job },
    { id: 'check', label: '4  Check', enabled: !!job },
    { id: 'production', label: '5  Production', enabled: !!job && (job.status === 'producing' || job.status === 'published') },
  ]

  return (
    <div className="app">
      <header className="topbar">
        <div>
          <h1>Micro-learning video pipeline</h1>
          <p className="muted">Fact sheet, script review, production and publishing</p>
        </div>
        <div className="topbar-right">
          {job && <span className={`pill status-${job.status}`}>{STATUS_LABEL[job.status]}</span>}
          <select value={job?.id ?? ''} onChange={(e) => open(e.target.value)} aria-label="Open a job">
            <option value="" disabled>
              {jobs.length ? 'Open a job…' : 'No jobs yet'}
            </option>
            {jobs.map((j) => (
              <option key={j.id} value={j.id}>
                {j.id} · {j.learning_objective.slice(0, 50)}
              </option>
            ))}
          </select>
        </div>
      </header>

      <nav className="tabs">
        {tabs.map((t) => (
          <button
            key={t.id}
            className={`tab ${tab === t.id ? 'active' : ''}`}
            disabled={!t.enabled}
            onClick={() => setTab(t.id)}
          >
            {t.label}
          </button>
        ))}
      </nav>

      {busy && (
        <div className="banner busy" role="status">
          <span className="spinner" /> {busy}… this can take up to a minute.
        </div>
      )}
      {error && (
        <div className="banner error" role="alert">
          {error}
        </div>
      )}
      {job?.status === 'failed' && job.error && !error && (
        <div className="banner error">Last step failed: {job.error}</div>
      )}

      <main>
        {tab === 'inputs' && (
          <InputsStep
            job={job}
            busy={!!busy}
            onCreate={(input: CreateJobInput) => act('Creating job', () => api.createJob(input), 'facts')}
            onNew={() => {
              setJob(null)
              setError(null)
            }}
          />
        )}
        {tab === 'facts' && job && (
          <FactsStep
            job={job}
            busy={!!busy}
            onBuild={(docs: string) => act('Building the fact sheet', () => api.buildFacts(job.id, docs))}
            onSample={() => act('Loading sample facts', () => api.loadSampleFacts(job.id))}
            onSave={(facts: Fact[]) => act('Saving facts', () => api.saveFacts(job.id, facts))}
            onWriteScript={() => act('Writing the script', () => api.writeScript(job.id, false), 'script')}
          />
        )}
        {tab === 'script' && job && (
          <ScriptStep
            job={job}
            busy={!!busy}
            onWrite={() => act('Writing the script', () => api.writeScript(job.id, false))}
            onGoCheck={() => setTab('check')}
            onGoFacts={() => setTab('facts')}
          />
        )}
        {tab === 'check' && job && (
          <CheckStep
            job={job}
            busy={!!busy}
            onCheck={() => act('Checking the script', () => api.checkScript(job.id))}
            onRewrite={() => act('Rewriting with the check feedback', () => api.writeScript(job.id, true), 'script')}
            onApprove={() => act('Approving and preparing production', () => api.approveScript(job.id), 'production')}
          />
        )}
        {tab === 'production' && job && (
          <ProductionStep
            job={job}
            busy={!!busy}
            onPrepare={() => act('Preparing production', () => api.prepareProduction(job.id))}
            onHindi={() => act('Generating Hindi narration', () => api.generateHindi(job.id))}
            onImages={() => act('Generating real scene illustrations', () => api.generateImages(job.id))}
            onIllustratedVideo={() => act('Making your video from the illustrations and voice', () => api.generateIllustratedVideo(job.id))}
            onOmniVoice={() => act('Generating 15-second ElevenLabs voice', () => api.generateOmniVoice(job.id))}
            onOmniVideo={() => act('Generating your 15-second video', () => api.generateOmniVideo(job.id))}
            onVoice={(language) => act(`Generating ${language} ElevenLabs voice`, () => api.generateVoice(job.id, language))}
            onPublish={() => act('Publishing package', () => api.publishProduction(job.id))}
            onDownload={async () => {
              const packaged = await api.getProductionPackage(job.id)
              const blob = new Blob([JSON.stringify(packaged.production, null, 2)], { type: 'application/json' })
              const url = URL.createObjectURL(blob)
              const link = document.createElement('a')
              link.href = url
              link.download = `${job.id}-production.json`
              link.click()
              URL.revokeObjectURL(url)
            }}
          />
        )}
      </main>
    </div>
  )
}
