# Deployment, performance and cost

**The POC runs locally on an Apple silicon Mac. It is not ready for a public cloud server.** The main blockers are missing login, local storage and an unproven Linux render, not ffmpeg itself.

## Run it locally

Needs Java 21 or later, Maven, Node.js and pnpm, plus Gemini and ElevenLabs keys. ffmpeg comes with the build.

```bash
cd backend
```

```bash
cp .env.example .env
```

Put `GEMINI_API_KEY` and `ELEVENLABS_API_KEY` in `backend/.env`. The file is ignored by Git. Then start the backend on port 8080:

```bash
mvn spring-boot:run
```

In a second terminal, from the project folder:

```bash
cd frontend && pnpm install && pnpm dev
```

Open `http://localhost:5173`. Run the backend from the `backend` folder, because `.env` and `./data` are found relative to the current folder.

### Tests and build

```bash
cd backend && mvn test
```

```bash
cd backend && mvn package
```

```bash
cd frontend && pnpm build
```

The backend jar starts with `java -jar target/posh-video-poc-0.1.0.jar`. The frontend build creates static files in `frontend/dist`; the backend does not serve them.

## Readiness for a Linux cloud server

| Area | Works as it is | Needs setup | Needs code changes |
|---|---|---|---|
| Java backend | Plain Spring Boot jar | Java 21+ | |
| ffmpeg | x86-64 Linux binary is bundled; **render not tested there** | Temp folder that allows running programs | ARM Linux needs another dependency |
| Captions | | Install `fontconfig` and a font | Bundle a font for the same look everywhere |
| Frontend | | Web server that serves `dist` and forwards `/api` | |
| Keys | Read from environment variables | Secret manager | |
| Storage | Works on one persistent disk | Writable `data` folder, backups | Object storage and a database |
| Background work | One video at a time on one always-running server | | Durable queue and workers |
| Several servers | | | Shared storage and queue |
| Login | | A private network or authenticating proxy as a stopgap | User, role and tenant checks |
| Long requests | | Proxy time limit over 4 minutes for step-by-step calls | Move those steps to the background |
| Monitoring | Console log | Log collection | Health checks, metrics, alerts |

**Docker, CI and cloud configuration: Not Implemented.**

### Platforms that stop between requests

A service that gives the program CPU only while it answers a request, or removes it when idle, does not suit the current design: rendering continues after the reply, and the queue and files are local. Use one always-running machine with a persistent disk, or change the design first.

### Files and permissions

| Location | Need |
|---|---|
| `pipeline.data-dir` (default `./data`) | Read, write, and enough space |
| Java temp folder (`java.io.tmpdir`) | Read, write **and execute**; ffmpeg is unpacked and run there |

Temporary render folders are deleted after each render. Folders left by a crash, and old jobs, are never cleaned by the application.

## Checklist before a first cloud trial

1. Build a container image with Java, `fontconfig` and a font.
2. Run `IllustratedVideoRendererTest` inside it on x86-64 Linux.
3. Render a 10–12 scene job and record time, memory and appearance.
4. Put it behind authentication on a private network.
5. Attach a persistent disk and run exactly one copy.
6. Set a spending limit with both providers.
7. Restart it during a run and confirm that Retry works.

## Performance

### Measured

Two complete one-click runs recorded in the job files on 30 December 2026:

| Step | `c6a813b8`, 5 scenes | `c2723a37`, 7 scenes |
|---|---|---|
| Script | 68.4 s | 38.5 s |
| Check | 20.9 s | 86.0 s (one rewrite) |
| Pictures | 35.1 s | 64.6 s |
| Voice | 25.4 s | 15.6 s |
| ffmpeg render | 14.7 s | 15.7 s |
| **Total, start to finish** | **165 s** | **221 s** |
| Video length | 58.6 s | 54.4 s |
| Job file on disk | 20.3 MB | 21.8 MB |

Rendering is about 7–9% of the total. Most of the time is spent waiting for AI services.

Repeating both renders for this analysis took 16.9 s and 19.4 s, used 71 and 75 seconds of CPU time, and peaked at about 500 and 550 MB of memory for ffmpeg.

The sample is small: two runs, one computer, no concurrent load.

### Estimated

| Resource | Starting point for a one-server trial | Basis |
|---|---|---|
| CPU | 4 cores | Render used about 4 cores on average |
| Memory | 4 GB | ffmpeg up to about 800 MB in earlier notes, plus Java holding every job's media |
| Disk | 20 GB, plus about 25 MB per video | Saved jobs are 13–22 MB |
| Capacity | About 15–20 videos an hour | One at a time at 165–221 s each |

These need to be confirmed on the real server. Memory also grows with every saved job.

## Cost

### Recorded per video

| Item | 5 scenes | 7 scenes |
|---|---|---|
| Script | $0.121 | $0.086 |
| Check | $0.066 | $0.220 |
| Pictures, $0.039 each | $0.195 | $0.273 |
| Voice, $0.08 per 1,000 characters | $0.074 | $0.071 |
| ffmpeg render | $0 | $0 |
| **Total** | **$0.46** | **$0.65** |

These are calculated by the application from real usage and the prices in `application.yml`. **They are not invoices.** The configuration says its Gemini text prices apply from 1 January 2027 and are half that until then; on that basis the same runs cost about $0.36 and $0.50 in December 2026. Server cost is not included.

The 137-fact sheet used in these runs adds about 25,000 input tokens to each script or check call. A shorter, topic-specific sheet would cut that.

### Rendered video compared with AI video

| | Rendered from pictures | AI video |
|---|---|---|
| Video step for one saved result | $0 for 54–59 s | $1.05 for 15 s |
| Video step for about 60 s | $0 in service fees | About $4.20 (**estimate**, four clips; joining is not built) |
| Movement | Slow zoom and fades | Characters and objects move |
| Control | Exact timing and repeatable | Varies between attempts |

The full run that produced the 15-second clip cost $1.90 in total, including two script rewrites.

No figures for making these videos by hand were found in the project, so no saving is claimed.

## Security before exposure

- No authentication, so anyone with network access can read jobs and spend credits.
- Job IDs are 8 characters. Do not treat them as secrets.
- Provider error text is shown to users and saved in the audit.
- No limit on the number of facts in a request.
- No HTTPS in the application; end it at the proxy.
- Facts, scripts and narration are sent to Google and ElevenLabs. Agree data terms before using customer content.

Good practice already present: keys stay on the server, `.env` is not tracked by Git, stack traces are hidden, and ffmpeg is started without a shell.
