# Stage 1.3 T02 Legacy Contract

## Scope

This document freezes the frontend-facing compatibility contract inferred from the legacy `bolt.diy` implementation for `/api/llmcall` and `/api/enhancer`.

Constraints already frozen for Stage 1.3:
- `/api/enhancer` must be treated as a raw text stream, not standard SSE events.
- `/api/llmcall` non-stream mode must keep a top-level `text` field.
- `/api/llmcall` `streamOutput=true` must return a `text/plain` raw stream.

## `/api/llmcall` request

| Source | Contract | Impact |
| --- | --- | --- |
| `bolt.diy/app/routes/api.llmcall.ts` | Request body is JSON with `system: string`, `message: string`, `model: string`, `provider: ProviderInfo`, optional `streamOutput: boolean`. | Backend request DTO must accept these exact field names; renaming `message` or nesting `provider` differently will break legacy callers. |
| `bolt.diy/app/routes/api.llmcall.ts` | `model` must be a non-empty string; `provider.name` must be a non-empty string. Invalid or missing values fail before model invocation. | Validation should stay at the HTTP boundary so frontend errors remain immediate and deterministic. |
| `bolt.diy/app/utils/selectStarterTemplate.ts` | Legacy frontend sends `/api/llmcall` with `message`, `model`, `provider`, `system`, and omits `streamOutput` for non-stream usage. | Non-stream mode is the baseline contract; default behavior should remain JSON response mode when `streamOutput` is absent. |

## `/api/llmcall` non-stream response

| Source | Contract | Impact |
| --- | --- | --- |
| `bolt.diy/app/routes/api.llmcall.ts` | Success response is `application/json` and serializes the full `generateText(...)` result object. | Stage 1.3 can add extra JSON fields if needed, but must preserve legacy top-level shape compatibility. |
| `bolt.diy/app/utils/selectStarterTemplate.ts` | Frontend reads `const respJson: { text: string } = await response.json();` and parses `respJson.text`. | Top-level `text` is mandatory; removing it or nesting it under another object will break starter-template selection immediately. |
| `bolt.diy/app/routes/api.llmcall.ts` | Non-stream path resolves model metadata first, then invokes the provider model with either `maxTokens` or `maxCompletionTokens` depending on reasoning-model detection. | Backend must preserve request/response compatibility while translating token parameters internally; callers should not need to know provider-specific token field names. |

## `/api/llmcall` stream response

| Source | Contract | Impact |
| --- | --- | --- |
| `bolt.diy/app/routes/api.llmcall.ts` | When `streamOutput` is truthy, success response body is `result.textStream`. | Response body must remain a plain text chunk stream rather than JSON or SSE event frames. |
| `bolt.diy/app/routes/api.llmcall.ts` | Success header is `Content-Type: text/plain; charset=utf-8`. | Stage 1.3 must keep `text/plain` for compatibility with any raw-reader client logic and with the frozen boundary. |
| `bolt.diy/app/routes/api.llmcall.ts` | Stream mode still requires `model` and `provider.name` in the request even though the branch mainly delegates to `streamText(...)`. | Request validation must not diverge between stream and non-stream modes, or mixed clients will observe inconsistent 400 behavior. |

## `/api/llmcall` error response

| Source | Contract | Impact |
| --- | --- | --- |
| `bolt.diy/app/routes/api.llmcall.ts` | Stream mode errors return plain `Response` bodies: `401` with text `Invalid or missing API key`, `400` with token-limit text, otherwise `500` with empty body. | Streaming clients cannot rely on JSON error envelopes; Stage 1.3 should keep plain-text-or-empty semantics for the raw stream branch. |
| `bolt.diy/app/routes/api.llmcall.ts` | Non-stream mode errors return `application/json` with top-level fields `error`, `message`, `statusCode`, `isRetryable`, `provider`. | JSON error envelope should be preserved because frontend or diagnostics may inspect these stable keys. |
| `bolt.diy/app/routes/api.llmcall.ts` | Non-stream API-key failures become `401` JSON with `message = "Invalid or missing API key"` and `isRetryable = false`. | Authentication failures should stay distinguishable from generic provider failures. |
| `bolt.diy/app/routes/api.llmcall.ts` | Non-stream token-limit failures become `400` JSON and include a user-facing remediation message. | Token overflow should stay actionable for the frontend rather than collapsing into opaque 500 errors. |

## `/api/enhancer` request

| Source | Contract | Impact |
| --- | --- | --- |
| `bolt.diy/app/routes/api.enhancer.ts` | Request body is JSON with `message: string`, `model: string`, `provider: ProviderInfo`; legacy hook may also include optional `apiKeys`. | Stage 1.3 request DTO should remain permissive for `apiKeys` even if the backend prefers cookie-based credentials. |
| `bolt.diy/app/routes/api.enhancer.ts` | `model` and `provider.name` are required and validated exactly like `/api/llmcall`. | Keeping the same validation pattern reduces frontend branching and preserves existing failure timing. |
| `bolt.diy/app/lib/hooks/usePromptEnhancer.ts` | Frontend sends `fetch('/api/enhancer', { method: 'POST', body: JSON.stringify(requestBody) })` without custom headers and then consumes `response.body?.getReader()`. | Endpoint must tolerate the legacy `fetch` style and expose a readable streaming body. |

## `/api/enhancer` response

| Source | Contract | Impact |
| --- | --- | --- |
| `bolt.diy/app/routes/api.enhancer.ts` | Success response body is `result.textStream`, produced incrementally from prompt-enhancement output. | Response must remain stream-first; buffering to one-shot JSON would break the live rewrite UX. |
| `bolt.diy/app/lib/hooks/usePromptEnhancer.ts` | Frontend decodes raw chunks with `TextDecoder` and appends them directly to input state; it does not parse SSE fields such as `data:` or event boundaries. | Backend must emit raw text chunks only. Even if headers mention event streams, payload format must not switch to SSE framing. |
| `bolt.diy/app/routes/api.enhancer.ts` | Legacy success headers are `Content-Type: text/event-stream`, `Connection: keep-alive`, `Cache-Control: no-cache`. | Stage 1.3 can normalize transport headers, but payload semantics must stay raw text stream per frozen boundary; header changes need careful compatibility review. |
| `bolt.diy/app/routes/api.enhancer.ts` | Failures are plain `Response` bodies: `401` text `Invalid or missing API key`, otherwise `500` empty body. | Frontend enhancement flow should continue treating enhancer failures as stream interruption rather than JSON API errors. |

## Frontend dependencies

| Source | Contract | Impact |
| --- | --- | --- |
| `bolt.diy/app/utils/selectStarterTemplate.ts` | Starter-template selection depends only on `/api/llmcall` non-stream mode and only consumes the returned top-level `text`. | This is the strongest compatibility constraint for non-stream mode; preserve `text` even if backend internals migrate to LangChain4j. |
| `bolt.diy/app/lib/hooks/usePromptEnhancer.ts` | Prompt enhancer reads the response body as a raw `ReadableStream`, clears the input first, updates UI chunk-by-chunk, and restores original input on stream read failure. | `/api/enhancer` must keep incremental text emission and must not require event parsing helpers. |
| `bolt.diy/app/lib/api/cookies.ts` | Legacy routes resolve `apiKeys` from cookie key `apiKeys` and provider settings from cookie key `providers`, both JSON-decoded. | Stage 1.3 should preserve cookie key compatibility if browser-side credential persistence remains part of the flow. |
| `bolt.diy/app/types/model.ts` | Frontend provider payload includes at least `name` and may carry additional metadata such as `staticModels`, labels, icons, and settings-related helpers. | Backend contract should only require stable fields it actually uses, while tolerating extra provider metadata from the old UI. |

## Token / reasoning compatibility

| Source | Contract | Impact |
| --- | --- | --- |
| `bolt.diy/app/lib/.server/llm/constants.ts` | Reasoning models are detected by `/^(o1|o3|gpt-5)/i`. | Stage 1.3 should preserve equivalent detection or an explicitly mapped superset so old model selections do not silently switch token parameter semantics. |
| `bolt.diy/app/routes/api.llmcall.ts` | Non-stream mode uses `maxCompletionTokens` for reasoning models and `maxTokens` for non-reasoning models; reasoning models force `temperature: 1`. | Provider adapter layer must keep this split to avoid OpenAI-style reasoning model incompatibilities. |
| `bolt.diy/app/lib/.server/llm/stream-text.ts` | Stream mode applies the same reasoning split and filters out unsupported sampling parameters for reasoning models before invoking the provider SDK. | If Stage 1.3 reimplements streaming separately, it must not regress by sending unsupported params such as `topP` or `frequencyPenalty` to reasoning models. |
| `bolt.diy/app/lib/.server/llm/constants.ts` and `bolt.diy/app/lib/modules/llm/types.ts` | Legacy token fallback model is: prefer model `maxCompletionTokens`, else provider default, else capped fallback from `MAX_TOKENS`; model metadata also distinguishes `maxTokenAllowed` vs `maxCompletionTokens`. | New backend should keep the distinction between context-window and completion-token limits so validation and provider requests remain behaviorally consistent. |

## Known legacy quirks worth preserving or reviewing explicitly

| Source | Contract | Impact |
| --- | --- | --- |
| `bolt.diy/app/routes/api.enhancer.ts` vs `bolt.diy/app/lib/hooks/usePromptEnhancer.ts` | Legacy headers advertise `text/event-stream`, but the frontend consumes the payload as raw text bytes without SSE parsing. | Stage 1.3 should follow the frozen boundary and preserve raw text payload semantics; if headers are normalized, verify no proxy/client buffering regressions. |
| `bolt.diy/app/routes/api.llmcall.ts` | Stream branch validates `model` and `provider` from the request, but the actual stream helper invocation passes `system` and `message` only. | Main agent should decide whether Stage 1.3 preserves this quirk exactly or tightens model/provider propagation while keeping the external request/response contract unchanged. |
