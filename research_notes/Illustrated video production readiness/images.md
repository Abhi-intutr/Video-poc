# Image generation for illustrated training videos

All sources read 2026-12-26. Google's docs now redirect from ai.google.dev to aistudio.google.com/docs. Nothing was tested live.

## Google: status, successor, price, 16:9, references

### Takeaway
`gemini-2.5-flash-image` still works but shuts down **15 March 2027**. Google's named successor is cheap but weak at reference images; `gemini-nano-banana-3` costs the same at 1K and suits recurring characters better.

### Cited Findings
- Named replacement: `gemini-3.1-flash-lite-image`. Imagen 4 shut down 17 Aug 2026. [Deprecations](https://aistudio.google.com/docs/deprecations)
- Flash Lite "isn't optimized" for multiple references or multi-turn editing. [Image guide](https://aistudio.google.com/docs/image-generation). It is 1K only and supports 16:9. [Model page](https://aistudio.google.com/docs/models/gemini-3.1-flash-lite-image)

| Model id | 1K / 2K per image | 16:9 at 1K | References |
|-|-|-|-|
| `gemini-nano-banana-3` (8 Dec 2026) | $0.0336 / $0.0504 | 1344x756 | 14 total; 4 characters, 10 objects |
| `gemini-nano-banana-2.1` | $0.0336 / $0.0504 | 1376x768 | same |
| `gemini-3.1-flash-lite-image` | $0.0336 / n/a | exact pixels not found | limit not found |
| `gemini-3.1-flash-image` | $0.067 / $0.101 | 1376x768 | as nano-banana-3 |
| `gemini-3-pro-image` | $0.134 / $0.134 | 1376x768 | 14 total; 5 high fidelity |
| `gemini-2.5-flash-image` | $0.039 / n/a | 1344x768 | best with up to 3 |

- Sources: [Pricing](https://aistudio.google.com/docs/pricing), [Image guide](https://aistudio.google.com/docs/image-generation). Batch is half price for nano-banana-3, 2.1, Flash Lite and 2.5. The current models have no free tier.

### Inferences
- 12 images on nano-banana-3: about $0.40 (1K) or $0.60 (2K), before input, thinking and retries.
- Only nano-banana-3 is exactly 16:9; 1376x768 and 1344x768 need a small crop or scale.

### Gaps
- The $0.039 row was read from a split page without its heading; it matches 1,290 tokens at $30/1M.

## OpenAI: models, price, sizes, references

### Takeaway
Use `gpt-image-2.6-flare` or `gpt-image-2.6-sunburst`. True 16:9 is available through custom sizes such as `1536x864`.

### Cited Findings
- Also current: `gpt-image-2.5-sunburst`/`-flare`. Sunburst targets precision, Flare speed. [Image guide](https://developers.openai.com/api/docs/guides/image-generation)
- Retired: `dall-e-2`/`dall-e-3` (12 May 2026), `gpt-image-1` (23 Oct 2026), `gpt-image-1-mini`, `gpt-image-1.5`, `chatgpt-image-latest` (1 Dec 2026). `gpt-image-2` ends 10 Feb 2027. [Deprecations](https://developers.openai.com/api/docs/deprecations)
- Medium, 1536x1024, output only: **$0.03396** (2.6), $0.01029 (2.5), $0.04116 (2). [Image guide](https://developers.openai.com/api/docs/guides/image-generation)
- Image input is $8/1M tokens; batch is half price. [Pricing](https://developers.openai.com/api/docs/pricing)
- Custom sizes: edges multiples of 16, max 3840; ratio 1:3 to 3:1; 655,360 to 8,294,400 pixels. Edits accept up to 16 images. [Edit reference](https://developers.openai.com/api/reference/resources/images/methods/edit)
- Recurring characters may still vary; organization verification is required. [Image guide](https://developers.openai.com/api/docs/guides/image-generation)

### Inferences
- 12 images, 2.6 medium: about $0.41 plus reference input.

### Gaps
- No published price for 1536x864.

## Spring AI

### Takeaway
Spring AI has a native Gemini `ImageModel` from **2.0.1** (not 2.0.0), and it accepts reference images. Its OpenAI model is text-to-image only.

### Cited Findings
- Starter: `spring-ai-starter-model-google-genai-image`. Options include `aspectRatio` (16:9), `imageSize` (1K/2K documented). [2.0.4 docs source](https://github.com/spring-projects/spring-ai/blob/v2.0.4/spring-ai-docs/src/main/antora/modules/ROOT/pages/api/image/google-genai-image.adoc)
- It converts `ImageMessage` media into request parts; refusal text appears in response metadata. [Source, v2.0.4](https://github.com/spring-projects/spring-ai/blob/v2.0.4/models/spring-ai-google-genai-image/src/main/java/org/springframework/ai/google/genai/image/GoogleGenAiImageModel.java)
- **Default model is still `gemini-2.5-flash-image`**, including in 2.1.1. [Options source](https://github.com/spring-projects/spring-ai/blob/v2.1.1/models/spring-ai-google-genai-image/src/main/java/org/springframework/ai/google/genai/image/GoogleGenAiImageOptions.java)
- OpenAI default is `gpt-image-2.6-flare`; `size`, or width plus height, passes through as free text. [Options source](https://github.com/spring-projects/spring-ai/blob/v2.0.4/models/spring-ai-openai/src/main/java/org/springframework/ai/openai/OpenAiImageOptions.java). It calls only `images().generate`. [Model source](https://github.com/spring-projects/spring-ai/blob/v2.0.4/models/spring-ai-openai/src/main/java/org/springframework/ai/openai/OpenAiImageModel.java)
- 2.0.x supports Spring Boot 4.0.x and 4.1.x. [Getting started source](https://github.com/spring-projects/spring-ai/blob/v2.0.4/spring-ai-docs/src/main/antora/modules/ROOT/pages/getting-started.adoc).

### Inferences
- The backend `pom.xml` uses Spring Boot 3.5.7 without Spring AI, so 2.0.x means a Boot 4 upgrade; a vendor SDK or plain HTTP avoids it.
- OpenAI reference images need its SDK or HTTP.

### Gaps
- Untested: nano-banana-3 through Spring AI, which calls `generateContent`; Google's examples use the Interactions API.

## Rights, watermarks, safety filters

### Takeaway
Both allow commercial use and watermark images. Neither explicitly bans harassment-awareness training, but refusals are possible.

### Cited Findings
- Google claims no ownership; apps must not be directed at under-18s. [Gemini terms](https://aistudio.google.com/docs/terms)
- OpenAI assigns output rights to the customer. [Services agreement](https://openai.com/policies/services-agreement/)
- Google: SynthID on every image. [Image guide](https://aistudio.google.com/docs/image-generation). OpenAI: C2PA and SynthID; metadata can be stripped. [OpenAI help](https://help.openai.com/en/articles/8912793) (search extract)
- Google bans harassment and sexually explicit content, with possible educational exceptions; policy changes 5 Jan 2027. [Use policy](https://policies.google.com/terms/generative-ai/use-policy)
- Gemini's adjustable filters default to Off for 2.5 and later; core protections stay on. [Safety settings](https://aistudio.google.com/docs/safety-settings)
- OpenAI bans harassment and sexual violence uses; no educational exception found. [Usage policies](https://openai.com/policies/usage-policies/). `moderation` accepts `auto` or `low`; blocks return `moderation_blocked`. [Image guide](https://developers.openai.com/api/docs/guides/image-generation)

### Inferences
- Prompt for neutral scenes (discomfort, reporting, committee meeting), not the act. Keep a fallback image.

### Gaps
- No refusal-rate data found. Google C2PA not confirmed.

## India: AI labelling

### Takeaway
A labelling duty has been in force since 20 February 2026, but it binds **intermediaries** and covers realistic content. Flat 2D training illustrations appear to fall outside it.

### Cited Findings
- G.S.R. 120(E), 10 Feb 2026. Rule 2(1)(wa) covers content that appears real and is likely to be "indistinguishable from a natural person or real-world event". It excludes good-faith "educational or training materials" that create no false document or record. [MeitY consolidated rules](https://www.meity.gov.in/static/uploads/2026/02/550681ab908f8afb135b0ad42816a1c9.pdf)
- Rule 3(3) label: prominent and easily noticeable on visuals; a prefixed disclosure for audio; permanent metadata with a unique identifier where feasible; not removable. [same](https://www.meity.gov.in/static/uploads/2026/02/550681ab908f8afb135b0ad42816a1c9.pdf)
- Effective 20 Feb 2026. The 10% size threshold was dropped. Publishing one's own AI content does not itself trigger Rule 3(3). An April 2026 continuous-label draft was not notified as of the article (24 Nov 2026). [Chambers](https://chambers.com/articles/who-must-label-ai-content-in-india-it-rules-2026)

### Inferences
- A platform publishing its own videos is probably not covered. One letting customers generate or upload media could be an intermediary. Realistic voices carry more risk than drawings.
- A short AI-generated notice is a precaution, not a confirmed duty.

### Gaps
- Confirm with Indian counsel; the Gazette was not searched for later notifications.
