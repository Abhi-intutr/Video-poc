# Executive summary

This file holds four versions for different readers:

1. [One page for management](#one-page-summary)
2. [Technical summary](#technical-summary)
3. [Plain explanation](#plain-explanation)
4. [Presentation summary](#presentation-summary)

---

## One-page summary

**The POC works: it turns a sheet of facts into a narrated training video of about a minute, in three to four minutes, for an estimated $0.46–$0.65.** It is not ready for customers.

**What it is.** A web application for short workplace-learning videos. Its first subject is India's POSH Act, the law on preventing sexual harassment of women at work. A user enters a learning objective and uploads a fact sheet. The system writes a script, checks it, draws pictures, records a voice and produces an MP4.

**Why it was built.** Compliance videos must be accurate, and wrong legal statements can cause harm. The POC tests whether AI can do the writing, drawing and speaking while every factual line stays tied to an approved fact.

**What has been shown**

| Result | Evidence |
|---|---|
| Complete videos | Four saved videos of 52–61 seconds |
| Speed | 2 min 45 s and 3 min 41 s in two recorded one-click runs |
| Cost | $0.46 and $0.65, estimated from actual usage and configured prices |
| Software quality | All 51 backend tests pass |

**What makes the approach useful.** The final video is put together by ordinary software, not by an AI video service. That step has no service fee. An AI-made clip in the same project was recorded at $1.05 for 15 seconds.

**What is missing**

- **Enforced approval.** One click approves all uploaded facts and the script without a person reading them. The separate review route can also be bypassed.
- **Course connection.** It does not read Intutr courses or publish to them. A plan exists.
- **Cloud readiness.** There is no login, cloud storage or proven Linux run.

**Recommendation.** Continue towards a limited pilot, but only after three things: a person must approve facts, script and finished video; login and proper storage must be added; and rendering must be proven on the target server. Start with one POSH course reviewed by a subject expert.

**Decisions for management**

1. Who approves legal content before learners see it?
2. May customer course text be sent to Google and ElevenLabs?
3. Is one POSH course the right first pilot?

---

## Technical summary

**Stack.** Java 21 and Spring Boot 3.5.7; React 19, TypeScript and Vite 6; Gemini for text, pictures and an optional clip; ElevenLabs for voice; ffmpeg 9 bundled through JAVE 4.2.0. No database.

**Architecture.** One Spring Boot process with web, service and storage layers. `VideoRunService` runs one-click jobs on a single background thread. `JobService` owns job state. `ProductionService` creates media. `JobStore` keeps each job in memory and in one JSON file that includes its media.

**Workflow**

```mermaid
flowchart LR
    A["Fact sheet"] --> B["Gemini<br/>writes script"]
    B --> C["Java rules and<br/>Gemini check"]
    C -->|"problems"| B
    C --> D["Gemini<br/>pictures"]
    D --> E["ElevenLabs<br/>voice and timings"]
    E --> F["ffmpeg<br/>builds MP4"]
    F --> G["Play or<br/>download"]
```

**How facts become a video.** Gemini receives only approved facts and must cite a fact for every factual line. Java checks citations, numbers, absolute words, length and scene count. A second Gemini call reviews each line, and Java makes the pass decision. Pictures and voice are paid for only after that.

**The role of ffmpeg.** It zooms slowly into each still picture, adds the on-screen text, fades between scenes, adds the voice and encodes H.264 and AAC at 1280×720. Voice timings decide when pictures change. It does not join separate video clips: combining four 15-second clips is not implemented.

**Resources measured on an Apple M1.** 17–19 s per render, about 71–75 s of CPU time and 500–550 MB of memory.

**Main technical risks**

| Risk | Detail |
|---|---|
| Approval not enforced | `Job.approvedAt` is written but never read |
| Memory and scale | All jobs, with media, stay in memory; one server only |
| Lost work | The queue is lost on restart; an AI clip is lost if muxing fails |
| Provider errors | Picture and voice calls have no automatic retry |
| Linux | Binary present, render not tested |
| Image model | Recorded shutdown date of 15 March 2027 |

**Cloud position.** The backend and the bundled x86-64 Linux ffmpeg are a promising base. A single private server may work after setup and testing. A public or multi-customer service needs code changes.

---

## Plain explanation

Think of a small production team:

- **A writer** reads a list of approved facts and writes a one-minute script.
- **An editor** checks each sentence against the list and sends it back if something is wrong.
- **An illustrator** draws a picture for each part.
- **A narrator** reads the script aloud.
- **An assembler** shows each picture at the right moment, adds a few words on screen and saves the video.

AI does the first four jobs, and strict rules in ordinary software help the editor. Ordinary software does the last one.

The person's job is the most important: making sure the facts are right and watching the result before anyone learns from it. Today the system lets people skip that job. That must change before real use.

---

## Presentation summary

**Slide 1: The idea.** Approved facts in, one-minute training video out.

**Slide 2: Why it matters.** Compliance training must be accurate and is hard to keep current. Here, every factual line points to a fact.

**Slide 3: How it works.** Facts → script → checks → pictures → voice → video.

**Slide 4: What we proved.** Four videos. About three to four minutes each in two recorded runs. $0.46–$0.65 estimated. 51 tests passing.

**Slide 5: Key choice.** Build the video from pictures with ffmpeg: no fee for that step, against a recorded $1.05 for a 15-second AI clip.

**Slide 6: Not there yet.** Enforced approval, course link, login, cloud storage, Linux proof.

**Slide 7: Next.** Trust, then foundation, then cloud, then course link, then one reviewed POSH pilot.
