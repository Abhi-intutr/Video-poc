package com.example.poshvideo.service;

import com.example.poshvideo.config.GeminiProperties;
import com.example.poshvideo.gemini.GeminiClient;
import com.example.poshvideo.gemini.GeminiClient.GeminiRequest;
import com.example.poshvideo.gemini.GeminiClient.GeminiResponse;
import com.example.poshvideo.gemini.GeminiHttpClient;
import com.example.poshvideo.model.Fact;
import com.example.poshvideo.model.Job;
import com.example.poshvideo.model.Job.FactNotes;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Step 2: build the fact sheet. Every fact comes back as "draft"; only a person approves.
 * With no source documents the model uses Google Search. With documents it may use only those.
 */
@Service
public class FactSheetService {

    /** The cap applies only to model-generated fact sheets. Uploaded JSON is reviewed and saved separately. */
    private static final int MAX_FACTS = 40;

    private final GeminiClient gemini;
    private final GeminiProperties props;
    private final PromptTemplates prompts;
    private final ObjectMapper mapper;

    public FactSheetService(GeminiClient gemini, GeminiProperties props, PromptTemplates prompts, ObjectMapper mapper) {
        this.gemini = gemini;
        this.props = props;
        this.prompts = prompts;
        this.mapper = mapper;
    }

    public void build(Job job, String sourceDocuments) {
        boolean haveDocs = sourceDocuments != null && !sourceDocuments.isBlank();

        String sourceMode = haveDocs
                ? "Use ONLY the source documents given in the user message. Do not use web search or your own knowledge."
                : "Use Google Search to find authoritative sources, preferring primary sources such as the text of "
                        + "the law, official government sites and regulator publications. Do not state anything you did "
                        + "not find in a source, even if you are sure it is true.";
        String docsBlock = haveDocs
                ? "\n<source_documents>\n" + sourceDocuments.trim() + "\n</source_documents>\n"
                : "";

        String system = prompts.render("facts-system.txt", Map.of("source_mode", sourceMode));
        String user = prompts.render("facts-user.txt", Map.of(
                "topic_description", job.topicDescription,
                "learning_objective", job.learningObjective,
                "audience", job.role,
                "documents_block", docsBlock));

        // JSON mode is only used without search; with search the reply is parsed leniently instead.
        GeminiResponse response = gemini.generate(new GeminiRequest(
                "facts", props.factModel(), system, user, haveDocs, !haveDocs));

        JsonNode root;
        try {
            root = mapper.readTree(GeminiHttpClient.extractJson(response.text()));
        } catch (JsonProcessingException e) {
            throw new BusinessRuleException("The model's fact sheet was not valid JSON. Run the step again.");
        }

        List<Fact> facts = new ArrayList<>();
        for (JsonNode node : root.path("facts")) {
            if (facts.size() >= MAX_FACTS) {
                break;
            }
            String text = node.path("fact").asText("").trim();
            if (text.isEmpty()) {
                continue;
            }
            JsonNode src = node.path("source");
            Fact.Source source = new Fact.Source(
                    textOrNull(src.path("title")), textOrNull(src.path("section")), textOrNull(src.path("url")));
            // IDs are assigned here so they are always F1, F2, ... whatever the model wrote.
            facts.add(new Fact("F" + (facts.size() + 1), text, source, "draft", null, null));
        }
        if (facts.isEmpty()) {
            throw new BusinessRuleException("The model returned no facts. Check the topic description and run it again.");
        }

        job.factSheet = facts;
        job.groundingSources = response.groundingSources();
        job.factNotes = new FactNotes(
                strings(root.path("conflicts")), strings(root.path("gaps")), strings(root.path("notes_for_reviewer")));
        // New facts invalidate anything written from the old ones.
        job.script = null;
        job.checkReport = null;
        job.scriptAttempts = 0;
    }

    private static String textOrNull(JsonNode n) {
        if (n == null || n.isMissingNode() || n.isNull()) {
            return null;
        }
        String s = n.asText("").trim();
        return s.isEmpty() || s.equalsIgnoreCase("null") ? null : s;
    }

    private static List<String> strings(JsonNode array) {
        List<String> out = new ArrayList<>();
        for (JsonNode n : array) {
            String s = n.asText("").trim();
            if (!s.isEmpty()) {
                out.add(s);
            }
        }
        return out;
    }
}
