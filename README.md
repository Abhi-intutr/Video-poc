# POSH Act video pipeline: proof of concept

Covers the full PoC flow: **upload fact sheet → write script (Prompt 1) → check script (code checks, then Prompt 2) → illustrations → voice → video**, started with one button.

- `backend/`: Spring Boot 3.5, Java 21, Maven. The Gemini key stays here.
- `frontend/`: React + TypeScript + Vite, managed with pnpm. Proxies `/api` to the backend.

## Run it

```bash
# 1. backend (needs Java 21 and Maven)
cd backend
cp .env.example .env          # then put your GEMINI_API_KEY in .env
mvn spring-boot:run           # http://localhost:8080

# 2. frontend (second terminal)
cd frontend
pnpm install
pnpm dev                      # http://localhost:5173
```

Jobs are saved as JSON in `backend/data/jobs/`, so a restart loses nothing.

## The flow in the UI

One learning object makes one 15-second video.

1. Enter the learning objective, description and role (default `employee`), and upload a JSON fact sheet.
2. Click **Generate video**. This approves every uploaded fact except those marked `rejected`, and starts the work in the background. Videos are made one at a time; later ones wait their turn.
3. **Audit** shows each step (Facts, Script, Check, Illustrations, Voice, Video) with its status, time, usage, estimated cost and any error, plus the approved script and the activity log.
4. Play or download the finished MP4 on the same page.

No person approves the script here. It is approved automatically only if it passes every code check and Prompt 2. A script that fails the check is rewritten up to `pipeline.max-script-retries` times, then the run stops before any image, voice or video is paid for.

**Retry** continues a failed run from the step that failed and keeps finished steps. A script the check rejected is written again from the feedback. A backend restart marks unfinished runs as failed so they can be retried.

The five-step version with human approval is on the `dev` branch.

### Upload JSON format

Upload either a JSON array or an object with a `facts` array. Only `fact` is required. Every fact is used unless its `status` is `rejected`.

```json
[
  {
    "id": "F1",
    "fact": "The employer sets up the Internal Committee by a written order.",
    "source": {
      "title": "POSH Act, 2013",
      "section": "4(1)",
      "url": "https://example.gov/posh-act.pdf"
    },
    "status": "approved"
  }
]
```

## Code checks (`ScriptChecker`)

JSON structure and fields; cited fact IDs exist and are approved; fact and example lines cite a fact; every number in a fact line or on-screen text appears in a cited fact (digits or words, including lakh and crore); no "always / never / all / guaranteed / the only" beyond the facts; narration 75 to 120 words counted by code for a roughly 30 to 60 second video; 4 to 12 scenes, usually 4–6 for 30 seconds and 8–12 for 60 seconds; one illustration per scene; at most 2 AI clips; on-screen text at most 6 words. Prompt 2 must also return a verdict for every line.

Not covered by code: whether "up to", "can" and "may" survive. Prompt 2 judges that.

## Configuration (`backend/src/main/resources/application.yml`)

| Setting | Default | Notes |
|---|---|---|
| `GEMINI_API_KEY` | none | in `backend/.env` or the environment |
| `ELEVENLABS_API_KEY` | none | in `backend/.env` or the environment; required for voice generation |
| `ELEVENLABS_VOICE_ID` | none | copy the voice ID from ElevenLabs My Voices |
| `ELEVENLABS_TTS_MODEL` | `eleven_multilingual_v2` | ElevenLabs model used for English and Hindi narration |
| `ELEVENLABS_OUTPUT_FORMAT` | `mp3_44100_128` | MP3 output format returned by ElevenLabs |
| `GEMINI_FACT_MODEL`, `GEMINI_SCRIPT_MODEL`, `GEMINI_CHECK_MODEL` | `gemini-3.8-flash` | the design says Prompt 2 should ideally use a different model |
| `GEMINI_IMAGE_MODEL` | `gemini-2.5-flash-image` | image-capable Gemini model used for scene illustrations |
| `GEMINI_OMNI_MODEL` | `gemini-omni-1.2-flash` | Gemini Omni video model |
| `GEMINI_OMNI_RESOLUTION` | `720p` | Omni MP4 resolution |
| `GEMINI_OMNI_ASPECT_RATIO` | `16:9` | Omni MP4 aspect ratio |
| `gemini.temperature` | unset | Google's 3.8 Flash migration notes say to drop `temperature`, `top_p` and `top_k`, so the doc's 0.2 and 0 are not sent |
| `GEMINI_THINKING_LEVEL` | model default | `low`, `medium` or `high` |
| `pipeline.language-style` | plain, friendly English for employees in India | fills `{{language_style}}` in Prompt 1 |
| `pipeline.max-script-retries` | 2 | |
| `pricing.*` | published USD prices | used only for the estimated costs in the audit list; check them when a model changes |

Prompts are plain files in `backend/src/main/resources/prompts/`. Prompt 1 and Prompt 2 are Appendix A word for word. The fact-sheet prompt (`facts-*.txt`) is new, because the doc lists it as still to design.

## API

The page uses `POST /api/videos` · `GET /api/videos` · `GET /api/videos/{id}` · `POST /api/videos/{id}/retry` · `GET /api/videos/{id}/file`.

The step-by-step endpoints still work: `POST /api/jobs` · `GET /api/jobs` · `GET /api/jobs/{id}` · `POST /api/jobs/{id}/facts/build` · `POST /api/jobs/{id}/facts/sample` · `PUT /api/jobs/{id}/facts` · `POST /api/jobs/{id}/script` · `POST /api/jobs/{id}/check` · `POST /api/jobs/{id}/script/approve` · `POST /api/jobs/{id}/production/prepare` · `POST /api/jobs/{id}/production/hindi` · `POST /api/jobs/{id}/production/images` · `POST /api/jobs/{id}/production/omni-voice` · `POST /api/jobs/{id}/production/omni-video` · `POST /api/jobs/{id}/production/voice` · `POST /api/jobs/{id}/production/publish` · `GET /api/jobs/{id}/production/package`

## Tests

`mvn test` runs the unit tests (number extraction, every code check) and `JobFlowTest`, which drives the whole flow through the REST API with Gemini stubbed, so it needs no key.

## Known limits

- Fact sources come from the model. A URL or section number may be wrong, so open each source before approving. The page lists the URLs the search actually returned.
- Fact building uses Google Search with free-form JSON parsing, because JSON mode is not combined with search here.
- Single user, no login, jobs in local files rather than Postgres.
- The step-by-step endpoints run synchronously, so a Gemini call can take up to a minute.
- ElevenLabs generates MP3 audio using the configured voice ID. The Omni voice action creates a separate English narration of about 28–31 words, measures the MP3 and shortens the text until it fits under 14.8 seconds, then Gemini Omni animates the scene illustrations (up to 6, its limit), each in a time slot under the sentence it best matches (its API accepts no audio input), and a bundled ffmpeg replaces the clip's sound with the ElevenLabs track. The bundled binary is for Apple Silicon Macs; add the matching `jave-nativebin-*` dependency for another platform. The MP4 is fixed at 15 seconds. The Omni API supports 3–15 second video outputs, so it is not the 30–60 second final renderer. The regular animation remains a browser preview.
- Number checks are English only.
