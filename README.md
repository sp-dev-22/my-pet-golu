# Golu Study Buddy

**Version 0.12.0** — Themes & wallpapers, per-task AI models,
Files Manager AI, Live volume slider + barge-in, Play tap-to-speak.

New in 0.12.0: **Themes** (Home > Themes, mini live previews of
Chats/Talk/Live/Play) replaces the accent-colour picker. **Preset
colour wallpapers** per chat (palette button in the chat header),
new-chat default, Talk, Live and Play; each place's colours derive
from its wallpaper (SP Launcher logic), neutral = no wallpaper.
**Status bar** matches the theme with correct icon contrast.
**Stats, Doubts, Revision** moved from Library to Home ("Review"
renamed "Revision"). **Per-task AI model + API key** for Chats,
Talk, Live, Memory Builder, Library Manager and the new **Files
Manager AI** — Library/Files AI read **titles only**, never file
contents. **Schedule system instructions** are shown in Settings
with edit + reset-to-default, and AI-scheduled messages are
composed by Golu (never a copy of your instruction); manual
schedules stay exact-text. **Memory Builder** dedupes against
existing memory. **Live** is louder with a top-down volume slider
(auto-hides in 3s) and barge-in stops Golu when you speak.
**Play** mic is tap-to-speak (no auto mic) with a listen on/off
toggle; silence turns the mic off by itself.

New in 0.11.1: **Chat header** is two lines — chat title only on
line 1 (single line, ellipsised when long, no word-wrap fragments),
model / skill / API chips on line 2. **Empty-state fix:** the
message composer (and Talk/Play mic, Live controls) always stays
pinned to the bottom; empty-state text centres in the remaining
space. **Logo placement:** the Jarvis logo strip is at the very
top, full width, centred in the top-10% strip on Chat, Chats,
Talk, Live and Play, with the header below it — no overlap.
**Voice notes:** a code-drawn note icon on each voice-note widget
toggles show/hide text; long-press now opens a menu (copy,
delete, and the other message actions in Chats) instead of
revealing text. **Live volume:** playback routes as media/speech
to the loudspeaker at full track volume with ~1.8x soft-limited
gain (no harsh clipping), instead of the quiet voice-call route.
**Play:** no default quiz — Play asks you to choose a premade quiz
from the Library and runs that quiz offline by voice (tap
fallback, score); with no Library quiz it shows an empty state
guiding you to the Library. The old SRS/built-in default quiz is
gone. **Settings:** the Reminder section and scheduled-message
management are removed; **Schedules** is a separate Home button
opening its own screen to list, view and cancel scheduled
messages (notifications and Direct Notification Reply unchanged).
**Manual schedules:** on the Schedules screen, **New scheduled
message** lets you write one yourself - date picker, time picker
and message text - and it is delivered exactly as typed, with no
AI rewriting; tap any schedule (or its Edit button) to change its
message/date/time in a prefilled form, or cancel it.
**AI-scheduled messages** are now composed by Golu himself as the
message to deliver at that time - "5 baje yaad dilana ki RRB form
bharna hai" arrives as "Bhai! 5 baj gaye hain, RRB form bhar diya
kya? Aapne isi samay yaad dilane ko bola tha.", never your raw
instruction or meta text like 'Prompt for messages - "..."'
(Chats, Talk and Live; a code-side guard also strips such meta
prefixes if a model still sends one). Existing chats, library,
files, skills, memory, API keys, schedules and backup format are
kept (manual/AI source is one optional new field old backups
simply do not have).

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
voice-note widgets, text hidden behind the note icon; **Live** —
Gemini Live realtime conversation with auto task triggers
(delegate tasks, safe settings changes, reminders, scheduled
messages); **Play** — offline voice quiz on a premade quiz you
choose from the Library (0.11.1), tap-options fallback, score at
the end. A strict mic
state machine (Idle → Listening → Processing → Speaking, mic fully
off while Golu speaks) fixes the old mic on/off-by-itself problem —
phone test pending. **Voice notes in Chats:** record and send, the
audio goes to Gemini; Golu's replies can be voice-note widgets too
(no audio file — play reads the hidden text via TTS; the note
icon shows/hides the text, long-press opens the message menu). **Scheduled messages:** "5 baje yaad dilana RRB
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
  Reminders, Schedules, Settings).
- **Chats (AI agent)** — multiple chats with Gemini, the Jarvis logo
  at the very top. Each chat has its own model, API key and one or
  more skills (system prompts, combined when calling Gemini). Attach up
  to 10 files at once from your folders and the Library. Ask for a
  logo change right in the chat ("logo neela kar do", "orbit style
  lagao") and it applies immediately. Record voice notes with the mic
  button; turn "Voice reply" on and answers arrive as voice notes. Long-press a message to copy, edit, regenerate, save to the
  Library, delete, or select several pairs to delete at once.
- **Talk** — voice-to-voice only: tap the mic, speak, Golu answers
  aloud; the conversation shows as voice-note widgets (note icon
  shows/hides the text, long-press for copy/delete).
- **Play** — choose a premade quiz from the Library, then answer by
  voice or tap, fully offline, with score at the end. No default
  quiz: with no Library quiz, Play guides you to the Library.
- **Schedules** — every pending scheduled message. Write one
  yourself with **New scheduled message** (date + time + message,
  delivered exactly as typed), tap a schedule to edit it, or cancel
  it. Schedules can also be made by asking in Chats, Talk or Live,
  where Golu composes the delivery message himself instead of
  echoing your instruction; at the set time the message lands in
  chat with a notification you can reply to directly.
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
  (night mode, accent colour), web-app result sharing, Jarvis logo
  controls, auto backup, system alerts, backup & restore, data
  wipe. Reminders and Schedules live on Home, not in Settings.
  There is no buddy/avatar section: the logo is edited by asking.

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
