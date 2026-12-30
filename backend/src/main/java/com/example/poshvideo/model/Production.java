package com.example.poshvideo.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.Instant;
import java.util.List;

/** Assets and milestones created after a person approves the script. */
@JsonIgnoreProperties(ignoreUnknown = true)
public class Production {

    public String englishNarration;
    public String englishVoiceNote;
    public String englishAudioBase64;
    public String englishAudioMimeType;
    public String englishVoiceSpeaker;
    public String englishVoiceModel;
    public Instant englishAudioGeneratedAt;
    /** When each narrated sentence is spoken; null for a voice saved before timing was recorded. */
    public List<VoiceCue> englishVoiceCues;
    /** MP4 made from the illustrations and the English voice, without an AI video model. */
    public String illustratedVideoBase64;
    public String illustratedVideoMimeType;
    public Instant illustratedVideoGeneratedAt;
    public List<SceneAsset> scenes;
    public int totalDurationSeconds;
    public String hindiNarration;
    public String hindiAudioBase64;
    public String hindiAudioMimeType;
    public String hindiVoiceSpeaker;
    public String hindiVoiceModel;
    public Instant hindiAudioGeneratedAt;
    public Instant hindiGeneratedAt;
    public String omniVideoBase64;
    public String omniVideoMimeType;
    public String omniVideoModel;
    public Instant omniVideoGeneratedAt;
    public String omniNarration;
    public String omniAudioBase64;
    public String omniAudioMimeType;
    public String omniVoiceSpeaker;
    public String omniVoiceModel;
    public Instant omniAudioGeneratedAt;
    /** When each narrated sentence is spoken; drives the visual timing of the MP4. */
    public List<VoiceCue> omniVoiceCues;
    public Instant preparedAt;
    public Instant publishedAt;
    public String publishUrl;

    public record VoiceCue(String text, double startSeconds, double endSeconds) {
    }

    public record SceneAsset(
            Integer scene,
            String narration,
            String imagePrompt,
            String illustrationSvg,
            int durationSeconds,
            String illustrationBase64,
            String illustrationMimeType) {
    }
}
