# Video generation POC: documentation

This application turns an approved list of facts into a narrated, illustrated training video of about a minute. Its first subject is India's POSH Act.

**Status, 30 December 2026:** works locally; not ready for production. This documentation describes the working copy on branch `feat/Video-n-llm`, including changes not yet committed.

## Read this first

| You are | Start with |
|---|---|
| Management | [Executive summary](EXECUTIVE_SUMMARY.md) |
| An architect | [Technical architecture](TECHNICAL_ARCHITECTURE.md), then [limitations and roadmap](LIMITATIONS_AND_ROADMAP.md) |
| A new developer | This page, then [end-to-end workflow](END_TO_END_WORKFLOW.md) |
| Working on video | [FFmpeg implementation](FFMPEG_IMPLEMENTATION.md) |
| Calling the API | [API documentation](API_DOCUMENTATION.md) |
| Deploying it | [Deployment, performance and cost](DEPLOYMENT_GUIDE.md) |

Also: [technology stack](TECHNOLOGY_STACK.md) and [database and data flow](DATABASE_AND_DATA_FLOW.md).

## The problem

Short training videos on law and policy are easy to get wrong. A missing "up to" or "may" changes the meaning, and general AI tools can invent facts. Making each video by hand needs a writer, a reviewer, an illustrator, a narrator and an editor.

The POC tests one answer: let AI do the creative work, but only from a fact sheet, and check the result with ordinary code and a second AI call.

This purpose is drawn from the prompts, code and project notes. The original design document that the code comments mention is not in the project.

## What it does

- Builds a script of 75–140 words from approved facts.
- Checks citations, numbers, wording and length, then reviews every line with a second AI call.
- Draws one picture per scene and records an English voice.
- Produces a 1280×720 MP4 as long as the voice.
- Records the time, usage, estimated cost and errors of each step.
- Optionally makes Hindi text and audio, and a separate 15-second AI-animated clip.

## How it compares with making videos by hand

| | This POC | By hand |
|---|---|---|
| Changing a fact | Change the sheet and make the video again | Rewrite, redraw and record again |
| Link from words to source | Each factual line names its facts | Depends on the team |
| Visual quality and nuance | Still pictures with a slow zoom | Can be far richer |
| Final responsibility | Still needs an expert | Needs an expert |

No time or cost figures for manual production were available, so none are claimed.

## Place in the Intutr ecosystem

**There is no integration today.** The application does not call an Intutr service or read a course. The project contains a [proposal](../superpowers/plans/2026-12-26-intutr-pro-server-video-integration.md) to add the video as a card on a course topic in the Intutr server. The server's code was not examined for this documentation.

## Quick start

Needs Java 21 or later, Maven, Node.js, pnpm, and Gemini and ElevenLabs keys. The bundled ffmpeg supports Apple silicon Macs and is intended for x86-64 Linux.

1. Copy `backend/.env.example` to `backend/.env` and add both keys.
2. Start the backend:

```bash
cd backend && mvn spring-boot:run
```

3. In a second terminal, start the page:

```bash
cd frontend && pnpm install && pnpm dev
```

4. Open `http://localhost:5173`, enter a topic, upload a JSON fact sheet and press **Generate video**. This spends provider credits.

A larger example sheet is in [`fact-sheets/`](../../fact-sheets). Review facts before using them: 37 of its 149 facts are marked unverified.

## Project layout

```text
backend/
  pom.xml                         Dependencies and Java version
  src/main/java/com/example/poshvideo/
    web/        REST controllers and error handler
    service/    Workflow, checks, AI media, ffmpeg
    gemini/     Gemini text client
    model/      Job, facts, script, media, audit
    store/      JSON file storage
    config/     Typed settings
  src/main/resources/
    application.yml               Models, limits and prices
    prompts/                      Text sent to Gemini
  data/jobs/                      Saved jobs (not in Git)
frontend/src/                     React pages
fact-sheets/                      Example fact sheet
research_notes/                   Vendor research, 26 December 2026
docs/superpowers/                 Earlier design and plans
```

## Words used here

| Word | Meaning |
|---|---|
| Fact sheet | The list of statements a script may use |
| Scene | One picture and the sentences spoken over it |
| Prompt 1, Prompt 2 | The Gemini calls that write and check the script |
| Run | One background job from facts to MP4 |
| Mux | Put separate sound and picture into one file |
| AI clip, Omni | The optional 15-second video made by Gemini Omni |

## How this was checked

- The backend source, settings and prompts were read in full, along with the frontend code for the main flow and production.
- The built jar was started without keys, and its main error replies were checked.
- All 51 backend tests passed; the frontend type-check and build passed.
- Two saved jobs were rendered again to measure time and memory.
- Saved videos were inspected with ffmpeg.
- **Not done:** live calls to Gemini or ElevenLabs, any run on Linux, load or security testing, and checking vendor prices or legal facts.
