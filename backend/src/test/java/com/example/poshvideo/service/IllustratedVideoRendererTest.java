package com.example.poshvideo.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.poshvideo.service.IllustratedVideoRenderer.Slide;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Renders with the real bundled ffmpeg. */
class IllustratedVideoRendererTest {

    @TempDir Path dir;
    private final IllustratedVideoRenderer renderer = new IllustratedVideoRenderer();

    @Test
    void showsEachPictureInItsSlotForTheLengthOfTheVoice() throws Exception {
        Path voice = dir.resolve("voice.mp3");
        ffmpeg("-f", "lavfi", "-i", "sine=duration=6", voice.toString());
        byte[] mp3 = Files.readAllBytes(voice);

        String video = renderer.render(List.of(
                new Slide(picture(Color.RED, "png"), null, 0),
                new Slide(picture(Color.BLUE, "jpg"), "Fine: up to ₹50,000", 3)),
                Base64.getEncoder().encodeToString(mp3), Mp3Duration.seconds(mp3));

        Path mp4 = Files.write(dir.resolve("out.mp4"), Base64.getDecoder().decode(video));
        assertTrue(near(frame(mp4, 1), Color.RED));
        assertTrue(near(frame(mp4, 5), Color.BLUE));
        // Voice (6 s) plus the short tail: there is a frame at 6.3 s and none at 7 s.
        assertTrue(near(frame(mp4, 6.3), Color.BLUE));
        assertTrue(Files.notExists(framePath(mp4, 7)));
        Path sound = dir.resolve("sound.mp3");
        ffmpeg("-i", mp4.toString(), "-map", "0:a:0", sound.toString());
        assertEquals(6.5, Mp3Duration.seconds(Files.readAllBytes(sound)), 0.3);
    }

    @Test
    void longTextStaysInsideTheFrame() {
        BufferedImage caption = IllustratedVideoRenderer.caption(
                "Internationally representative organisational responsibilities ₹50,000 confidentiality");
        for (int y = 0; y < caption.getHeight(); y++) {
            assertEquals(0, caption.getRGB(20, y) >>> 24);
            assertEquals(0, caption.getRGB(caption.getWidth() - 20, y) >>> 24);
        }
    }

    @Test
    void reportsAnUnreadablePicture() {
        String junk = Base64.getEncoder().encodeToString("junk".getBytes());
        assertThrows(BusinessRuleException.class, () -> renderer.render(List.of(new Slide(junk, null, 0)), junk, 3));
    }

    private static String picture(Color color, String format) throws Exception {
        BufferedImage image = new BufferedImage(1344, 768, BufferedImage.TYPE_INT_RGB);
        var g = image.createGraphics();
        g.setColor(color);
        g.fillRect(0, 0, 1344, 768);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, format, out);
        return Base64.getEncoder().encodeToString(out.toByteArray());
    }

    private Path framePath(Path mp4, double at) throws Exception {
        Path png = dir.resolve("frame-" + at + ".png");
        ffmpeg("-ss", String.valueOf(at), "-i", mp4.toString(), "-frames:v", "1", png.toString());
        return png;
    }

    private Color frame(Path mp4, double at) throws Exception {
        BufferedImage image = ImageIO.read(framePath(mp4, at).toFile());
        assertEquals(1280, image.getWidth());
        assertEquals(720, image.getHeight());
        return new Color(image.getRGB(640, 200));
    }

    private static boolean near(Color a, Color b) {
        return Math.abs(a.getRed() - b.getRed()) + Math.abs(a.getGreen() - b.getGreen())
                + Math.abs(a.getBlue() - b.getBlue()) < 60;
    }

    private void ffmpeg(String... args) throws Exception {
        var command = new java.util.ArrayList<>(List.of(VoiceMuxer.ffmpeg(), "-nostdin", "-y", "-loglevel", "error"));
        command.addAll(List.of(args));
        new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(dir.resolve("log").toFile()).start().waitFor();
    }
}
