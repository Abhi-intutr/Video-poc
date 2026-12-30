# Technology stack

Versions come from build files, the lockfile, Maven's resolved dependencies and the binaries themselves. "Requested" means the project states a version; "resolved" means the version actually used.

## Consolidated table

| Technology | Version | Purpose | Where |
|---|---|---|---|
| Java | 21 requested; built and tested here on JDK 27 | Backend language | [`pom.xml`](../../backend/pom.xml) |
| Spring Boot | 3.5.7 | Backend framework | `pom.xml` |
| Spring MVC | 6.2.12 resolved | REST API | `web/` package |
| Embedded Tomcat | 10.1.48 resolved | Web server | via `spring-boot-starter-web` |
| Jackson | 2.19.2 resolved | JSON for the API, model replies and job files | throughout |
| Hibernate Validator | 8.0.3.Final resolved | Request validation | `web/`, `model/Fact` |
| Spring `RestClient` on the JDK HTTP client | Spring 6.2.12 | Calls Gemini and ElevenLabs | `GeminiHttpClient`, `GeminiImageService`, `GeminiOmniVideoService`, `ElevenLabsTtsService` |
| Maven | 3.9.12 on this machine; no wrapper in the project | Build and dependencies | `pom.xml` |
| JAVE (`jave-core`) | 4.2.0 | Finds and unpacks ffmpeg | `VoiceMuxer.ffmpeg()` |
| ffmpeg | 9.0 (Mac), 9.0.1 (Linux) | Renders and muxes MP4s | `IllustratedVideoRenderer`, `VoiceMuxer` |
| Java 2D and ImageIO | part of the JDK | Draws caption layers | `IllustratedVideoRenderer.caption` |
| JUnit 5 / Mockito | 5.12.2 / 5.17.0 resolved | Tests | `backend/src/test` |
| React | 19.3.1 resolved | User interface | [`frontend/src`](../../frontend/src) |
| TypeScript | 5.9.3 resolved | Frontend language | `frontend/tsconfig.json` |
| Vite | 6.4.6 resolved | Dev server, proxy, build | [`vite.config.ts`](../../frontend/vite.config.ts) |
| pnpm | 11.20.0 on this machine | Frontend packages | `pnpm-lock.yaml` |
| Gemini text model | `gemini-3.8-flash` | Facts, script, check, Hindi, short narration | [`application.yml`](../../backend/src/main/resources/application.yml) |
| Gemini image model | `gemini-2.5-flash-image` | One picture per scene | `GeminiImageService` |
| Gemini Omni | `gemini-omni-1.2-flash` | Optional 15-second AI clip | `GeminiOmniVideoService` |
| Google Search grounding | Gemini tool | Finds sources when no text is supplied | `FactSheetService` |
| ElevenLabs | model `eleven_v4` | English and Hindi voice, with timings for English | `ElevenLabsTtsService` |

**Not used:** a database, a message broker, a cache, cloud storage, Docker, CI, Spring Security, Spring Actuator, LangChain or Spring AI.

## Backend choices

The reasons below are read from the design and code comments where they exist; otherwise they are this analysis's interpretation.

| Topic | What the project does | Why it suits a POC, and the limit |
|---|---|---|
| Architecture | One layered application: `web` → `service` → `store` / `gemini` | Easy to follow; everything shares one process |
| API | REST with JSON in `snake_case`; errors as RFC 7807 problem documents | Consistent for the frontend |
| Background work | One `Executors.newSingleThreadExecutor` thread in `VideoRunService` | No broker needed; the queue is lost on restart |
| Files | One JSON file per job, media included as base64 | No database needed; files with media reach 13–22 MB |
| Configuration | Typed `@ConfigurationProperties` records plus an optional `backend/.env` | Keys stay on the server |
| ffmpeg through JAVE | Binary comes with the build | No installation step; adds about 114 MB of binaries (the built jar is 70 MB) |

## Video technology

| Topic | Implementation |
|---|---|
| Integration | `ProcessBuilder` starts the bundled ffmpeg; no JNI and no JAVE encoding API |
| Encoding | H.264 (`libx264`, medium, CRF 20), `yuv420p`; AAC at 160 kbit/s |
| Decoding | ffmpeg detects PNG or JPEG from the content; MP3 for the voice |
| Joining | `xfade` between scenes inside one filter graph; no joining of video files |
| Size and rate | 1280×720 at 25 fps. The AI clip is 1280×720 at 24 fps |
| Transitions | 0.5 s fade only |
| Motion | Slow 8% zoom on every scene |
| Output | MP4 with `faststart` |

Full commands are in [FFMPEG_IMPLEMENTATION.md](FFMPEG_IMPLEMENTATION.md).

## What is AI and what is ordinary code

| Output | Made by | AI? |
|---|---|---|
| Fact sheet | Uploaded JSON, seven sample facts, or a Gemini draft | Optional |
| Script, on-screen text, picture descriptions | Gemini | Yes |
| Rule checks on the script | `ScriptChecker`, `NumberExtractor` | No |
| Second opinion on each line | Gemini, in a separate call | Yes |
| Pictures | Gemini image model | Yes |
| Voice | ElevenLabs | Yes |
| Scene timing | `SceneTimer`, `Mp3Duration` | No |
| Captions, zoom, fades, MP4 | Java 2D and ffmpeg | No |
| Hindi text | Gemini | Yes |
| 15-second animated clip | Gemini Omni; ffmpeg replaces the sound | Yes |

**Does making a video need a language model?** The final render does not: given pictures and a timed voice it runs entirely on the server. The application's full workflow does, because it only accepts a script written and checked by Gemini. There is no screen for typing a script or uploading pictures.

The application uses no stock footage and no video templates. The storyboard SVG is only a placeholder until real pictures exist.

## Configuration

| Variable | Default in `application.yml` | Required |
|---|---|---|
| `GEMINI_API_KEY` | empty | Yes |
| `ELEVENLABS_API_KEY` | empty | Yes, for voice |
| `ELEVENLABS_VOICE_ID` | a specific voice ID is set | No |
| `ELEVENLABS_TTS_MODEL` | `eleven_v4` | No |
| `ELEVENLABS_OUTPUT_FORMAT` | `mp3_44100_128` | No; must stay MP3 |
| `GEMINI_FACT_MODEL`, `GEMINI_SCRIPT_MODEL`, `GEMINI_CHECK_MODEL` | `gemini-3.8-flash` | No |
| `GEMINI_IMAGE_MODEL` | `gemini-2.5-flash-image` | No |
| `GEMINI_THINKING_LEVEL` | empty (model default) | No |
| `GEMINI_OMNI_MODEL`, `GEMINI_OMNI_RESOLUTION`, `GEMINI_OMNI_ASPECT_RATIO` | `gemini-omni-1.2-flash`, `720p`, `16:9` | No |

`pipeline.data-dir` is `./data`, and `pipeline.max-script-retries` is 2.

## Where the root README differs from the code

| README says | The code says |
|---|---|
| Default voice model is `eleven_multilingual_v2` | `eleven_v4` |
| There is no default voice ID | One is set in `application.yml` |
| The API list has 17 job endpoints | There are 18; `POST /api/jobs/{id}/production/illustrated-video` is missing |

## Dates to watch

The project's research notes, read from vendor pages on 26 December 2026, record that `gemini-2.5-flash-image` shuts down on **15 March 2027**. They were not rechecked for this document.
