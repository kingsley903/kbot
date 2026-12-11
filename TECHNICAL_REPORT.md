# Kbot — Technical Implementation Report (Milestone 1)

## Architecture

Native Android application using Kotlin, Jetpack Compose, MVVM-style state handling, Room, Kotlin Coroutines/Flow, Retrofit/OkHttp and Android Keystore-backed encrypted preferences. AI calls are provider-independent at the base URL/model level and use the OpenAI-compatible Chat Completions format.

## Implemented

- Application shell, navigation and dashboard.
- Room v1 schema with core entities for conversations, messages, contacts, memory, approvals, owner profile, circles, circle membership, groups, automation rules, platform configurations, processing records and manual takeovers.
- Encrypted provider configuration and live chat-completions client.
- Local AI playground with persisted test messages.
- Notification listener for supported package identifiers; extracts title/text when exposed and records RemoteInput availability.
- RemoteInput reply helper (not automatically invoked).
- Reply policy with pause/ignore/takeover precedence, Ask Me First, sensitive-request escalation, mention-only handling and fully specified physical-meeting approval rule.
- Initial JUnit policy tests.
- Contacts ignore, memory add/delete and approval state controls.

## Provider support

Implemented: any provider that accepts the OpenAI-compatible Chat Completions API format, with user-entered base URL, model and API key. Provider-specific model catalogs, failover and per-provider capability negotiation are not implemented yet. Google Gemini's native API format is not implemented as a separate adapter; use a compatible endpoint only if the provider explicitly supports the expected format.

## Messaging support

Package detection and Android notification ingestion are implemented for WhatsApp, WhatsApp Business, Telegram and TikTok identifiers. Actual notification content and reply actions are controlled by each app/device. Automated response orchestration and real-world delivery are not yet implemented or verified. No private APIs, accessibility-based UI automation or platform bypass is used.

## Security

- Provider credentials stored using AndroidX EncryptedSharedPreferences with Android Keystore master key.
- No credentials committed.
- No message body or credential logging in notification listener.
- Notification access is explicit user-granted Android special access.
- No hidden collection or analytics.

## Validation

Automated tests were authored for core reply policy behavior. They were **not executed** because this build environment has Java 21 but no Android SDK, no Gradle installation and no Gradle wrapper JAR. APK compilation and physical-device testing are therefore **not verified**.

## Known gaps

- Gradle wrapper JAR absent; wrapper distribution URL pinned in properties.
- Automated pipeline from notifications to AI response and sending is not connected.
- UI for Circles and Groups is informational placeholder content.
- Owner profile, platform configuration, processing queue and manual takeover entities exist but do not yet have full management UI/repository workflows.
- Provider failover, model listing, provider-specific adapters and retry/backoff are pending.
- Contact identity extraction is best-effort and must be reviewed against actual notification payloads.
- Export/clear-all, retention controls, biometric lock, migration tests and instrumentation tests are pending.

## Delivery status

Source project is packaged. No APK is included because Android build tooling was unavailable in the generation environment. Do not treat this milestone as a fully operational autonomous messaging product.
