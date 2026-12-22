package com.example.poshvideo.service;

import com.example.poshvideo.model.Production.SceneAsset;
import com.example.poshvideo.model.Production.VoiceCue;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Spreads the scene illustrations over the narrated sentences, in story order, so every picture has a time slot. */
final class ShotPlanner {

    /** @param scene null when no illustration falls on this sentence */
    record Shot(double from, double to, String spoken, SceneAsset scene) {
    }

    private ShotPlanner() {
    }

    static List<Shot> plan(List<VoiceCue> cues, List<SceneAsset> scenes, double videoSeconds) {
        int[] cueOfScene = match(cues, scenes);
        List<Shot> shots = new ArrayList<>();
        for (int c = 0; c < cues.size(); c++) {
            double from = c == 0 ? 0 : cues.get(c).startSeconds();
            double to = c == cues.size() - 1 ? videoSeconds : cues.get(c + 1).startSeconds();
            List<SceneAsset> mine = new ArrayList<>();
            for (int s = 0; s < scenes.size(); s++) {
                if (cueOfScene[s] == c) {
                    mine.add(scenes.get(s));
                }
            }
            if (mine.isEmpty()) {
                shots.add(new Shot(from, to, cues.get(c).text(), null));
            }
            double slot = (to - from) / Math.max(1, mine.size());
            for (int i = 0; i < mine.size(); i++) {
                shots.add(new Shot(from + i * slot, from + (i + 1) * slot, cues.get(c).text(), mine.get(i)));
            }
        }
        return shots;
    }

    /** Best in-order match by shared words. With enough scenes, every sentence gets at least one. */
    private static int[] match(List<VoiceCue> cues, List<SceneAsset> scenes) {
        int n = scenes.size();
        int m = cues.size();
        int[] result = new int[n];
        if (n == 0 || m == 0) {
            return result;
        }
        boolean coverAll = n >= m;
        double[][] best = new double[n][m];
        int[][] previous = new int[n][m];
        for (int s = 0; s < n; s++) {
            Arrays.fill(best[s], Double.NEGATIVE_INFINITY);
            for (int c = 0; c < m; c++) {
                double score = overlap(scenes.get(s).narration(), cues.get(c).text());
                if (s == 0) {
                    best[s][c] = coverAll && c > 0 ? Double.NEGATIVE_INFINITY : score;
                    continue;
                }
                for (int k = coverAll ? Math.max(0, c - 1) : 0; k <= c; k++) {
                    if (best[s - 1][k] + score > best[s][c]) {
                        best[s][c] = best[s - 1][k] + score;
                        previous[s][c] = k;
                    }
                }
            }
        }
        int c = m - 1;
        if (!coverAll) {
            for (int k = 0; k < m; k++) {
                c = best[n - 1][k] > best[n - 1][c] ? k : c;
            }
        }
        for (int s = n - 1; s >= 0; s--) {
            result[s] = c;
            c = previous[s][c];
        }
        return result;
    }

    private static double overlap(String scene, String sentence) {
        Set<String> a = words(scene);
        Set<String> b = words(sentence);
        int size = b.size();
        b.retainAll(a);
        return size == 0 ? 0 : (double) b.size() / size;
    }

    private static Set<String> words(String text) {
        Set<String> words = new HashSet<>();
        for (String word : (text == null ? "" : text).toLowerCase().split("[^\\p{L}]+")) {
            if (word.length() > 3) {
                words.add(word);
            }
        }
        return words;
    }
}
