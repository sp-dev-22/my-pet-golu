# Golu Study Buddy

**Version 0.11.0** — Jarvis logo, Talk / Live / Play, voice notes,
scheduled messages with notification reply, auto backup and system
alerts.

New in 0.11.0: the **3D avatar is removed** and replaced by a
**Jarvis-style animated logo** (rotating rings / glowing orb) sitting
at the very top of the screen, centered in the top 10% strip, waves
using the full width. It breathes when idle, reacts to your voice
while listening, spins fast while thinking and pulses while speaking.
Controls in Settings > Jarvis Logo (logo on/off, animation on/off,
5 styles — Arc Reactor, Orbit Rings, Waveform Orb, Particle Sphere,
Minimal Dot — colour presets + custom #RRGGBB, day/night auto/day/
night) and by asking in Chats/Talk/Live ("logo ka colour neela kar
do", "animation band karo"). **Three modes:** **Talk** — voice-to-
voice only (normal Gemini API + speech recognition/TTS), shown as
voice-note widgets, text hidden until long-press; **Live** — Gemini
Live realtime conversation with auto task triggers (delegate tasks,
safe settings changes, reminders, scheduled messages); **Play** —
offline voice quiz from your SRS review cards plus a built-in
question bank, tap-options fallback, score at the end. A strict mic
state machine (Idle → Listening → Processing → Speaking, mic fully
off while Golu speaks) fixes the old mic on/off-by-itself problem —
phone test pending. **Voice notes in Chats:** record and send, the
audio goes to Gemini; Golu's replies can be voice-note widgets too
(no audio file — play reads the hidden text via TTS, long-press
reveals/copies it). **Scheduled messages:** "5 baje yaad dilana RRB
form" — at that time the message lands in chat with a notification
you can **reply to directly**; Golu saves your answer to memory and
acknowledges by follow-up notification (experimental). Notifications
are suppressed while you are already on the Chats/Talk screen.
**Auto Backup:** daily backup to a folder you pick, with a clear
warning notification if the folder goes missing. **System Alerts:**
daily GitHub update check, one notification per new build, silent
offline, manual check in Settings. Backup now also includes SRS
review cards / doubts and all new settings. Existing chats, library,
files, skills, memory and API keys are kept.

Earlier: **Multiple APIs** (several Gemini keys in Settings > API Keys,
one pickable per chat; Talk Live and helpers use the default key),
**SRS Revision Bank** (wrong quiz answers auto-save for spaced review),
**Stats + Streak**, **Flashcards Player**, **Doubts Bank**, **chat
management** (rename/delete chats, edit/regenerate/delete/copy
messages), **Reminders screen**, **accent colours** (Orange, Green,
Blue, Purple), **night mode**, **AI-written memory** and **exact
reminders** Golu sets when you ask.

Golu is a study buddy, not just a pet. He is powered by Google Gemini:
chat with him, talk to him live, turn your PDFs into quizzes, notes and
one-liners, read them back in the reader, and let him build you
learning web apps and games.

## What is inside

- **Home** — the Jarvis logo at the very top, navigation below
  (Chats, Talk, Live, Play, Library, Files, Skills, Memory, Review,
  Reminders, Settings).
- **Chats (AI agent)** — multiple chats with Gemini, the Jarvis logo
  at the very top. Each chat has its own model, API key and one or
  more skills (system prompts, combined when calling Gemini). Attach up
  to 10 files at once from your folders and the Library. Ask for a
  logo change right in the chat ("logo neela kar do", "orbit style
  lagao") and it applies immediately. Record voice notes with the mic
  button; turn "Voice reply" on and answers arrive as voice notes. Long-press a message to copy, edit, regenerate, save to the
  Library, delete, or select several pairs to delete at once.
- **Talk** — voice-to-voice only: tap the mic, speak, Golu answers
  aloud; the conversation shows as voice-note widgets (long-press to
  see/copy the text).
- **Live** — one live voice conversation with the buddy over the
  Gemini Live API (`gemini-3.8-live`). Tap Start and talk naturally;
  you can interrupt him mid-sentence. The logo reacts to the real
  audio and a live transcript runs below. By voice you can edit
  the logo, change safe app settings, set reminders/scheduled
  messages, and ask for
  bigger study work (a quiz, notes, a long answer) which is delegated
  to the delegate model from Settings and explained back aloud. The
  session stops when you leave the screen — no background microphone,
  no overlay over other apps.
- **Reader** — tap any notes, quiz, flashcard set, one-liner set or
  question set in the Library (or its card in a chat) to read/play it.
  The reader is voice-free on purpose.
- **Library (AI's own database)** — everything the AI creates (quizzes,
  notes, flashcards, one-liners, questions, web apps) is auto-saved
  here, in folders, with search and kind/folder filters. Export /
  Import the whole Library as JSON, PDF or ZIP.
- **Web apps** — ask Golu (Web App Maker skill) to build a small
  learning web app or game. It is one self-contained HTML file, saved
  to the Library; tap Open to play it. Results are shared with Golu
  only if you choose (Settings > Web apps). The page runs locally with
  a single bridge call (`window.Golu.sendResult`), so it can never
  reach your API key or app data.
- **Files (your own database)** — folders and sub-folders for your
  PDFs, copied into the app's private storage. Export / Import as JSON
  (list only), PDF or ZIP (ZIP includes the actual files).
- **Skills** — custom system prompts. Built in: Golu Tutor, Quiz Maker,
  Flashcard Maker, One Liner Maker, Questions Asker, Web App Maker,
  Notes Maker. Make your own and pick several per chat.
- **Memory** — facts Golu remembers about you. When enabled they are
  added to chat and Talk prompts; Golu also saves durable facts you
  share in Chat himself. Export / Import as JSON, PDF or ZIP.
- **Review, Stats, Doubts, Flashcards, Reminders** — spaced-revision
  bank from wrong quiz answers, study streak and accuracy, every doubt
  saved by topic, a tap-to-flip flashcards player, and all reminders
  with exact-alarm status.
- **Backup & Restore** — in Settings: one ZIP with everything (chats,
  library, files, skills, memory, settings, avatar, API keys). Keep
  backup files private — the Gemini API key is included so a restore
  works straight away.
- **Settings** — Gemini API keys, three model slots (agent, delegate
  for Talk Live tasks, helper) from your saved model list, appearance
  (night mode, accent colour), web-app result sharing, reminders,
  backup & restore, data wipe. There is no buddy/avatar section: the
  avatar is edited by asking.

## Data & privacy

- Three separate on-device databases: `golu_user.db` (your folders +
  files), `golu_ai.db` (the Library), `golu_app.db` (chats, messages,
  skills, memory). Deleting a chat never deletes Library items.
- Only your messages and attached files are sent to Gemini in Chats,
  and your voice is streamed to Gemini Live only while a Talk session
  is running. The API key is stored in SharedPreferences on the device.

## Tech notes

- Native Android, Java, no AndroidX, no third-party dependencies:
  platform APIs + `org.json` + `HttpURLConnection` only. All UI is
  built in code.
- Chats: `POST https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent`
  with `systemInstruction` and `inlineData` parts for attachments.
- Talk: Gemini Live over a hand-written WebSocket client (SSLSocket,
  masked frames) — mic PCM16 16 kHz up, PCM16 24 kHz down, function
  calling for avatar edits, app settings, reminders and delegated
  tasks. No WebSocket library.
- The 3D avatar is procedural OpenGL ES 2.0 (spheres/cylinders/cones/
  tori assembled in code, ~30 fps cap) — no model assets, low RAM.
- Launcher icon is a vector drawable (no PNGs in the repo).

## Build the APK

Every push to `main` runs GitHub Actions, builds the APK and publishes
it to the release tagged `golu-latest`:

```
https://github.com/sp-dev-22/my-pet-golu/releases/download/golu-latest/Golu.apk
```

Local build:

```bash
gradle assembleDebug
# app/build/outputs/apk/debug/app-debug.apk
```

The app is locked to portrait mode. Permissions: internet (Gemini),
microphone (Talk Live), vibration (touch feedback), notifications
(study reminder).

## License

Golu Study Buddy is licensed under the PolyForm Noncommercial License
1.0.0 — see [LICENSE](LICENSE). Copyright 2026 Somdatt Prajapat.

Noncommercial use only. Any commercial use requires permission from the
copyright holder.
