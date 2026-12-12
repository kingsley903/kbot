# Kbot — Technical Implementation Report

## Architecture

Native Android application using Kotlin, Jetpack Compose, MVVM-style state handling, Room, Kotlin Coroutines/Flow, Retrofit/OkHttp and Android Keystore-backed encrypted preferences. AI calls are provider-independent at the base URL/model level and use the OpenAI-compatible Chat Completions format. The project builds from VS Code / the command line with the committed Gradle 8.9 wrapper (`gradlew.bat`); Android Studio is not required.

## Implemented

- Application shell, navigation and dashboard.
- Room v1 schema with core entities for conversations, messages, contacts, memory, approvals, owner profile, circles, circle membership, groups, automation rules, platform configurations, processing records and manual takeovers.
- Encrypted provider configuration and live chat-completions client, plus best-effort `GET models` listing for OpenAI-compatible providers.
- Local AI playground with persisted test messages, using the saved owner profile and memories in the prompt.
- Notification listener for supported package identifiers; extracts title/text when exposed, records RemoteInput availability, and detects group conversations from the group/conversation-title extras when the source app provides them.
- Gated reply pipeline in the listener: dedup by unique external message ID → contact/group/circle policy lookup → AI draft (with recent conversation history and memories) → approval queue for sensitive requests, fully specified physical meetings and Ask Me First → send only via a live RemoteInput action, and only when automatic replies are enabled in Settings, a provider is configured, Kbot is not paused and no takeover/ignore applies. Each decision is persisted as a processing record. Contact rows are inserted with IGNORE so reposts never reset an owner's ignore switch or reply mode.
- Reply policy with pause (persisted in shared preferences, honored by the listener)/ignore/takeover precedence, Ask Me First, sensitive-request escalation, mention-only handling and the fully specified physical-meeting approval rule, backed by heuristic detectors (`looksSensitive`, `looksLikePhysicalMeeting`, `hasSpecificDateTime`, `mentionsOwner`).
- Management UI: contacts (ignore switch + reply-mode cycling), circles (create/delete, instructions, mode, membership toggles), groups (mode/enabled, matched by platform + name), per-conversation manual takeover, owner-profile editor, approval decisions, data export and confirmed delete-all-local-data (including provider credentials).

## Provider support

Implemented: any provider that accepts the OpenAI-compatible Chat Completions API format, with user-entered base URL, model and API key, and optional model listing. Provider-specific model catalogs, failover and per-provider capability negotiation are not implemented. Google Gemini's native API format is not implemented as a separate adapter; use a compatible endpoint only if the provider explicitly supports the expected format.

## Messaging support

Package detection and Android notification ingestion are implemented for WhatsApp, WhatsApp Business, Telegram and TikTok identifiers. Actual notification content and reply actions are controlled by each app/device, and sender/group extraction is best-effort from notification extras. No private APIs, accessibility-based UI automation or platform bypass is used. On-device verification against real app notifications is still required before trusting automatic replies per platform.

## Security

- Provider credentials stored using AndroidX EncryptedSharedPreferences with Android Keystore master key.
- No credentials committed; export excludes credentials; delete-all clears them.
- No message body or credential logging in the notification listener.
- Notification access is explicit user-granted Android special access; automatic sending is off until explicitly enabled in Settings.
- No hidden collection or analytics.

## Validation

Executed on Windows (JDK 21, Android SDK 35, Gradle 8.9 wrapper, VS Code terminal — no Android Studio):

- `./gradlew.bat testDebugUnitTest` — 16 tests pass (`ReplyPolicyTest` 11, `PromptBuilderTest` 3, `PlatformAdapterTest` 2), 0 failures.
- `./gradlew.bat assembleDebug` — succeeds; `app/build/outputs/apk/debug/app-debug.apk` (~18 MB) produced.
- `./gradlew.bat lintDebug` — passes with **0 errors** and 12 warnings (newer dependency versions available, `OldTargetApi` for targetSdk 35). Fixed during this pass: API-27 `windowLightNavigationBar` moved to `values-v27`, inlined API-28 notification extras replaced with literal keys, added launcher icon and `dataExtractionRules` (backups stay disabled).

Physical-device end-to-end testing against real WhatsApp/Telegram/TikTok notifications is **not** yet performed.

## Known gaps

- Sender/group identity extraction is best-effort and must be reviewed against actual notification payloads per app version.
- Provider failover, retry/backoff and provider-specific adapters are pending.
- Biometric lock, retention controls, Room migrations beyond v1 and their tests, and instrumentation tests are pending.
- Export writes `kbot-export.txt` to app-specific storage; sharing it out of the app is a manual file copy.

## Delivery status

Source project plus a locally built debug APK. The core pipeline is implemented but automatic replies remain gated behind explicit in-app opt-in and are not yet verified end-to-end on a physical device.
