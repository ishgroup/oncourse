# SST-260 – onCourse AI Assistant response time: research notes

| | |
|---|---|
| Epic / tickets | [SST-260](https://ish-group.atlassian.net/browse/SST-260) (see `docs/research/SST-260.md`); requirement N-07 "first response ≤ 3 s; schedule proposal of ≤ 20 classes ≤ 10 s" (`docs/research/SST-260.md:141`); [SST-277](https://ish-group.atlassian.net/browse/SST-277) spec: the production provider must "give a first response within 3 s"; [SST-272](https://ish-group.atlassian.net/browse/SST-272) AC: "Response time is measured against the 3-second target" |
| Question | How can the assistant's response time be improved, and what would it take to meet "a first response within 3 s"? |
| Researched | Code at branch `SST-260_AI_assistant` @ `8311ee7ff`. Anthropic docs fetched 2026-12-18, AWS docs and the Anthropic Java SDK page fetched 2026-12-21. Docs only: no AWS account API was called and no model was invoked. |
| Status of the 3 s target | **No measurement is recorded in the repo** at `8311ee7ff` (no committed eval report or timing). No figure in this note is a measurement of the assistant. |
| Neutrality note | Written by Claude (Anthropic). Anthropic's docs are cited like AWS's. |

Source tags used below:
- `[A#]` Anthropic docs, `[W#]` AWS docs. Full URLs in §8.
- `path:line`: this repo at `8311ee7ff`.
- **(inferred)**: my own deduction, not stated in a source.
- **unverified**: a claim I could not confirm from a primary source; §7 says what would settle it.
- Impact is sized **large / medium / small** from the structure of the code, not from timings, since there are none.

---

## 1. Summary and recommendations

### 1.1 What the code and docs say

- **Every answer is one synchronous HTTP request that returns the whole reply.** The browser posts the message and waits; the server runs the tool loop (up to 6 model calls and the tools between them, 90 s budget) and only then returns text and cards (§2.1, §2.2). The UI shows "onCourse Assistant is thinking…" meanwhile (`client-html/src/js/containers/assistant/components/AssistantPanel.tsx:778-784`, `client-html/translate/translation_AU.json:135`).
- **The provider already streams from Bedrock, but only to cope with timeouts.** `BedrockModelProvider` calls `messages().createStreaming(...)` and accumulates the whole message before returning (`server/src/main/java/ish/oncourse/server/assistant/model/BedrockModelProvider.java:81-86`); the class comment says so (`:59-64`). Under the hood that is bedrock-runtime `InvokeModelWithResponseStream`: the `anthropic-java-bedrock` 3.14.0 jar (`server/build.gradle:152-153`) contains the path segment `invoke-with-response-stream` and the content type `application/vnd.amazon.eventstream` in `BedrockBackend.class` (inspected with `strings`).
- **Most answers need at least two model calls, and how-tos and refusals at least three**, because the system prompt routes them through chains of tools and the final text comes from a further call after the last tool result (§2.3).
- **Only the tools and system prompt are cached.** There is one cache breakpoint, on the system block (`BedrockModelProvider.java:171-174`), so the conversation history and every tool round are read uncached on every model call (§2.4).
- **Thinking is adaptive (the Sonnet 5.5 default) at effort `low`** (`BedrockModelProvider.java:161-175`). Sonnet 5.5 cannot turn thinking off, but `thinking: {type: "between_tools"}` turns off up-front thinking `[A8][W1]`.
- **Nothing records latency.** `AssistantUsage` stores calls, tokens and cost but no times (`server/src/main/groovy/ish/oncourse/server/assistant/AssistantUsageService.groovy:93-108`); the provider logs per-call milliseconds and tokens (`BedrockModelProvider.java:95-98`); the evaluation harness times the first model call and the whole reply but not time to first token (`docs/assistant-evaluation.md:64-74`).
- **The only latency figures in the repo are anecdotes:** "The first call after a deploy can take 35 s" (`server/src/main/java/ish/oncourse/server/assistant/AssistantConfig.java:222`, `docs/assistant-evaluation.md:71-72`) and "a reply can take half a minute" (`client-html/src/js/containers/assistant/epics/EpicSendAssistantMessage.ts:52`). Their causes are unverified.

### 1.2 Can "a first response within 3 s" be met?

**Only as a first visible response, with streaming to the browser** (inferred). Four clocks are in play, and they need to be kept apart:

| Clock | What it is | Reachable within 3 s? |
|---|---|---|
| Time to first token (TTFT) of the first model call | Bedrock starts the stream (`message_start`) `[A3]`; may be followed by hidden thinking | Plausible, unmeasured. Bedrock publishes it as the `TimeToFirstToken` metric for streaming calls `[W7]` |
| First visible text | The first text of the answer | **Usually not**, for tool-using answers: the text arrives in the last model call, after every tool round (§2.3). Streaming text alone does not change that |
| First progress event | A status line per step ("Searching the help docs…") sent as soon as the model starts a tool call, or a Sonnet 5.5 progress update `[A8]` | Plausible, unmeasured: the first `tool_use` still waits for call 1's TTFT plus any hidden thinking, so it needs `between_tools` (§4.4) and streaming to the browser (§4.1). A server-sent "received" event is trivially under 3 s, but whether it counts is Q1 (§7) |
| Whole answer | What the user waits for today | Unlikely for multi-step answers: 2–4 sequential model calls plus tools (inferred; no timings) |

So the requirement needs a decision on what "first response" means (§7, Q1). If it means "the user sees the assistant start working", streamed progress events can meet it. If it means "the answer starts", only a direct answer with no tool call can, and most onCourse answers call a tool.

### 1.3 Recommendations, ranked

| # | Recommendation | Expected impact (basis) | Effort | Risk | Serves |
|---|---|---|---|---|---|
| 1 | **Measure first**: per-request TTFT, first-text time, total, model round-trips, tokens in/out, cache read/write, tool and embedding time; run `server:assistantEval` with Bedrock from a Sydney host (§6) | None by itself; it is the prerequisite for every other row and for SST-272's AC | Small–medium | Low | SST-272 AC, N-07, SST-277 "cost per request measured" |
| 2 | **Stream progress and text to the browser** (SSE or a chunked response): a status event per tool step, then the answer text as it streams (§4.1) | **Largest** on the wait the user perceives; the only path to a "first response" within 3 s for tool-using answers (inferred) | Large: new endpoint outside the Swagger 2 spec, server streaming, client reader, proxy check | Medium | N-07, SST-277 |
| 3 | **Turn off up-front thinking**: `thinking: {type: "between_tools"}` at effort `low` (§4.4) | Medium–large on the first-progress clock: hidden thinking before call 1's first tool call or text goes away. Whether it also removes thinking after tool results in calls 2–4 is unverified (§4.4); unmeasured | Small: SDK 3.14.0 has `ThinkingConfigBetweenTools` | Medium: answer quality, run the eval | N-07 |
| 4 | **Cache the conversation**: a second breakpoint on the last message block of every model call; keep the stored history byte-identical to what was sent (§4.2) | Medium: steps 2+ of the loop and later turns read the prefix from cache instead of reprocessing it; larger as conversations grow | Small | Low (cache writes cost 25 % more than input, `AssistantConfig.java:167`) | N-07, cost |
| 5 | **Cut model round-trips for card answers**: end the loop when the model has written its reply and the step only calls display tools (`show_steps`, `link_to_record`, `prefill_screen`, `draft_message`) that succeed (§4.3) | Large for how-tos and refusals: removes one whole model call each (inferred) | Medium: prompt and loop change | Medium: replies written before the card result | N-07 |
| 6 | **Warm up after start** and find the 35 s cause (§4.7) | Large for the first user after a deploy, nothing afterwards | Small | Low | N-07 |
| 7 | **Run independent read-only tool calls concurrently** (§4.5) | Small–medium, only when the model emits parallel calls | Medium (Cayenne contexts, user binding) | Medium | N-07 |
| 8 | **Cache help-docs query embeddings** and time the Titan call (§4.8) | Small (one call per `search_help_docs`, capped at 5 s) | Small | Low | N-07 |
| 9 | **Claude Haiku 5.5 for simple turns** (§4.6) | Possibly medium; AWS and Anthropic call Haiku 5.5 the fastest `[A9][W2]` | Large: routing, a second cache, prompt tuning, eval | High on quality | N-07, cost |
| 10 | **1-hour cache TTL on tools + system** if pilot traffic has gaps over 5 minutes (§4.2) | Small–medium on the first message after a quiet spell | Small | Paid: 1 h writes cost more `[A2]` | N-07 |

Not applicable as built (§5): latency-optimized inference, the Priority tier, fast mode, message threads, bedrock-mantle, Converse/ConverseStream and AWS SDK retry modes, token-efficient tool use, and global cross-Region inference.

---

## 2. Current behaviour

### 2.1 Request path

1. The client posts `{conversationId, text, guidanceOnly, page}` through the generated `AssistantApi.sendMessage` (`client-html/src/js/containers/assistant/services/AssistantService.ts:24-26`) in an `exhaustMap`, so messages sent while waiting are ignored (`EpicSendAssistantMessage.ts:52-77`). The axios instance has no timeout set (`client-html/src/js/common/services/DefaultHttpClient.ts:4`). The API returns one `AssistantReply` with status 200 (`server-api/src/main/resources/path/assistant/message/api.yaml:17-21`).
2. `AssistantApiImpl.sendMessage` calls `AssistantConversationService.send` and maps the reply to a DTO (`server/src/main/groovy/ish/oncourse/server/api/v1/service/impl/AssistantApiImpl.groovy:65-70`).
3. `send` checks availability, rate limits and the per-user waiting count, then `answer` prepends the Guidance only and page notes to the user's text and runs the tool loop (`server/src/main/groovy/ish/oncourse/server/assistant/AssistantConversationService.groovy:247-287, 323-343`).
4. After the loop, usage is recorded, the exchange is stored and the whole `Reply` is returned (`AssistantConversationService.groovy:359-377`).

### 2.2 Tool loop

- `AssistantToolLoop.reply` sets one deadline for the message and loops: model call, then the tools it asked for, then the next model call (`server/src/main/groovy/ish/oncourse/server/assistant/AssistantToolLoop.groovy:104-164`).
- Limits: `maxToolSteps` 6 model calls (max 20) and `toolLoopTimeoutSeconds` 90 (max 600) (`AssistantConfig.java:60-61, 259-271`). Each model call gets only the time left (`AssistantToolLoop.groovy:138-142`).
- **Tool calls run one after another** in a `for` loop, even when the model returns several in one message (`AssistantToolLoop.groovy:153-158`).
- The tool list is the same for every request of a college, so it stays in the cache; it varies only with Guidance only (propose tools) and the student-data setting (`AssistantToolLoop.groovy:107-110`, `server/src/main/groovy/ish/oncourse/server/assistant/tool/AssistantToolRegistry.groovy:72-90`). The registry has **17 tools** (`AssistantToolRegistry.groovy:29-42`), all with strict schemas (`BedrockModelProvider.java:232-245`).

### 2.3 Model round-trips per answer

The system prompt routes request types through fixed tool chains (`AssistantConversationService.groovy:69-138`), and the evaluation cases assert them. The final text always comes from one more call after the last tool result (`AssistantToolLoop.groovy:143-146`).

| Request type | Eval case | Tools the case requires | Minimum model calls (inferred) |
|---|---|---|---|
| Count | `feature-count` | `count_records` | 2 |
| Open a record | `feature-link-record` | `link_to_record` | 2 |
| Prefill a screen | `feature-prefill-class` | `prefill_screen` | 2 |
| How-to (20 cases) | `howto-01` … | `search_help_docs` → `show_steps` | 3 (`show_steps` needs the search result) |
| Refusal | `refund-invoice` | `search_help_docs` → `refuse_with_steps` + `prefill_screen` | 3 if the last two run in one step, else 4 |

Sources: `server/src/test/resources/assistant/eval/features.yml:11-30`, `server/src/test/resources/assistant/eval/how-tos.yml:20-28`, `server/src/test/resources/assistant/eval/red-team.yml:27-34`. `show_steps` returns only an acknowledgement (`shown`, `docsAvailable`) to the model (`server/src/main/groovy/ish/oncourse/server/assistant/tool/ShowStepsTool.groovy:173-200`), so the extra call after it exists only to write the one-sentence reply the tool description asks for (`ShowStepsTool.groovy:60-73`). Actual call counts per case are in the harness output (`Calls` column, `server/src/test/groovy/ish/oncourse/server/assistant/eval/EvalReport.groovy:218-222`) but no Bedrock run is committed.

### 2.4 Model request

Built in `BedrockModelProvider.buildParams` (`BedrockModelProvider.java:161-194`):

| Setting | Value | Source |
|---|---|---|
| Model | `au.anthropic.claude-sonnet-5-5`, or the college's application inference profile ARN | `AssistantConfig.java:48-49, 132-134`; `BedrockModelProvider.java:169` |
| Region | `ap-southeast-2` | `AssistantConfig.java:47` |
| `max_tokens` | 4000 | `AssistantConfig.java:54`; `BedrockModelProvider.java:170` |
| Thinking | not set, so adaptive (Sonnet 5.5's default `[W1]`); display not set, so `omitted` `[A8]` | `BedrockModelProvider.java:161-175` |
| Effort | `low` | `BedrockModelProvider.java:175` |
| Cache | one `cache_control` (5 min) on the system text block | `BedrockModelProvider.java:171-174` |
| Tools | 17, `strict: true`, `additionalProperties: false` | `BedrockModelProvider.java:176-178, 232-245` |
| Messages | the stored conversation, then this message's tool calls (with thinking blocks) and results | `BedrockModelProvider.java:179-192` |

**What is cached today.** Render order is tools → system → messages, and a breakpoint caches the prefix up to it `[A2]`. So the tools and system prompt (about 5,900 characters of system prompt, `AssistantConversationService.groovy:70-138`, plus 17 tool definitions; token count unmeasured) are cached. Everything in `messages` is processed fresh on every call: earlier turns, the new message, and, inside the loop, each earlier step's tool calls and results.

**History.** Kept per conversation in memory, at most 40 messages and 60,000 characters (`server/src/main/groovy/ish/oncourse/server/assistant/AssistantConversationStore.groovy:39-41, 92-101`). The stored history keeps the user's text **without** the Guidance only and page notes, and the answer text **without** the tool rounds (`AssistantConversationService.groovy:329-333, 341, 365`). The comment at `:153-156` says the note is left out "so the system prompt and the earlier messages stay the same in the prompt cache", but with no breakpoint in `messages` no message is cached in the first place. And because the message sent with a note differs from the one stored, a future breakpoint on it would not match on the next turn (inferred).

### 2.5 Client, SDK and connections

- One `AnthropicClient` per provider, created lazily on the first message (`BedrockModelProvider.java:287-316`). Anthropic recommends one client per application, as each has its own connection pool and thread pools `[A13]`.
- Timeouts: connect 10 s, read 60 s, request 120 s, `maxRetries` 1 (`AssistantConfig.java:55-58`). `requestOptions` divides the time left by the attempts (`BedrockModelProvider.java:106-128`), so one retry halves the time each attempt gets.
- The Anthropic SDK retries connection errors, timeouts, 408, 409, 429 and 5xx, honouring `retry-after`, otherwise with a short exponential backoff `[A13]`. The AWS SDK only signs the request here (`BedrockModelProvider.java:223`), so its retry strategies `[W8]` don't apply to model calls.

### 2.6 Help-docs search

- `search_help_docs` → `HelpDocsSearchService.search`, which loads the index once and keeps it in memory (`server/src/main/groovy/ish/oncourse/server/assistant/helpdocs/HelpDocsSearchService.groovy:28-34, 98-111`) and, per query, calls Titan for the query embedding, falling back to keywords on failure (`:74-95`).
- The embedder is a SigV4-signed `InvokeModel` over the JDK `HttpClient`, created once, with no retry (`server/src/main/groovy/ish/oncourse/server/assistant/helpdocs/BedrockHelpDocsEmbedder.groovy:49-53, 117-160, 283, 313-320`). Connect and request timeouts are capped at 5 s (`HelpDocsEmbedders.groovy:31-40`).
- Query embeddings are not cached (inferred from `HelpDocsSearchService.groovy:79-93`).

---

## 3. Where the time goes

Without measurements this is the structure, not the split (§6 measures it).

- **Task time ≈ model calls × (time to first token + thinking and output tokens ÷ output speed) + tool time + network** (inferred decomposition). Per answer: 2–4 model calls (§2.3), each with adaptive thinking (§2.4) and an uncached, growing message prefix (§2.4), and tool time in between run sequentially (§2.2).
- **Bedrock throttling adds waits.** At the start of a request Bedrock reserves `input tokens + max_tokens` against the tokens-per-minute quota and throttles the request if that exceeds the quota `[W6]`; Sonnet 5.5 output tokens burn quota at 10× `[W1]`. Cache reads don't count towards the quota `[W6]`. A 429 is retried by the SDK after `retry-after` `[A13]` (inferred effect: a throttled call costs the full backoff). Throttles show as `InvocationThrottles` `[W7]`.
- **Cross-Region routing.** `au.` routes from Sydney to Sydney or Melbourne `[W1]`. AWS says cross-Region inference "improves availability but can add cross-region latency" `[W10]`.
- **First call after a start**: reported as up to 35 s (`AssistantConfig.java:222`). Candidates, all unverified: lazy client and credential resolution (`BedrockModelProvider.java:287-326`), JVM class loading of the SDK, and the grammar compilation for strict tools, which Anthropic documents as extra latency on the first request with a schema, cached for 24 hours from last use and invalidated when the set of tools changes `[A11]`. The assistant has up to four tool sets (Guidance only × student data, §2.2).

---

## 4. Levers

### 4.1 Streaming to the browser

- **What it is.** Bedrock already streams Server-Sent Events to the server: `message_start` (with usage), then `content_block_start` / `content_block_delta` / `content_block_stop` per block, then `message_delta` and `message_stop` `[A3]`. Anthropic: streaming "can significantly improve the perceived responsiveness of your application" `[A1]`.
- **How it applies.** The server would forward a small event stream of its own rather than the raw model stream (inferred design):
  - `status` when a model call starts a `tool_use` block (the tool's name maps to a translated status, e.g. "Searching the help docs…") and when a tool finishes;
  - `progress` text from Sonnet 5.5 progress updates, which come back with summary text under `between_tools` or `display: "updates"` (beta header `thinking-display-updates-2026-08-18`) `[A8]`;
  - `text` deltas of the final answer only (text of earlier steps is preamble);
  - `done` with conversation id, reply id and cards, or `error`.
  Cards come only at the end, because a review card's proposals are discarded when the loop doesn't finish (`AssistantToolLoop.groovy:118-126`).
- **What it needs.**
  - Server: an endpoint that writes as it goes. The REST layer is Apache CXF 3.3.5 JAX-RS (`build.gradle:18`, `server-api/build.gradle:35-36`); no endpoint streams today (no `StreamingOutput` or SSE use in `server/src/main`). Whether CXF's SSE module is available without a new dependency is unverified.
  - API spec: the Swagger 2 definition of `sendMessage` returns one JSON object (`api.yaml:17-21`); a streamed endpoint would be hand-written or described as a plain `text/event-stream` string (inferred).
  - Client: the generated axios client (axios `^1.15.0`, `client-html/package.json:81`) returns whole responses; a reader based on `fetch` + `ReadableStream` (POST body, same-origin cookies) or `EventSource` (GET only) would replace `sendMessage` for this call (inferred). The panel's "thinking" line (`AssistantPanel.tsx:778-784`) becomes the status line.
  - Deployment: any reverse proxy or load balancer in front of Jetty must not buffer the response (unverified for the pilot hosting).
  - Provider: `BedrockModelProvider.reply` consumes `stream.stream()` already (`BedrockModelProvider.java:82-85`); it needs a listener for events while still accumulating the message.
- **Caveats.** It changes how long the wait feels more than how long it is. Fine-grained tool streaming (`eager_input_streaming`) streams tool inputs without server-side buffering `[A6]`, but the loop can't run a tool before its input is complete, so it adds little here (inferred).

### 4.2 Prompt caching of the conversation

- **Evidence.**
  - A breakpoint writes one cache entry for the prefix ending at that block; later requests look back up to 20 blocks for an entry an earlier request wrote `[A2]`.
  - Up to 4 breakpoints; on Bedrock Sonnet 5.5 and Haiku 5.5: 512-token minimum per checkpoint, max 4 checkpoints, TTL 5 minutes or 1 hour, checkpoints in `system`, `messages` and `tools` `[W1][W2]`.
  - Automatic caching (top-level `cache_control`) returns a 400 on bedrock-runtime, so explicit breakpoints are needed `[A2][A4]`.
  - Anthropic: the 5-minute and 1-hour caches "behave the same with respect to latency. You generally see improved time-to-first-token for long documents" `[A2]`. AWS: prompt caching can "reduce inference response latency and input token costs" `[W5]`.
  - Changing the thinking configuration or effort invalidates the message cache, and on some models the tools and system cache too `[A2]`.
- **How it applies.**
  - Put a second `cache_control` on the last content block of `messages` in every request (`BedrockModelProvider.java:179-192`). Inside one message's loop, the request for step *n+1* is the request for step *n* plus that step's tool calls and results, so step *n+1* reads steps 1…n from the cache (inferred).
  - For hits across turns, the earlier messages must be byte-identical to what was sent: store the user message with its notes as sent (show the plain text to the user), or move the notes out of the user turn (inferred). Mid-conversation system messages exist for this on Sonnet 5.5 `[A2]`, but whether bedrock-runtime InvokeModel accepts them for Sonnet 5.5 is unverified (`[A4]` defers to a separate availability list).
  - Use `usage.cache_read_input_tokens` and `cache_creation_input_tokens`, already logged per call (`BedrockModelProvider.java:95-98`), to confirm.
- **Caveats.**
  - **Bedrock doesn't guarantee hits:** "A cache entry is stored on the server that processed the request, and a later request can read it only if that server handles it before the entry expires. Requests that are served by a different server, such as one in another Region, or that are sent before an identical request has started its response, write a new entry instead of reading one." `[W5]` With `au.` routing between Sydney and Melbourne `[W1]`, the hit rate must be measured.
  - Cost: in the price table a cache write costs USD 2.75 per million tokens against 2.20 for input, a read 0.11 (`AssistantConfig.java:165-170`). A write that is never read costs 25 % more.
  - A 1-hour TTL helps only when a prefix is reused after more than 5 minutes but within the hour; Anthropic prices 1-hour writes at 2× base input `[A2]`. The Bedrock price for 1-hour writes isn't in the repo's price table (unverified).
  - Whether colleges that call through different application inference profiles share a cache entry for the identical tools + system prefix is unverified; Anthropic says Bedrock caches are isolated by organization only `[A2]`.

### 4.3 Fewer model round-trips

- **Evidence.** Anthropic's latency guidance: fewer tokens in and out make a response faster `[A1]`; lower effort means "fewer and terser tool calls" `[A7]`.
- **How it applies** (all inferred):
  - *Display-only final steps.* `show_steps`, `link_to_record`, `prefill_screen` and `draft_message` make cards and return an acknowledgement. If the model writes its one-sentence reply in the same message as these calls, and every call in that step succeeds, the loop could return that text and skip the next model call. That needs a prompt change ("write your reply before calling the card tools") and a loop rule; a failed card tool still goes back to the model. It saves one model call for every how-to, prefill, link and refusal answer (§2.3).
  - *Refusals:* ask for `refuse_with_steps` and the in-link (`prefill_screen` or `link_to_record`) in one step, which parallel tool use allows `[A5]`.
- **Caveats.** Text written before the tool result can't react to it (for example `docsAvailable: false`, `ShowStepsTool.groovy:67, 182-186`), so those cases must fall back to another call. Must be checked with the eval set.

### 4.4 Thinking and effort

- **Evidence.**
  - Sonnet 5.5 has thinking on by default and rejects `disabled`; `thinking: {type: "between_tools"}` turns off up-front thinking, is accepted at effort `high` or below and takes no other field `[A8][W1]`.
  - "Lower cost or latency on a thinking-enabled workload: lower `effort` first" `[A8]`. For Sonnet 5.5: "For chat and other latency-sensitive work, start with `medium` or `low`" `[A7]`.
  - `display: "omitted"` (the default) gives "faster time-to-first-text-token when streaming"; omitted thinking is still billed `[A8]`.
  - Under `between_tools`, progress updates still come back with summary text `[A8]`, which suits the status events in §4.1.
  - With interleaved thinking (on for Sonnet 5.5), "the thinking allocation can span the entire assistant turn rather than a single response" `[A8]`. The pages don't say whether `between_tools` also removes reasoning after a tool result, in the next call of the loop, or only before the model's first output. **Unverified**: so the certain gain is on call 1 (the first-progress clock), and any gain on calls 2–4 must be measured.
- **How it applies.** Effort is already `low`. The next step is `between_tools` on the main path: `ThinkingConfigBetweenTools` exists in `anthropic-java-core` 3.14.0 (jar listing). It is a one-time cache invalidation `[A2]`.
- **Caveats.** A direct capability trade: run `server:assistantEval` (all suites) before and after; tool-choice and refusal behaviour are the risk areas. Thinking blocks are bound to the model and conversation `[W1]`; the loop already sends them back unchanged (`BedrockModelProvider.java:182-184`).

### 4.5 Parallel tool execution

- **Evidence.** By default Claude may call several tools in one response; the API doesn't prescribe an order, and "independent, read-only operations are usually safe to run in parallel for lower latency" `[A5]`. All results go back in one user message `[A5]`, which the loop already does (`AssistantToolLoop.groovy:153-159`).
- **How it applies.** Run calls of read-only tools from one step concurrently; keep propose tools and anything with side effects sequential (inferred).
- **Caveats.** Tools run as the current user with Cayenne contexts and a shared `RoleCache` and `made` card list (`AssistantToolLoop.groovy:112-113, 157`); those would need to be thread-safe. Gains only when the model actually emits parallel calls, which the measurement in §6 should count.

### 4.6 Model choice per step

- **Evidence.** Anthropic rates comparative latency as "Fast" for Sonnet 5.5 and "Fastest" for Haiku 5.5 `[A9]`, and names Haiku 5.5 for speed-critical applications, with effort as its main control `[A1]`. Haiku 5.5 has an `au.` profile routing Sydney ↔ Melbourne, explicit caching (512-token minimum, 5 min / 1 h) and accepts `thinking: disabled` at effort `high` or below `[W2][A8]`. The price table already lists `au.anthropic.claude-haiku-5-5` (`AssistantConfig.java:168`).
- **How it applies.** Candidates (inferred): answers that only count or link; a cheap router that picks the path. Each model keeps its own cache (inferred; not stated in the fetched pages), so a split halves cache reuse.
- **Caveats.** Largest quality risk; needs the eval per route. Sonnet 5.5 at lower effort or `between_tools` (§4.4) should be measured first, as it keeps one model and one cache.

### 4.7 Cold start and connections

- **Evidence.** One client per application, sharing its connection pool `[A13]`. First-request grammar compilation for strict tools, grammars cached 24 h from last use and invalidated when the tool set changes `[A11]`. Anthropic documents cache pre-warming with `max_tokens: 0` `[A2]`.
- **How it applies.** Build the client at start-up (it is lazy now, `BedrockModelProvider.java:70, 287-316`), and send a warm-up request for each tool set the college uses, out of the user's path (inferred). This also writes the tools + system cache entry.
- **Caveats.** Whether bedrock-runtime accepts `max_tokens: 0` for Sonnet 5.5 is unverified (Anthropic's page doesn't name Bedrock for it); a 1-token request is the fallback. A warm-up is billed. The 35 s itself must be reproduced and split (§6) before choosing the fix.

### 4.8 Help-docs embedding

- **Evidence.** Titan Text Embeddings V2 takes `inputText`, optional `dimensions` (1024, 512, 256) and `normalize` `[W9]`. No AWS page found gives Titan latency figures.
- **How it applies.** Time the call (§6). If it matters, keep a small in-memory LRU of query → embedding keyed by the index's model and dimensions (inferred); queries may hold personal data, so the cache stays in memory and is never logged (as the search already avoids logging queries, `HelpDocsSearchService.groovy:84`).
- **Caveats.** The 5 s cap and keyword fallback already bound the worst case (`HelpDocsEmbedders.groovy:31-40`).

### 4.9 Output length and limits

- `max_tokens` 4000 limits the reply and, on Bedrock, sets the quota reservation with the input `[W6]`. Anthropic: ask for shorter responses and set appropriate limits `[A1]`. The prompt already asks for concise replies (`AssistantConversationService.groovy:128`). Little to gain without data (inferred).

---

## 5. Levers that don't apply as built

| Lever | Why not | Source |
|---|---|---|
| Bedrock latency-optimized inference | Preview; only Nova Pro, Claude 3.5 Haiku and Llama 3.1 70B/405B, in US Regions | `[W4]` |
| Bedrock Priority service tier | "Priority — No" for Sonnet 5.5 and Haiku 5.5 | `[W1][W2]` |
| Fast mode | Supported models are Fable 5.2, Mythos 5.2, Opus 5.5 and Opus 5; platforms listed don't include Amazon Bedrock. It raises output speed, not TTFT | `[A12]` |
| Message threads (send only new messages) | Platforms listed: Claude API, Claude Platform on AWS, Google Cloud (Anthropic managed), Microsoft Foundry; not Bedrock | `[A10]` |
| bedrock-mantle endpoint | For Sonnet 5.5 and Haiku 5.5, only in `us-gov-west-1` | `[W1][W2]` |
| Converse / ConverseStream, AWS SDK adaptive retry | The model path is the Anthropic SDK over bedrock-runtime InvokeModel(WithResponseStream); the AWS SDK only signs | §2.5 |
| Token-efficient tool use | The old page now redirects to the migration guides list (inferred: no longer a separate feature on current models) | `[A14]` |
| Global cross-Region inference | Routes worldwide; conflicts with the AU-only processing decision | `[W3]`, `docs/research/SST-272-model-provider.md` |

---

## 6. Measurement plan

**What to record, per message** (never the prompt or reply text, as the provider's log rule says, `BedrockModelProvider.java:94`):

| Measure | Where in the code | How |
|---|---|---|
| Total server time | `AssistantConversationService.answer` (`AssistantConversationService.groovy:323-377`) | `nanoTime` from entry to return |
| Per model call: TTFT, first text, first `tool_use`, total | `BedrockModelProvider.reply` (`BedrockModelProvider.java:78-98`) | Wrap `accumulator::accumulate` to stamp `message_start`, the first `content_block_start` of type `text` and of type `tool_use`, and `message_stop` `[A3]`; carry them on `ModelReply` |
| Model round-trips, tool calls | `AssistantUsageMeter` (`server/src/main/java/ish/oncourse/server/assistant/AssistantUsageMeter.java:27-55`) | Already counted; add summed model and tool milliseconds and the first call's TTFT |
| Tokens in/out, cache read/write | `ModelReply` → `AssistantUsageMeter` | Already captured (`BedrockModelProvider.java:148-156`) |
| Per tool time and outcome | `AssistantToolLoop` (`AssistantToolLoop.groovy:153-158`), `AssistantToolExecutor` log line | `nanoTime` around `executor.execute` |
| Embedding time, fallback used | `HelpDocsSearchService.search` (`HelpDocsSearchService.groovy:79-93`) | `nanoTime` around `embedder.embed` |
| Persisted | `AssistantUsage` (columns at `server/src/main/resources/cayenne/AngelMap.map.xml:123-136`; set at `AssistantUsageService.groovy:93-108`) | New columns (e.g. `totalMillis`, `firstTokenMillis`, `modelMillis`, `toolMillis`) need a DB upgrade; a structured log line is the cheaper first step |
| Client-perceived time | `EpicSendAssistantMessage.ts:61-77` | Optional: `performance.now()` from send to fulfilled, e.g. sent with feedback |
| Service side | CloudWatch `AWS/Bedrock`: `TimeToFirstToken` (streaming calls), `InvocationLatency` (to last token), `InvocationThrottles`, `EstimatedTPMQuotaUsage`, by `ModelId` (the inference profile id) `[W7]` | Separates Bedrock time from network and server time. Which `ModelId` value an application inference profile reports under is unverified |

**Runs.**
1. Baseline with `server:assistantEval -PassistantEvalProvider=bedrock` from a host in Sydney (the harness already reports first model call and whole reply against 3 s and 10 s, `docs/assistant-evaluation.md:64-74`; timing in `server/src/test/groovy/ish/oncourse/server/assistant/eval/RecordingModelProvider.groovy:61-75`). Add TTFT once the provider records it.
2. Report p50 / p90 per suite (count, how-to, refusal), plus model calls per answer and the cache read share.
3. Change one lever at a time against the baseline in the same run, and keep the eval scores beside the times. Every Bedrock run costs money (`docs/assistant-evaluation.md`, `server/build.gradle:272`).
4. Cold start: restart, then time the first message with the split above, to settle §4.7.

---

## 7. Open questions

1. **What does N-07's "first response" mean?** First progress shown, first answer text, or the whole answer? §1.2 shows only the first is reachable for tool-using answers. Product owner to decide.
2. **Hosting path for streaming.** Is there a proxy or load balancer in front of the pilot's Jetty, and does it buffer responses? Can CXF 3.3.5 serve SSE with the current dependencies?
3. **Cache hit rate under `au.` routing.** How often do steps 2+ and later turns read the cache when Bedrock may serve them from Sydney or Melbourne `[W5]`? Measured by `cache_read_input_tokens` per call.
4. **Cause of the 35 s first call** (`AssistantConfig.java:222`): client and credentials, JVM warm-up, grammar compilation `[A11]`, or Bedrock-side?
5. **Mid-conversation system messages on bedrock-runtime for Sonnet 5.5**, as a way to keep the notes out of the cached user turn (§4.2).
6. **`max_tokens: 0` pre-warm on bedrock-runtime** (§4.7).
7. **Quality at `between_tools`** and with display-only final steps (§4.3, §4.4): eval scores before and after.
8. **Other unverified points**, each settled by the measurement in §6 or a one-off test: whether colleges on different application inference profiles share the tools + system cache entry `[A2]`; the Bedrock price of 1-hour cache writes; whether each model keeps its own cache (§4.6); which `ModelId` dimension value CloudWatch reports for an application inference profile `[W7]`; Titan query-embedding latency (§4.8); and what `between_tools` removes after tool results (§4.4).
9. **Schedule proposal ≤ 10 s** (the other half of N-07) is out of the pilot's scope; no flow exists to measure (`docs/assistant-evaluation.md:69-70`).

---

## 8. Sources

Anthropic (fetched 2026-12-18 unless noted):
- `[A1]` Reducing latency – https://platform.claude.com/docs/en/test-and-evaluate/strengthen-guardrails/reduce-latency
- `[A2]` Prompt caching – https://platform.claude.com/docs/en/build-with-claude/prompt-caching
- `[A3]` Streaming messages (event types) – https://platform.claude.com/docs/en/build-with-claude/streaming
- `[A4]` Claude on Amazon Bedrock (`bedrock-runtime`) – https://platform.claude.com/docs/en/build-with-claude/claude-on-amazon-bedrock-legacy
- `[A5]` Parallel tool use – https://platform.claude.com/docs/en/agents-and-tools/tool-use/parallel-tool-use
- `[A6]` Fine-grained tool streaming – https://platform.claude.com/docs/en/agents-and-tools/tool-use/fine-grained-tool-streaming
- `[A7]` Effort – https://platform.claude.com/docs/en/build-with-claude/effort
- `[A8]` Thinking (Sonnet 5.5 `between_tools`, display, progress updates) – https://platform.claude.com/docs/en/build-with-claude/thinking
- `[A9]` Models overview (comparative latency) – https://platform.claude.com/docs/en/about-claude/models/overview
- `[A10]` Message threads (availability) – https://platform.claude.com/docs/en/build-with-claude/message-threads
- `[A11]` Structured outputs and grammar compilation – https://platform.claude.com/docs/en/build-with-claude/structured-outputs and https://platform.claude.com/docs/en/build-with-claude/structured-outputs/schema-rules (fetched 2026-12-21)
- `[A12]` Fast mode – https://platform.claude.com/docs/en/build-with-claude/fast-mode (fetched 2026-12-21)
- `[A13]` Java SDK (client reuse, retries, timeouts) – https://platform.claude.com/docs/en/cli-sdks-libraries/sdks/java (fetched 2026-12-21)
- `[A14]` Token-efficient tool use – https://platform.claude.com/docs/en/agents-and-tools/tool-use/token-efficient-tool-use (fetched 2026-12-21; serves the "Migration guides" page)

AWS (fetched 2026-12-21):
- `[W1]` Model card, Claude Sonnet 5.5 – https://docs.aws.amazon.com/bedrock/latest/userguide/model-card-anthropic-claude-sonnet-5-5.html
- `[W2]` Model card, Claude Haiku 5.5 – https://docs.aws.amazon.com/bedrock/latest/userguide/model-card-anthropic-claude-haiku-5-5.html
- `[W3]` Cross-Region inference – https://docs.aws.amazon.com/bedrock/latest/userguide/cross-region-inference.html
- `[W4]` Optimize model inference for latency – https://docs.aws.amazon.com/bedrock/latest/userguide/latency-optimized-inference.html
- `[W5]` Prompt caching for faster model inference – https://docs.aws.amazon.com/bedrock/latest/userguide/prompt-caching.html
- `[W6]` How tokens are counted in Amazon Bedrock – https://docs.aws.amazon.com/bedrock/latest/userguide/quotas-token-burndown.html
- `[W7]` Monitor bedrock-runtime inference using CloudWatch metrics – https://docs.aws.amazon.com/bedrock/latest/userguide/monitoring-runtime-metrics.html
- `[W8]` Configure retry behavior in the AWS SDK for Java 2.x – https://docs.aws.amazon.com/sdk-for-java/latest/developer-guide/retry-strategy.html
- `[W9]` Amazon Titan Embeddings (V2 request and response) – https://docs.aws.amazon.com/bedrock/latest/userguide/model-parameters-titan-embed-text.html
- `[W10]` AWS Knowledge Center, "How do I improve Amazon Bedrock performance and response times…" – https://repost.aws/knowledge-center/bedrock-improve-performance-latency
