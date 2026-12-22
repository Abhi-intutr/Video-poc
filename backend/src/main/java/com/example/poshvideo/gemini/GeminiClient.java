package com.example.poshvideo.gemini;

import java.util.List;

/** One call to a Gemini model. An interface so tests can stub it. */
public interface GeminiClient {

    GeminiResponse generate(GeminiRequest request);

    /**
     * @param purpose   "facts", "script" or "check"; used for logging and test stubs
     * @param json      ask for application/json output. Not combined with search (see FactSheetService).
     * @param useSearch enable Google Search grounding
     */
    record GeminiRequest(String purpose, String model, String system, String user, boolean json, boolean useSearch) {
    }

    record GeminiResponse(String text, List<GroundingSource> groundingSources) {
    }

    record GroundingSource(String title, String uri) {
    }
}
