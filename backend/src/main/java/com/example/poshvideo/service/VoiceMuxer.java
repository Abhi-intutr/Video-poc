package com.example.poshvideo.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.concurrent.TimeUnit;
import org.springframework.stereotype.Component;
import ws.schild.jave.process.ffmpeg.DefaultFFMPEGLocator;

/** Replaces a video's sound with a voice track, using the ffmpeg binary bundled with JAVE. */
@Component
public class VoiceMuxer {

    /** Fails early when no ffmpeg binary is bundled for this operating system. */
    public void verifyAvailable() {
        // The locator only logs an error when the binary is missing, and still returns a path.
        if (!Files.isExecutable(Path.of(ffmpeg()))) {
            throw new BusinessRuleException("No ffmpeg is bundled for this operating system, so no video can be made.");
        }
    }

    /** Copies the picture untouched and pads the voice with silence to the end of the video. */
    public String replaceAudio(String videoBase64, String voiceBase64) {
        Path dir = null;
        try {
            dir = Files.createTempDirectory("posh-mux");
            Path video = Files.write(dir.resolve("video.mp4"), Base64.getDecoder().decode(videoBase64));
            Path voice = Files.write(dir.resolve("voice.mp3"), Base64.getDecoder().decode(voiceBase64));
            Path out = dir.resolve("out.mp4");
            Path log = dir.resolve("ffmpeg.log");
            Process process = new ProcessBuilder(ffmpeg(), "-nostdin", "-y", "-i", video.toString(), "-i", voice.toString(),
                    "-map", "0:v:0", "-map", "1:a:0", "-c:v", "copy", "-af", "apad", "-c:a", "aac", "-b:a", "160k",
                    "-shortest", "-movflags", "+faststart", out.toString())
                    .redirectErrorStream(true).redirectOutput(log.toFile()).start();
            if (!process.waitFor(60, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new IllegalStateException("Adding the voice to the video timed out.");
            }
            if (process.exitValue() != 0) {
                String text = Files.readString(log);
                throw new IllegalStateException("Adding the voice to the video failed: "
                        + text.substring(Math.max(0, text.length() - 500)));
            }
            return Base64.getEncoder().encodeToString(Files.readAllBytes(out));
        } catch (IOException e) {
            throw new IllegalStateException("Could not add the voice to the video.", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Adding the voice to the video was interrupted.", e);
        } finally {
            deleteQuietly(dir);
        }
    }

    static String ffmpeg() {
        return new DefaultFFMPEGLocator().getExecutablePath();
    }

    private static void deleteQuietly(Path dir) {
        if (dir == null) {
            return;
        }
        for (String name : new String[] {"video.mp4", "voice.mp3", "out.mp4", "ffmpeg.log", ""}) {
            try {
                Files.deleteIfExists(dir.resolve(name));
            } catch (IOException ignored) {
                // Temporary files; the operating system clears them eventually.
            }
        }
    }
}
