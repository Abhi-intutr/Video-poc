package com.example.poshvideo.service;

import com.example.poshvideo.model.CheckReport.CheckResult;
import com.example.poshvideo.model.Fact;
import com.example.poshvideo.model.Script;
import com.example.poshvideo.model.Script.Line;
import com.example.poshvideo.model.Script.OnScreenText;
import com.example.poshvideo.model.Script.Scene;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * Code checks from the design ("Run these before Prompt 2, because they need no model"),
 * plus the limits that Prompt 1 is told about but that code can enforce.
 * Conditions such as "up to" surviving simplification are not checked here; Prompt 2 judges them.
 */
@Component
public class ScriptChecker {

    public static final int MIN_WORDS = 75;
    public static final int MAX_WORDS = 140;
    public static final int MIN_SCENES = 4;
    public static final int MAX_SCENES = 12;
    public static final int MAX_AI_CLIPS = 2;
    public static final int MAX_ON_SCREEN_WORDS = 6;

    private static final Set<String> LINE_TYPES = Set.of("fact", "example", "link");
    private static final Set<String> MOTIONS = Set.of("code", "ai_clip");
    private static final Pattern ABSOLUTES =
            Pattern.compile("\\b(always|never|all|guaranteed|the only)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern HAS_DIGIT_OR_CURRENCY = Pattern.compile("[\\d₹$]");

    /** @param facts the whole fact sheet, so a cited but unapproved fact is reported as unapproved. */
    public List<CheckResult> check(Script script, List<Fact> facts) {
        Map<String, Fact> byId = facts.stream()
                .filter(f -> f.id() != null)
                .collect(Collectors.toMap(Fact::id, Function.identity(), (a, b) -> a));
        List<Scene> scenes = script.scenes() == null ? List.of() : script.scenes();

        List<CheckResult> results = new ArrayList<>();
        results.add(structure(script, scenes));
        results.add(factIdsExistAndApproved(scenes, byId));
        results.add(claimsCiteFacts(scenes));
        results.add(numbersMatch(scenes, byId));
        results.add(noUnsupportedAbsolutes(scenes, byId));
        results.add(narrationLength(scenes, script));
        results.add(pictureLimits(scenes));
        return results;
    }

    public static boolean allPassed(List<CheckResult> results) {
        return results.stream().allMatch(CheckResult::passed);
    }

    // 1. The JSON parses and has every field.
    private CheckResult structure(Script script, List<Scene> scenes) {
        List<String> problems = new ArrayList<>();
        if (!script.isOk()) {
            problems.add("status must be \"ok\" but is \"" + script.status() + "\"");
        }
        if (blank(script.title())) {
            problems.add("title is missing");
        }
        if (scenes.size() < MIN_SCENES || scenes.size() > MAX_SCENES) {
            problems.add("script has " + scenes.size() + " scenes; it must have " + MIN_SCENES + " to " + MAX_SCENES);
        }
        for (int i = 0; i < scenes.size(); i++) {
            Scene s = scenes.get(i);
            String where = "scene " + (i + 1);
            if (s.scene() == null || s.scene() != i + 1) {
                problems.add(where + ": scene number should be " + (i + 1) + " but is " + s.scene());
            }
            if (s.lines() == null || s.lines().isEmpty()) {
                problems.add(where + ": no lines");
            } else {
                for (Line l : s.lines()) {
                    if (blank(l.text())) {
                        problems.add(where + ": a line has no text");
                    }
                    if (l.type() == null || !LINE_TYPES.contains(l.type())) {
                        problems.add(where + ": line type must be fact, example or link, not \"" + l.type() + "\"");
                    }
                }
            }
            if (blank(s.imagePrompt())) {
                problems.add(where + ": image_prompt is missing");
            }
            if (blank(s.camera())) {
                problems.add(where + ": camera is missing");
            }
            if (s.motion() == null || !MOTIONS.contains(s.motion())) {
                problems.add(where + ": motion must be code or ai_clip, not \"" + s.motion() + "\"");
            }
        }
        return result("Script has every required field", problems);
    }

    // 2. Every cited fact ID exists and is approved.
    private CheckResult factIdsExistAndApproved(List<Scene> scenes, Map<String, Fact> byId) {
        List<String> problems = new ArrayList<>();
        for (int i = 0; i < scenes.size(); i++) {
            Scene s = scenes.get(i);
            for (String id : citedIds(s)) {
                Fact f = byId.get(id);
                if (f == null) {
                    problems.add("scene " + (i + 1) + " cites " + id + ", which is not in the fact sheet");
                } else if (!f.isApproved()) {
                    problems.add("scene " + (i + 1) + " cites " + id + ", which is " + f.status() + ", not approved");
                }
            }
        }
        return result("Every cited fact exists and is approved", problems);
    }

    // 3. Every fact and example line has at least one fact ID (and on-screen numbers cite a fact).
    private CheckResult claimsCiteFacts(List<Scene> scenes) {
        List<String> problems = new ArrayList<>();
        for (int i = 0; i < scenes.size(); i++) {
            Scene s = scenes.get(i);
            for (Line l : lines(s)) {
                boolean needsFact = "fact".equals(l.type()) || "example".equals(l.type());
                if (needsFact && ids(l.factIds()).isEmpty()) {
                    problems.add("scene " + (i + 1) + ": " + l.type() + " line cites no fact: \"" + l.text() + "\"");
                }
            }
            OnScreenText o = s.onScreenText();
            if (o != null && !blank(o.text()) && HAS_DIGIT_OR_CURRENCY.matcher(o.text()).find()
                    && ids(o.factIds()).isEmpty()) {
                problems.add("scene " + (i + 1) + ": on-screen text has a number but cites no fact: \"" + o.text() + "\"");
            }
        }
        return result("Fact and example lines cite a fact", problems);
    }

    // 4. Every number in a fact line or its on-screen text appears in a cited fact, in words or digits.
    private CheckResult numbersMatch(List<Scene> scenes, Map<String, Fact> byId) {
        List<String> problems = new ArrayList<>();
        for (int i = 0; i < scenes.size(); i++) {
            Scene s = scenes.get(i);
            for (Line l : lines(s)) {
                if ("fact".equals(l.type())) {
                    numberProblems("scene " + (i + 1) + " narration", l.text(), ids(l.factIds()), byId, problems);
                }
            }
            OnScreenText o = s.onScreenText();
            if (o != null) {
                numberProblems("scene " + (i + 1) + " on-screen text", o.text(), ids(o.factIds()), byId, problems);
            }
        }
        return result("Numbers match the cited facts", problems);
    }

    private void numberProblems(String where, String text, Set<String> cited, Map<String, Fact> byId,
                                List<String> problems) {
        if (blank(text) || cited.isEmpty()) {
            return; // a missing citation is reported by check 3
        }
        Set<String> allowed = new HashSet<>();
        for (String id : cited) {
            Fact f = byId.get(id);
            if (f != null) {
                allowed.addAll(NumberExtractor.extract(f.fullText()));
            }
        }
        for (String n : NumberExtractor.extract(text)) {
            if (!allowed.contains(n)) {
                problems.add(where + " has the number " + n + ", which is not in " + String.join(", ", cited)
                        + ": \"" + text + "\"");
            }
        }
    }

    // Prompt 1 rule: no "always", "never", "all", "guaranteed", "the only" unless the fact says so.
    private CheckResult noUnsupportedAbsolutes(List<Scene> scenes, Map<String, Fact> byId) {
        List<String> problems = new ArrayList<>();
        for (int i = 0; i < scenes.size(); i++) {
            for (Line l : lines(scenes.get(i))) {
                if (!"fact".equals(l.type()) || blank(l.text())) {
                    continue;
                }
                StringBuilder factText = new StringBuilder();
                for (String id : ids(l.factIds())) {
                    Fact f = byId.get(id);
                    if (f != null) {
                        factText.append(' ').append(f.fullText());
                    }
                }
                Set<String> inFacts = absolutesIn(factText.toString());
                for (String word : absolutesIn(l.text())) {
                    if (!inFacts.contains(word)) {
                        problems.add("scene " + (i + 1) + " uses \"" + word + "\" but the cited facts do not: \""
                                + l.text() + "\"");
                    }
                }
            }
        }
        return result("No \"always\", \"never\", \"all\", \"guaranteed\" or \"the only\" beyond the facts", problems);
    }

    // 5. The narration is 75 to 140 words, counted by code, for a roughly 30 to 60 second video.
    private CheckResult narrationLength(List<Scene> scenes, Script script) {
        int words = narrationWordCount(scenes);
        List<String> problems = new ArrayList<>();
        if (words < MIN_WORDS || words > MAX_WORDS) {
            problems.add("narration is " + words + " words; it must be " + MIN_WORDS + " to " + MAX_WORDS);
        }
        CheckResult r = result("Narration is " + MIN_WORDS + " to " + MAX_WORDS + " words", problems);
        if (r.passed()) {
            String note = "counted " + words + " words";
            if (script.wordCount() != null && script.wordCount() != words) {
                note += " (the model reported " + script.wordCount() + "; the code count is the one that matters)";
            }
            return new CheckResult(r.name(), true, List.of(note));
        }
        return r;
    }

    // Prompt 1 picture rules: at most two AI clips, on-screen text of at most six words.
    private CheckResult pictureLimits(List<Scene> scenes) {
        List<String> problems = new ArrayList<>();
        long clips = scenes.stream().filter(s -> "ai_clip".equals(s.motion())).count();
        if (clips > MAX_AI_CLIPS) {
            problems.add(clips + " scenes use ai_clip; the limit is " + MAX_AI_CLIPS);
        }
        for (int i = 0; i < scenes.size(); i++) {
            OnScreenText o = scenes.get(i).onScreenText();
            if (o != null && !blank(o.text())) {
                int n = onScreenWordCount(o.text());
                if (n > MAX_ON_SCREEN_WORDS) {
                    problems.add("scene " + (i + 1) + " on-screen text has " + n + " words (max "
                            + MAX_ON_SCREEN_WORDS + " not counting numbers and symbols): \"" + o.text() + "\"");
                }
            }
        }
        return result("At most " + MAX_AI_CLIPS + " AI clips and short on-screen text", problems);
    }

    public static int narrationWordCount(List<Scene> scenes) {
        int n = 0;
        for (Scene s : scenes) {
            for (Line l : lines(s)) {
                if (!blank(l.text())) {
                    n += (int) java.util.Arrays.stream(l.text().trim().split("\\s+"))
                            .filter(t -> t.chars().anyMatch(Character::isLetterOrDigit)).count();
                }
            }
        }
        return n;
    }

    /** Words in on-screen text, not counting numbers and symbols. */
    static int onScreenWordCount(String text) {
        return (int) java.util.Arrays.stream(text.trim().split("\\s+"))
                .filter(t -> t.chars().anyMatch(Character::isLetter) && t.chars().noneMatch(Character::isDigit))
                .count();
    }

    private static Set<String> absolutesIn(String text) {
        Set<String> found = new LinkedHashSet<>();
        Matcher m = ABSOLUTES.matcher(text);
        while (m.find()) {
            found.add(m.group().toLowerCase());
        }
        return found;
    }

    private static Set<String> citedIds(Scene s) {
        Set<String> all = new LinkedHashSet<>();
        for (Line l : lines(s)) {
            all.addAll(ids(l.factIds()));
        }
        if (s.onScreenText() != null) {
            all.addAll(ids(s.onScreenText().factIds()));
        }
        return all;
    }

    private static List<Line> lines(Scene s) {
        return s.lines() == null ? List.of() : s.lines();
    }

    private static Set<String> ids(List<String> ids) {
        return ids == null ? Set.of() : new LinkedHashSet<>(ids);
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    private static CheckResult result(String name, List<String> problems) {
        return new CheckResult(name, problems.isEmpty(), problems);
    }
}
