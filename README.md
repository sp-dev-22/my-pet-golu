# Golu Study Buddy

**Version 0.10.0** — your study buddy, now with a real 3D avatar and
live voice talk.

New in 0.10.0: **3D avatar** (a procedural OpenGL character — no model
files, no libraries — shown on Home, in Chats and in Talk; it blinks,
listens, thinks and lip-syncs while speaking), **Talk is live voice
only** (Gemini Live API: just talk, interrupt any time, live transcript
on screen; the old turn-based Talk with its Normal/Quiz/Q&A types is
removed), **edit the avatar by asking** (no buddy-settings screen —
say or type "baal neele kar do", "topi pehna do", "tumhara naam Chintu
kar do" in Chats or Talk and the avatar changes at once; name, hair
style/colour, body colour, clothes style/colour, hat, glasses,
accessory, background and live voice preset are all editable),
**voice actions** (in Talk the buddy can change safe app settings by
voice — accent, night mode, memory, models, daily reminder — set
reminders, and delegate bigger study tasks like quizzes and notes to
another model, then explain the result aloud). Removed: Pomodoro
timer, home banner, old buddy look panel and old Talk system. Your
existing chats, library, files, skills, memory and API keys are kept;
your old buddy look is migrated to the 3D avatar once.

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

- **Home** — the 3D buddy above the navigation buttons. Tap him and he
  jumps happily. His look is changed by asking in Chats or Talk, never
  from a panel here.
- **Chats (AI agent)** — multiple chats with Gemini, the 3D avatar
  above the messages. Each chat has its own model, API key and one or
  more skills (system prompts, combined when calling Gemini). Attach up
  to 10 files at once from your folders and the Library. Ask for an
  avatar change right in the chat ("kapde laal kar do", "chashma pehna
  do", "ladki ban jao") and it applies immediately. AI voice is always
  off here. Long-press a message to copy, edit, regenerate, save to the
  Library, delete, or select several pairs to delete at once.
- **Talk (Live)** — one live voice conversation with the buddy over the
  Gemini Live API (`gemini-3.8-live`). Tap Start and talk naturally;
  you can interrupt him mid-sentence. The avatar lip-syncs from the
  real audio and a live transcript runs below. By voice you can edit
  the avatar, change safe app settings, set reminders, and ask for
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
