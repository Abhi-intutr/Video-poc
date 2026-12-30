# Capabilities, limitations and roadmap

The POC proves that approved facts can become a narrated video of about a minute at low cost. It is not ready for customers: it has no login, no course link, local storage only and an approval step that can be bypassed.

## Feature assessment

| Feature | Status | Implementation | Remarks |
|---|---|---|---|
| Video generation | Implemented | `VideoRunService`, `IllustratedVideoRenderer` | Four saved videos of 51.7–60.6 s |
| Video stitching | Partially Implemented | `xfade` in `IllustratedVideoRenderer` | Joins still-picture scenes with fades. Does not join video clips. |
| Audio integration | Implemented | `ElevenLabsTtsService`, `VoiceMuxer` | English voice with sentence timing |
| Course integration | Planned | None in code | A written plan exists for the Intutr server |
| Video storage | Partially Implemented | `JobStore` | Base64 in local JSON files; no cloud storage |
| Cloud deployment | Planned | None in code | No Dockerfile or cloud configuration |
| Error handling | Partially Implemented | `ApiExceptionHandler`, `RunStep`, Retry | Clear messages, but media calls are not retried automatically |
| Background processing | Partially Implemented | One thread in `VideoRunService` | Queue is lost on restart; step-by-step work blocks the request |
| Script writing and checking | Implemented | `ScriptService`, `ScriptChecker`, `CheckService` | Rules in Java plus a second AI check |
| Human approval | Partially Implemented | `JobService.approveScript` | Recorded, not enforced |
| AI-animated clip | Implemented | `GeminiOmniVideoService` | 15 seconds only; separate from the main video |
| Hindi | Partially Implemented | `ProductionService.generateHindi` | Text and voice, no video |
| Subtitles | Not Implemented | | Short on-screen text only |
| Music | Not Implemented | | |
| Video templates | Not Implemented | | One fixed style |
| Usage and cost audit | Implemented | `UsageMeter`, `AuditPanel` | Estimates from configured prices |
| Login and user separation | Not Implemented | | |
| Monitoring | Not Implemented | | Console log only |
| Rendering on Linux | Cannot Verify | Linux ffmpeg is bundled | Not run |

## Main limitations

### Content and trust

| Limitation | Why it matters |
|---|---|
| One click approves every uploaded fact, including `unverified` ones, and makes the video from a script no person has read | This is legal training. The form warns about unverified facts but does not stop the run. |
| Production does not check that a person approved the script | The review step can be skipped through the API |
| The writer and checker use the same model by default | They may share the same mistakes |
| Number and wording checks are English only | Hindi is not checked after translation |
| Numbers in "example" lines, and on-screen number words without a citation, are not checked by code | Only the AI check covers them |
| Pictures are never checked | A wrong or unsuitable picture can reach the video |
| Source links are not opened or verified | A draft fact may cite the wrong section |

The project's own fact sheet of 30 December 2026 shows the risk: of 149 facts, 37 are marked `unverified` and 10 are not current law.

### Product

- No course, topic or learner connection.
- No editing of the script, one scene's picture or timing.
- Every scene uses the same zoom and fade; the script's camera and motion choices are ignored.
- People can look different from scene to scene.
- 720p only.

### Engineering

- Large base64 jobs in memory and in one file each.
- One server, one queue thread, no resume after restart.
- No authentication, spending limit, monitoring, CI or container.
- `gemini-2.5-flash-image` is recorded in the project's research as ending on 15 March 2027.

## Roadmap (Proposed)

Nothing in this section exists in the code unless it says so.

### Priority 1: needed before any pilot

| Improvement | Technical importance | Business value |
|---|---|---|
| Enforce human approval of facts, script and finished video | High | High: protects legal accuracy |
| Block `unverified` facts, or require a person to accept each one | High | High |
| Login, roles and tenant separation | High | High |
| Media in object storage; job data in a database | High | Medium |
| Container image, and a proven render on the target Linux server | High | High |
| Replace the image model before its shutdown date | High | High |
| Written answers on sending customer text to providers, and on licence terms | | High |

### Priority 2: needed for reliable use

| Improvement | Technical importance | Business value |
|---|---|---|
| Durable queue with a separate rendering worker | High | Medium |
| Automatic retry for picture and voice calls | High | Medium |
| Save each picture as soon as it is made | Medium | Medium |
| Stop ffmpeg when the server stops; keep the AI clip if muxing fails | Medium | Low |
| A different model for the checker | Medium | High |
| Metrics, alerts and spending limits | High | Medium |
| Topic content as the fact source, still reviewed by a person | Medium | High |

### Priority 3: better videos

| Area | Improvement |
|---|---|
| Subtitles | The sentence timings already saved could produce a subtitle file. This is the cheapest accessibility gain. |
| Hindi and other languages | Timed voice and a video per language, checks after translation, and a font for the script |
| Consistent characters | Send the first picture as a reference for later scenes |
| Templates | Named styles for colours, captions and intro or closing cards |
| Transitions and motion | Use the script's `camera` value to vary the movement |
| Quality | 1080p output, after measuring memory and time |
| Editing | Redo one scene without redoing the rest |
| Audio | Optional music at a low level, with loudness levelling |

### Priority 4: scale

Several rendering workers, bulk creation for a whole course, content delivery through a CDN, and view reporting.

## Suggested order

```mermaid
flowchart LR
    A["1. Trust<br/>enforced approvals,<br/>verified facts"] --> B["2. Foundation<br/>login, database,<br/>object storage"]
    B --> C["3. Linux and cloud<br/>container, worker,<br/>measured renders"]
    C --> D["4. Course link<br/>topic content in,<br/>video card out"]
    D --> E["5. Pilot<br/>one POSH course,<br/>expert review"]
    E --> F["6. Quality and scale<br/>subtitles, languages,<br/>templates"]
```

The project already holds a [six-phase integration plan](../superpowers/plans/2026-12-26-intutr-pro-server-video-integration.md) for the Intutr server. It is a proposal. Parts of its POC description are out of date: for example, it says JAVE 3.5.0 for Mac only, while the project now uses 4.2.0 with a Linux binary.
