package com.example.poshvideo.service;

import com.example.poshvideo.model.Production.SceneAsset;
import com.example.poshvideo.model.Production.VoiceCue;
import java.util.List;

/** Works out when each scene starts from the times at which the narration is spoken. */
final class SceneTimer {

    static final double MIN_SCENE_SECONDS = 1;

    private SceneTimer() {
    }

    /** The voice reads the scenes in order, so a scene starts once the characters before it have been spoken. */
    static double[] starts(List<VoiceCue> cues, List<SceneAsset> scenes) {
        double[] starts = new double[scenes.size()];
        int spoken = scenes.isEmpty() ? 0 : length(scenes.get(0).narration());
        for (int s = 1; s < starts.length; s++) {
            starts[s] = Math.max(timeOf(spoken, cues), starts[s - 1] + MIN_SCENE_SECONDS);
            spoken += length(scenes.get(s).narration());
        }
        return starts;
    }

    private static double timeOf(int characters, List<VoiceCue> cues) {
        int before = 0;
        for (VoiceCue cue : cues) {
            int length = length(cue.text());
            if (characters < before + length) {
                double part = (double) (characters - before) / length;
                return cue.startSeconds() + part * (cue.endSeconds() - cue.startSeconds());
            }
            before += length;
        }
        return cues.isEmpty() ? 0 : cues.get(cues.size() - 1).endSeconds();
    }

    private static int length(String text) {
        return text == null ? 0 : text.replaceAll("\\s", "").length();
    }
}
