package com.example.poshvideo;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.poshvideo.gemini.GeminiClient;
import com.example.poshvideo.model.Script;
import com.example.poshvideo.model.Script.Scene;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jayway.jsonpath.JsonPath;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** Drives the whole flow through the REST API with Gemini replaced by a stub: no key, no network. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(JobFlowTest.StubConfig.class)
class JobFlowTest {

    private static final Path DATA_DIR;

    static {
        try {
            DATA_DIR = Files.createTempDirectory("posh-poc-test");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        registry.add("pipeline.data-dir", DATA_DIR::toString);
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;

    @Test
    void factsToScriptToCheckToApproval() throws Exception {
        String created = mvc.perform(post("/api/jobs").contentType(MediaType.APPLICATION_JSON).content("""
                        {"topic_description":"How employees work out whether the POSH Act applies.",
                         "learning_objective":"Decide whether your workplace needs an Internal Committee.",
                         "role":"employee"}"""))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("draft"))
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(created, "$.id");

        // Step 2: facts come back as drafts
        mvc.perform(post("/api/jobs/{id}/facts/build", id).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("facts_review"))
                .andExpect(jsonPath("$.fact_sheet.length()").value(7))
                .andExpect(jsonPath("$.fact_sheet[0].id").value("F1"))
                .andExpect(jsonPath("$.fact_sheet[0].status").value("draft"));

        // No approved facts yet: the script step refuses
        mvc.perform(post("/api/jobs/{id}/script", id)).andExpect(status().isConflict());

        // A person approves the facts
        mvc.perform(put("/api/jobs/{id}/facts", id).contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(TestData.approvedFacts())))
                .andExpect(status().isOk());

        // Step 3: the first script has a wrong amount, so it goes back once and the second one passes
        mvc.perform(post("/api/jobs/{id}/script", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("script_review"))
                .andExpect(jsonPath("$.script_attempts").value(2))
                .andExpect(jsonPath("$.check_report.code_passed").value(true))
                .andExpect(jsonPath("$.check_report.passed").value(false)); // Prompt 2 has not run yet

        // Cannot approve before the check has passed
        mvc.perform(post("/api/jobs/{id}/script/approve", id)).andExpect(status().isConflict());

        // Step 4: code checks, then Prompt 2
        mvc.perform(post("/api/jobs/{id}/check", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.check_report.passed").value(true))
                .andExpect(jsonPath("$.check_report.prompt2.verdict").value("pass"));

        mvc.perform(post("/api/jobs/{id}/script/approve", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("producing"))
                .andExpect(jsonPath("$.production.english_narration").isNotEmpty())
                .andExpect(jsonPath("$.production.scenes.length()").value(6));

        mvc.perform(post("/api/jobs/{id}/production/hindi", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.production.hindi_narration").value("यह स्वीकृत हिंदी कथन है।"));

        // Cannot publish before the audio tracks and the real illustrations exist
        mvc.perform(post("/api/jobs/{id}/production/publish", id)).andExpect(status().isConflict());

        // Every step run by hand is in the audit, and the unfinished ones don't look like a video being made
        mvc.perform(get("/api/videos/{id}", id))
                .andExpect(jsonPath("$.steps[0].detail").value("7 of 7 facts approved by a person"))
                .andExpect(jsonPath("$.steps[1].detail").value("Written in 2 attempts"))
                .andExpect(jsonPath("$.steps[2].detail").value("Passed, approved by a person"))
                .andExpect(jsonPath("$.steps[3].status").value("NOT_STARTED"))
                .andExpect(jsonPath("$.steps[6].key").value("HINDI"))
                .andExpect(jsonPath("$.steps[6].status").value("DONE"));

        // Changing a fact throws the script away
        List<com.example.poshvideo.model.Fact> edited = new ArrayList<>(TestData.approvedFacts());
        edited.set(0, edited.get(0).withStatus("rejected"));
        mvc.perform(put("/api/jobs/{id}/facts", id).contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(edited)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("facts_review"))
                .andExpect(jsonPath("$.script").doesNotExist());

        mvc.perform(get("/api/jobs/{id}", id)).andExpect(status().isOk());
    }

    @Test
    void missingJobIs404AndBadInputIs400() throws Exception {
        mvc.perform(get("/api/jobs/nope")).andExpect(status().isNotFound());
        mvc.perform(post("/api/jobs").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"topic_description\":\"\",\"learning_objective\":\"x\",\"role\":\"employee\"}"))
                .andExpect(status().isBadRequest());
    }

    // ---- stub

    @TestConfiguration
    static class StubConfig {
        @Bean
        @Primary
        StubGemini stubGemini() {
            return new StubGemini();
        }
    }

    static class StubGemini implements GeminiClient {
        private final ObjectMapper mapper = new ObjectMapper().setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE);
        private final AtomicInteger scriptCalls = new AtomicInteger();

        @Override
        public GeminiResponse generate(GeminiRequest r) {
            try {
                return switch (r.purpose()) {
                    case "facts" -> new GeminiResponse(factsReply(), List.of(new GroundingSource("example.gov", "https://example.gov")));
                    case "script" -> new GeminiResponse(
                            mapper.writeValueAsString(scriptCalls.incrementAndGet() == 1 ? badScript() : TestData.goodScript()),
                            List.of());
                    case "check" -> new GeminiResponse(checkReply(r.user()), List.of());
                    case "hindi" -> new GeminiResponse("{\"narration\":\"यह स्वीकृत हिंदी कथन है।\"}", List.of());
                    default -> throw new IllegalArgumentException(r.purpose());
                };
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }

        private String factsReply() throws Exception {
            JsonNode sample = mapper.readTree(getClass().getResourceAsStream("/sample-facts.json"));
            ObjectNode root = mapper.createObjectNode();
            root.set("facts", sample);
            root.putArray("conflicts");
            root.putArray("gaps").add("What number of workers makes an Internal Committee required?");
            root.putArray("notes_for_reviewer");
            return "```json\n" + mapper.writeValueAsString(root) + "\n```"; // fenced, as a search-grounded reply may be
        }

        private Script badScript() {
            List<Scene> scenes = new ArrayList<>(TestData.goodScenes());
            scenes.set(4, TestData.scene(5, "ai_clip", TestData.onScreen("Fine: up to ₹50,000", "F5"),
                    TestData.fact("Failing to set up a required Internal Committee can bring a fine of up to sixty thousand rupees.",
                            "F5")));
            return TestData.script(scenes);
        }

        private String checkReply(String user) throws Exception {
            String json = user.substring(user.indexOf("<script>") + 8, user.indexOf("</script>"));
            JsonNode script = mapper.readTree(json);
            ObjectNode out = mapper.createObjectNode();
            out.put("verdict", "pass");
            ArrayNode lines = out.putArray("lines");
            for (JsonNode scene : script.path("scenes")) {
                for (JsonNode line : scene.path("lines")) {
                    ObjectNode l = lines.addObject();
                    l.put("scene", scene.path("scene").asInt());
                    l.put("location", "narration");
                    l.put("text", line.path("text").asText());
                    l.put("result", "link".equals(line.path("type").asText()) ? "ok_link" : "supported");
                    l.put("reason", "ok");
                    l.putNull("suggested_fix");
                }
                JsonNode ost = scene.path("on_screen_text");
                if (ost.hasNonNull("text") && !ost.path("text").asText().isBlank()) {
                    ObjectNode l = lines.addObject();
                    l.put("scene", scene.path("scene").asInt());
                    l.put("location", "on_screen_text");
                    l.put("text", ost.path("text").asText());
                    l.put("result", "supported");
                    l.put("reason", "ok");
                    l.putNull("suggested_fix");
                }
            }
            out.put("objective_taught", true);
            out.putArray("fairness_issues");
            return mapper.writeValueAsString(out);
        }
    }
}
