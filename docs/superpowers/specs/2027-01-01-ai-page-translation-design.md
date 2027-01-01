# AI page translation (Gemini OCR + DeepL)

## Intent

Read any chapter in Arabic the way madoxmanga.com does: the page image is scanned
for text, the text is translated to Arabic, and the Arabic is painted inside the
speech bubbles over the page in the reader.

## Goals

- Any page language works: Gemini Vision reads the lettering, so English, Arabic,
  Japanese, Korean and Chinese pages are all handled by the same path.
- Translation is DeepL (Arabic target, MSA).
- On-demand per page, cached, so each page is translated and paid for once.
- Errors are clean (`NotFoundException` / `UpstreamFailedException`), never 500s.

## Non-goals

- Dialects: DeepL does not support them; target is MSA only.
- Pre-translating whole chapters / novels, translating titles, synopses or covers.
- Editing the original image (we overlay DOM boxes, the bytes stay untouched).

## Approaches considered

- **A. Gemini Vision reads, DeepL translates, cache in DB — chosen.** Gemini handles
  non-Latin scripts in one pass and returns box coordinates; DeepL gets clean text.
- B. Tesseract OCR + DeepL: free/offline but Tesseract is poor on styled comic
  lettering and on CJK/Arabic alignment, and gives no layout. Rejected.
- C. Gemini-only (no DeepL): simplest but ignores the DeepL key and DeepL is the
  better translator for the wording.

## Design

### Flow

1. Reader (`Read.tsx`) gets a "ترجمة" toggle. When it is on, each page shown calls
   `GET /api/v1/sources/{sourceId}/chapters/{chapterId}/pages/{index}/translation`.
2. Backend (`TranslationService`) serves the cached boxes if a row exists for
   `(sourceId, chapterId, index)`; otherwise:
   - fetch the page bytes via `registry.get(sourceId).pageBytes(chapterId, index)`,
   - send them to Gemini Vision with a prompt asking for every text bubble as
     `{text, box:{x,y,w,h}}` with boxes normalized to 0–1000,
   - join the extracted strings and send them to DeepL in one request
     (`target_lang=AR`, form field `text` repeated),
   - store `{boxes, sourceLang}` as JSON and return `{boxes, cached}`.
3. Reader paints one absolutely-positioned opaque box per entry over the image,
   coordinates scaled from 0–1000 to the rendered image size; a toggle-off hides
   them and shows the original page.

### Response shape

```json
{ "boxes": [ { "x": 120, "y": 80, "w": 300, "h": 120, "text": "أهلاً" } ],
  "sourceLang": "en", "skipped": false, "cached": false }
```

x/y/w/h are 0–1000 relative to the page image, so the frontend never needs the
pixel size.

### Already-Arabic pages

Gemini reports the page's source language. When it is Arabic (`ar`), skip the
DeepL call and return `boxes: []`, `skipped: true`, `sourceLang: "ar"`. The
reader shows a small "already Arabic" state instead of overlaying boxes. The
main remote source (`MangaDexAdapter`) is Arabic-only, so this is the common
case and must not spend a DeepL call.

### Cost and rate limits

Only the page currently displayed requests a translation — no prefetch, and no
new rate limiter. A 429 from Gemini or DeepL becomes `RateLimitedException`
(429), not an upstream failure. A missing key stays `UpstreamFailedException`
(502; `GlobalExceptionHandler` maps it to 502, not 503).

### Scope of the toggle

It also works for the local library source (`LocalSource`); the page-bytes route
is shared, so nothing source-specific is added.

### Config (env, same style as the rest of application.properties)

- `DEEPL_API_KEY` — DeepL auth key (`DeepL-Auth-Key` header). Host is
  `api-free.deepl.com` when the key ends in `:fx`, else `api.deepl.com`.
- `GEMINI_API_KEY` — Google AI Studio key.
- `GEMINI_MODEL` — optional, default `gemini-2.5-flash`.
- Missing either key → `UpstreamFailedException` with a clear message (maps to 502).

### Storage

New Flyway migration `V3__page_translations.sql`: table `page_translations`
(`id`, `source_id`, `chapter_id`, `page_index`, `boxes` jsonb/text, `created_at`,
unique `(source_id, chapter_id, page_index)`). JPA entity + repository, mirroring
`ProgressEntity`.

### HTTP clients

`TranslationHttp` (small interface, stubbed in tests like `IndexHttp` today) with
one `post(url, headers, contentType, body)` method, implemented with the JDK
`HttpClient` (10s connect, 30s read for the vision call).

### Parsing Gemini's reply

The reply is JSON text inside `candidates[0].content.parts[].text`. Prompt asks
for a strict `{"boxes":[...]}` object; the parser strips ``` fences if Gemini adds
them and skips entries with a missing/empty text or box.

### Tests (no live calls)

- Gemini reply → boxes, including fenced JSON and malformed entries skipped.
- DeepL request body includes every text in order and the parsed reply maps back
  onto the boxes.
- Missing key and upstream 4xx/5xx → `UpstreamFailedException`.
- Cache hit returns stored boxes without calling either client.
- `MangaDexAdapterTest` stays green.

### Calls settled during the build

- DeepL batches all boxes in one request (many `text` params, chunked past
  DeepL's 50); if DeepL fails after Gemini succeeded, return the OCR text as the
  boxes rather than failing the page.
- Gemini uses structured output (response schema) rather than prompt-only JSON,
  and the parser still tolerates fenced JSON and malformed entries.
- `boxes` is stored as `jsonb`.
- The migration is V3 with a unique `(source_id, chapter_id, page_index)` constraint.

## As built (2027-01-01)

The build takes the fast path the user picked: **one-shot Gemini Vision** — the
same call returns the box coordinates and the Arabic text, so there is no DeepL
step or `DEEPL_API_KEY`. Everything else follows the design above.

- Endpoint: `GET /api/v1/sources/{sourceId}/chapters/{chapterId}/pages/{index}/translation`
  (`TranslationController`, string `chapterId`).
- `GeminiTranslator`: `GEMINI_API_KEY` (comma-separated keys rotate on 429/5xx),
  `GEMINI_MODEL` default `gemini-2.5-flash`, structured output schema, fenced-JSON
  tolerant parser, 429 → `RateLimitedException`, missing key → `UpstreamFailedException`.
- `TranslationService` caches per `(sourceId, chapterId, pageIndex)` in
  `page_translations` (V3, `boxes` jsonb).
- Reader: "ترجمة" toggle on the paged view; only the visible page asks for a
  translation and the boxes paint as opaque Arabic labels (0–1000 → % of the image).
