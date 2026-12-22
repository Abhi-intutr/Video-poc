package com.example.poshvideo.service;

import com.example.poshvideo.config.GeminiProperties;
import com.example.poshvideo.config.PipelineProperties;
import com.example.poshvideo.gemini.GeminiClient;
import com.example.poshvideo.gemini.GeminiClient.GeminiRequest;
import com.example.poshvideo.gemini.GeminiHttpClient;
import com.example.poshvideo.model.CheckReport;
import com.example.poshvideo.model.CheckReport.CheckResult;
import com.example.poshvideo.model.Fact;
import com.example.poshvideo.model.Job;
import com.example.poshvideo.model.JobStatus;
import com.example.poshvideo.model.Script;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Step 3: Prompt 1 writes the script from approved facts only.
 * If the code checks fail, the script goes back to Prompt 1 with the specific errors, at most
 * pipeline.max-script-retries times, then a person looks at it (the report shows what failed).
 */
@Service
public class ScriptService {

    private static final Logger log = LoggerFactory.getLogger(ScriptService.class);

    private final GeminiClient gemini;
    private final GeminiProperties geminiProps;
    private final PipelineProperties pipelineProps;
    private final PromptTemplates prompts;
    private final ScriptChecker checker;
    private final ObjectMapper mapper;

    public ScriptService(GeminiClient gemini, GeminiProperties geminiProps, PipelineProperties pipelineProps,
                         PromptTemplates prompts, ScriptChecker checker, ObjectMapper mapper) {
        this.gemini = gemini;
        this.geminiProps = geminiProps;
        this.pipelineProps = pipelineProps;
        this.prompts = prompts;
        this.checker = checker;
        this.mapper = mapper;
    }

    /** @param feedback errors from an earlier check to fix on the first try (may be empty). */
    public void write(Job job, List<String> feedback) {
        List<Fact> approved = job.factSheet.stream().filter(Fact::isApproved).toList();
        if (approved.isEmpty()) {
            throw new BusinessRuleException("Approve at least one fact before writing the script.");
        }
        String factSheetJson = toJson(approved); // only approved facts ever reach the prompt
        String system = prompts.render("script-system.txt", Map.of("language_style", pipelineProps.languageStyle()));
        String baseUser = prompts.render("script-user.txt", Map.of(
                "topic_description", job.topicDescription,
                "learning_objective", job.learningObjective,
                "audience", job.role,
                "fact_sheet_json", factSheetJson));

        List<String> errors = new ArrayList<>(feedback);
        String previous = (!errors.isEmpty() && job.script != null) ? toJson(job.script) : null;
        int maxAttempts = 1 + pipelineProps.maxScriptRetries();

        Script script = null;
        List<CheckResult> codeChecks = List.of();
        int attempt = 0;
        while (attempt < maxAttempts) {
            attempt++;
            String user = errors.isEmpty() ? baseUser : baseUser + retryBlock(previous, errors);
            String raw = gemini.generate(new GeminiRequest(
                    "script", geminiProps.scriptModel(), system, user, true, false)).text();

            Script parsed;
            try {
                parsed = mapper.readValue(GeminiHttpClient.extractJson(raw), Script.class);
            } catch (JsonProcessingException e) {
                log.warn("Prompt 1 returned JSON that does not match the schema (attempt {}): {}", attempt,
                        e.getOriginalMessage());
                job.log("Script attempt " + attempt + ": reply did not match the script JSON structure");
                errors = List.of("Your last reply was not valid JSON in the required structure: " + e.getOriginalMessage());
                previous = raw;
                continue;
            }

            if (parsed.isInsufficientFacts()) {
                job.script = parsed;
                job.scriptAttempts = attempt;
                job.checkReport = null;
                job.status = JobStatus.NEEDS_FACTS;
                job.log("Script attempt " + attempt + ": the approved facts are not enough ("
                        + (parsed.missingFacts() == null ? 0 : parsed.missingFacts().size()) + " missing)");
                return;
            }

            script = parsed;
            codeChecks = checker.check(parsed, job.factSheet);
            if (ScriptChecker.allPassed(codeChecks)) {
                job.log("Script attempt " + attempt + ": all code checks passed");
                break;
            }
            errors = failureMessages(codeChecks);
            previous = toJson(parsed);
            job.log("Script attempt " + attempt + ": " + errors.size() + " code check problem(s)"
                    + (attempt < maxAttempts ? ", sending back to Prompt 1" : ", out of retries"));
        }

        if (script == null) {
            throw new BusinessRuleException("The model did not return a usable script after " + maxAttempts
                    + " tries. Run the step again or review the facts.");
        }

        job.script = script;
        job.scriptAttempts = attempt;
        // Prompt 2 has not run yet; the check step fills in the rest.
        job.checkReport = new CheckReport(codeChecks, ScriptChecker.allPassed(codeChecks), null, null, false, Instant.now());
        job.status = JobStatus.SCRIPT_REVIEW;
    }

    private String retryBlock(String previous, List<String> errors) {
        StringBuilder sb = new StringBuilder("\n\n");
        if (previous != null) {
            sb.append("<previous_attempt>\n").append(previous).append("\n</previous_attempt>\n\n");
        }
        sb.append("<errors_to_fix>\n");
        errors.forEach(e -> sb.append("- ").append(e).append('\n'));
        sb.append("</errors_to_fix>\n\n")
                .append("Write the script again so that every error above is fixed. Use only approved facts. ")
                .append("If the errors cannot be fixed with the approved facts, return status \"insufficient_facts\" ")
                .append("and list what is missing. Return only the JSON.");
        return sb.toString();
    }

    static List<String> failureMessages(List<CheckResult> checks) {
        List<String> out = new ArrayList<>();
        for (CheckResult c : checks) {
            if (!c.passed()) {
                c.details().forEach(d -> out.add(c.name() + ": " + d));
            }
        }
        return out;
    }

    private String toJson(Object o) {
        try {
            return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(o);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialise to JSON", e);
        }
    }
}
