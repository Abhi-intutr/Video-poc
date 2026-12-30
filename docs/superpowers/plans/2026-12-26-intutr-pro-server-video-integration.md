# Plan: illustrated 60-second videos in intutr-pro-server

Date: 26 Dec 2026. Status: proposed; no server code has been changed.
Server read at `fix/pathway-build-conflicts` (level with `origin/dev` plus 4 commits, as last fetched).

## Goal

An admin generates a ~60-second illustrated, narrated video for a course topic, reviews it, and publishes it. The learner sees it as a card in the topic. This is the POC's "Make 60-second video", without the 15-second Gemini Omni clip.

## What we know

**The POC works.** Two saved videos exist (voice 51 s and 60 s; files 5.2 and 5.6 MB), voiced with `eleven_v4`, with sentence timings. Its pipeline is facts → person approves → script → code checks + AI check → person approves → pictures + voice → ffmpeg MP4.

**The server already has most of what surrounds it:**

| Need | Already in the server |
|---|---|
| A place for a video | `LearnObjTypes.VIDEO` exists, but nothing generates or handles it |
| A pattern to copy | `DIAGRAM`: `Diagram`, `TopicContent.diagrams`, `MasterDataService`, `DiagramLobCard.tsx` |
| Long work off the web service | `HubJobRunner` + `CloudRunJobClient`; `HubReportWorker` / `HubReportJobRunner` / `HubReportSweep` |
| Private files, signed links | `GoogleCloudStorageUtil.createIfAbsent`, `generateSignedUrl` |
| Model keys, prompts, cost metering | `llm_model_config`, `PromptService`, `UsageRecorder` |

**What cannot be copied as it is:**

| POC today | Why it fails in the server |
|---|---|
| Work runs inside the HTTP request | The web service only gets CPU while answering a request |
| Pictures, audio and MP4 are base64 in a JSON file | Must be files in Cloud Storage and rows in the tenant's database |
| `jave-nativebin-osxm1` 3.5.0 | macOS only; bundles ffmpeg 4.4.1 (old) |
| `gemini-2.5-flash-image` | Google shuts it down on 15 Mar 2027 |
| One set of API keys, no tenants, no login | Server is one database per tenant with roles |
| Boot 3.5, Java 21, Jackson 2 | Server is Boot 4.1.1, Java 27, Jackson 3 (`tools.jackson`) |

## Design decisions

1. **The video is a `VIDEO` card on a topic.** Policy Hub's POSH courses are ordinary courses underneath, so they get it too.
2. **It is not a `LobGenerator`.** Those run in one automatic fan-out with no human step. Video needs approvals and minutes of rendering, so it has its own workflow and adds its result to `TopicContent` only when approved.
3. **Code lives in `intutr-pro-app`, package `com.intutr.app.video`**, as Policy Hub does. It needs `CloudRunJobClient`, which is in that module, and this avoids registering a new Maven module.
4. **Facts come from the topic's own material** (`fact_pack_data`, `large_summary`), not web search. That material is itself AI-generated, so a person still approves each fact.
5. **The card stores only a `video_id`.** The app calls a playback endpoint for a short-lived signed link. Links therefore never expire inside saved content, and access is checked each time.
6. **Rendering gets its own Cloud Run job**, `intutr-pro-<env>-video-job` (same image, 4 vCPU / 4 GiB to start). Measured on a Mac with 10 scenes: ffmpeg peaked at 560–800 MB and used about 71 CPU-seconds. The dev content job (1 vCPU / 1 GiB, shared with the JVM) is too small.
7. **Private policy mode refuses video** (409) for courses where `PrivateCourseContent.isPrivate` is true, because the script would go to ElevenLabs and Google.

## Phases

Each phase is one PR into `dev` and leaves the product working. Everything sits behind `intutr.video.enabled=false`.

### Phase 0: Prepare
- Commit the POC work on `feat/Video-n-llm` (the video code is still uncommitted) so there is a fixed version to port from.
- Create `feat/topic-video` from `origin/dev` in a separate worktree; the server checkout is on another fix branch.
- Settle the open questions below. Questions 2 and 3 block Phase 2.

### Phase 1: Make `VIDEO` a real card type
No AI yet; proven with a hand-made row.
- Migration `121_topic_video.sql` + changeSet (117 to 120 are taken; recheck before merging). Table `topic_video`: product, module and topic ids, version, status, `facts` / `script` / `check_report` / `scenes` / `voice_cues` (JSONB), file paths, duration, approvals (who, when), `tries`, `heartbeat_at`, error.
- `Video` class in `common/ai`; `TopicContent.videos`.
- **Copy `videos` everywhere `diagrams` is copied, or the next regeneration silently deletes it:** `LobStagingSupport:203`, `AbstractLobGenerationService:365`, `ContentOrchestrationService:704`, `:758`. Full regeneration and `clearForSummaryRegen` replace the whole topic, so they must carry videos over too.
- `MasterDataService`: publish one `VIDEO` card per video (`id`, `video_id`, `title`, `duration_seconds`, `transcript`).
- **`LobSequenceProvider`: add `VIDEO`. Today it ignores the type, so the card would never reach a learner.** Order: video, diagram, then text.
- `ContentDetailServiceImpl`, `ContentValidationServiceImpl`, `StagingStatsService`: count and show it.
- `LobTextRenderer`: embed the title and transcript, skip ids. Kalio searches only `ReadableRetrieval.READABLE_LOB_TYPES`; add `VIDEO` there in Phase 5, once the app can show the card.
- `ProductMigrationServiceImpl`: leave `VIDEO` cards out when a course is copied to another tenant.

*Done when:* an integration test takes a video from pre-staging to live to a learner's stream, and regenerating another card type keeps it.

### Phase 2: Facts, script and checks
- Port `FactSheetService`, `ScriptService`, `ScriptChecker`, `NumberExtractor`, `CheckService` and their tests. Replace the POC's Gemini client with the server's `LlmService` and model resolution.
- Move the prompts to `prompts/video.yaml` through `PromptService`. The checker should use a different model from the writer.
- Endpoints under `/api/v1/admin/videos`: create, get, edit and approve facts, generate script, approve script. Reuse the permissions that guard content generation today; check the exact names first.

| Status | Moves on when |
|---|---|
| `FACTS_REVIEW` | A person approves the facts |
| `SCRIPT_REVIEW` | Checks pass and a person approves |
| `QUEUED` → `RENDERING` | The job claims it, then finishes |
| `VIDEO_REVIEW` | A person watches and approves |
| `APPROVED` | It is added to the topic; the normal publish step follows |
| `FAILED` | Retried; finished pictures and voice are kept |

**Approval must also handle (found reviewing Phase 1):**
- **A topic that is already published.** Staging and publishing both skip a topic that has rows, so republishing adds no card. Approval needs its own repeatable step that adds the one `VIDEO` card to staging and live.
- **An approval during a generation run.** The run saves the topic it read minutes earlier and would drop the new video. Deleting a topic's pre-staging content drops it too. Preferred fix: publishing reads approved videos from `topic_video` instead of `gen_content`.
- **Copying a course to another tenant** still copies the video transcript's embeddings (`EmbeddingCopyService`), without the card.
- **Rollback:** the flag doesn't hide cards that are already staged or live; they must be deactivated.

*Done when:* the POC's checker tests pass in the server, a video approved on a published topic reaches learners, an unapproved fact cannot reach a script, and one tenant cannot read another's video.

### Phase 3: Pictures, voice and rendering
- **Pictures:** Spring AI 2.0.1's Gemini image model, `gemini-nano-banana-3` at 16:9, with the first scene passed as a reference so characters stay alike. Extend `ModelKinds.isImage`, which only knows OpenAI names. Test this model through Spring AI first; that pairing is unconfirmed. Fallback: plain HTTP, as the POC does.
- **Voice:** port `ElevenLabsTtsService` behind a `NarrationClient` interface, so the cloned-voice service in `~/narration-integration-plan` could be a second implementation. It would also need to return sentence timings. Handle both 429 cases: too many requests, and too many at once.
- **Rendering:** port `SceneTimer` and `IllustratedVideoRenderer`, using file paths instead of base64. Re-encode each picture in Java before ffmpeg reads it. Raise the 5-minute timeout. Bundle a font so captions look the same everywhere.
- **ffmpeg:** JAVE 4.2.0 `linux64` (ffmpeg 9.0.1), plus the Mac binary for local runs. Confirm libx264, `zoompan` and `xfade` inside the real image. Ubuntu's own package has a high-severity CVE still listed as open, and the fixes found need Ubuntu Pro.
- **Files:** `{tenant}/videos/{videoId}/{version}/`, private, never overwritten.
- **Metering:** record pictures with `recordImage`; add a `SPEECH` usage kind priced per character.

*Done when:* `IN_PROCESS` mode makes a playable 50–60 s MP4 locally, and a failed voice call retries without paying for the pictures again.

### Phase 4: Cloud Run
- `VideoJobRunner` on `TenantsInitializedEvent`, `JOB_TYPE=VIDEO_GENERATION`, ids only in env vars, modelled on `HubReportJobRunner`. Add the new job name to `CloudRunHubJobs.jobNameFor`. Do **not** use `CloudRunJobService`; it is still a stub.
- A sweep that requeues jobs whose heartbeat has stopped, with a retry limit.
- `cloudbuild.yaml`: deploy the job; map `ELEVENLABS_API_KEY` from Secret Manager (no default in YAML, per the secrets spec).
- One-time per environment: create the secret; give the service account permission to run the job and sign links.

*Done when:* a dev video renders on Cloud Run with peak memory and time recorded, and killing the job mid-render recovers.

### Phase 5: Admin web and learner app
- **Admin web:** a video panel on the topic (facts, script, progress, watch, approve, regenerate) and a `VideoLobCard` beside `DiagramLobCard`.
- **Playback:** `GET /api/v1/app/videos/{id}/playback` checks the learner has the card, then returns a signed link valid for about an hour.
- **Flutter app** (its code was not found on this machine, so not checked): player card, transcript, and marking the card done.
- **Old app versions:** they may not cope with an unknown card, and an unviewable card could block module completion. Release the app first, set the minimum version through the client gate, then publish videos.

### Phase 6: Verify and pilot
- Full test suite, including `WireSnapshotTest`; security review of the new endpoints and signed links.
- Pilot one POSH course in one tenant: 5–10 topics, each checked by a subject expert. Track cost, failures, picture refusals and how often scripts are sent back.
- Switch on per tenant. Rollback: turn the flag off and deactivate the `VIDEO` cards.

## Cost per video (about 60 s, 10 scenes)

| Item | Estimate |
|---|---|
| 10 pictures at $0.0336 | $0.34 |
| Voice, ~900 characters at $0.08 per 1,000 | $0.07 |
| Rendering, about $0.005 a minute at 4 vCPU | $0.01–0.03 |
| **Total** | **about $0.45**, plus text-model calls, retries and storage |

## Risks

| Risk | Response |
|---|---|
| A wrong legal statement in POSH training | Keep every approval; no automatic publishing |
| Pictures refused for harassment topics | Neutral scene prompts; allow one-scene retry and manual upload |
| Chosen ElevenLabs voice is withdrawn | Use a voice with an infinite notice period, or your own |
| Copying a course to another tenant leaves a dangling `video_id` | `VIDEO` cards are left out of the copy (Phase 1); copy the row and files later |
| Two jobs saving the same topic's content overwrite each other | Lock the pre-staging row when adding the video |

## Open questions

1. **Where should videos appear first?** Decided 26 Dec 2026: any course topic.
2. **May customers' course text go to ElevenLabs?** By default it stores data in the US and may train on it unless you opt out. India storage and zero retention are Enterprise-only.
3. **Does your ElevenLabs plan cover this use?** Paid plans allow commercial use, but building it into a product may need their OEM terms. Get this in writing.
4. **H.264 licence fees and India's AI-label rules:** ask counsel before the pilot. The label rules appear to exclude good-faith training material. The H.264 position is unclear: the listed fee could be $0 for short videos or $100,000 a year for a small subscription service.

**Not in v1:** Hindi, music, moving characters, the Omni clip, learner-made videos.

## Not verified

- Nothing was compiled or run in the server. Line numbers are from the branch above.
- Rendering was measured on Apple silicon with ffmpeg 4.4.1 and synthetic pictures, not on Linux.
- Prices and model dates come from vendor pages read on 26 Dec 2026. Sources: `research_notes/Illustrated video production readiness/`.
