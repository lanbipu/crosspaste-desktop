# AGENTS.md

Workspace instructions for Antigravity and other coding agents working on this personal fork (`my-custom`).

## Base Repository Rules

@[CLAUDE.md](./CLAUDE.md)

## Session Start Checklist

1. Confirm the active branch is `my-custom` (or a feature branch cut from `my-custom`). Never commit custom work to `main`.
2. Check `git status -sb` for in-progress changes before editing.
3. For context on recent custom work, inspect `git log --oneline main..HEAD --no-merges`.

## Existing `my-custom` Customizations Map

Customizations live on `my-custom` across three main areas (keep new features consistent with these patterns):

### 1. Paste-Style Search Window UI (`app/src/desktopMain/.../ui/`)
- **Card styling & typography**:
  - `ui/paste/side/preview/SideCardBackground.kt` — dark card surface colors (`#141414`) separated from window background.
  - `ui/paste/side/preview/SideCardTexts.kt` — card metadata/footer text helpers (with `SideCardTextsTest.kt`).
  - `ui/paste/side/preview/SidePasteTitleView.kt` (with `SidePasteTitleViewTest.kt`) — uses full header width (`fillMaxWidth()` / `.weight(1f)`) instead of `IntrinsicSize.Min` so multi-word/CJK card titles and inline editing display 10+ Chinese characters cleanly.
  - `ui/theme/DesktopAppUIFont.kt` — unified smaller card font scale (plain text, HTML, RTF).
  - `ui/paste/side/preview/ImageSidePreviewView.kt`, `SideImagePhotoFrame.kt` (with `SideImagePhotoFrameTest.kt`), `StaticImageSidePreview.kt`, `AnimatedImageSidePreview.kt`, `SkiaAnimatedImageView.kt`, `BottomGradient.kt`, `UrlSidePreviewView.kt`, `FilesSidePreviewView.kt` — transparency checkerboard + `W × H` footer, inset non-strip images (strips ≥ 4:1 keep a slim `8dp` inset), crisp `6dp` white photo-print border with subtle hairlines, theme-aware drop shadow + bottom-corner upward curl & swept wing shadows, soft vertical gradient + site icon for links, gray file paths.
  - `image/DesktopIconColorExtractor.kt` (with `DesktopIconColorExtractorTest.kt`) — keeps achromatic/translucent-glass app icons (e.g. Ghostty) light neutral gray (`#D9D9D9`) instead of boosting saturation to red.
  - `image/coil/MipmapSkiaImageDecoder.kt` (with `MipmapSkiaImageDecoderTest.kt`), `image/coil/SideAppSourceIconTransformer.kt` (with `SideAppSourceIconTransformerTest.kt`), `DesktopAppModule.kt`, `ui/base/SideAppSourceIcon.kt`, `ui/base/SmartImageDisplayStrategy.kt`, `ui/paste/side/preview/VideoFilePreviewContent.kt` — decodes `APP_SOURCE`, `USER_IMAGE`, `FAVICON`, and `GENERATE_IMAGE` raster images (skipping SVGs for `SvgDecoder`) with trilinear mipmap filtering (`FilterQuality.Medium` at draw time) so high-res screenshots with text and app icons downscale smoothly without nearest-neighbor aliasing, keeps `FillWidth` decode width for long vertical screenshots, and trims only outer transparent padding on app icons with clean inset margins instead of cropping icon edges.
- **Top bar & interactions**:
  - `ui/search/side/SearchBarStyle.kt` — shared flat `28dp` control metrics across search input, tag chips, and action buttons.
  - `ui/search/side/SideSearchInputView.kt`, `SearchTagsView.kt`, `EditableTagChip.kt`, `SearchWindowKeys.kt` — search bar collapses to a magnifier icon until activated; tag dots only; single-click instant tag filtering; `"paste to <app>"` hint and its i18n key removed.
  - `app/DesktopAppSize.kt` — `328dp` default search window height and `24dp` card gaps.

### 2. macOS Native Window Motion, Responsiveness & Input Handling
- **Native slide animation**:
  - `ui/MacSearchWindowMotion.kt`, `app/MacAppWindowManager.kt`, `app/DesktopAppWindowManager.kt`, `ui/SearchWindow.kt`, `ui/DesktopLocalComposition.kt`, `swift/MacosApi.swift` — AppKit `NSAnimationContext` slide-in/out instead of frame-by-frame Compose window moves; close starts immediately at key-down and also animates on focus loss; `LocalSearchWindowInfoState` is a dynamic composition local.
- **Cold-start & post-idle pre-warming / App Nap opt-out**:
  - `ui/MacSearchWindowPrewarmer.kt` (with `MacSearchWindowPrewarmerTest.kt`), `app/MacAppWindowManager.kt`, `ui/SearchWindow.kt`, `ui/search/side/SideSearchInputView.kt`, `platform/macos/MacAppUtils.kt`, `swift/MacosApi.swift` — opts out of macOS App Nap (`.userInitiatedAllowingIdleSystemSleep`), monitors system/display sleep & wake, silently pre-warms the hidden `SearchWindow` off-screen (`NSWindow`, Skiko Metal, shaders, `MacAcrylicEffect`, top cards) at startup and after wake/idle/stale content, pre-caches top-card icon colors on `ioDispatcher`, resets search filters/scroll on hide instead of open, and flushes `window.renderImmediately()` before sliding in.
- **Global shortcut withholding, pasteboard safety & drag cancel**:
  - `swift/MacosApi.swift` (with `MacosNativePasteboardTest.kt`) — dispatches `NSPasteboard.general` queries and lazy-file writes synchronously onto the macOS main thread (`onMainThread` + `autoreleasepool`) so background polling serializes with AWT `CClipboard` and prevents `_NSPasteboardOwnersCollection` races.
  - `listener/NativeEventWithholder.kt`, `listener/DesktopGlobalListener.kt`, `listener/DesktopShortcutKeysListener.kt`, `listener/DesktopShortKeysAction.kt` — consumes triggered CrossPaste keystrokes (+ key release) on macOS so they do not leak into the focused app, while letting simulated `Cmd+V` pass through.
  - `ui/base/DragOutTracker.kt`, `platform/macos/MacAppUtils.kt` — tracks drag-out sessions so `Esc` cancels the AppKit drag instead of hiding the search window.
- **Pass-through of password-manager copies (`enableConcealedSync`, off by default, needs `enableEncryptSync`)**:
  - `sync/ConcealedTextSender.kt`, `net/ws/WsMessageHandler.kt` (`concealed_push`, peer capability of the same name), `paste/ClipboardCapturePolicy.kt` (`ForwardConcealed`), `paste/ConcealedTextExpiry.kt`, `platform/windows/WindowsConcealedClipboard.kt`, `paste/LinuxConcealedTransferable.kt`, `swift/MacosApi.swift` — secrets go encrypted over WebSocket straight to the peer's clipboard and are cleared after 60 s. They must never become a `PasteData`, reach the DB or HTTP sync, or be logged.
- **Menu bar icon visibility & reopen**:
  - `config/DesktopAppConfig.kt` (`showMenuBarIcon`), `ui/CrossPasteWindows.kt`, `ui/DesktopMenuBar.kt`, `ui/settings/AppearanceSettingsContentView.kt` — macOS-only Appearance setting to hide/show the top menu bar tray icon at runtime, paired with an `AppReopenedListener` so reopening CrossPaste from Spotlight, Applications, or Dock always brings back the main window.

### 3. Local macOS Packaging, Signing, LaunchAgent & Secret Storage
- `scripts/install-local-macos.sh` — builds `PRODUCTION` app with pinned JBR 25, aligns `compose.application.resources.dir` to `$APPDIR/../Resources` (matching Conveyor layout for `MacosAppPathProvider`), bundles OpenSSL `libcrypto` in `Contents/runtime/Contents/Home/lib/` and `app/script/mac_start.sh` in `Contents/bin/start.sh`, moves the intermediate Gradle `.app` into `app/build/local-install.noindex/` (unregistering it from LaunchServices) so Spotlight only indexes `/Applications/CrossPaste.app` while preserving `--skip-build`, handles proxy auto-detection + retries, macOS < 26 SDK fallback for `MacosApi.swift`, fixed local code-signing, `launchctl bootout` cleanup, and installs into `/Applications/CrossPaste.app`.
- `app/MacLaunchAgentPlist.kt` (with `MacAppStartUpServiceTest.kt`), `app/DesktopAppStartUpService.kt`, `ui/settings/MainSettingsContentView.kt` — resolves `CFBundleExecutable` from `Info.plist` (falling back to `Contents/MacOS/`), builds an `Aqua` + `Interactive` LaunchAgent plist with `AssociatedBundleIdentifiers`, repairs stale plists while avoiding no-op rewrites, deletes stale plists on disable, and applies `launch_at_startup` toggles immediately.
- `scripts/create-local-codesign-identity.sh` — one-time creation of the `"CrossPaste Local"` self-signed identity so macOS Accessibility permissions survive reinstalls.
- `secure/MacosSecretKeyStore.kt`, `secure/MacosSecureStoreFactory.kt` — opt-in `-Dcrosspaste.localSecretStore=file` flag (injected only by `install-local-macos.sh`, never official builds) storing the AES key in `encrypt/secure.key` (`0600`) to avoid per-rebuild Keychain prompts.

## Designing New Features on `my-custom`

- **Isolate custom code**: prefer new standalone files + Koin bindings (`DesktopUiModule.kt` / `DesktopModule.kt`) over large inline edits in upstream files.
- **High-conflict upstream hotspots** (already modified on `my-custom`; keep diffs minimal and intentional):
  - `app/src/desktopMain/kotlin/com/crosspaste/ui/search/side/*`
  - `app/src/desktopMain/kotlin/com/crosspaste/ui/paste/side/*`
  - `app/src/desktopMain/kotlin/com/crosspaste/ui/SearchWindow.kt`
  - `app/src/desktopMain/kotlin/com/crosspaste/app/DesktopAppWindowManager.kt` & `MacAppWindowManager.kt`
  - `app/src/desktopMain/kotlin/com/crosspaste/listener/Desktop*`
  - `app/src/desktopMain/swift/MacosApi.swift`
  - `app/src/desktopMain/resources/i18n/*.properties`
- **Mobile & protocol safety**: keep `app/src/commonMain` free of desktop-only APIs and preserve wire/DB/i18n backward compatibility for closed-source mobile clients.
- **Test coverage**: add fast-tier unit tests under `app/src/desktopTest/` for every new custom behavior (follow the test-tier and test-quality rules in `CLAUDE.md`).

## Local macOS Dev & Verification Workflow

- **JDK**: always run Gradle with the extracted JBR under `app/jbr/extracted/*/Contents/Home`:
  ```bash
  export JAVA_HOME="$(echo "$PWD"/app/jbr/extracted/*/Contents/Home)"
  ```
- **Swift dylib on SDK < macOS 26**: `MacosApi.swift` references macOS 26 Liquid Glass APIs (`NSGlassEffectView`), so `compileSwift` fails on older local Xcode/CLT SDKs (e.g. SDK 15.5):
  - If `MacosApi.swift` was **not** modified, reuse the existing `app/build/generated/swift/darwin-aarch64/libMacosApi.dylib` by passing `-x compileSwift`.
  - If `MacosApi.swift` **was** modified, recompile it with the Liquid Glass fallback shown in `scripts/install-local-macos.sh` (`sed 's/#if arch(arm64)/#if compiler(>=6.2)/'`) before running tests, or build via the install script.
- **Standard validation loop**:
  1. `./gradlew ktlintFormat` (always run before compiling/testing; skip reviewing formatting-only diffs).
  2. Targeted fast tests: `./gradlew app:desktopTest --tests "com.crosspaste...." -x compileSwift`.
  3. Full fast suite before wrap-up: `./gradlew app:desktopTest -x compileSwift`.
  4. **Local install**: only run `scripts/install-local-macos.sh` (which quits and replaces `/Applications/CrossPaste.app`) when the user asks to install or verify the packaged build.

## Maintaining This File

When a new feature or update adds custom modules, flags, scripts, or changes the customization architecture on `my-custom`, briefly update the **Existing `my-custom` Customizations Map** above so future sessions start with an accurate map. Keep `AGENTS.md` concise (combined size with `CLAUDE.md` must stay well under the 24 KB rule-file limit).
