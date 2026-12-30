package com.example.poshvideo.service;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

import com.example.poshvideo.model.Production.SceneAsset;
import com.example.poshvideo.model.Production.VoiceCue;
import java.util.List;
import org.junit.jupiter.api.Test;

class SceneTimerTest {

    @Test
    void sceneStartsWhenItsFirstSentenceIsSpoken() {
        var cues = List.of(new VoiceCue("One two.", 0.2, 3), new VoiceCue("Three four.", 3.5, 6),
                new VoiceCue("Five six.", 7, 9));
        double[] starts = SceneTimer.starts(cues, List.of(scene("One two. Three four."), scene("Five six.")));
        assertArrayEquals(new double[] {0, 7}, starts, 0.001);
    }

    @Test
    void sceneBoundaryInsideASentenceIsInterpolated() {
        var cues = List.of(new VoiceCue("aaaa bbbb.", 0, 9)); // 9 spoken characters over 9 seconds
        assertArrayEquals(new double[] {0, 4}, SceneTimer.starts(cues, List.of(scene("aaaa"), scene("bbbb."))), 0.001);
    }

    @Test
    void silentSceneStillGetsASecond() {
        var cues = List.of(new VoiceCue("One.", 0, 3), new VoiceCue("Two.", 3, 6));
        double[] starts = SceneTimer.starts(cues, List.of(scene("One."), scene(""), scene("Two.")));
        assertArrayEquals(new double[] {0, 3, 4}, starts, 0.001);
    }

    private static SceneAsset scene(String narration) {
        return new SceneAsset(1, narration, "", "", 4, null, null);
    }
}
