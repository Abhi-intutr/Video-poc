package com.example.poshvideo.service;

import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.FileSystemUtils;

/** Turns still illustrations and a voice track into an MP4 on this machine, with no AI video model. */
@Component
public class IllustratedVideoRenderer {

    private static final Logger log = LoggerFactory.getLogger(IllustratedVideoRenderer.class);

    private static final int WIDTH = 1280;
    private static final int HEIGHT = 720;
    private static final int FPS = 25;
    private static final double FADE = 0.5;
    /** Keeps the last picture up briefly after the voice ends. */
    private static final double TAIL = 0.5;
    private static final int TIMEOUT_MINUTES = 5;

    /** @param text words shown over the picture, or null */
    public record Slide(String imageBase64, String text, double startSeconds) {
    }

    /** @return the MP4, base64 encoded */
    public String render(List<Slide> slides, String voiceBase64, double voiceSeconds) {
        Path dir = null;
        try {
            dir = Files.createTempDirectory("posh-illustrated");
            List<String> command = command(dir, slides, voiceBase64, voiceSeconds);
            Path ffmpegLog = dir.resolve("ffmpeg.log");
            Process process = new ProcessBuilder(command)
                    .redirectErrorStream(true).redirectOutput(ffmpegLog.toFile()).start();
            if (!process.waitFor(TIMEOUT_MINUTES, TimeUnit.MINUTES)) {
                process.destroyForcibly().waitFor();
                throw new BusinessRuleException("Making the video took too long and was stopped. Try again.");
            }
            if (process.exitValue() != 0) {
                log.error("ffmpeg failed: {}", Files.readString(ffmpegLog));
                throw new BusinessRuleException(
                        "The pictures and voice could not be made into a video. Regenerate them and try again.");
            }
            return Base64.getEncoder().encodeToString(Files.readAllBytes(dir.resolve("out.mp4")));
        } catch (IOException e) {
            throw new IllegalStateException("Could not make the illustrated video.", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Making the illustrated video was interrupted.", e);
        } finally {
            try {
                FileSystemUtils.deleteRecursively(dir);
            } catch (IOException ignored) {
                // Temporary files; the operating system clears them eventually.
            }
        }
    }

    private static List<String> command(Path dir, List<Slide> slides, String voiceBase64, double voiceSeconds)
            throws IOException {
        int count = slides.size();
        double end = Math.max(voiceSeconds + TAIL,
                slides.get(count - 1).startSeconds() + SceneTimer.MIN_SCENE_SECONDS);
        List<String> command = new ArrayList<>(List.of(VoiceMuxer.ffmpeg(), "-nostdin", "-y"));
        StringBuilder filter = new StringBuilder();
        for (int i = 0; i < count; i++) {
            Slide slide = slides.get(i);
            // No real extension: ffmpeg then recognises PNG or JPEG from the content.
            Path image = Files.write(dir.resolve("image" + i + ".img"), Base64.getDecoder().decode(slide.imageBase64()));
            Path caption = dir.resolve("caption" + i + ".png");
            ImageIO.write(caption(slide.text()), "png", caption.toFile());
            command.addAll(List.of("-i", image.toString(), "-i", caption.toString()));

            // Neighbouring clips overlap by the fade, centred on the moment the scene changes.
            double from = i == 0 ? 0 : slide.startSeconds() - FADE / 2;
            double to = i == count - 1 ? end : slides.get(i + 1).startSeconds() + FADE / 2;
            long frames = Math.round((to - from) * FPS);
            // Zooming an enlarged copy avoids the shake zoompan's whole-pixel steps would cause.
            // yuv420p comes first: otherwise the caption's transparency makes the zoom run in a much slower format.
            filter.append(String.format(Locale.ROOT,
                    "[%d:v]scale=5120:2880:force_original_aspect_ratio=increase,crop=5120:2880,format=yuv420p,"
                            + "zoompan=z='1+0.08*on/%d':x='(iw-iw/zoom)/2':y='(ih-ih/zoom)/2':d=%d:s=%dx%d:fps=%d,"
                            + "setsar=1[p%d];[p%d][%d:v]overlay,settb=AVTB[c%d];",
                    2 * i, frames, frames, WIDTH, HEIGHT, FPS, i, i, 2 * i + 1, i));
        }
        String last = "c0";
        for (int i = 1; i < count; i++) {
            filter.append(String.format(Locale.ROOT, "[%s][c%d]xfade=transition=fade:duration=%.2f:offset=%.3f[x%d];",
                    last, i, FADE, slides.get(i).startSeconds() - FADE / 2, i));
            last = "x" + i;
        }
        filter.append("[").append(2 * count).append(":a]apad[voice]");

        Path voice = Files.write(dir.resolve("voice.mp3"), Base64.getDecoder().decode(voiceBase64));
        command.addAll(List.of("-i", voice.toString(), "-filter_complex", filter.toString(),
                "-map", "[" + last + "]", "-map", "[voice]", "-t", String.format(Locale.ROOT, "%.3f", end),
                "-c:v", "libx264", "-preset", "medium", "-crf", "20", "-pix_fmt", "yuv420p",
                "-c:a", "aac", "-b:a", "160k", "-movflags", "+faststart", dir.resolve("out.mp4").toString()));
        return command;
    }

    /** A transparent full-frame layer with the text near the bottom. Drawn in Java so every symbol has a font. */
    static BufferedImage caption(String text) {
        BufferedImage layer = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_ARGB);
        if (text == null || text.isBlank()) {
            return layer;
        }
        Graphics2D g = layer.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        int size = 46;
        FontMetrics metrics;
        do {
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, size--));
            metrics = g.getFontMetrics();
        } while (metrics.stringWidth(text) > WIDTH - 240 && size > 12);
        int boxWidth = metrics.stringWidth(text) + 72;
        int boxHeight = metrics.getHeight() + 32;
        int x = (WIDTH - boxWidth) / 2;
        int y = HEIGHT - boxHeight - 44;
        g.setColor(new Color(20, 27, 45, 215));
        g.fillRoundRect(x, y, boxWidth, boxHeight, 28, 28);
        g.setColor(Color.WHITE);
        g.drawString(text, x + 36, y + 16 + metrics.getAscent());
        g.dispose();
        return layer;
    }
}
