# FFmpeg implementation

ffmpeg does two separate jobs in this project:

| Job | Class | Input | Output |
|---|---|---|---|
| Build the main video | [`IllustratedVideoRenderer`](../../backend/src/main/java/com/example/poshvideo/service/IllustratedVideoRenderer.java) | One still picture per scene, one caption layer per scene, one MP3 | An MP4 of about 50–60 seconds |
| Replace the sound of the optional AI clip | [`VoiceMuxer`](../../backend/src/main/java/com/example/poshvideo/service/VoiceMuxer.java) | One 15-second MP4 from Gemini Omni, one MP3 | The same picture with the ElevenLabs voice |

**The project does not join video clips.** The main video is built from still pictures in one ffmpeg run. See [Four 15-second clips](#four-15-second-clips-into-60-seconds).

## How ffmpeg is installed and called

There is nothing to install. ffmpeg arrives as a Maven dependency from JAVE 4.2.0 ([`pom.xml`](../../backend/pom.xml)):

| Artifact | Platform | Binary size | ffmpeg version |
|---|---|---|---|
| `jave-nativebin-osxm1` | Apple silicon Mac | 52 MB | 9.0 |
| `jave-nativebin-linux64` | 64-bit Intel/AMD Linux | 62 MB, statically linked | 9.0.1 |

Only JAVE's locator is used, not its Java encoding API. `VoiceMuxer.ffmpeg()` calls `new DefaultFFMPEGLocator().getExecutablePath()`. That copies the binary to `<java.io.tmpdir>/jave/` if it is not already there, marks it executable and returns the path. On the Mac used for this analysis the path was `…/T/jave/ffmpeg-aarch64-4.2.0-osx`.

The application then starts ffmpeg with Java's `ProcessBuilder`. Arguments are passed as a list, not through a shell, so no text can be interpreted as a shell command. Caption text never reaches the command at all, because Java draws it into a PNG first.

`VoiceMuxer.verifyAvailable()` checks that the binary is executable. A one-click run calls it before spending money. Intel Macs, Windows and ARM Linux have no binary in the project, so one-click runs there are refused with HTTP 409.

## Main video: the exact command

`IllustratedVideoRenderer.command(...)` builds this argument list. `N` is the number of scenes and `dir` is a new temporary folder.

```text
<ffmpeg> -nostdin -y
  -i dir/image0.img -i dir/caption0.png
  -i dir/image1.img -i dir/caption1.png
  … one pair per scene …
  -i dir/voice.mp3
  -filter_complex <graph below>
  -map [xN-1]   (or [c0] when there is one scene)
  -map [voice]
  -t <end, 3 decimals>
  -c:v libx264 -preset medium -crf 20 -pix_fmt yuv420p
  -c:a aac -b:a 160k
  -movflags +faststart
  dir/out.mp4
```

### The filter graph

For each scene `i` (Java format string from the source, line breaks added):

```text
[%d:v]scale=5120:2880:force_original_aspect_ratio=increase,crop=5120:2880,format=yuv420p,
zoompan=z='1+0.08*on/%d':x='(iw-iw/zoom)/2':y='(ih-ih/zoom)/2':d=%d:s=%dx%d:fps=%d,
setsar=1[p%d];[p%d][%d:v]overlay,settb=AVTB[c%d];
```

Between neighbouring scenes:

```text
[%s][c%d]xfade=transition=fade:duration=%.2f:offset=%.3f[x%d];
```

For the sound, where `2N` is the input number of the voice:

```text
[<2N>:a]apad[voice]
```

| Filter | What it does here |
|---|---|
| `scale` + `crop` | Enlarges the picture to cover 5120×2880 and trims the excess. The Gemini picture inspected was 1344×768, slightly narrower than 16:9. |
| `format=yuv420p` | Sets the pixel format early. The code comment says the caption's transparency would otherwise make the zoom much slower. |
| `zoompan` | Zooms from 100% to 108% over the scene and outputs 1280×720 at 25 fps. The enlarged copy avoids visible shaking. |
| `overlay` | Puts the transparent caption layer on top. The caption does not zoom. |
| `settb=AVTB` | Gives every scene the same time base, for the cross-fade. |
| `xfade` | Fades between scenes over 0.5 s. |
| `apad` | Adds silence after the voice, so the sound lasts as long as the picture. |

### Constants

| Setting | Value |
|---|---|
| Frame | 1280×720 (16:9), 25 fps |
| Cross-fade | 0.5 s, centred on the scene change |
| Extra time after the voice | 0.5 s |
| Shortest scene | 1 s (`SceneTimer.MIN_SCENE_SECONDS`) |
| Time limit | 5 minutes |

## How picture and voice stay in step

1. ElevenLabs returns the start and end time of every character. `ElevenLabsTtsService.sentenceCues` groups them into sentences.
2. `SceneTimer.starts` counts the non-space characters in earlier scenes and finds when that many have been spoken. If a scene begins mid-sentence, the time is interpolated.
3. The renderer extends each scene by half a fade at each scene change, so the middle of the fade falls on the change.
4. `Mp3Duration` measures the voice by reading MP3 frames. The video ends at whichever is later: voice length + 0.5 s, or the last scene's start + 1 s.

Worked example from saved job `c6a813b8`: voice 58.07 s, scene starts 0, 8.12, 20.28, 32.32 and 43.6 s, video 58.60 s.

**Limit:** scene lengths follow the voice, but caption text and zoom do not react to individual words.

## Captions

`IllustratedVideoRenderer.caption` draws white bold text on a dark rounded box with Java's `Graphics2D`. Text starts at 46 px and shrinks until it fits. This is the script's short on-screen text, not subtitles of the narration.

The font is Java's logical `SansSerif`, so its look depends on the server. A minimal Linux image without fonts or `fontconfig` may fail or show empty boxes.

## Optional AI clip: the exact command

`VoiceMuxer.replaceAudio(...)` runs:

```text
<ffmpeg> -nostdin -y -i dir/video.mp4 -i dir/voice.mp3
  -map 0:v:0 -map 1:a:0 -c:v copy -af apad -c:a aac -b:a 160k
  -shortest -movflags +faststart dir/out.mp4
```

The picture is copied without re-encoding. The voice is padded with silence, and `-shortest` stops at the end of the picture. The time limit is 60 seconds. The three saved clips are 1280×720, 24 fps and 15.00 s long.

## Codec compatibility

| Stream | Inspected output | Comment |
|---|---|---|
| Video | H.264 High, `yuv420p`, 1280×720 | Widely supported in browsers and phones |
| Audio | AAC-LC, 44.1 kHz, mono | Same |
| Container | MP4 with the index first (`faststart`) | Can start playing before the download ends |

Picture files are saved with the neutral extension `.img`, so ffmpeg detects PNG or JPEG from the content. The trade-off is that a malformed file could reach an unexpected decoder: in the test suite, junk bytes were read as a `gem` image before the run failed.

## Temporary files

| Stage | What happens |
|---|---|
| Create | `Files.createTempDirectory("posh-illustrated")` or `("posh-mux")` |
| Contents | Pictures, captions, voice, `ffmpeg.log`, `out.mp4` |
| Remove | `finally` block, after success or failure |
| Left behind | If the JVM is killed, the folder stays until the operating system clears it. The extracted ffmpeg in `jave/` stays on purpose. |

## Failures

| Failure | Current behaviour | Gap |
|---|---|---|
| Main render exits with an error | Full log goes to the server log; user gets HTTP 409 or a failed VIDEO step | 409 is misleading for a processing failure |
| Main render exceeds 5 minutes | Process is killed; user is told to try again | No automatic retry |
| Thread is interrupted (server stopping) | Error raised and temp folder deleted | **The ffmpeg process is not stopped by the code**, so it can keep running |
| AI clip mux fails or times out | HTTP 500 with a generic message | **The paid-for AI clip is lost**; it was held only in memory |
| Disk full | Surfaces as an I/O or ffmpeg error | No free-space check |

## Time and resources

Measured on 30 December 2026 on an Apple M1 (8 cores, 8 GB), one run each, using the real renderer and real saved pictures:

| Job | Scenes | Video | Render time | CPU time | ffmpeg peak memory | File |
|---|---|---|---|---|---|---|
| `c6a813b8` | 5 | 58.6 s | 16.9 s | 71 s | about 500 MB | 7.35 MB |
| `c2723a37` | 7 | 54.4 s | 19.4 s | 75 s | about 550 MB | 7.20 MB |

CPU time includes the small Java test program. Earlier project notes recorded about 800 MB for 10 scenes on the older ffmpeg 4.4.1.

There is no thread, memory or priority limit on ffmpeg. One-click runs render one at a time. Step-by-step requests render inside the web request, so several jobs can render together.

## Four 15-second clips into 60 seconds

**Status: Not Implemented.** No class joins two or more video files, and there is no concat command in the source.

What exists instead is the same idea with still pictures: each scene becomes a short moving segment inside the filter graph, and `xfade` chains the segments into one timeline. The four saved videos run from 51.7 to 60.6 seconds.

To join four 15-second clips, the project would need:

| Need | Why |
|---|---|
| Four clip requests instead of one | `GeminiOmniVideoService` asks for one 15-second clip and `Production` stores only one |
| Matching size, frame rate, pixel format and time base | Joined streams must agree. Omni clips are 24 fps; the main video is 25 fps |
| A choice of join | Hard cuts give 4 × 15 = 60.0 s. Three 0.5 s cross-fades overlap and give 58.5 s |
| One continuous voice over the joined picture | Four separate voice tracks could create audible gaps |
| Consistent characters between clips | Separately generated clips may not match |

The existing `xfade` chain is a reasonable starting point, because its inputs can be clips instead of zoomed pictures. At the prices configured in the project, four AI clips would cost about $4.20 (estimate: 4 × the $1.05 recorded for one clip), against $0 in service fees for the current render.

## Will it run on a Linux server?

**Likely on 64-bit Intel/AMD Linux, but not proven.** Docker was not running during this analysis, so nothing was executed on Linux.

| Evidence | Finding |
|---|---|
| Linux binary in the dependency | Present, x86-64, statically linked, so it should need no system libraries |
| Required features | `libx264` is enabled in its build settings, and `zoompan`, `xfade` and `apad` are named inside the binary |
| Actually rendering on Linux | **Cannot Verify** |
| ARM Linux | Not supported: no binary in the project |

Before relying on it, run `IllustratedVideoRendererTest` inside the target container, then render one 10–12 scene job there and record memory and time. Also check that the temp folder allows running programs (`noexec` would block ffmpeg) and that a font is installed.
