# End-to-end workflow

A user fills in a short form, uploads a JSON fact sheet and presses **Generate video**. About three to four minutes later (165 s and 221 s in the two complete recorded runs) an MP4 of just under a minute can be played or downloaded.

There are two ways in:

| | One click | Step by step |
|---|---|---|
| Screen | `NewVideoForm` | `StepByStep` |
| Endpoint | `POST /api/videos` | `/api/jobs/...`, one call per step |
| Runs in | One background thread | The web request itself |
| Fact approval | Pressing the button approves every fact not marked `rejected` | A person approves each fact |
| Script approval | Automatic once all checks pass | A person presses Approve |
| Extras | None | Hindi, 15-second AI clip, publish package |

## Sequence: one click

```mermaid
sequenceDiagram
    autonumber
    actor User
    participant UI as React app
    participant VC as VideoController
    participant VR as VideoRunService
    participant JS as JobService
    participant SS as ScriptService
    participant SC as ScriptChecker
    participant CS as CheckService
    participant PS as ProductionService
    participant G as Gemini
    participant E as ElevenLabs
    participant R as IllustratedVideoRenderer
    participant F as JobStore

    User->>UI: Topic, objective, role, fact sheet JSON
    UI->>UI: readFactSheet() checks and tidies the file
    UI->>VC: POST /api/videos
    VC->>VR: start(topic, objective, role, facts)
    VR->>VR: checkSetup(): keys and ffmpeg
    VR->>JS: create() and saveFacts()
    JS->>F: save job
    VR-->>UI: 202 Accepted, job waits in the queue

    loop Every 2 seconds
        UI->>VC: GET /api/videos
        VC-->>UI: Status of each step, no media
    end

    Note over VR: Thread "video-run", one job at a time
    VR->>JS: writeScript()
    JS->>SS: write()
    loop Up to 3 attempts
        SS->>G: Prompt 1, approved facts only
        G-->>SS: Script JSON
        SS->>SC: check()
        SC-->>SS: Seven rule results
    end
    VR->>JS: checkScript()
    JS->>CS: check()
    CS->>SC: check() again
    CS->>G: Prompt 2, line by line
    G-->>CS: Verdicts
    opt Check failed, up to 2 rewrites
        VR->>JS: writeScript() with feedback
        VR->>JS: checkScript()
    end
    VR->>JS: approveScript() automatically
    JS->>PS: prepare()
    VR->>JS: generateImages()
    loop Each scene
        PS->>G: Picture request
        G-->>PS: Picture as base64
    end
    VR->>JS: generateVoice("english")
    PS->>E: Text to speech with timestamps
    E-->>PS: MP3 and character times
    VR->>JS: generateIllustratedVideo()
    PS->>PS: SceneTimer.starts()
    PS->>R: render(slides, voice, seconds)
    R->>R: Draw captions, run ffmpeg
    R-->>PS: MP4 as base64
    JS->>F: save job
    UI->>VC: GET /api/videos/{id}/file
    VC-->>UI: video/mp4
    User->>UI: Play or download
```

## The steps in detail

### 1. The user starts a video

| | |
|---|---|
| **Responsible** | [`NewVideoForm.tsx`](../../frontend/src/components/NewVideoForm.tsx), `readFactSheet` in [`facts.ts`](../../frontend/src/facts.ts) |
| **Input** | Learning objective (max 500 characters), description (max 2,000), role (max 100), JSON file |
| **Processing** | Accepts a JSON array or an object with a `facts` array. Fills missing IDs and statuses. An unknown `in_force` value becomes `unverified`. Shows how many facts are unverified or not current law. |
| **Output** | `POST /api/videos` |
| **Errors** | Invalid JSON, empty sheet, a fact without wording, repeated IDs: shown on the form, nothing is sent |

### 2. The server receives and validates it

| | |
|---|---|
| **Responsible** | `VideoController.create`, `VideoRunService.start` |
| **Processing** | Checks required fields, lengths and allowed values; rejects duplicate fact IDs; approves all facts not rejected; checks API keys and ffmpeg; creates and saves the job; queues it |
| **Output** | HTTP 202 with the job's step list |
| **Errors** | 400 for invalid fields. 409 for duplicate IDs, no usable facts, missing keys or no ffmpeg. The key and ffmpeg checks run before the job exists, so nothing is left behind. |

**Course content: Not Implemented.** The application does not read a course, topic or lesson. The fact sheet is the only content source. In step-by-step mode, a user can paste up to 60,000 characters of source text or let Gemini search the web.

### 3. The background run begins

| | |
|---|---|
| **Responsible** | `VideoRunService.run`, `perform` |
| **Processing** | Takes the first unfinished step, marks it `RUNNING`, does the work, records usage and saves. Repeats until all are done. |
| **Retry** | `plan()` keeps finished steps. Pictures already drawn are reused. The video step always runs again. |
| **Errors** | Any exception marks the step `FAILED` with a readable message and stops the run. The user presses Retry. |

### 4. Gemini writes the script

| | |
|---|---|
| **Responsible** | [`ScriptService.write`](../../backend/src/main/java/com/example/poshvideo/service/ScriptService.java), `prompts/script-system.txt`, `prompts/script-user.txt` |
| **Input** | Objective, description, role and approved facts |
| **Processing** | Asks for JSON: 4–12 scenes, each with narration lines, on-screen text and a picture description. Every factual line must name its fact IDs. `ScriptChecker` then runs; failures go back to Gemini, up to 2 more times. |
| **Output** | `Job.script`, 75–140 words |
| **Errors** | Too few facts: the run stops and lists what is missing. Still failing after 3 attempts: the run stops. |

The seven code checks:

1. Required fields and 4–12 scenes.
2. Every cited fact exists and is approved.
3. Fact and example lines cite a fact.
4. Numbers in fact lines and on-screen text appear in the cited facts, as digits or words, including lakh and crore.
5. No "always", "never", "all", "guaranteed" or "the only" unless the facts say so.
6. Narration is 75–140 words.
7. At most 2 AI-clip scenes and at most 6 words of on-screen text.

### 5. A second Gemini call checks the script

| | |
|---|---|
| **Responsible** | [`CheckService.check`](../../backend/src/main/java/com/example/poshvideo/service/CheckService.java), `prompts/check-system.txt` |
| **Input** | Objective, approved facts and script, without the writer's notes |
| **Processing** | Gemini judges each line as supported, overstated, unsupported or mislabelled, and looks for fairness problems. Java then decides: every line must pass, every line must have a verdict, the objective must be taught, and there must be no fairness issue. |
| **Output** | `Job.check_report` |
| **Errors** | In a one-click run, up to 2 rewrites follow. If it still fails, the run stops before any picture or voice is paid for. |

By default the checker uses **the same model** as the writer, which weakens its independence.

### 6. The production package is prepared

| | |
|---|---|
| **Responsible** | `JobService.approveScript`, `ProductionService.prepare` |
| **Processing** | Joins the lines into one narration, creates one `SceneAsset` per scene, estimates durations at 2.5 words a second and clears older media |
| **Output** | `Job.production`, status `producing` |

### 7. Pictures are created

| | |
|---|---|
| **Responsible** | `ProductionService.generateImages`, [`GeminiImageService.generate`](../../backend/src/main/java/com/example/poshvideo/service/GeminiImageService.java) |
| **Input** | The scene's picture description plus fixed style instructions |
| **Processing** | One request per scene, one after another, at 16:9 |
| **Output** | PNG or JPEG as base64 on each `SceneAsset` |
| **Errors** | HTTP failure or no picture stops the run. **There is no automatic retry**, but finished pictures are kept for the next attempt. |

No reference picture is passed, so people can look different from scene to scene.

### 8. The voice is created

| | |
|---|---|
| **Responsible** | `ProductionService.generateVoice`, [`ElevenLabsTtsService.synthesizeTimed`](../../backend/src/main/java/com/example/poshvideo/service/ElevenLabsTtsService.java) |
| **Input** | The full narration, up to 10,000 characters |
| **Processing** | One request to `/v1/text-to-speech/{voiceId}/with-timestamps`; character times become sentence times |
| **Output** | MP3 and `english_voice_cues` |
| **Errors** | Clear messages for HTTP 401, 402, 404 and 422. **No automatic retry**, including for 429. |

### 9. Scene timing, segments and joining

| | |
|---|---|
| **Responsible** | `ProductionService.generateIllustratedVideo`, `SceneTimer.starts`, `IllustratedVideoRenderer.render` |
| **Input** | Pictures, on-screen text, sentence times, MP3 |
| **Processing** | Works out when each scene starts, draws a caption layer per scene, then makes one ffmpeg call that zooms each picture, adds the caption, fades between scenes and adds the voice |
| **Errors** | Missing pictures or voice; ffmpeg failure; over 5 minutes |

Scenes are not saved as separate video files. They exist only as streams inside one ffmpeg run. See [FFMPEG_IMPLEMENTATION.md](FFMPEG_IMPLEMENTATION.md).

### 10. The video is encoded and saved

| | |
|---|---|
| **Output** | H.264 and AAC in an MP4, 1280×720 at 25 fps |
| **Saved as** | Base64 in `production.illustrated_video_base64` inside `data/jobs/{id}.json` |
| **Clean-up** | The temporary folder is deleted |

### 11. The user watches it

| | |
|---|---|
| **Responsible** | `VideoCard.tsx`, `VideoController.file` |
| **Processing** | When `video_ready` is true, the page plays `/api/videos/{id}/file?v=<time>`. The `v` value makes the browser load a remade video. The server decodes the MP4 from memory. |
| **Errors** | 404 for an unknown job; 409 if the video is not ready |

There is no public or signed link. Anyone who can reach the server and knows the ID can open the file.

## Optional: the 15-second AI clip

This is a separate output, available only step by step.

1. `ProductionService.generateOmniVoice` asks Gemini for a narration of about 28–31 words, voices it and measures it. If it is longer than 14.8 s it is shortened, up to 3 attempts.
2. `ShotPlanner.plan` matches scene pictures to sentences.
3. `GeminiOmniVideoService.generate` sends up to 6 pictures and a timed shot list to Gemini Omni and receives a 15-second MP4.
4. `VoiceMuxer.replaceAudio` replaces its sound with the ElevenLabs voice.

It is not used in the main video.

## Optional: Hindi and publishing

Gemini translates the narration, and ElevenLabs voices it. **No Hindi video is made.** Publishing needs English and Hindi audio plus all pictures. It does not need a finished video. It only records a time and a link to the job's JSON.

## Things to know before relying on this flow

| Finding | Evidence |
|---|---|
| Human script approval can be bypassed through the API. Production checks that the script passed, not that a person approved it. | `ProductionService.approvedScript`; `Job.approvedAt` is written but never read |
| `POST /production/prepare` records "approved by a person" even if nobody pressed Approve. | `ManualStepService.prepare` |
| Each scene's `camera` and `motion` values are checked and displayed, but never affect the video. | No use in `IllustratedVideoRenderer` |
| Writing a new script does not clear the old production. Making a video before approving again could mix new captions with old pictures, or fail if the scene count changed. Found by reading the code, not reproduced. | `JobService.writeScript`, `ProductionService.generateIllustratedVideo` |
| The production screen always ticks "Illustrations" and "Animation", even before pictures exist. | `ProductionStep.tsx` |
