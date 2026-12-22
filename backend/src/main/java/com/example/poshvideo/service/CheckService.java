package com.example.poshvideo.service;

import com.example.poshvideo.config.GeminiProperties;
import com.example.poshvideo.gemini.GeminiClient;
import com.example.poshvideo.gemini.GeminiClient.GeminiRequest;
import com.example.poshvideo.gemini.GeminiHttpClient;
import com.example.poshvideo.model.CheckReport;
import com.example.poshvideo.model.CheckReport.CheckResult;
import com.example.poshvideo.model.CheckReport.FairnessIssue;
import com.example.poshvideo.model.CheckReport.LineResult;
import com.example.poshvideo.model.CheckReport.Prompt2Result;
import com.example.poshvideo.model.Fact;
import com.example.poshvideo.model.Job;
import com.example.poshvideo.model.Script;
import com.example.poshvideo.model.Script.Scene;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * Step 4: code checks first, then Prompt 2 in a separate call (ideally on a different model).
 * The pass decision is made here from the line results, not taken from the model's own "verdict".
 */
@Service
public class CheckService {

    private static final Set<String> OK_RESULTS = Set.of("supported", "ok_link", "ok_example");

    private final GeminiClient gemini;
    private final GeminiProperties props;
    private final PromptTemplates prompts;
    private final ScriptChecker checker;
    private final ObjectMapper mapper;

    public CheckService(GeminiClient gemini, GeminiProperties props, PromptTemplates prompts,
                        ScriptChecker checker, ObjectMapper mapper) {
        this.gemini = gemini;
        this.props = props;
        this.prompts = prompts;
        this.checker = checker;
        this.mapper = mapper;
    }

    public void check(Job job) {
        Script script = job.script;
        if (script == null || !script.isOk()) {
            throw new BusinessRuleException("There is no script to check. Write the script first.");
        }
        List<CheckResult> code = new ArrayList<>(checker.check(script, job.factSheet));
        boolean codePassed = ScriptChecker.allPassed(code);

        if (!codePassed) {
            job.checkReport = new CheckReport(code, false, null, null, false, Instant.now());
            job.log("Check: code checks failed, Prompt 2 skipped");
            return;
        }

        Prompt2Result p2 = runPrompt2(job, script);
        List<String> coverage = coverageProblems(script, p2);
        code.add(new CheckResult("Prompt 2 reviewed every line", coverage.isEmpty(), coverage));

        boolean p2Passed = p2Passes(p2) && coverage.isEmpty();
        job.checkReport = new CheckReport(code, codePassed, p2, p2Passed, codePassed && p2Passed, Instant.now());
        job.log("Check: code checks passed, Prompt 2 " + (p2Passed ? "passed" : "failed"));
    }

    /** Errors in a form Prompt 1 can act on, for "write again with the check's feedback". */
    public static List<String> feedbackFrom(CheckReport report) {
        List<String> out = new ArrayList<>();
        if (report == null) {
            return out;
        }
        for (CheckResult c : report.codeChecks()) {
            if (!c.passed()) {
                c.details().forEach(d -> out.add(c.name() + ": " + d));
            }
        }
        Prompt2Result p2 = report.prompt2();
        if (p2 != null) {
            if (p2.lines() != null) {
                for (LineResult l : p2.lines()) {
                    if (!OK_RESULTS.contains(l.result())) {
                        out.add("Scene " + l.scene() + " " + l.location() + " is " + l.result() + ": \"" + l.text()
                                + "\". " + nz(l.reason())
                                + (l.suggestedFix() != null ? " Suggested fix: " + l.suggestedFix() : ""));
                    }
                }
            }
            if (p2.fairnessIssues() != null) {
                for (FairnessIssue f : p2.fairnessIssues()) {
                    out.add("Fairness, scene " + f.scene() + " " + f.location() + ": " + f.issue()
                            + (f.suggestedFix() != null ? " Suggested fix: " + f.suggestedFix() : ""));
                }
            }
            if (Boolean.FALSE.equals(p2.objectiveTaught())) {
                out.add("The script does not teach the learning objective.");
            }
        }
        return out;
    }

    private Prompt2Result runPrompt2(Job job, Script script) {
        List<Fact> approved = job.factSheet.stream().filter(Fact::isApproved).toList();
        String user = prompts.render("check-user.txt", Map.of(
                "learning_objective", job.learningObjective,
                "fact_sheet_json", toJson(approved),
                "script_json", toJson(withoutReasoning(script))));
        String system = prompts.render("check-system.txt", Map.of());

        String raw = gemini.generate(new GeminiRequest("check", props.checkModel(), system, user, true, false)).text();
        try {
            return mapper.readValue(GeminiHttpClient.extractJson(raw), Prompt2Result.class);
        } catch (JsonProcessingException e) {
            throw new BusinessRuleException("The checker's reply was not valid JSON. Run the check again.");
        }
    }

    /** "Don't pass Prompt 2 any reasoning from Prompt 1": drop the writer's notes and bookkeeping. */
    private Object withoutReasoning(Script s) {
        ObjectNode node = mapper.valueToTree(s);
        node.remove(List.of("notes_for_reviewer", "facts_not_used", "facts_used", "missing_facts", "conflicts"));
        return node;
    }

    private static boolean p2Passes(Prompt2Result p2) {
        if (!"pass".equals(p2.verdict()) || !Boolean.TRUE.equals(p2.objectiveTaught())) {
            return false;
        }
        if (p2.fairnessIssues() != null && !p2.fairnessIssues().isEmpty()) {
            return false;
        }
        return p2.lines() != null && p2.lines().stream().allMatch(l -> OK_RESULTS.contains(l.result()));
    }

    /** Prompt 2 must return a verdict for every narration line and every on-screen text. */
    private static List<String> coverageProblems(Script script, Prompt2Result p2) {
        List<String> problems = new ArrayList<>();
        long narrationExpected = script.scenes().stream()
                .mapToLong(s -> s.lines() == null ? 0 : s.lines().size()).sum();
        long onScreenExpected = script.scenes().stream().map(Scene::onScreenText)
                .filter(o -> o != null && o.text() != null && !o.text().isBlank()).count();
        List<LineResult> lines = p2.lines() == null ? List.of() : p2.lines();
        long narrationGot = lines.stream().filter(l -> "narration".equals(l.location())).count();
        long onScreenGot = lines.stream().filter(l -> "on_screen_text".equals(l.location())).count();
        if (narrationGot < narrationExpected) {
            problems.add("The checker returned " + narrationGot + " narration verdicts for " + narrationExpected + " lines");
        }
        if (onScreenGot < onScreenExpected) {
            problems.add("The checker returned " + onScreenGot + " on-screen text verdicts for " + onScreenExpected
                    + " pieces of text");
        }
        return problems;
    }

    private String toJson(Object o) {
        try {
            return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(o);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialise to JSON", e);
        }
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }
}
