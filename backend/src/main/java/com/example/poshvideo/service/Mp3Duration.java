package com.example.poshvideo.service;

/** Measures an MPEG Layer III clip by walking its frames, so it works for any bitrate ElevenLabs returns. */
final class Mp3Duration {

    private static final int[] BITRATES_V1 = {0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 0};
    private static final int[] BITRATES_V2 = {0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160, 0};
    private static final int[] SAMPLE_RATES_V1 = {44100, 48000, 32000, 0};

    private Mp3Duration() {
    }

    /** Returns the length in seconds, or 0 when the bytes contain no MP3 frames. */
    static double seconds(byte[] mp3) {
        int pos = 0;
        if (mp3.length > 10 && mp3[0] == 'I' && mp3[1] == 'D' && mp3[2] == '3') {
            pos = 10 + ((mp3[6] & 0x7f) << 21 | (mp3[7] & 0x7f) << 14 | (mp3[8] & 0x7f) << 7 | (mp3[9] & 0x7f));
        }
        double seconds = 0;
        while (pos + 4 <= mp3.length) {
            int b1 = mp3[pos + 1] & 0xff;
            int b2 = mp3[pos + 2] & 0xff;
            int version = (b1 >> 3) & 3; // 3 = MPEG 1, 2 = MPEG 2, 0 = MPEG 2.5
            int bitrate = (version == 3 ? BITRATES_V1 : BITRATES_V2)[b2 >> 4];
            int sampleRate = SAMPLE_RATES_V1[(b2 >> 2) & 3] / (version == 3 ? 1 : version == 2 ? 2 : 4);
            boolean frame = (mp3[pos] & 0xff) == 0xff && (b1 & 0xe0) == 0xe0
                    && version != 1 && ((b1 >> 1) & 3) == 1 && bitrate > 0 && sampleRate > 0;
            if (!frame) {
                pos++;
                continue;
            }
            int samples = version == 3 ? 1152 : 576;
            pos += samples / 8 * bitrate * 1000 / sampleRate + ((b2 >> 1) & 1);
            seconds += (double) samples / sampleRate;
        }
        return seconds;
    }
}
