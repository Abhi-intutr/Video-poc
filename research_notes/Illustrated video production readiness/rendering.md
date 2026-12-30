# ffmpeg rendering on Cloud Run Jobs

All sources seen 2026-12-26. Unverified points are under Gaps.

## 1. ffmpeg: apt vs JAVE

### Takeaway
apt works, but its published 26.04 security fixes need Ubuntu Pro. JAVE 4.x is newer than apt; the project's 3.5.0 is not.

### Cited Findings
- `27-jre` = `27-jre-resolute`, 117.8 MB compressed amd64 — [Docker Hub](https://hub.docker.com/v2/repositories/library/eclipse-temurin/tags?name=27-jre&page_size=50); `FROM ubuntu:26.04` — [Dockerfile](https://raw.githubusercontent.com/adoptium/containers/main/27/jre/ubuntu/resolute/Dockerfile)
- Free archive: ffmpeg `7:8.0.1-3ubuntu2`, universe, 2026-02-20, no later free update listed — [Launchpad](https://api.launchpad.net/1.0/ubuntu/+archive/primary?ws.op=getPublishedSources&source_name=ffmpeg&exact_match=true&distro_series=https://api.launchpad.net/1.0/ubuntu/resolute)
- libavcodec62 hard-depends on libx264; 27.7 MB installed — [Ubuntu](https://packages.ubuntu.com/resolute/amd64/libavcodec62). libavfilter11: 15.3 MB — [Ubuntu](https://packages.ubuntu.com/resolute/amd64/libavfilter11)
- zoompan needs only swscale — [configure 8.0.1](https://raw.githubusercontent.com/FFmpeg/FFmpeg/n8.0.1/configure)
- Fixes for crafted-file crash/code execution are Pro-only: `+esm3` — [USN-8738-1](https://ubuntu.com/security/notices/USN-8738-1); `+esm4` — [USN-8716-2](https://ubuntu.com/security/notices/USN-8716-2)
- CVE-2026-8461 (CVSS 8.8, Ubuntu "Medium") is still "Vulnerable" on 26.04 — [Ubuntu](https://ubuntu.com/security/CVE-2026-8461). The ten newest ffmpeg CVEs all "Needs evaluation" — [Ubuntu](https://ubuntu.com/security/cves?package=ffmpeg)
- Trivy reports unfixed Ubuntu CVEs, using Ubuntu's priority before NVD's — [Trivy](https://trivy.dev/latest/docs/coverage/os/ubuntu/)
- JAVE 4.0.0 moved from ffmpeg 4.4.1 to 9.0.x (linux64: 9.0.1, static) — [4.0.0](https://github.com/a-schild/jave2/releases/tag/4.0.0). Latest 4.2.0 (2026-08-20): amd64 binary 61.9 MB; can use an ffmpeg you install — [4.2.0](https://github.com/a-schild/jave2/releases/tag/4.2.0)
- ffmpeg 9.0 includes the CVE-2026-8461 fix — [ffmpeg](https://ffmpeg.org/security.html)

### Inferences
- The project pins JAVE 3.5.0 (`backend/pom.xml`); its macOS binary reports 4.4.1. Do not deploy the 3.5.0 Linux binary.
- The renderer lets ffmpeg detect image type from content, so a crafted file could reach unrelated decoders. Re-encode images in Java and force the input format.

### Gaps
- Total apt size: a search snippet said ~48 MB download/~182 MB on disk; I could not trace it. Measure.
- xfade in Ubuntu's build, and libx264/zoompan/xfade in JAVE's Linux build: likely, unconfirmed. Check `ffmpeg -filters`.
- Full CVE counts; CVEs open in 9.0.1; Trivy's handling of ESM-only fixes.

## 2. Licensing

### Takeaway
GPL is low-risk while the binary stays on your servers. H.264 needs legal review: terms changed for new licensees in 2026.

### Cited Findings
- Using GPL parts puts all of FFmpeg under GPL — [ffmpeg](https://ffmpeg.org/legal.html)
- A company running modified GPL software on a website need not release source — [GPL FAQ](https://www.gnu.org/licenses/gpl-faq.html)
- Command-line arguments and pipes normally indicate separate programs — [GPLv2 FAQ](https://www.gnu.org/licenses/old-licenses/gpl-2.0-faq.html)
- Title-by-title: 12 minutes or less, $0; longer, lower of 2% or $0.02 — [Via LA](https://www.via-la.com/licensing-programs/avc-h-264/)
- Streaming "small/nascent": $100K for OTT (subscription video platforms) under 5M subscribers, or social media under 500M monthly users; top tier $4.5M — [Via LA](https://www.via-la.com/licensing-programs/avc-h-264/)
- The tiers apply to new licences from 2026; a 2010 pledge made free internet video royalty-free — [Streaming Media](https://www.streamingmedia.com/Articles/News/Online-Video-News/H.264-Streaming-Fees-What-Changed-Whos-Affected-and-What-It-Means-173935.aspx)

### Inferences
- Shipping the container to a customer is distribution and triggers GPL duties.
- ~60 s videos fit the $0 row only if title-by-title applies; a subscription SaaS might be classed as OTT.

### Gaps
- Which category fits; whether the 2010 pledge or any small-subscriber exemption survives (neither is on the page). Ask counsel.

## 3. Cloud Run Jobs

### Takeaway
Limits are ample; roughly half a US cent per render-minute.

### Cited Findings
- Filesystem is in-memory; exceeding memory terminates the instance; timeout sends SIGTERM, then SIGKILL after 10 s — [contract](https://docs.cloud.google.com/run/docs/container-contract)
- Ephemeral disk is available for jobs — [docs](https://docs.cloud.google.com/run/docs/configuring/jobs/ephemeral-disk)
- Max 32 GiB; 2 vCPU up to 8 GiB, 4 vCPU 2–16, 8 vCPU 4–32 — [memory](https://docs.cloud.google.com/run/docs/configuring/jobs/memory-limits)
- Timeout: default 10 min, max 168 h — [timeout](https://docs.cloud.google.com/run/docs/configuring/task-timeout)
- $0.000018/vCPU-s, $0.000002/GiB-s; 1-minute minimum; asia-south1 is Tier 1; monthly free 240,000 vCPU-s and 450,000 GiB-s — [pricing](https://cloud.google.com/run/pricing)

### Inferences
- 4 vCPU/8 GiB: 60 s ≈ $0.0053; 120 s ≈ $0.011.

### Gaps
- The job rate carries no region label; confirm Mumbai in the calculator.

## 4. Memory

### Takeaway
The current graph peaked at ~0.8 GB in a local test, so 5120x2880 looks workable.

### Cited Findings
- xfade once reached ~27 GB for one user — [ffmpeg-user 2023](https://ffmpeg.org/pipermail/ffmpeg-user/2023-May/056376.html); ticket closed May 2023, git master "significantly lower" — [trac #9299](https://ffmpeg.org/pipermail/ffmpeg-trac/2023-May/065948.html)

### Inferences
My own measurement, not a published source: the renderer's filter graph, 10 synthetic images, 60 s output, JAVE's ffmpeg 4.4.1, 8-core Apple silicon, one run each.

| Variant | Peak | Wall | CPU |
|---|---|---|---|
| 5120x2880, one graph | 801 MB | 34 s | 68 s |
| 2560x1440, one graph | 594 MB | 23 s | 63 s |
| One 6.5 s scene, 5120x2880 | 324 MB | 2.9 s | 6.6 s |

- Start at 4 vCPU/4–8 GiB, leaving room for the JVM and in-memory files.
- Fallback: render scenes separately, then join; crossfades need overlapping frames. Halving the upscale saves little and may bring back zoom shake.

### Gaps
- Linux x86, ffmpeg 8/9, thread limits and real images untested. No published zoompan memory figures found.

## 5. Fonts

### Takeaway
The image has fontconfig and a basic font; Hindi needs a font package.

### Cited Findings
- The Dockerfile installs `fontconfig`, citing AWT errors — [Dockerfile](https://raw.githubusercontent.com/adoptium/containers/main/27/jre/ubuntu/resolute/Dockerfile)
- fontconfig-config requires one font package, fonts-dejavu-core listed first — [Ubuntu](https://packages.ubuntu.com/resolute/fontconfig-config)
- `fonts-noto-core`: main, 42.6 MB installed — [Ubuntu](https://packages.ubuntu.com/resolute/fonts-noto-core); includes Noto Sans Devanagari Regular and Bold — [files](https://packages.ubuntu.com/resolute/all/fonts-noto-core/filelist)

### Inferences
- Latin captions should work unmodified. For Hindi, add `fonts-noto-core`, or bundle the Devanagari TTF and load it explicitly to avoid relying on fallback.

### Gaps
- Not run: Java fallback from `SansSerif` to Devanagari, conjunct shaping, symbols/emoji.

## 6. Serving MP4s

### Takeaway
Private bucket plus short-lived signed URLs; add Cloud CDN when traffic justifies it.

### Cited Findings
- Signed URLs last up to 7 days; anyone holding one can use it — [GCS](https://docs.cloud.google.com/storage/docs/access-control/signed-urls)
- GCS answers single `Range` requests with 206; public objects default to 3600 s caching — [GCS](https://docs.cloud.google.com/storage/docs/xml-api/reference-headers)
- Private-bucket CDN needs a reader grant for the CDN service account — [CDN](https://docs.cloud.google.com/cdn/docs/using-signed-urls) — and `FORCE_CACHE_ALL` — [CDN](https://docs.cloud.google.com/cdn/docs/caching)
- faststart moves the index to the file start — [ffmpeg](https://ffmpeg.org/ffmpeg-formats.html)

### Inferences
- The renderer already sets faststart. Upload as `video/mp4`, not gzip-encoded. Issue URLs at play time; refresh on 403.

### Gaps
- Flutter player behaviour not researched.
