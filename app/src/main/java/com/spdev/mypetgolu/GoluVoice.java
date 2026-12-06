package com.spdev.mypetgolu;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * One helper for Golu's voice: TextToSpeech (with utterance callbacks for
 * lip-sync) and SpeechRecognizer. Activities create it, use it and shut
 * it down in onDestroy. All callbacks arrive on the main thread.
 */
public class GoluVoice {

    public interface TtsListener {
        void onStart(String utteranceId);

        void onDone(String utteranceId);

        void onError(String utteranceId);
    }

    public interface SttListener {
        void onResult(String text);

        void onError(String message);
    }

    public interface ReadyListener {
        void onReady(boolean hindiAvailable);
    }

    private final Context ctx;
    private final Handler main = new Handler(Looper.getMainLooper());
    private TextToSpeech tts;
    private boolean ttsReady = false;
    private boolean hindiAvailable = false;
    private TtsListener ttsListener;
    private ReadyListener readyListener;
    /** The locale TTS was last set to (initTts / setTtsLanguage). */
    private Locale ttsLocale;

    private SpeechRecognizer recognizer;
    private SttListener sttListener;
    private boolean listening = false;
    /**
     * True once onReadyForSpeech arrived for the current pass. A pass
     * whose recognizer never becomes ready (service died, slow bind)
     * would otherwise leave {@link #listening} true forever with a dead
     * mic and the Mic button stuck on "Listening…" - the watchdog below
     * ends such a pass with an error instead (see armSttWatchdog).
     */
    private boolean sttReady = false;
    /** Fires when a pass never becomes ready; cleared on every pass end. */
    private Runnable sttWatchdog;
    // Session id, bumped every time the recognizer is destroyed: a
    // destroyed recognizer can still deliver one late onError/onResults,
    // and without this the stale callback would land on the NEW pass's
    // listener and kill the mic.
    private int sttSession = 0;

    public GoluVoice(Context ctx) {
        this.ctx = ctx.getApplicationContext();
    }

    // ------------------------------------------------------------------- TTS

    public void initTts(final Locale locale, ReadyListener ready) {
        this.readyListener = ready;
        this.ttsLocale = locale;
        tts = new TextToSpeech(ctx, new TextToSpeech.OnInitListener() {
            @Override
            public void onInit(int status) {
                if (status != TextToSpeech.SUCCESS) {
                    ttsReady = false;
                    postReady(false);
                    return;
                }
                ttsReady = true;
                int res = tts.setLanguage(locale);
                hindiAvailable = res != TextToSpeech.LANG_MISSING_DATA
                        && res != TextToSpeech.LANG_NOT_SUPPORTED;
                if (!hindiAvailable) tts.setLanguage(Locale.US);
                // rate + voice + pitch from Settings (a manual voice pick
                // wins over the gender auto-pick until reset - see
                // applyVoiceSettings)
                applyVoiceSettings();
                tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override
                    public void onStart(final String id) {
                        postTtsStart(id);
                    }

                    @Override
                    public void onDone(final String id) {
                        postTtsDone(id);
                    }

                    @Override
                    public void onError(final String id) {
                        postTtsError(id);
                    }
                });
                postReady(hindiAvailable);
            }
        });
    }

    public void setTtsListener(TtsListener l) {
        this.ttsListener = l;
    }

    public boolean isTtsReady() {
        return ttsReady;
    }

    public void setTtsLanguage(Locale locale) {
        if (ttsReady && tts != null) {
            this.ttsLocale = locale;
            int res = tts.setLanguage(locale);
            hindiAvailable = res != TextToSpeech.LANG_MISSING_DATA
                    && res != TextToSpeech.LANG_NOT_SUPPORTED;
            if (!hindiAvailable) tts.setLanguage(Locale.US);
            // setLanguage can reset the voice to the locale default, so
            // re-apply the full voice setup after every language change
            applyVoiceSettings();
        }
    }

    // ------------------------------------------- voice for the buddy's gender
    // TTS engines expose no gender flag on a Voice - the name is all there
    // is ("...female...", "...woman..."). A girl buddy gets a female-named
    // voice when the phone has one; a boy buddy keeps the default voice.

    /** Name fragments that mark a TTS voice as female-sounding. */
    private static final String[] FEMALE_NAME_MARKERS = {
            "female", "femme", "woman", "girl", "lady", "fema"
    };

    private static boolean isFemaleNamed(String name) {
        if (name == null) return false;
        String lower = name.toLowerCase(Locale.US);
        for (String m : FEMALE_NAME_MARKERS) {
            if (lower.contains(m)) return true;
        }
        return false;
    }

    /**
     * The best female voice on this phone, or null when there is none.
     * Prefers the TTS language's voices (Hindi by default), then Hindi,
     * then English, then any other female-named voice - so a Hindi buddy
     * gets a hi-IN female voice first and an en-IN one only when no
     * Hindi female voice exists.
     */
    static Voice pickFemaleVoice(Set<Voice> voices, Locale preferred) {
        if (voices == null || voices.isEmpty()) return null;
        String prefLang = preferred == null ? "hi" : preferred.getLanguage();
        Voice anyFemale = null;
        Voice hiFemale = null;
        Voice enFemale = null;
        Voice preferredFemale = null;
        for (Voice v : voices) {
            if (v == null || !isFemaleNamed(v.getName())) continue;
            if (anyFemale == null) anyFemale = v;
            Locale vl = v.getLocale();
            String lang = vl == null ? "" : vl.getLanguage();
            if ("hi".equals(lang) && hiFemale == null) hiFemale = v;
            if ("en".equals(lang) && enFemale == null) enFemale = v;
            if (prefLang.equals(lang) && preferredFemale == null) preferredFemale = v;
        }
        if (preferredFemale != null) return preferredFemale;
        if (hiFemale != null) return hiFemale;
        if (enFemale != null) return enFemale;
        return anyFemale;
    }

    /**
     * Picks the TTS voice (and pitch) for the buddy's current gender.
     * Girl: a female voice when the phone has one, at the normal pitch;
     * when no female voice exists the current voice stays and the pitch
     * goes slightly higher (1.3) so she still sounds different. Boy:
     * the default voice at the normal pitch (1.15) - the behaviour
     * before v0.9.3. A pitch the user picked in Settings (v0.9.4)
     * overrides the auto pitch on every path. Safe to call any time
     * TTS is ready (init, language change, returning to Talk after the
     * gender changed in the Buddy panel); a no-op when TTS is not
     * ready yet. Never touches STT.
     */
    public void applyGenderVoice() {
        if (!ttsReady || tts == null) return;
        float manualPitch = Prefs.getTtsPitch(ctx);
        boolean girl = Prefs.getGender(ctx) == 1;
        if (!girl) {
            try {
                tts.setVoice(null); // back to the default voice
            } catch (Exception ignored) {
            }
            tts.setPitch(manualPitch > 0 ? manualPitch : 1.15f);
            return;
        }
        Voice female = null;
        try {
            female = pickFemaleVoice(tts.getVoices(), ttsLocale);
        } catch (Exception ignored) {
            // some engines throw from getVoices(): fall through to the pitch fallback
        }
        if (female != null) {
            try {
                tts.setVoice(female);
            } catch (Exception ignored) {
            }
            tts.setPitch(manualPitch > 0 ? manualPitch : 1.15f);
        } else {
            tts.setPitch(manualPitch > 0 ? manualPitch : 1.3f);
        }
    }

    /**
     * Applies the full voice setup from Settings: speech rate, then the
     * voice - a manually picked voice wins over the gender auto-pick
     * until the user resets it in Settings - then the pitch. Called on
     * TTS init, on language change, and when Talk resumes (gender or
     * Settings may have changed while it sat in the back stack). When
     * the picked voice is gone (engine uninstalled / voice data wiped)
     * it falls back to the gender auto-pick instead of staying silent.
     * Safe any time TTS is ready; a no-op otherwise. Never touches STT.
     */
    public void applyVoiceSettings() {
        if (!ttsReady || tts == null) return;
        tts.setSpeechRate(Prefs.getTtsRate(ctx));
        String manual = Prefs.getTtsVoiceName(ctx);
        if (manual != null && !manual.isEmpty()) {
            Voice picked = null;
            try {
                picked = findVoiceByName(tts.getVoices(), manual);
            } catch (Exception ignored) {
                // some engines throw from getVoices(): fall through to auto
            }
            if (picked != null) {
                try {
                    tts.setVoice(picked);
                } catch (Exception ignored) {
                }
                float pitch = Prefs.getTtsPitch(ctx);
                tts.setPitch(pitch > 0 ? pitch : 1.15f);
                return;
            }
        }
        applyGenderVoice();
    }

    /** First voice in the set whose name matches, or null. */
    static Voice findVoiceByName(Set<Voice> voices, String name) {
        if (voices == null || name == null || name.isEmpty()) return null;
        for (Voice v : voices) {
            if (v != null && name.equals(v.getName())) return v;
        }
        return null;
    }

    // -------------------------------------------- listing voices (Settings)

    public interface VoiceListListener {
        void onVoices(List<Voice> voices);
    }

    /**
     * Lists the device's TTS voices for the Settings picker, delivered
     * on the main thread. Filtered to the current TTS language (Hindi
     * first); when the engine has no voice in that language at all,
     * every voice is returned so the picker is never empty. The
     * temporary engine is shut down before the callback runs. Never
     * touches STT.
     */
    public static void listVoices(final Context context, final Locale preferred,
                                  final VoiceListListener listener) {
        final Context appCtx = context.getApplicationContext();
        final Handler mainHandler = new Handler(Looper.getMainLooper());
        final TextToSpeech[] holder = new TextToSpeech[1];
        holder[0] = new TextToSpeech(appCtx, new TextToSpeech.OnInitListener() {
            @Override
            public void onInit(int status) {
                final List<Voice> out = new ArrayList<>();
                if (status == TextToSpeech.SUCCESS && holder[0] != null) {
                    try {
                        holder[0].setLanguage(preferred);
                        out.addAll(filterVoices(holder[0].getVoices(), preferred));
                    } catch (Exception ignored) {
                    }
                }
                try {
                    if (holder[0] != null) holder[0].shutdown();
                } catch (Exception ignored) {
                }
                holder[0] = null;
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (listener != null) listener.onVoices(out);
                    }
                });
            }
        });
    }

    /**
     * Voices in the preferred language, sorted by name; every voice
     * when none matches the language, so the picker is never empty.
     */
    static List<Voice> filterVoices(Set<Voice> voices, Locale preferred) {
        List<Voice> out = new ArrayList<>();
        if (voices == null) return out;
        String prefLang = preferred == null ? "hi" : preferred.getLanguage();
        List<Voice> all = new ArrayList<>();
        for (Voice v : voices) {
            if (v == null) continue;
            all.add(v);
            Locale vl = v.getLocale();
            if (vl != null && prefLang.equals(vl.getLanguage())) out.add(v);
        }
        if (out.isEmpty()) out.addAll(all);
        Collections.sort(out, new Comparator<Voice>() {
            @Override
            public int compare(Voice a, Voice b) {
                String na = a.getName() == null ? "" : a.getName();
                String nb = b.getName() == null ? "" : b.getName();
                int c = na.compareToIgnoreCase(nb);
                if (c != 0) return c;
                String la = a.getLocale() == null ? "" : a.getLocale().toString();
                String lb = b.getLocale() == null ? "" : b.getLocale().toString();
                return la.compareToIgnoreCase(lb);
            }
        });
        return out;
    }

    /** Speaks, replacing anything currently spoken. */
    public void speak(String text, String utteranceId) {
        if (!ttsReady || tts == null) return;
        String clean = cleanForSpeech(text);
        if (clean.isEmpty()) {
            // nothing speakable: still report completion so callers that
            // wait for onDone (e.g. Talk) move on instead of hanging
            postTtsDone(utteranceId);
            return;
        }
        tts.speak(clean, TextToSpeech.QUEUE_FLUSH, null, utteranceId);
    }

    /** Queues speech after anything currently spoken. */
    public void speakQueued(String text, String utteranceId) {
        if (!ttsReady || tts == null) return;
        String clean = cleanForSpeech(text);
        if (clean.isEmpty()) {
            postTtsDone(utteranceId);
            return;
        }
        tts.speak(clean, TextToSpeech.QUEUE_ADD, null, utteranceId);
    }

    /**
     * Strips markdown / formatting artefacts from text before it is spoken,
     * so the TTS engine reads clean natural sentences instead of saying
     * "star star" or "hash" for **bold** or ## headers. Displayed text is
     * never touched - only the spoken copy goes through here.
     */
    public static String cleanForSpeech(String text) {
        if (text == null) return "";
        String s = text;
        // markdown links [text](url) -> text
        s = s.replaceAll("\\[([^\\]]+)\\]\\([^\\)]+\\)", "$1");
        // ## headers -> plain text
        s = s.replaceAll("(?m)^\\s{0,3}#{1,6}\\s*", "");
        // **bold**, __bold__, *italic*, _italic_, `code` -> inner text
        s = s.replaceAll("\\*\\*(.*?)\\*\\*", "$1");
        s = s.replaceAll("__(.*?)__", "$1");
        s = s.replaceAll("\\*(.*?)\\*", "$1");
        s = s.replaceAll("_(.*?)_", "$1");
        s = s.replaceAll("`{1,3}(.*?)`{1,3}", "$1");
        // any stray formatting characters left over
        s = s.replace("*", "").replace("#", "").replace("`", "").replace("_", "");
        // "%" is spoken as "percent" ("50%" -> "50 percent")
        s = s.replace("%", " percent ");
        // bullet markers at line starts
        s = s.replaceAll("(?m)^\\s*[-\\u2022]\\s+", "");
        // collapse whitespace and line breaks into single spaces
        s = s.replaceAll("\\s+", " ");
        return s.trim();
    }

    public void stopTts() {
        if (tts != null) tts.stop();
    }

    public void shutdownTts() {
        if (tts != null) {
            tts.stop();
            tts.shutdown();
            tts = null;
        }
        ttsReady = false;
    }

    private void postReady(final boolean hindi) {
        main.post(new Runnable() {
            @Override
            public void run() {
                if (readyListener != null) readyListener.onReady(hindi);
            }
        });
    }

    private void postTtsStart(final String id) {
        main.post(new Runnable() {
            @Override
            public void run() {
                if (ttsListener != null) ttsListener.onStart(id);
            }
        });
    }

    private void postTtsDone(final String id) {
        main.post(new Runnable() {
            @Override
            public void run() {
                if (ttsListener != null) ttsListener.onDone(id);
            }
        });
    }

    private void postTtsError(final String id) {
        main.post(new Runnable() {
            @Override
            public void run() {
                if (ttsListener != null) ttsListener.onError(id);
            }
        });
    }

    // ------------------------------------------------------------------- STT

    public static boolean isSttAvailable(Context c) {
        return SpeechRecognizer.isRecognitionAvailable(c);
    }

    public boolean isListening() {
        return listening;
    }

    /**
     * One single-shot listen pass: the recognizer runs once and stops.
     * A result ends the pass; silence / no-match / any error also ends
     * it (onError). Nothing here ever restarts listening - a new pass
     * needs a fresh user tap, via startListening.
     */
    public void startListening(String languageTag, SttListener listener) {
        // reset first: a stale recognizer from an earlier pass can still
        // deliver late errors that would fight the new session
        cancelListening();
        this.sttListener = listener;
        if (!isSttAvailable(ctx)) {
            postSttError("Speech recognition is not available on this device.");
            return;
        }
        ensureRecognizer();
        if (recognizer == null) {
            // createSpeechRecognizer can return null when no recognition
            // service is available: report it instead of leaving the Mic
            // button stuck on "Listening…" with a dead mic
            postSttError("Speech recognition is not available on this device.");
            return;
        }
        beginListening(languageTag);
    }

    /** Creates the recognizer (once) and wires its listener. */
    private void ensureRecognizer() {
        if (recognizer != null) return;
        final int mySession = sttSession;
        recognizer = SpeechRecognizer.createSpeechRecognizer(ctx);
        if (recognizer == null) return; // no service: startListening reports it
        recognizer.setRecognitionListener(new RecognitionListener() {
            @Override
            public void onReadyForSpeech(Bundle params) {
                if (mySession != sttSession) return;
                listening = true;
                // the pass is genuinely live now: the watchdog stands down
                sttReady = true;
                cancelSttWatchdog();
            }

            @Override
            public void onBeginningOfSpeech() {
                if (mySession != sttSession) return;
            }

            @Override
            public void onRmsChanged(float rmsdB) {
            }

            @Override
            public void onBufferReceived(byte[] buffer) {
            }

            @Override
            public void onEndOfSpeech() {
                if (mySession != sttSession) return;
                listening = false;
            }

            @Override
            public void onError(int error) {
                if (mySession != sttSession) return;
                listening = false;
                cancelSttWatchdog();
                // Single-shot: every error ends the pass. No restart -
                // the user taps Mic again for the next pass.
                // SPEECH_TIMEOUT is its own message (not NOMATCH): it
                // means the user never started speaking before the
                // recognizer gave up, so Talk can tell them to speak
                // right after tapping Mic instead of staying silent.
                if (error == SpeechRecognizer.ERROR_NO_MATCH) {
                    postSttError("NOMATCH");
                } else if (error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                    postSttError("TIMEOUT");
                } else if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                    postSttError("Microphone permission needed.");
                } else if (error == SpeechRecognizer.ERROR_CLIENT
                        || error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) {
                    postSttError("BUSY");
                } else {
                    postSttError("Mic error, please try again.");
                }
            }

            @Override
            public void onResults(Bundle results) {
                if (mySession != sttSession) return;
                listening = false;
                cancelSttWatchdog();
                ArrayList<String> list = results.getStringArrayList(
                        SpeechRecognizer.RESULTS_RECOGNITION);
                if (list == null || list.isEmpty()) {
                    postSttError("NOMATCH");
                    return;
                }
                postSttResult(list.get(0));
            }

            @Override
            public void onPartialResults(Bundle partialResults) {
            }

            @Override
            public void onEvent(int eventType, Bundle params) {
            }
        });
    }

    /**
     * Starts one listen pass with long silence windows (fewer early cutoffs).
     * The COMPLETE_SILENCE window is generous on purpose: it is the
     * recognizer's tolerance for silence, so a slow speaker - or one who
     * pauses mid-sentence - is not cut off after 1-2 s. (The wait for the
     * user to START speaking is the recognition service's own timeout and
     * no EXTRA_* value extends it, so a pass that ends before any speech
     * is reported as TIMEOUT and Talk tells the user to speak right
     * after tapping Mic.) POSSIBLY_COMPLETE stays shorter so a finished
     * sentence still returns its result promptly.
     */
    private void beginListening(String languageTag) {
        if (recognizer == null) {
            postSttError("Speech recognition is not available on this device.");
            return;
        }
        if (listening) {
            // already listening: a second startListening would go BUSY
            // and kill the live pass
            return;
        }
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag);
        i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3);
        // wait longer before deciding the user has stopped speaking
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 10000);
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 5000);
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 1500);
        try {
            recognizer.startListening(i);
            listening = true;
            sttReady = false;
            // if onReadyForSpeech never arrives the pass is wedged: the
            // watchdog ends it with an error instead of leaving
            // listening=true forever with a dead mic
            armSttWatchdog();
        } catch (Exception e) {
            listening = false;
            postSttError("Could not start listening.");
        }
    }

    /**
     * Ends the current pass with an error when the recognizer never
     * became ready (no onReadyForSpeech within 6 s of startListening).
     * A service bind is normally well under a second, so 6 s means the
     * pass is genuinely stuck. Never restarts anything - the user taps
     * Mic again for the next pass.
     */
    private void armSttWatchdog() {
        cancelSttWatchdog();
        final int mySession = sttSession;
        sttWatchdog = new Runnable() {
            @Override
            public void run() {
                if (mySession != sttSession) return;
                if (!listening || sttReady) return;
                cancelListening();
                postSttError("Mic didn't start - tap Mic again.");
            }
        };
        main.postDelayed(sttWatchdog, 6000);
    }

    private void cancelSttWatchdog() {
        if (sttWatchdog != null) {
            main.removeCallbacks(sttWatchdog);
            sttWatchdog = null;
        }
    }

    /**
     * Stops listening and destroys the recognizer. Destroying (not just
     * cancel()) is deliberate: a cancelled recognizer can still deliver a
     * late onError, and that stale callback would break the NEXT pass.
     * The next startListening call creates a fresh recognizer, so every
     * pass starts from a clean state.
     */
    public void cancelListening() {
        sttSession++;
        cancelSttWatchdog();
        sttReady = false;
        if (recognizer != null) {
            try {
                recognizer.cancel();
            } catch (Exception ignored) {
            }
            try {
                recognizer.destroy();
            } catch (Exception ignored) {
            }
            recognizer = null;
        }
        listening = false;
    }

    public void destroyStt() {
        cancelListening();
    }

    private void postSttResult(final String text) {
        main.post(new Runnable() {
            @Override
            public void run() {
                if (sttListener != null) sttListener.onResult(text);
            }
        });
    }

    private void postSttError(final String msg) {
        main.post(new Runnable() {
            @Override
            public void run() {
                if (sttListener != null) sttListener.onError(msg);
            }
        });
    }

    /** Shuts down both TTS and STT. Call from onDestroy. */
    public void shutdownAll() {
        destroyStt();
        shutdownTts();
    }
}
