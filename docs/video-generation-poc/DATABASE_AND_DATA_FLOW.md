# Database and data flow

**The POC has no database.** There are no tables, JPA entities, SQL or migration scripts, and `pom.xml` has no database driver. Each video job is one JSON file, held in memory while the server runs.

## Storage

[`JobStore`](../../backend/src/main/java/com/example/poshvideo/store/JobStore.java) is the only storage class.

| Operation | How it works |
|---|---|
| Start-up | `load()` reads every `data/jobs/*.json` file into a `ConcurrentHashMap`. Unreadable files are skipped with a warning. |
| Read | `find(id)` and `all()` answer from memory. `all()` sorts newest first. |
| Write | `save(job)` writes `{id}.json.tmp`, then moves it over `{id}.json`, so a crash while writing should not damage the previous file. |
| Delete | Not Implemented. Jobs and media stay until someone removes the files. |

Media is stored **inside** the JSON as base64, which is about a third larger than the original. On 30 December 2026 the folder held nine jobs using 106 MB; jobs with media were 13–22 MB each.

`data/videos/` also exists locally with one MP4. No application code reads or writes that folder.

## Data model

This is the structure inside one job file, **not a set of tables**.

```mermaid
erDiagram
    JOB ||--o{ FACT : "fact_sheet"
    JOB ||--o| SCRIPT : "script"
    JOB ||--o| CHECK_REPORT : "check_report"
    JOB ||--o| PRODUCTION : "production"
    JOB ||--o{ RUN_STEP : "run_steps"
    SCRIPT ||--o{ SCENE : "scenes"
    SCENE ||--|{ LINE : "lines"
    LINE }o--o{ FACT : "fact_ids"
    CHECK_REPORT ||--|{ CHECK_RESULT : "code_checks"
    CHECK_REPORT ||--o| PROMPT2_RESULT : "prompt2"
    PRODUCTION ||--o{ SCENE_ASSET : "scenes"
    PRODUCTION ||--o{ VOICE_CUE : "voice cues"

    JOB {
        string id "8 characters"
        string status
        string learning_objective
        string topic_description
        string role
        instant approved_at
        list log
    }
    FACT {
        string id "F1, F2"
        string fact
        object source
        string status "draft, approved, rejected"
        list conditions
        string in_force "yes, no, unverified"
    }
    PRODUCTION {
        string english_narration
        string english_audio_base64
        string illustrated_video_base64
        string hindi_audio_base64
        string omni_video_base64
        instant published_at
    }
    SCENE_ASSET {
        int scene
        string narration
        string image_prompt
        string illustration_base64
    }
    RUN_STEP {
        string key
        string status
        instant started_at
        instant finished_at
        long input_tokens
        double cost_usd
    }
```

The classes are in [`model/`](../../backend/src/main/java/com/example/poshvideo/model). Most are Java records; `Job` and `Production` are changeable objects with public fields.

**Course association: Not Implemented.** A job has no course, topic, module, tenant or user ID. The only learning context is three free-text fields.

## Status

A job has two kinds of status.

`Job.status` follows the review workflow. The diagram shows the main paths; most steps can be run again.

```mermaid
stateDiagram-v2
    [*] --> draft
    draft --> facts_review: facts built, loaded or saved
    facts_review --> script_review: script written
    facts_review --> needs_facts: facts not enough
    needs_facts --> facts_review: facts changed
    script_review --> producing: script approved
    producing --> published: package published
    draft --> failed: Gemini error
    facts_review --> failed: Gemini error
    script_review --> failed: Gemini error
    failed --> script_review: script step run again
```

`run_steps` records each step for the audit: FACTS, SCRIPT, CHECK, ILLUSTRATIONS, VOICE and VIDEO, plus optional HINDI and AI_CLIP. Each is `NOT_STARTED`, `WAITING`, `RUNNING`, `DONE` or `FAILED`.

A finished one-click video stays at `producing`. Only the step-by-step Publish button sets `published`, and it also requires Hindi text and audio. "Published" means a timestamp and a link to the job's own JSON; nothing is sent anywhere.

## Data flow

```mermaid
flowchart LR
    U["Topic form and<br/>fact sheet JSON"] --> J["Job in memory"]
    J --> P1["Gemini: script"] --> J
    J --> P2["Gemini: check"] --> J
    J --> IMG["Gemini: pictures"] --> J
    J --> TTS["ElevenLabs: voice and timings"] --> J
    J --> TMP["Temporary folder"] --> FF["ffmpeg"] --> J
    J <--> F[("data/jobs/id.json")]
    J --> API["GET /api/videos/id/file"] --> B["Browser player"]
```

## What is kept and what is not

| Kept in the job file | Temporary |
|---|---|
| Inputs, facts, script, check report | Prompts and raw model replies |
| Pictures, voices, sentence timings, finished videos | Picture, caption, voice and MP4 files used by ffmpeg |
| Step times, usage, estimated cost, errors | ffmpeg logs (main-render failures are copied to the server log) |
| Activity log, approval and publish times | The queue of waiting runs |
| | `UsageMeter` totals for the current thread |

## What makes stored data invalid

| Change | Removes |
|---|---|
| Fact sheet edited and saved | Script, check, approval and all media (`JobService.resetFromFacts`) |
| Script approved, or production prepared again | All media (`ProductionService.prepare`) |
| New English voice or new pictures | The main video |
| New short narration | The AI clip |
| **New script written, or fact sheet rebuilt by Gemini** | The old check, **but not the old media or approval time** |

The last row is a gap: an older video can remain available next to a newer script until that script is approved.

## Weaknesses

- **Memory:** every job's media stays in memory for the life of the server.
- **Large replies:** `GET /api/jobs` returns every job with all its media. With today's data that is roughly 100 MB. The step-by-step screen calls it after every action.
- **Repeated writing:** each step change rewrites the whole job file, and `save` is a single lock shared by all jobs.
- **Shared objects:** web requests can read a job while the background thread changes it.
- **One server only:** a second instance would not see the first one's changes.
- **No retention, application-level encryption, backup or access control.**

## Suggested production design (Proposed)

Keep job data in PostgreSQL and media in private object storage. The project's own [integration plan](../superpowers/plans/2026-12-26-intutr-pro-server-video-integration.md) proposes a `topic_video` table with product, module and topic IDs, JSONB columns for facts, script, checks and timings, and file paths instead of base64.
