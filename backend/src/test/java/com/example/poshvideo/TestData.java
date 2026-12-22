package com.example.poshvideo;

import com.example.poshvideo.model.Fact;
import com.example.poshvideo.model.Script;
import com.example.poshvideo.model.Script.Line;
import com.example.poshvideo.model.Script.OnScreenText;
import com.example.poshvideo.model.Script.Scene;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/** Fixtures built from the design doc's Appendix B facts. */
public final class TestData {

    private TestData() {
    }

    /** The seven Appendix B facts, all marked approved (as if a reviewer had signed them off). */
    public static List<Fact> approvedFacts() {
        try (InputStream in = TestData.class.getResourceAsStream("/sample-facts.json")) {
            List<Fact> facts = new ObjectMapper().readValue(in, new TypeReference<List<Fact>>() { });
            return facts.stream().map(f -> f.withStatus("approved")).toList();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public static Line fact(String text, String... ids) {
        return new Line(text, "fact", List.of(ids));
    }

    public static Line link(String text) {
        return new Line(text, "link", List.of());
    }

    public static Scene scene(int n, String motion, OnScreenText onScreen, Line... lines) {
        return new Scene(n, List.of(lines), onScreen, "An illustration of an office, no writing", "slow push-in", motion);
    }

    public static OnScreenText onScreen(String text, String... ids) {
        return new OnScreenText(text, List.of(ids));
    }

    /** Six scenes, 94 words, two AI clips. Every claim is supported by F1, F2, F3 or F5. */
    public static List<Scene> goodScenes() {
        List<Scene> s = new ArrayList<>();
        s.add(scene(1, "ai_clip", null,
                link("Does your workplace need an Internal Committee, or does it rely on the Local Committee?")));
        s.add(scene(2, "code", null,
                fact("Under the POSH Act, the word employee covers regular, temporary and daily-wage staff, "
                        + "contract workers, trainees and apprentices.", "F1")));
        s.add(scene(3, "code", null,
                fact("The employer sets up the Internal Committee by a written order.", "F2")));
        s.add(scene(4, "code", onScreen("Fewer than ten workers", "F3"),
                fact("Where there is no Internal Committee because there are fewer than ten workers, "
                        + "the Local Committee receives complaints.", "F3")));
        s.add(scene(5, "ai_clip", onScreen("Fine: up to ₹50,000", "F5"),
                fact("Failing to set up a required Internal Committee can bring a fine of up to fifty thousand rupees.",
                        "F5")));
        s.add(scene(6, "code", null,
                link("So check your headcount, and ask your HR team which committee applies to you.")));
        return s;
    }

    public static Script script(List<Scene> scenes) {
        return new Script("ok", "Do you need an Internal Committee?", scenes, null, List.of("F1", "F2", "F3", "F5"),
                List.of("F4", "F6", "F7"), List.of(), List.of(), List.of());
    }

    public static Script goodScript() {
        return script(goodScenes());
    }
}
