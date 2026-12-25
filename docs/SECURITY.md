# Security baseline

- API keys are encrypted using AES/GCM with a key stored in Android Keystore.
- Never put API keys, access tokens, or signing credentials in source control.
- Avoid logging authorization headers, raw secrets, or sensitive prompt content.
- Provider request traces use a locally generated correlation ID plus operation, API format, phase, status, duration, and exception class only. Do not send trace IDs as provider headers or log request URLs, headers, bodies, or prompts.
- Diagnostic redaction covers common plain-text and quoted JSON credential assignments, authorization/cookie headers, and standalone common AWS key IDs, Google API keys, Slack tokens, JWTs, and PEM/PGP private-key blocks. Multi-line private-key blocks are redacted before assignment matching and across the complete legacy stored payload; redaction remains best-effort, so users must inspect reports before sharing.
- Treat model output, tool names, paths, and arguments as untrusted input.
- Validate tool arguments against explicit schemas.
- Validate paths before showing approval prompts and restrict file operations to the chosen workspace root; reject traversal and symlink escapes. Agent read/write/search policies must check the canonical target as well as the user-supplied path so in-root symlink aliases cannot bypass sensitive-file exclusions.
- Enforce the workspace file-read cap while streaming rather than relying only on a pre-read file-size check; this bounds bytes read if a file grows during access. Text search uses the same bounded reader.
- Ask for approval before destructive writes, shell commands, network access, or publishing changes.
- Recheck cancellation before each model round, after provider responses, before each tool, and immediately before approved side effects; cancelling prevents later calls in a batch, but cannot interrupt a synchronous local operation already in progress.
- App-private workspace saves write UTF-8 content to a same-directory temporary file, sync it, and replace the target with an atomic move. If the filesystem cannot provide an atomic move, the save fails closed instead of falling back to a direct truncating write. This protects individual files, not a multi-file operation.
- SAF export must finish writing a temporary destination document before moving an existing user file to a backup name. If promotion fails, attempt to restore the previous document; if restoration cannot be confirmed, retain the backup. Never delete an existing destination before the staged copy completes, and do not fall back to direct truncating overwrite when provider rename is unsupported.
- Provide cancellation, timeouts, output-size limits, and a bounded number of agent steps. Non-streaming agent-provider and remote MCP HTTP response bodies are capped at 2 MiB before JSON/SSE parsing.
- Remote MCP tool input schemas must declare an object root and pass bounded structural checks for properties, required fields, schema composition, and collection sizes; malformed or oversized schemas are skipped rather than silently replaced with an empty schema.
- Remote MCP requests disable automatic redirects, including HTTPS-to-HTTP redirects. A configured MCP server cannot silently redirect a bearer-token request to a different destination; users must configure the final HTTPS endpoint directly.
- MCP JSON-RPC responses must use version `2.0`, match the outstanding numeric request ID, and contain exactly one valid object-valued `result` or structured `error`; SSE parsing joins complete multi-line `data` fields and skips only notifications with a non-empty method, no response fields, and optional object/array params. Malformed notifications, mismatched/duplicate responses, and streams without a matching response fail closed; parsing is bounded to 1,000 events within the existing 2 MiB body limit.
- MCP tool text, structured JSON values, and embedded-resource text are credential-redacted before they are added to the provider conversation and share one 20,000-character cap; image/audio binary payloads and resource-link URIs are omitted. Remote HTTP and JSON-RPC error details are redacted, whitespace-normalized, and capped at 300 characters. Remote tool names are limited to 128 characters and reject control characters. Tool descriptions and nested schema descriptions are credential-redacted, labeled as untrusted metadata, and capped at 500 characters; the system prompt explicitly forbids following instructions embedded in that metadata. These are defense-in-depth controls, not a complete prompt-injection defense.
- Provider chat and agent requests also disable automatic redirects, including HTTPS-to-HTTP downgrades. A provider-controlled 3xx cannot forward prompts, tool context, or authorization headers to a redirected destination; redirect responses are handled without reading the body or `Location` header. Configure the final API endpoint directly.
- GitHub workspace API requests carrying a personal access token or workspace file contents also disable automatic redirects, including HTTPS-to-HTTP downgrades. Redirect responses are handled without reading the body or `Location` header; update a renamed repository's owner/name explicitly rather than following a server-selected destination.
- Before recursive JSON parsing, scan untrusted MCP JSON-RPC payloads, non-streaming provider responses, provider SSE events, and provider tool-argument strings; reject mismatched/unclosed containers or nesting deeper than 64 levels. This bounds parser recursion; it does not replace schema validation.
- Validate the entire provider tool-call batch before executing any call. Require the OpenAI-compatible `type: function` discriminator; derive the accepted tool-name allowlist from the exact function definitions sent to the provider so newly added tools cannot be accidentally rejected or silently omitted; reject malformed arrays/entries, duplicate call IDs, unknown tool names, and malformed or non-object JSON arguments; never substitute empty arguments after a parse failure.
- Limit the agent to eight model rounds and eight tool calls per round. Do not execute tool calls returned in the final permitted round, because there is no remaining model round to process their results.
- Keep command execution isolated from the app process where feasible. Android-local Linux environments have limitations; do not describe PRoot as a strong security sandbox.
- Never embed a developer-owned secret in the APK.
- Provider API format is an explicit non-secret preference. OpenAI-compatible requests use the Bearer authorization header; Anthropic Messages requests use `x-api-key` and the fixed `anthropic-version` header. Neither adapter places credentials in the URL or request body.


## Agent tool policy

- The first agent tools are limited to listing files, reading UTF-8 text, and writing UTF-8 files in the app-private workspace.
- Write operations are capped at 10 KB and require explicit confirmation in the UI. Before displaying an agent write diff, existing content is read through the same canonical sensitive-path and secret-content policy; previews fail closed rather than showing sensitive file contents.
- Workspace paths are canonicalized and checked against the workspace root to block ordinary traversal and symlink escapes.
- The workspace terminal uses a stateful tokenizer rather than a system shell. It rejects unmatched quotes, multiline input, unsupported backslash escapes, and shell-control operators outside quoted arguments; quoted operator characters are treated as data.

- A shared sensitive-path policy is used by agent reads/writes/search/listing, terminal `mkdir`/`touch`, local Git commits, and GitHub workspace sync. It excludes common credential locations and files such as `.env*`, `local.properties`, service-account JSON, Git metadata (`.git`), `.aws`/`.azure`/`.gcloud`/`.kube`/`.ssh`, Docker auth config, `.netrc`, `.npmrc`, Git credentials, private-key stores, and Terraform state/vars. User-initiated editor access remains separate. Agent `list_files` and terminal `ls`/`find` omit sensitive names and canonical aliases to sensitive or out-of-workspace targets; `find` is bounded by scan, result, and output limits. Terminal `grep` must use the agent-safe reader (not the editor's unrestricted reader), rejects blank needles, and caps output at 100 matches/20,000 characters so it cannot bypass the read policy or flood model context. Terminal `mkdir`/`touch` validate both the supplied relative path and canonical target before creating anything; user approval does not bypass sensitive-path or workspace-boundary checks.


## GitHub workspace commit safety

Workspace synchronization is a two-phase operation: a read-only comparison produces a bounded diff, then the user explicitly confirms the reviewed plan. The app rechecks the remote branch head and local file contents immediately before committing. The branch ref update is non-force, and remote files not represented locally are preserved. Symbolic links, unsupported remote Git object modes, secret-like content, oversized files, binary files, truncated remote trees, and incomplete diff previews are rejected or skipped before commit.


Remote diff retrieval is additionally limited to 40 modified remote files and 2 MiB of combined old-file content so a large repository cannot make the preview retain an unbounded amount of data.

## Local Git commit safety

Local Git opens only the `.git` directory directly inside OrbitForge's app-private workspace; it never discovers or modifies a parent repository and has no remote push/pull path. Before a commit, the user reviews a bounded diff covering staged, unstaged, and untracked text changes. The commit stages only paths included in the reviewed plan (partial staging is not supported), validates relative paths and symlink boundaries, rejects Git pathspec metacharacters (`*`, `?`, brackets, and `:`) before staging, applies the shared sensitive-path policy (including tracked deletions), rejects secret-like current content, binary/non-UTF-8 files, conflicts, and oversized changes, then rechecks the reviewed snapshot and staged blob hashes. If an old/staged diff contains secret-like values, the whole preview is replaced with a redacted summary. Limits are 200 changed paths, 200 KiB per file, 2 MiB total working content, 30 diff files, and 200 KiB of diff output. Secret scanning is defense-in-depth, not a guarantee; the user should inspect the preview.


## Gradle Wrapper integrity

The checked-in Wrapper JAR is sourced from the official Gradle 8.11.1 tag and has SHA-256 `2db75c40782f5e8ba1fc278a5574bab070adccb2d21ca5a6e5ed840888448046`. The downloaded Gradle 8.11.1 binary distribution is pinned with `distributionSha256Sum`. CI uses `gradle/actions/setup-gradle@v4`, which validates Wrapper JAR checksums automatically. Review and verify both Wrapper files when upgrading Gradle.


## Starter archive workflow

The starter ZIP is treated as untrusted input. Before extraction, CI validates that all entries are confined to `OrbitForge/`, rejects traversal, backslash/control-character paths, duplicate/case-colliding entries, symlinks and special files, Git metadata, GitHub workflow directories, and common credential filenames/directories. It caps compressed and uncompressed size, entry count, and individual files, and checks ZIP CRCs. The commit step excludes `.github/**` so extracted project files cannot stage repository workflows. This is path/type validation only, not content secret scanning; inspect the archive for credentials before adding it to the repository.


## Exception detail handling

Do not interpolate raw exception messages into provider configuration errors, user-visible agent tool results, or diagnostics. Use a bounded summary that applies the shared credential redactor; configuration failures should report only the exception class. Keep the original exception as the cause for internal debugging, but never render its raw message by default.
