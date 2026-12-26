# Voice: ElevenLabs TTS, with a Google fallback

All sources seen 2026-12-26. "Unconfirmed" means no official statement was found. No API calls were made.

## Timestamps, models, limits

### Takeaway
`/with-timestamps` returns character timings, not words or sentences. No official page lists which models it supports; `eleven_v4` support rests on one third-party live test, so test it first.

### Cited Findings
- Returns `audio_base64`, `alignment` and `normalized_alignment` (both nullable), each with `characters`, `character_start_times_seconds` and `character_end_times_seconds`. Default model is `eleven_multilingual_v2` — [API reference](https://elevenlabs.io/docs/api-reference/text-to-speech/convert-with-timestamps)
- `eleven_v4` works on Create speech and Stream speech; no SSML, Style or Speed — [Help](https://elevenlabs.io/docs/help-center/product/core-capabilities/text-to-speech/what-is-eleven-v4). The models page names only Text to Dialogue for v4 — [Models](https://elevenlabs.io/docs/overview/models)
- A developer reports v4 returned character alignment live, and that v3 rejects `previous_text`/`next_text` with a 400 — [GitHub issue, 2026-12-06](https://github.com/FrankBlabu/deck2video/issues/34)
- Characters per request: v4 100,000; v3 5,000; Multilingual v2 10,000; Flash v2.5 40,000 — [Models](https://elevenlabs.io/docs/overview/models)

### Inferences
- Derive sentence timing by mapping character offsets. Handle null alignment.

### Gaps
- Official per-model support for `/with-timestamps` (v4, v3, Flash).

## Price, concurrency, 429

### Takeaway
A 900-character narration costs about $0.072 on v4, v3 or Multilingual v2, and $0.036 on Flash or v4 Turbo.

### Cited Findings
- Per 1,000 characters: $0.08 (v4, v3, Multilingual v2) or $0.04 (v4 Turbo, Flash), the same on every plan — [API pricing](https://elevenlabs.io/pricing/api)

| Plan | $/month | $0.08-model characters included | Concurrency, Multilingual v2 / Flash |
|---|---|---|---|
| Free | 0 | 10,000 | 2 / 4 |
| Starter | 6 | 75,000 | 3 / 6 |
| Creator | 22 | 275,000 | 5 / 10 |
| Pro | 99 | 1,238,000 | 10 / 20 |
| Scale | 299 | 3,738,000 | 15 / 30 |
| Business | 990 | 12,375,000 | 15 / 30 |
| Enterprise | custom | custom | elevated |

Sources: [pricing](https://elevenlabs.io/pricing/api), [concurrency](https://elevenlabs.io/docs/overview/models#concurrency-and-priority)
- 429 codes: `rate_limit_exceeded` (back off exponentially) and `concurrent_limit_exceeded` (wait for running requests) — [Errors](https://elevenlabs.io/docs/eleven-api/resources/errors)
- Over-limit requests are queued; headers `current-concurrent-requests` and `maximum-concurrent-requests` report usage — [Models](https://elevenlabs.io/docs/overview/models#concurrency-and-priority)

### Inferences
- Pro's allowance covers about 1,375 narrations a month before retakes. Queue jobs centrally, since tenants share one limit.

### Gaps
- v4/v3 concurrency and numeric requests-per-minute limits are not published. Taxes not checked.

## Commercial rights, voices, disclosure

### Takeaway
Paid plans allow commercial use, but offering the service inside a product brings in the OEM Terms. Get written confirmation.

### Cited Findings
- Free is non-commercial; paid plans may be used commercially. OEM Terms cover "incorporating the ElevenLabs Services in your own solution" — [Terms, 2026-10-09](https://elevenlabs.io/terms-of-use)
- OEM Terms apply "as expressly permitted" in the underlying agreement, define business customers as Scale, Business, Enterprise or equivalent, and require end-user agreements with flow-down terms — [OEM Terms](https://elevenlabs.io/oem-terms)
- Library voices: with no notice period, access ends immediately on withdrawal. Otherwise 30 days to 2 years. "Infinity" voices have an infinite period. Check `disable_at_unix`; removal webhooks exist — [Notice period](https://elevenlabs.io/docs/help-center/product/voices/voice-library/what-is-a-notice-period)
- India's February 2026 IT Rules put labelling (a spoken prefix for audio) mainly on intermediaries, and exclude good-faith training material — [Law-firm article, secondary](https://chambers.com/articles/who-must-label-ai-content-in-india-it-rules-2026)

### Inferences
- Use an Infinity voice, configure a backup, and store finished audio.

### Gaps
- No general AI-disclosure duty found in the Terms or [use policy](https://elevenlabs.io/use-policy); not a legal review.
- Whether server-side generation of finished videos counts as OEM use. Gazette text not read.

## Data handling

### Takeaway
India residency exists, but only on Enterprise, and it does not guarantee India-only processing.

### Cited Findings
- History is kept by default for all products. Deleted data stays in backups up to 30 days; logs may retain related data — [Zero retention](https://elevenlabs.io/docs/eleven-api/resources/zero-retention-mode)
- Zero retention: `enable_logging=false`, select Enterprise customers, TTS eligible; same source. It disables request stitching — [API reference](https://elevenlabs.io/docs/api-reference/text-to-speech/convert-with-timestamps)
- India host: `api.in.residency.elevenlabs.io`, Enterprise only, with a separate workspace and key. Default storage is US — [Residency](https://elevenlabs.io/docs/overview/administration/data-residency)
- The DPA extends to self-serve customers. Subprocessors, support and moderation may process data outside the chosen region — [DPA, 2026-12-08](https://elevenlabs.io/dpa)
- Content may be used for training unless you opt out under "Data use" — [Terms](https://elevenlabs.io/terms-of-use)

### Gaps
- Enterprise price and minimum; v4 availability on the India host.

## Hindi

### Takeaway
All candidate models support Hindi.

### Cited Findings
- Hindi is listed for v4, v3 and Multilingual v2; Flash v2.5 covers all v2 languages — [Models](https://elevenlabs.io/docs/overview/models)
- `language_code` is unsupported on Multilingual v2 — [API reference](https://elevenlabs.io/docs/api-reference/text-to-speech/convert-with-timestamps)

### Gaps
- Quality, Hinglish and Devanagari alignment need listening tests.

## Fallback: Google Chirp 3 HD

### Takeaway
Cheaper, but no documented timings and no Mumbai endpoint.

### Cited Findings
- $30 per 1M characters after 1M free monthly. Gemini 2.5 Flash TTS: $0.50 per 1M input and $10 per 1M audio tokens, at 25 tokens/second — [Pricing](https://cloud.google.com/text-to-speech/pricing)
- Supports `hi-IN` and `en-IN`. `<mark>` is absent from its supported SSML list — [Chirp 3 HD](https://docs.cloud.google.com/text-to-speech/docs/chirp3-hd)
- Mumbai (`asia-south1`) is not marked as supported for Chirp 3 HD or Gemini 2.5 TTS. Singapore and Tokyo support Chirp 3 HD — [Endpoints](https://docs.cloud.google.com/text-to-speech/docs/endpoints)
- 5,000 bytes per request; Chirp 3 200 requests/minute — [Quotas](https://docs.cloud.google.com/text-to-speech/quotas)

### Inferences
- 900 characters cost about $0.027 (Chirp) or $0.015 (60 seconds, Gemini 2.5 Flash).
- For timing, synthesise each sentence separately and measure clip length.

### Gaps
- Gemini TTS [docs](https://docs.cloud.google.com/text-to-speech/docs/gemini-tts) mention no timestamps; absence unconfirmed.
