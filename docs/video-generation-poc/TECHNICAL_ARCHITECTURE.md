# Technical architecture

The POC is a React page and one Spring Boot process. The backend calls Gemini and ElevenLabs, runs ffmpeg as a child process, and keeps everything in local JSON files.

## 1. System

```mermaid
flowchart LR
    U(["User"]) --> FE["React app<br/>Vite, port 5173"]
    FE -->|"/api proxy"| BE["Spring Boot backend<br/>port 8080"]
    BE -->|"facts, script, check,<br/>translation, pictures, AI clip"| G["Google Gemini API"]
    BE -->|"voice and timings"| E["ElevenLabs API"]
    BE -->|"ProcessBuilder"| FF["Bundled ffmpeg"]
    BE <-->|"one JSON file per job"| D[("backend/data/jobs")]
```

There is no login, database, queue service, cloud storage or link to a course system. The Vite proxy is for development; nothing in the project serves the built frontend in production.

## 2. Backend components

```mermaid
flowchart TB
    subgraph web["com.example.poshvideo.web"]
        VC["VideoController"]
        JC["JobController"]
        EH["ApiExceptionHandler"]
    end
    subgraph service["com.example.poshvideo.service"]
        VR["VideoRunService"]
        MS["ManualStepService"]
        JS["JobService"]
        FS["FactSheetService"]
        SS["ScriptService"]
        CS["CheckService"]
        SC["ScriptChecker"]
        PS["ProductionService"]
        IMG["GeminiImageService"]
        TTS["ElevenLabsTtsService"]
        OM["GeminiOmniVideoService"]
        IR["IllustratedVideoRenderer"]
        VM["VoiceMuxer"]
    end
    subgraph gem["com.example.poshvideo.gemini"]
        GC["GeminiClient<br/>GeminiHttpClient"]
    end
    subgraph store["com.example.poshvideo.store"]
        ST["JobStore"]
    end
    VC --> VR
    VC --> JS
    JC --> MS
    JC --> JS
    VR --> JS
    MS --> JS
    VR --> VM
    JS --> FS
    JS --> SS
    JS --> CS
    JS --> PS
    JS --> ST
    VR --> ST
    MS --> ST
    FS --> GC
    SS --> GC
    SS --> SC
    CS --> GC
    CS --> SC
    PS --> GC
    PS --> IMG
    PS --> TTS
    PS --> OM
    PS --> IR
    OM --> VM
    IR --> VM
```

| Package | Contents |
|---|---|
| `config` | `GeminiProperties`, `GeminiOmniProperties`, `ElevenLabsProperties`, `PipelineProperties`, `PricingProperties` |
| `web` | Two REST controllers and the error handler. Request records are nested in the controllers. |
| `service` | Workflow, AI steps, checks, media and rendering |
| `gemini` | `GeminiClient` interface, its HTTP implementation and exception |
| `model` | `Job`, `Fact`, `Script`, `CheckReport`, `Production`, `RunStep`, `JobStatus` |
| `store` | `JobStore`, the only repository |

### What the main classes do

| Class | Responsibility |
|---|---|
| `VideoRunService` | One-click runs: plan, queue, run, retry, recover after restart |
| `ManualStepService` | Records time, usage and cost for step-by-step actions |
| `JobService` | Job state changes and locking; both paths use it |
| `FactSheetService` | Drafts facts with Gemini |
| `ScriptService` | Writes the script and corrects rule failures |
| `ScriptChecker`, `NumberExtractor` | Rule checks in plain Java |
| `CheckService` | Second AI check and the pass decision |
| `ProductionService` | Pictures, voices, Hindi, videos and publishing |
| `SceneTimer`, `ShotPlanner`, `Mp3Duration` | Timing |
| `IllustratedVideoRenderer`, `VoiceMuxer` | ffmpeg |
| `UsageMeter` | Adds up tokens, characters and estimated cost per thread |
| `PromptTemplates` | Loads and fills the prompt files |

There are no separate DTO classes for `/api/jobs`: it returns the stored `Job` object directly. `/api/videos` returns a small `VideoView` without media.

## 3. Video generation

```mermaid
flowchart TB
    A["Approved facts"] --> B["ScriptService<br/>Gemini writes the script"]
    B --> C{"ScriptChecker<br/>7 rules"}
    C -->|"fails, up to 2 more tries"| B
    C -->|"passes"| D{"CheckService<br/>Gemini reviews every line"}
    D -->|"fails, up to 2 rewrites"| B
    D -->|"passes"| E["ProductionService.prepare"]
    E --> F["GeminiImageService<br/>one picture per scene"]
    F --> G["ElevenLabsTtsService<br/>voice and timings"]
    G --> H["SceneTimer<br/>scene start times"]
    H --> I["IllustratedVideoRenderer<br/>captions, zoom, fades"]
    I --> J["ffmpeg<br/>H.264 and AAC"]
    J --> K["MP4 in the job file"]
    E -.->|"optional, by hand"| L["GeminiOmniVideoService<br/>15-second AI clip"]
    L -.-> M["VoiceMuxer<br/>replaces the sound"]
```

Money is spent on text first. Pictures and voice are requested only after the script passes.

## 4. External integrations

```mermaid
flowchart LR
    subgraph backend["Backend"]
        A["GeminiHttpClient"]
        B["GeminiImageService"]
        C["GeminiOmniVideoService"]
        D["ElevenLabsTtsService"]
    end
    A -->|"POST /models/model:generateContent"| G["generativelanguage<br/>.googleapis.com/v1beta"]
    B -->|"POST /models/model:generateContent"| G
    C -->|"POST /interactions"| G
    D -->|"POST /v1/text-to-speech/voiceId<br/>and /with-timestamps"| E["api.elevenlabs.io"]
```

| Integration | Reply wait | Automatic retry | Key sent as |
|---|---|---|---|
| Gemini text | 240 s | Up to 4 attempts for 429, 5xx and network errors; waits 1.5, 3 and 6 s | `x-goog-api-key` header |
| Gemini pictures | 240 s | **None** | same |
| Gemini Omni | 240 s | **None** | same |
| ElevenLabs | 120 s | **None** | `xi-api-key` header |

Keys never reach the browser. What does leave the server: topic text, facts and scripts go to Google; narration goes to ElevenLabs.

## How the parts communicate

- **Browser to backend:** JSON over HTTP. The front page polls every 2 seconds while work is active. There are no WebSockets or server-sent events.
- **Inside the backend:** direct method calls on a shared `Job` object.
- **Backend to ffmpeg:** files in a temporary folder and the process exit code.

## Concurrency

| Mechanism | Effect |
|---|---|
| One `video-run` thread | One-click videos run one at a time |
| `synchronized (job)` | One change at a time per job |
| `synchronized` `JobStore.save` | Only one job file is written at a time |
| Immutable `run_steps` list, replaced on change | The page can read progress safely |

Weak spots:

- `VideoRunService.start(id)` holds a service-wide lock while waiting for the job's lock. If a slow step-by-step action holds that job, **starting any other video also waits**.
- Other parts of a job, such as its log, can be read while being changed.
- The queue has no size limit and is lost on restart.

## Error handling

| Layer | Behaviour |
|---|---|
| Services | `BusinessRuleException` for rules; `GeminiException` and `ElevenLabsException` for providers |
| API | `ApiExceptionHandler` turns them into problem documents without stack traces |
| Background run | The failed step stores a readable message; unknown errors get a general one |
| Restart | `markInterruptedRuns` marks unfinished runs as failed and ready to retry |
| Browser | Shows `detail` in a banner and keeps polling if the backend is offline |

### Failure scenarios

| Scenario | What happens now | Missing |
|---|---|---|
| ffmpeg missing | One-click and the AI clip stop with a clear message before spending. The step-by-step main video has no early check. | Check at start-up |
| Bad picture or voice data | ffmpeg fails, step marked failed | Validate media before rendering |
| Unsupported codec | Unlikely, as inputs come from known services | Probe the output |
| Missing source files | Media is in the job file; missing items block the render | |
| Sound and picture out of step | Timings come from the voice itself | Automatic check of the result |
| Disk full | Write or ffmpeg error | Free-space check, alerts, retention |
| Render too slow | Stopped after 5 minutes | Configurable limit |
| Server restart | Run marked failed; finished steps are kept. A picture batch in progress is only saved when it ends, so pictures drawn in that batch are lost. | Automatic resume, saving after each picture |
| Many requests at once | One-click runs queue; step-by-step runs do not | Overall limit |
| Provider quota used up | Gemini text retries, then fails. Seen in saved jobs: a 429 daily free-tier limit and a 503. | Tell daily limits from short ones |
| Large media | All jobs are kept in memory | External storage |

## Strengths

- AI writes, but Java decides whether a script passes.
- Paid work is ordered and reused so a retry costs less.
- Every step has a time, usage, cost and error record.
- `GeminiClient` is an interface, so most text steps can be tested without a key.
- The main render has no service fee and does not depend on an AI video model.

## Architectural weaknesses

1. No authentication or user separation.
2. Media and job data share one in-memory object and one file.
3. Workflow, web server and rendering share one process and its memory.
4. **Human approval is recorded but not enforced.** `Job.approvedAt` is never read.
5. No course, tenant or user links.
6. The writer and checker use the same model by default.
7. Pictures, voice and AI video have no provider interface, unlike text.

## Test evidence

On 30 December 2026, all **51 backend tests passed**, in 18 seconds. They cover the rule checks, timing, a real ffmpeg render, retries, restart recovery, and full flows against stubbed providers. The frontend type-check and production build also passed. There are no frontend, load or security tests, and no live provider calls were made for this analysis.
