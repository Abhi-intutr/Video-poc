# API documentation

The backend has 23 endpoints in two groups: 5 for the one-click flow (`/api/videos`) and 18 for the step-by-step flow (`/api/jobs`).

## Rules for every endpoint

| Topic | Behaviour |
|---|---|
| Base address | `http://localhost:8080` locally. The browser uses Vite on port 5173, which forwards `/api`. |
| **Authentication** | **None.** No login, API key, role or rate limit. Any caller can read every job and spend provider credits. |
| Headers | `Content-Type: application/json` when there is a body |
| JSON names | `snake_case` |
| Errors | `application/problem+json` (RFC 7807); the readable message is in `detail` |

### Error codes

| Status | When |
|---|---|
| 400 | A field is missing, too long or not allowed; the body is not valid JSON |
| 404 | No job with that ID |
| 409 | The request is valid but not possible now. Also used when the main ffmpeg render fails. |
| 502 | Gemini or ElevenLabs failed or could not be reached |
| 503 | A key or voice ID is missing (step-by-step calls). One-click calls return 409 for this. |
| 500 | Anything unexpected. Details go only to the server log. |

Mapping is in [`ApiExceptionHandler`](../../backend/src/main/java/com/example/poshvideo/web/ApiExceptionHandler.java).

```json
{
  "type": "about:blank",
  "title": "Conflict",
  "status": 409,
  "detail": "This video is already being made.",
  "instance": "/api/videos/3f9c1a7e/generate"
}
```

## One-click endpoints

Source: [`VideoController`](../../backend/src/main/java/com/example/poshvideo/web/VideoController.java). Replies leave out media, so they are cheap to poll.

### POST /api/videos

Creates a job from a topic and fact sheet and starts it in the background. Returns **202**.

| Field | Rule |
|---|---|
| `topic_description` | Required, max 2,000 characters |
| `learning_objective` | Required, max 500 |
| `role` | Required, max 100 |
| `facts` | Required, at least one. No maximum number. |
| `facts[].fact` | Required, max 1,000 |
| `facts[].status` | Required: `draft`, `approved` or `rejected`. The web page fills in `draft` when a file leaves it out; direct callers must send it. |
| `facts[].id` | Optional, max 20, unique. Missing IDs become `F1`, `F2`, … |
| `facts[].source` | Optional: `title` (300), `section` (100), `url` (1,000) |
| `facts[].conditions` | Optional, up to 20 items of 500 characters |
| `facts[].in_force` | Optional: `yes`, `no` or `unverified` |

```bash
curl -X POST http://localhost:8080/api/videos \
  -H 'Content-Type: application/json' \
  -d '{
    "topic_description": "Which committee handles complaints under the POSH Act.",
    "learning_objective": "Decide whether your workplace needs an Internal Committee.",
    "role": "employee",
    "facts": [
      {
        "id": "F2",
        "fact": "The employer sets up the Internal Committee by a written order.",
        "source": {"title": "POSH Act, 2013", "section": "4(1)", "url": null},
        "status": "draft",
        "in_force": "yes"
      }
    ]
  }'
```

This shows the format. One fact is unlikely to support a full script.

Example reply, shortened:

```json
{
  "id": "3f9c1a7e",
  "learning_objective": "Decide whether your workplace needs an Internal Committee.",
  "topic_description": "Which committee handles complaints under the POSH Act.",
  "role": "employee",
  "created_at": "2026-12-30T09:05:06.413737Z",
  "steps": [
    {
      "key": "FACTS",
      "status": "DONE",
      "started_at": "2026-12-30T09:05:06.434533Z",
      "finished_at": "2026-12-30T09:05:06.434926Z",
      "detail": "1 fact approved from the uploaded fact sheet",
      "error": null,
      "input_tokens": 0,
      "output_tokens": 0,
      "characters": 0,
      "cost_usd": 0.0
    },
    {"key": "SCRIPT", "status": "WAITING"}
  ],
  "video_ready": false,
  "video_generated_at": null,
  "script": null,
  "log": ["2026-12-30T09:05:06.413Z  Job created"]
}
```

**Calling this approves every fact that is not `rejected`,** including ones marked `unverified`.

Errors: 400 for invalid fields; 409 for duplicate fact IDs, no usable facts, missing keys or no ffmpeg.

### POST /api/videos/{id}/generate

Starts, retries or remakes the video of an existing job. No body. Returns **202** and the same structure. Finished steps are kept. If the job has no facts, Gemini drafts and the run approves them **with no person reviewing them**; the audit says so.

Errors: 404; 409 if already running or not set up.

### GET /api/videos

Lists one-click runs and finished step-by-step videos, newest first. Returns an array of the structure above. The page calls it every 2 seconds while a video is active.

### GET /api/videos/{id}

Returns one video. Errors: 404.

### GET /api/videos/{id}/file

Returns the MP4 as `video/mp4`. Errors: 404; 409 "This video is not ready yet."

## Step-by-step endpoints

Source: [`JobController`](../../backend/src/main/java/com/example/poshvideo/web/JobController.java). Except for the list, each returns the **whole job, including base64 media**, so replies can exceed 20 MB. Work runs inside the request. While a one-click run is active, the step endpoints return 409; publishing has no such check.

| Method and path | Body | What it does | Main 409 reasons |
|---|---|---|---|
| `POST /api/jobs` | `topic_description`, `learning_objective`, `role` | Creates a job. Returns **201**. | |
| `GET /api/jobs` | | Every job with all media | |
| `GET /api/jobs/{id}` | | One job | |
| `POST /api/jobs/{id}/facts/build` | Optional `source_documents`, max 60,000 | Gemini drafts up to 40 facts from the text, or from web search if empty | Unusable model reply |
| `POST /api/jobs/{id}/facts/sample` | | Loads 7 sample POSH facts | |
| `PUT /api/jobs/{id}/facts` | Array of facts | Saves a person's review. A change discards the script and media. | Duplicate IDs |
| `POST /api/jobs/{id}/script` | Optional `use_check_feedback` | Writes the script, up to 3 attempts | No approved facts |
| `POST /api/jobs/{id}/check` | | Code checks, then the AI check | No script |
| `POST /api/jobs/{id}/script/approve` | | Records approval and prepares production | Checks not passed |
| `POST /api/jobs/{id}/production/prepare` | | Prepares production again and clears media | Checks not passed |
| `POST /api/jobs/{id}/production/images` | | One picture per scene. Draws all again if all exist. | Checks not passed |
| `POST /api/jobs/{id}/production/voice` | `language`: `english` or `hindi` | Creates the voice | Other language; no Hindi text yet |
| `POST /api/jobs/{id}/production/illustrated-video` | | Makes the main MP4, creating missing pictures or voice first | Checks not passed; render failed |
| `POST /api/jobs/{id}/production/hindi` | | Translates the narration | Unusable model reply |
| `POST /api/jobs/{id}/production/omni-voice` | | Voice for the 15-second clip | Could not fit 15 seconds |
| `POST /api/jobs/{id}/production/omni-video` | | Makes the 15-second AI clip | No ffmpeg |
| `POST /api/jobs/{id}/production/publish` | | Marks the package published | Hindi text, either voice or any picture missing |
| `GET /api/jobs/{id}/production/package` | | Returns the same job as `GET /api/jobs/{id}` | |

All paths with `{id}` can return 404. Steps that call a provider can return 502 or 503.

### Examples

```bash
curl -X POST http://localhost:8080/api/jobs/3f9c1a7e/production/voice \
  -H 'Content-Type: application/json' \
  -d '{"language": "english"}'
```

A script that fails its rules is **not** an HTTP error. The call returns 200 and `check_report` explains why:

```json
{
  "status": "script_review",
  "check_report": {
    "code_checks": [
      {
        "name": "Narration is 75 to 140 words",
        "passed": false,
        "details": ["narration is 62 words; it must be 75 to 140"]
      }
    ],
    "code_passed": false,
    "prompt2": null,
    "prompt2_passed": null,
    "passed": false
  }
}
```

## Call order

**One click**

```mermaid
sequenceDiagram
    participant C as Client
    participant A as API
    C->>A: POST /api/videos
    A-->>C: 202 with id
    loop Until done or failed
        C->>A: GET /api/videos/{id}
        A-->>C: Step statuses
    end
    alt A step failed
        C->>A: POST /api/videos/{id}/generate
    else video_ready is true
        C->>A: GET /api/videos/{id}/file
        A-->>C: MP4
    end
```

**Step by step**

```text
POST /api/jobs
→ POST …/facts/build  or  …/facts/sample  or  PUT …/facts
→ PUT …/facts (approve)
→ POST …/script
→ POST …/check
→ POST …/script/approve
→ POST …/production/illustrated-video
→ GET /api/videos/{id}/file
```

## Before exposing this API

Add authentication and per-user access checks, rate and cost limits, a cap on the number of facts, media links instead of base64, and paging for lists. No OpenAPI description exists.
