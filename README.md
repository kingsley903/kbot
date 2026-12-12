# Kbot — Native Android AI Messaging Assistant

Kbot is a native Kotlin/Jetpack Compose Android application foundation for a privacy-first personal AI messaging assistant. The project is designed for Android Studio and VS Code.

## Current implementation status

This first source milestone includes:

- Native Android app shell and Compose navigation.
- Dashboard with real database-backed counts and emergency pause control.
- Room database entities for conversations, messages, contacts, memories, approvals, owner profile, circles, group chats, automation rules, platform capabilities, processing records and manual takeovers.
- EncryptedSharedPreferences backed by Android Keystore for the active provider URL, model and API key.
- OpenAI-compatible Chat Completions client (custom base URL/model supported).
- Local AI playground that calls the configured provider and persists its test conversation messages.
- Explicit notification-listener service for supported app notifications; stores notification content locally and records whether a RemoteInput action is available.
- A RemoteInput reply helper that can only use an action exposed by the source app's notification.
- Notification-to-reply pipeline: dedup (unique external ID) → contact/group/circle policy lookup → AI draft → approval queue when required → send only when automatic replies are enabled in Settings, a provider is configured, and the source notification exposes a reply action. Every decision is recorded as a processing record and shown as a count in Settings.
- Reply-policy gates and unit tests for pause (persisted, shared with the listener), ignore, manual takeover, Ask Me First, sensitive requests, mention-only groups and physical meeting approvals.
- Contact ignore switch and per-contact reply-mode cycling, explicit memory create/delete, approval accept/reject state controls, emergency-pause control.
- Circles management (create/delete, shared instructions + reply mode, per-contact membership), Groups management (per-group mode/enabled, matched by platform + name), a per-conversation manual-takeover switch in Chats, and an owner-profile editor in Settings.
- Provider model listing via the OpenAI-compatible `GET models` endpoint (when the provider supports it), local data export (`kbot-export.txt` in app storage, credentials excluded), and delete-all-local-data with confirmation.

Not yet complete: reliable sender/group identity extraction for every platform (best-effort from notification extras; group detection uses the conversation-title/group extras when the source app provides them); provider failover and per-provider capability negotiation; biometric lock and retention controls; database migrations beyond v1; end-to-end tests on real messaging apps. Package detection alone is not represented as full platform integration.

## Requirements

- JDK 17 or newer (developed/verified here with JDK 21).
- Android SDK Platform 35 (e.g. `ANDROID_HOME=C:\Android\Sdk` on Windows).
- No Android Studio required: the Gradle 8.9 wrapper (`gradlew.bat` / `gradle/wrapper/gradle-wrapper.jar`) is committed, so VS Code's integrated terminal is enough.

Point the build at your SDK either via the `ANDROID_HOME` / `ANDROID_SDK_ROOT` environment variables or a git-ignored `local.properties` containing `sdk.dir=<path-to-sdk>` (use forward slashes on Windows).

## Build (VS Code, no Android Studio)

```powershell
.\gradlew.bat testDebugUnitTest
.\gradlew.bat assembleDebug
.\gradlew.bat lintDebug
```

VS Code tasks for the same commands are in `.vscode/tasks.json` (Terminal → Run Task), including "Kbot: install APK on device/emulator" (uses `adb` from `$env:ANDROID_HOME\platform-tools`).

Verified on Windows with JDK 21 + Android SDK 35: 16 unit tests pass and `app-debug.apk` (~18 MB) is produced. The first build downloads dependencies and can take several minutes.

APK output after a successful build:

```text
app/build/outputs/apk/debug/app-debug.apk
```

## Configure an AI provider

Open **Settings** in Kbot and enter:

- Base URL, normally ending in `/v1` (example: `https://api.openai.com/v1`).
- Model identifier supported by the provider.
- API key.

The app appends `chat/completions` to the base URL. Use a provider endpoint that implements the OpenAI-compatible Chat Completions request and response format. Never put real keys in source control. Keys are stored in Android Keystore-backed encrypted preferences.

## Notification access

1. Install the app on an Android device.
2. Open Android Settings → Special app access → Notification access.
3. Enable Kbot explicitly.
4. Send a test notification from a supported messaging app.
5. Inspect Kbot's local conversations.

Supported package detection currently covers WhatsApp, WhatsApp Business, Telegram and TikTok package identifiers. Package names, notification formats, message previews and reply actions vary by app version, device and user notification settings. The app does not bypass platform restrictions or automate UI taps. A platform is not considered fully integrated merely because its notifications can be observed.

## Safety and behavior

- Kbot identifies itself as an AI assistant and must not claim to be the account owner.
- Automatic replies are **off by default**. The notification service stores and policy-checks every supported notification, but it only calls the AI provider to *send* a reply when the owner has enabled "Automatic replies" in Settings, configured a provider, Kbot is not paused, no manual takeover/ignore applies, and the source notification exposes a live RemoteInput reply action. Approval-required items (sensitive requests, fully specified physical meetings, Ask Me First) are queued in the Approval Center instead of being sent; no AI draft is generated for sensitive requests.
- Only a fully specified physical meeting request (future date and time) is intended to require owner approval. Incomplete meeting requests should receive a clarifying response rather than create a pending approval.
- Sensitive requests (OTP/password/banking/money-transfer patterns) are escalated by the initial policy gate.
- Incoming notification text is private. If sent to an AI provider in a future automated workflow, it will leave the device and be processed under that provider's policies.

## Project structure

```text
Kbot/
├── app/src/main/java/com/kbot/app/
│   ├── ai/          # Provider config and OpenAI-compatible client
│   ├── data/        # Room entities, DAO and database
│   ├── domain/      # Reply policy and prompt construction
│   ├── messaging/   # Platform detection and notification listener
│   └── ui/          # Reserved for extracted UI components
├── app/src/test/    # Domain unit tests
├── gradle/          # Gradle wrapper distribution configuration
└── README.md
```

## Next engineering hardening

Verify sender/group identity extraction and RemoteInput availability against real WhatsApp/Telegram/TikTok notifications on devices (this varies per app version), then add provider failover/retry, biometric lock, retention controls, Room migration tests, and instrumented end-to-end tests with a fake provider before relying on automatic replies unattended.
