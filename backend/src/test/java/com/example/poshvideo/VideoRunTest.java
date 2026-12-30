package com.example.poshvideo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.poshvideo.gemini.GeminiClient.GeminiRequest;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicInteger;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import ws.schild.jave.process.ffmpeg.DefaultFFMPEGLocator;

/** One press of "Generate video", with Google and ElevenLabs replaced by a local server and a real ffmpeg render. */
@SpringBootTest
@AutoConfigureMockMvc
class VideoRunTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final JobFlowTest.StubGemini GEMINI = new JobFlowTest.StubGemini();
    private static final AtomicInteger PICTURES = new AtomicInteger();
    private static volatile boolean pictureDown = true;
    private static volatile boolean voiceDown = true;
    private static volatile String scriptPrompt = "";
    private static Path dir;
    private static HttpServer server;

    @Autowired MockMvc mvc;

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) throws IOException {
        dir = Files.createTempDirectory("posh-run-test");
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", VideoRunTest::answer);
        server.start();
        String url = "http://127.0.0.1:" + server.getAddress().getPort();
        registry.add("pipeline.data-dir", dir::toString);
        registry.add("gemini.base-url", () -> url);
        registry.add("elevenlabs.base-url", () -> url);
        registry.add("gemini.api-key", () -> "test");
        registry.add("elevenlabs.api-key", () -> "test");
        // The model name tells the fake server which prompt it is answering.
        registry.add("gemini.fact-model", () -> "facts");
        registry.add("gemini.script-model", () -> "script");
        registry.add("gemini.check-model", () -> "check");
        registry.add("gemini.image-model", () -> "image");
    }

    @AfterAll
    static void stop() {
        server.stop(0);
    }

    @Test
    void oneRequestMakesTheVideoAndARetryDoesNotPayAgain() throws Exception {
        String jobId = json(mvc.perform(post("/api/jobs").contentType(MediaType.APPLICATION_JSON).content("""
                {"topic_description":"Topic","learning_objective":"Objective","role":"employee"}"""))
                .andReturn().getResponse().getContentAsString()).path("id").asText();

        JsonNode noPicture = generate(jobId);
        assertEquals("FAILED", step(noPicture, "ILLUSTRATIONS").path("status").asText());
        assertEquals("WAITING", step(noPicture, "VOICE").path("status").asText());
        assertEquals(2 * 0.039, step(noPicture, "ILLUSTRATIONS").path("cost_usd").asDouble(), 1e-9);
        assertTrue(step(noPicture, "FACTS").path("detail").asText().contains("not reviewed by a person"));
        // The first script breaks a rule, so it is written twice. Each reply is 1,000 tokens in and 200 out.
        assertEquals(2000, step(noPicture, "SCRIPT").path("input_tokens").asLong());
        assertEquals(400, step(noPicture, "SCRIPT").path("output_tokens").asLong());
        assertEquals(2 * (0.0015 + 0.0015), step(noPicture, "SCRIPT").path("cost_usd").asDouble(), 1e-9);

        pictureDown = false;
        JsonNode noVoice = generate(jobId);
        assertEquals("FAILED", step(noVoice, "VOICE").path("status").asText());
        assertTrue(step(noVoice, "VOICE").path("error").asText().contains("ElevenLabs"));
        // The two pictures from the first attempt are kept, and their cost stays in the total.
        assertEquals(6, PICTURES.get());
        assertEquals(6 * 0.039, step(noVoice, "ILLUSTRATIONS").path("cost_usd").asDouble(), 1e-9);
        assertEquals(step(noPicture, "SCRIPT"), step(noVoice, "SCRIPT"));

        voiceDown = false;
        JsonNode done = generate(jobId);
        for (JsonNode s : done.path("steps")) {
            assertEquals("DONE", s.path("status").asText(), s.toString());
        }
        assertEquals(6, PICTURES.get());
        long characters = step(done, "VOICE").path("characters").asLong();
        assertEquals(done.path("script").asText().length(), characters);
        assertEquals(characters * 0.08 / 1000, step(done, "VOICE").path("cost_usd").asDouble(), 1e-9);
        assertTrue(done.path("video_ready").asBoolean());

        byte[] mp4 = mvc.perform(get("/api/videos/{id}/file", jobId)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        assertEquals("ftyp", new String(mp4, 4, 4));
        assertEquals(1, json(mvc.perform(get("/api/videos")).andReturn().getResponse().getContentAsString()).size());
        assertTrue(Files.readString(dir.resolve("jobs").resolve(jobId + ".json")).contains("run_steps"));

        // The form on the front page sends the topic and the fact sheet together.
        ObjectNode form = JSON.createObjectNode().put("topic_description", "Topic")
                .put("learning_objective", "Second").put("role", "employee");
        form.putArray("facts");
        mvc.perform(post("/api/videos").contentType(MediaType.APPLICATION_JSON).content(form.toString()))
                .andExpect(status().isBadRequest());
        for (var fact : TestData.approvedFacts()) {
            form.withArray("facts").addObject().put("id", fact.id()).put("fact", fact.fact()).put("status", "draft")
                    .put("in_force", "unverified").putArray("conditions").add("only with written consent");
        }
        String second = json(mvc.perform(post("/api/videos").contentType(MediaType.APPLICATION_JSON).content(form.toString()))
                .andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString()).path("id").asText();
        JsonNode fromForm = await(second);
        JsonNode saved = json(mvc.perform(get("/api/jobs/{id}", second)).andReturn().getResponse().getContentAsString())
                .path("fact_sheet").path(0);
        assertEquals("unverified", saved.path("in_force").asText());
        assertEquals("only with written consent", saved.path("conditions").path(0).asText());
        assertTrue(scriptPrompt.contains("only with written consent") && scriptPrompt.contains("\"in_force\""), scriptPrompt);
        assertEquals("7 facts approved from the uploaded fact sheet", step(fromForm, "FACTS").path("detail").asText());
        assertEquals("DONE", step(fromForm, "VIDEO").path("status").asText(), fromForm.path("steps").toString());
    }

    private JsonNode generate(String jobId) throws Exception {
        mvc.perform(post("/api/videos/{id}/generate", jobId)).andExpect(status().isAccepted());
        return await(jobId);
    }

    private JsonNode await(String jobId) throws Exception {
        for (int i = 0; i < 600; i++) {
            JsonNode video = json(mvc.perform(get("/api/videos/{id}", jobId)).andReturn().getResponse().getContentAsString());
            String steps = video.path("steps").toString();
            if (steps.contains("FAILED") || !(steps.contains("WAITING") || steps.contains("RUNNING"))) {
                return video;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("The run did not finish in a minute");
    }

    private static JsonNode step(JsonNode video, String key) {
        for (JsonNode s : video.path("steps")) {
            if (key.equals(s.path("key").asText())) {
                return s;
            }
        }
        throw new AssertionError("No step " + key);
    }

    private static JsonNode json(String text) throws IOException {
        return JSON.readTree(text);
    }

    // ---- fake Google and ElevenLabs

    private static void answer(HttpExchange exchange) throws IOException {
        int code = 200;
        String reply;
        try {
            JsonNode body = JSON.readTree(exchange.getRequestBody().readAllBytes());
            String path = exchange.getRequestURI().getPath();
            if (path.contains("text-to-speech")) {
                code = voiceDown ? 500 : 200;
                reply = voiceDown ? "{}" : voice(body.path("text").asText());
            } else {
                String model = path.substring(path.lastIndexOf('/') + 1, path.lastIndexOf(':'));
                reply = gemini(model, body.path("contents").path(0).path("parts").path(0).path("text").asText());
            }
        } catch (Exception e) {
            code = 400;
            reply = "{\"error\":\"" + e + "\"}";
        }
        byte[] bytes = reply.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(code, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    private static String gemini(String model, String user) throws IOException {
        ObjectNode root = JSON.createObjectNode();
        ObjectNode part = root.putArray("candidates").addObject().putObject("content").putArray("parts").addObject();
        if (model.equals("image")) {
            if (pictureDown && PICTURES.get() == 2) {
                throw new IOException("no more pictures");
            }
            PICTURES.incrementAndGet();
            ByteArrayOutputStream png = new ByteArrayOutputStream();
            ImageIO.write(new BufferedImage(1344, 768, BufferedImage.TYPE_INT_RGB), "png", png);
            part.putObject("inlineData").put("mimeType", "image/png")
                    .put("data", Base64.getEncoder().encodeToString(png.toByteArray()));
        } else {
            if (model.equals("script")) {
                scriptPrompt = user;
            }
            part.put("text", GEMINI.generate(new GeminiRequest(model, model, "", user, true, false)).text());
        }
        root.putObject("usageMetadata").put("promptTokenCount", 1000).put("candidatesTokenCount", 150)
                .put("thoughtsTokenCount", 50);
        return root.toString();
    }

    private static String voice(String text) throws Exception {
        Path mp3 = dir.resolve("voice.mp3");
        new ProcessBuilder(new DefaultFFMPEGLocator().getExecutablePath(), "-nostdin", "-y", "-loglevel", "error",
                "-f", "lavfi", "-i", "sine=duration=8", mp3.toString()).inheritIO().start().waitFor();
        ObjectNode root = JSON.createObjectNode();
        root.put("audio_base64", Base64.getEncoder().encodeToString(Files.readAllBytes(mp3)));
        ObjectNode alignment = root.putObject("alignment");
        var characters = alignment.putArray("characters");
        var starts = alignment.putArray("character_start_times_seconds");
        var ends = alignment.putArray("character_end_times_seconds");
        double each = 8.0 / text.length();
        for (int i = 0; i < text.length(); i++) {
            characters.add(text.substring(i, i + 1));
            starts.add(i * each);
            ends.add((i + 1) * each);
        }
        return root.toString();
    }
}
