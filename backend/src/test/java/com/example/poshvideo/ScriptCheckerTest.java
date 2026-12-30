package com.example.poshvideo;

import static com.example.poshvideo.TestData.fact;
import static com.example.poshvideo.TestData.onScreen;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.poshvideo.model.CheckReport.CheckResult;
import com.example.poshvideo.model.Fact;
import com.example.poshvideo.model.Script;
import com.example.poshvideo.model.Script.Scene;
import com.example.poshvideo.service.ScriptChecker;
import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.Test;

class ScriptCheckerTest {

    private final ScriptChecker checker = new ScriptChecker();
    private final List<Fact> facts = TestData.approvedFacts();

    @Test
    void goodScriptPassesEveryCheck() {
        List<CheckResult> results = checker.check(TestData.goodScript(), facts);
        results.forEach(r -> assertTrue(r.passed(), r.name() + " " + r.details()));
        assertEquals(94, ScriptChecker.narrationWordCount(TestData.goodScenes()));
    }

    @Test
    void wrongAmountIsCaught() {
        Script s = TestData.script(change(5, sc -> TestData.scene(5, "ai_clip", sc.onScreenText(),
                fact("Failing to set up a required Internal Committee can bring a fine of up to sixty thousand rupees.",
                        "F5"))));
        assertFailed(s, "Numbers match the cited facts");
    }

    @Test
    void numberInOnScreenTextIsCaught() {
        Script s = TestData.script(change(5, sc -> new Scene(5, sc.lines(), onScreen("Fine: up to ₹5,00,000", "F5"),
                sc.imagePrompt(), sc.camera(), sc.motion())));
        assertFailed(s, "Numbers match the cited facts");
    }

    @Test
    void aNumberFromAFactsConditionsIsAllowed() {
        List<Fact> split = new ArrayList<>(facts);
        Fact f5 = facts.get(4);
        split.set(4, new Fact(f5.id(), "A fine can apply.", f5.source(), f5.status(), List.of("up to ₹50,000"), "yes"));
        String numbers = "Numbers match the cited facts";
        assertFalse(failedNames(checker.check(TestData.goodScript(), split)).contains(numbers));
        split.set(4, new Fact(f5.id(), "A fine can apply.", f5.source(), f5.status(), null, null));
        assertTrue(failedNames(checker.check(TestData.goodScript(), split)).contains(numbers));
    }

    @Test
    void unapprovedFactIsCaught() {
        List<Fact> withDraft = new ArrayList<>(facts);
        withDraft.set(4, withDraft.get(4).withStatus("draft")); // F5
        assertTrue(failedNames(checker.check(TestData.goodScript(), withDraft))
                .contains("Every cited fact exists and is approved"));
    }

    @Test
    void unknownFactIdIsCaught() {
        Script s = TestData.script(change(3, sc -> TestData.scene(3, "code", null,
                fact("The employer sets up the Internal Committee by a written order.", "F9"))));
        assertFailed(s, "Every cited fact exists and is approved");
    }

    @Test
    void factLineWithoutIdIsCaught() {
        Script s = TestData.script(change(3, sc -> TestData.scene(3, "code", null,
                fact("The employer sets up the Internal Committee by a written order."))));
        assertFailed(s, "Fact and example lines cite a fact");
    }

    @Test
    void absoluteWordNotInFactIsCaught() {
        Script s = TestData.script(change(3, sc -> TestData.scene(3, "code", null,
                fact("The employer always sets up the Internal Committee by a written order.", "F2"))));
        assertFailed(s, "No \"always\", \"never\", \"all\", \"guaranteed\" or \"the only\" beyond the facts");
    }

    @Test
    void tooFewWordsIsCaught() {
        List<Scene> scenes = new ArrayList<>();
        for (int i = 1; i <= 4; i++) {
            scenes.add(TestData.scene(i, "code", null, TestData.link("A short line.")));
        }
        assertFailed(TestData.script(scenes), "Narration is 75 to 140 words");
    }

    @Test
    void tooManyAiClipsIsCaught() {
        Script s = TestData.script(change(2, sc -> new Scene(2, sc.lines(), null, sc.imagePrompt(), sc.camera(), "ai_clip")));
        assertFailed(s, "At most 2 AI clips and short on-screen text");
    }

    @Test
    void longOnScreenTextIsCaught() {
        Script s = TestData.script(change(4, sc -> new Scene(4, sc.lines(),
                onScreen("Fewer than ten workers means another committee", "F3"), sc.imagePrompt(), sc.camera(),
                sc.motion())));
        assertFailed(s, "At most 2 AI clips and short on-screen text");
    }

    @Test
    void onScreenWordCountIgnoresNumbersAndSymbols() {
        assertTrue(ScriptChecker.narrationWordCount(TestData.goodScenes()) > 0);
        List<CheckResult> r = checker.check(TestData.goodScript(), facts); // "Fine: up to ₹50,000" = 3 words
        assertFalse(failedNames(r).contains("At most 2 AI clips and short on-screen text"));
    }

    @Test
    void wrongSceneCountIsCaught() {
        List<Scene> three = TestData.goodScenes().subList(0, 3);
        assertFailed(TestData.script(three), "Script has every required field");
    }

    // --- helpers

    private void assertFailed(Script script, String checkName) {
        List<String> failed = failedNames(checker.check(script, facts));
        assertTrue(failed.contains(checkName), "expected \"" + checkName + "\" to fail, but failures were " + failed);
    }

    private static List<String> failedNames(List<CheckResult> results) {
        return results.stream().filter(r -> !r.passed()).map(CheckResult::name).toList();
    }

    /** Copy of the good scenes with scene number n (1-based) replaced. */
    private static List<Scene> change(int n, UnaryOperator<Scene> edit) {
        List<Scene> scenes = new ArrayList<>(TestData.goodScenes());
        scenes.set(n - 1, edit.apply(scenes.get(n - 1)));
        return scenes;
    }
}
