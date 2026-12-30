# POSH Act video pipeline: proof of concept

Covers the full PoC flow: **build fact sheet → write script (Prompt 1) → check script (code checks, then Prompt 2) → a person approves → produce → publish**.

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

## One click: Generate video

Fill in the topic on the front page, upload a JSON fact sheet (format below) and press **Generate video**. That approves every fact not marked `rejected`. It runs as one background job, so the page can be closed: facts, script, check, illustrations, ElevenLabs voice, MP4. Missing API keys or a missing ffmpeg are reported before it starts. Videos are made one at a time; others wait in a queue. If a step fails, press **Retry**: finished steps, and pictures already drawn, are kept and not paid for twice.

**Step by step** opens the screens for reviewing the facts and the script yourself, or for remaking single parts. **Generate video** there needs no fact sheet: if no facts are approved yet, the run drafts and approves them itself, with **no person reviewing them**, and says so in the audit. If some are already approved, it uses only those. The code checks and Prompt 2 must still pass.

The front page also lists your videos. **Audit** shows each step (Facts, Script, Check, Illustrations, Voice, Video) with its status, time, usage, estimated cost and any error, plus the approved script and the activity log. Costs add up across retries, while times are for the latest attempt. The step-by-step buttons are recorded too: missing pictures or voice made by **Make 60-second video** count under their own step, and Hindi and the 15-second AI clip get their own rows. A click that is refused before anything is spent is not recorded. The audit is saved in the job's own file. Costs come from the `pricing` list prices in `application.yml`, not from your invoices. Steps finished before this was added show no time or cost.

The job runs inside this backend and keeps its files on the local disk. It is not a Cloud Run job yet; see `docs/superpowers/plans/2026-12-26-intutr-pro-server-video-integration.md`.

## The flow in the UI, step by step

1. **Inputs**: learning objective, description, role (default `employee`). "Fill in the POSH Act sample" prefills them.
2. **Fact sheet**: Gemini drafts up to 40 facts with sources (Google Search, or only the text you paste). You can also upload a JSON fact sheet directly; this skips generation, has no 40-fact cap, loads the rows into the review table, and lets you edit/approve/reject them before saving. Every fact must have `fact`; `id`, `source`, `status`, `conditions` and `in_force` (`yes`, `no` or `unverified`) are optional. The script must keep the conditions and must not present a fact marked `no` as current law. "Load Appendix B sample facts" loads the doc's seven facts instead of searching.
3. **Script**: Prompt 1 sees only approved facts. If the code checks fail, the script goes back to Prompt 1 with the specific errors, at most twice. If the facts cover the main point of the objective but not every part, the script leaves the uncovered parts out and the audit lists them. If they do not cover the main point, you get `insufficient_facts` and a list of questions, and no script.
4. **Check**: code checks first. Prompt 2 runs only if they pass, as a separate call. The pass decision is made in code from the line results, not from the model's own verdict. "Approve script" unlocks only when everything has passed.
5. **Production**: approval creates an English narration track, a placeholder storyboard, and timed scenes for the animation preview. Click **Generate real illustrations with Gemini** to render one image per scene using the existing Gemini key. Generate Hindi with Gemini, generate English and Hindi MP3 tracks with the configured ElevenLabs voice, or use the Gemini Omni card to create a separate short English ElevenLabs track and a synchronized 15-second MP4 before publishing and downloading the local production package.

**Make 60-second video** builds an MP4 from the scene illustrations and the full English voice, using the ffmpeg bundled with JAVE. No AI video model is called. Missing illustrations or voice are generated first. The video is as long as the voice.

Changing any fact discards the current script, as the design requires.

### Upload JSON format

Upload either a JSON array or an object with a `facts` array. Missing `status` values become `draft`.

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

JSON structure and fields; cited fact IDs exist and are approved; fact and example lines cite a fact; every number in a fact line or on-screen text appears in a cited fact (digits or words, including lakh and crore); no "always / never / all / guaranteed / the only" beyond the facts; narration 75 to 140 words counted by code for a roughly 30 to 60 second video; 4 to 12 scenes, usually 4–6 for 30 seconds and 8–12 for 60 seconds; one illustration per scene; at most 2 AI clips; on-screen text at most 6 words. Prompt 2 must also return a verdict for every line.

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
| `pricing.*` | list prices, Dec 2026 | change them together with the models |

Prompts are plain files in `backend/src/main/resources/prompts/`. Prompt 1 and Prompt 2 are Appendix A, except for how they handle objectives the facts only partly cover. The fact-sheet prompt (`facts-*.txt`) is new, because the doc lists it as still to design.

## API

`POST /api/videos` (topic and fact sheet in, video started) · `POST /api/videos/{id}/generate` (start, retry or remake; `id` is the job's) · `GET /api/videos` · `GET /api/videos/{id}` · `GET /api/videos/{id}/file`

`POST /api/jobs` · `GET /api/jobs` · `GET /api/jobs/{id}` · `POST /api/jobs/{id}/facts/build` · `POST /api/jobs/{id}/facts/sample` · `PUT /api/jobs/{id}/facts` · `POST /api/jobs/{id}/script` · `POST /api/jobs/{id}/check` · `POST /api/jobs/{id}/script/approve` · `POST /api/jobs/{id}/production/prepare` · `POST /api/jobs/{id}/production/hindi` · `POST /api/jobs/{id}/production/images` · `POST /api/jobs/{id}/production/omni-voice` · `POST /api/jobs/{id}/production/omni-video` · `POST /api/jobs/{id}/production/voice` · `POST /api/jobs/{id}/production/publish` · `GET /api/jobs/{id}/production/package`

## Tests

`mvn test` runs the unit tests (number extraction, every code check) and `JobFlowTest`, which drives the whole flow through the REST API with Gemini stubbed, so it needs no key.

## Known limits

- Fact sources come from the model. A URL or section number may be wrong, so open each source before approving. The page lists the URLs the search actually returned.
- Fact building uses Google Search with free-form JSON parsing, because JSON mode is not combined with search here.
- Single user, no login, jobs in local files rather than Postgres.
- The step-by-step buttons run synchronously, so a Gemini call can take up to a minute.
- ElevenLabs generates MP3 audio using the configured voice ID. The Omni voice action creates a separate English narration of about 28–31 words, measures the MP3 and shortens the text until it fits under 14.8 seconds, then Gemini Omni animates the scene illustrations (up to 6, its limit), each in a time slot under the sentence it best matches (its API accepts no audio input), and a bundled ffmpeg replaces the clip's sound with the ElevenLabs track. Binaries are bundled for Apple Silicon Macs and 64-bit Intel/AMD Linux; add the matching `jave-nativebin-*` dependency for another platform. The MP4 is fixed at 15 seconds. The Omni API supports 3–15 second video outputs, so it is not the 30–60 second final renderer. The regular animation remains a browser preview.
- Number checks are English only.
