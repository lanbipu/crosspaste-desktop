# CLAUDE.md

Guidance for Claude Code in this repository.

Talk to developers in Chinese (中文) unless asked otherwise. Code, commit messages, and GitHub issue/PR content are always English.

## Repository & Fork Workflow

This checkout is a personal fork: `origin` = lanbipu/crosspaste-desktop, `upstream` = CrossPaste/crosspaste-desktop.

- `main` only mirrors upstream — never commit custom work to it.
- All custom work goes on `my-custom` (or branches off it). Sync: `git fetch upstream` → fast-forward `main` to `upstream/main` → merge `main` into `my-custom`.
- Keep custom changes isolated (new files, plugin/Koin extension points, no mass reformatting) so upstream merges stay conflict-light.

## Commands

- Run (dev): `./gradlew app:run`
- Build: `./gradlew build`
- Fast tests (PR CI): `./gradlew app:desktopTest`
- All tests incl. `@IntegrationTest` (release/beta CI): add `-PintegrationTests`
- Single test: `./gradlew test --tests "ClassName.testMethodName"`
- Format / check: `./gradlew ktlintFormat` / `./gradlew ktlintCheck` — always run `ktlintFormat` before compiling; its edits are purely stylistic, don't review them.
- Build PRODUCTION and install into `/Applications` on this Mac: `scripts/install-local-macos.sh` (`--skip-build`, `--no-launch`). Official releases are packaged by Conveyor instead.
- Same on a Windows PC, into `%LOCALAPPDATA%\Programs\CrossPaste`: `powershell -ExecutionPolicy Bypass -File scripts\install-local-windows.ps1` (`-SkipBuild`, `-NoLaunch`).

Environment notes:
- JBR is downloaded to `app/jbr/` on first build. Compose packaging rejects Homebrew JDKs — run Gradle on that JBR.
- Java ignores `HTTPS_PROXY`; pass `-Dhttps.proxyHost/-Dhttps.proxyPort` to Gradle (or set them in `gradle.properties`) on restricted networks.
- `MacosApi.swift` uses macOS 26 SDK APIs (Liquid Glass), so `compileSwift` fails with older Xcode/CLT SDKs; the install script works around it.

## Architecture

Kotlin Multiplatform + Compose Desktop (Material 3), SQLDelight/SQLite, Ktor client/server, Koin DI, mDNS discovery, LAN-only end-to-end encrypted sync.

Gradle modules:
- `core` — DTOs, serializers, crypto, pairing v3 (SPAKE2 via OpenSSL libcrypto). JVM, JS, Native.
- `shared` — depends on `core`; SQLDelight DB, config, paths, tasks. JVM, Native.
- `app` — the desktop app; depends on `shared`. `commonMain` (shared with mobile), `desktopMain`, `desktopTest`.
- `cli` — standalone Kotlin/Native CLI; no project deps, talks to the running app via `CliClient`.
- `web` — Chrome extension (React + Vite + TS), consumes `core` compiled to JS.
- `e2e` — end-to-end tests; `shared-ui` — near-empty placeholder.

Koin modules are declared in `CrossPasteModule.kt`: app, extension (e.g. OCR), sqlDelight, network, security, pasteTypePlugin, pasteComponent, ui, viewModel.

DB schemas: `shared/src/commonMain/sqldelight/com/crosspaste/db/` — Paste, PasteTask, Plugin (local plugin consent), Secure, SyncRuntimeInfo, Tag.

Native: macOS via `MacosApi.swift` → dylib; Windows/Linux via JNA.

### Mobile Compatibility

Mobile clients (Android, iOS/iPadOS, HarmonyOS) are closed-source, live in private repos, and copy `app`'s `commonMain`. Already-released mobile builds cannot follow desktop changes, so:
- In `commonMain`, avoid desktop-only APIs and keep interfaces platform-agnostic.
- Keep sync/pairing wire formats, HTTP/WebSocket routes, DTOs, and shared i18n keys backward compatible; add new paths alongside legacy ones (example: `doc/en/PasteCatchUp.md`).

## Testing

MockK; `appEnv=TEST` is set automatically. Every test class belongs to exactly one tier (JUnit 5 tag `integration`):

- **Fast tier (untagged)** — runs on every PR. Mocks/fakes, in-memory SQLite (`TestDriverFactory`), virtual time (`runTest`); a class finishes well under a second.
- **Integration tier (`@com.crosspaste.test.IntegrationTest` on the class)** — only with `-PintegrationTests`, which release/beta builds pass. Tag a class if it spawns real processes, runs full crypto pairing/sync handshakes, exchanges real network traffic beyond a trivial request, waits on wall-clock time, or takes >~1 s.

Don't tag a test that could be rewritten with mocks/virtual time. Never delete or weaken a test to speed up the fast tier — move it instead.

Test quality: a test must go red if the production line it covers is deleted. Never write tautologies (`assertTrue(true)`, `assertEquals(x, x)`), test-local copies of production logic, assertions on a fake's own behaviour, constructor-argument echo or restated `const val`s, `assertNotNull` on non-nullable types, `isNotEmpty()` on guaranteed-non-empty data, or `println`-only bodies. Assert derived values (hashes, sizes, wire bytes, state transitions, emitted events).

## Code Conventions

- Packages by feature under `com.crosspaste`; platform files use the `.desktop.kt` suffix.
- Reuse `com.crosspaste.utils` (FileUtils, DateUtils, StringUtils, …) before writing helpers.
- UI dimensions: use `com.crosspaste.ui.theme.AppUISize`, not inline `dp`/`sp` literals.
- `commonMain` concurrent collections: `io.ktor.util.collections` (`ConcurrentMap`, `ConcurrentSet`).
- `kotlinx.coroutines.delay` always takes a `Duration` (`delay(280L.milliseconds)`, `delay(2.seconds)`), in production and tests.
- Koin `module { }` order is readability only (all `single` are lazy): group bindings with `// region <Name>` / `// endregion`, alphabetical by bound type within a group; never sort the whole module alphabetically.

## Windows cmd.exe / PowerShell Pitfalls

From #4633; applies to any generated script, manifest, or config Windows executes. Reference: `NativeMessagingHostService` and its test.

- Never convert paths that cmd.exe executes (`.bat`/`.cmd`, `cmd /c`, Chromium native messaging hosts) to forward slashes; in JSON keep escaped backslashes. Working in PowerShell/Win32 proves nothing about cmd.exe.
- Never embed literal non-ASCII paths in generated `.bat` files (cmd reads them in the OEM code page); derive them at run time (`%~dp0`).
- Target Windows PowerShell 5.1, not 7. E.g. `[Task]::Run({ ScriptBlock })` fails on 5.1; prefer pure .NET calls like `$stream.CopyToAsync(...)`.

## Commits, Issues, PRs

Commit format `<emoji code> <description>`, English (full list: `doc/en/CommitMessage.md`): `:sparkles:` feature, `:bug:` fix, `:hammer:` refactor, `:memo:` docs, `:art:` style, `:zap:` perf, `:white_check_mark:` test, `:construction_worker:` build/CI, `:heavy_plus_sign:`/`:heavy_minus_sign:` add/remove dependency, `:arrow_up:`/`:arrow_down:` upgrade/downgrade dependency. Example: `:bug: resolve navigation crash on back press`.

GitHub issue and PR titles/bodies are always English, even when the conversation is not; translations must keep the technical detail exactly.
