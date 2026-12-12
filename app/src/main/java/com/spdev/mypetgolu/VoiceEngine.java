package com.spdev.mypetgolu;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * VoiceEngine: one strict voice state machine shared by TalkActivity
 * (voice-to-voice chat) and PlayActivity (offline voice quiz).
 *
 * States, and the only legal moves between them:
 *
 *     IDLE --startListening()--> LISTENING --stop / end of speech-->
 *     PROCESSING --result or error--> IDLE
 *     IDLE --speak()--> SPEAKING --done / stopSpeaking()--> IDLE
 *
 * Rules that keep the mic and the speaker from ever fighting:
 *  - startListening() is ignored unless the engine is IDLE, so a
 *    double tap (or a tap while TTS is talking) can never open a
 *    second recognizer session.
 *  - speak() first cancels and destroys any live recognizer session,
 *    so the microphone is fully OFF while TTS speaks. The engine can
 *    therefore never hear its own voice and self-trigger.
 *  - Exactly one SpeechRecognizer exists at a time. After ANY
 *    recognition error the recognizer is destroyed and a fresh one is
 *    created for the next session (this is what clears the classic
 *    ERROR_RECOGNIZER_BUSY / stuck-session state on cheap phones).
 *  - Every session carries a generation number; late callbacks from a
 *    destroyed session are dropped.
 *  - Watchdogs bound every phase: a listening session that never ends
 *    is stopped, a processing phase that never delivers is failed,
 *    and a TTS utterance that never finishes is force-completed, so
 *    the UI can never wedge in a non-IDLE state.
 *
 * Recognition is Hindi first (hi-IN, with en-IN as an additional
 * language where the recognizer supports it). If the phone reports
 * a language pack missing/unavailable, the session is retried
 * automatically: en-IN next, and - crucially - if on-device
 * (offline) recognition was requested, the offline preference is
 * then dropped and hi-IN/en-IN are retried online, exactly the
 * configuration Talk/Chats use. A phone with no downloaded offline
 * Hindi pack therefore no longer reports a false "voice pack nahi
 * hai" while the same mic works everywhere else in the app; that
 * message only appears after every language, offline and online,
 * has genuinely failed. setPreferOffline(true) merely asks the
 * recognizer to prefer on-device recognition first.
 *
 * setNoSpeechTimeoutMs(ms) optionally bounds silence: if no speech
 * is detected within that window the mic turns itself off and the
 * engine returns to IDLE with a friendly error (Play uses it, so a
 * tap-to-speak session never hangs open).
 *
 * TTS picks hi-IN when the text contains Devanagari and en-IN
 * otherwise (Roman Hinglish reads far better with an Indian-English
 * voice than with a Hindi one), falling back to the device default
 * when a voice is missing. Long text is split into sentence chunks
 * under the TTS input limit and queued; onSpeakingDone fires once,
 * after the last chunk.
 *
 * All public methods may be called from any thread; work is posted
 * to the main thread (SpeechRecognizer requires it) and every
 * Listener callback is delivered on the main thread.
 */
public class VoiceEngine {

    public static final int STATE_IDLE = 0;
    public static final int STATE_LISTENING = 1;
    public static final int STATE_PROCESSING = 2;
    public static final int STATE_SPEAKING = 3;

    public interface Listener {
        /** STATE_* changed. */
        void onState(int state);

        /** Live partial transcript while listening (may be ""). */
        void onPartial(String text);

        /** Final recognised text. Engine is IDLE when this fires. */
        void onResult(String text);

        /** Friendly, speakable error. Engine is IDLE when this fires. */
        void onError(String message);

        /** Mic / voice level 0..1 for the logo waves. */
        void onLevel(float level);

        /** TTS finished (or was stopped). Engine is IDLE. */
        void onSpeakingDone();
    }

    // Watchdog bounds. Generous on purpose: slow phones and slow
    // networks should finish normally long before these fire.
    private static final long LISTEN_TIMEOUT_MS = 30000L;
    private static final long PROCESS_TIMEOUT_MS = 8000L;
    private static final long STOP_RESULT_TIMEOUT_MS = 5000L;
    private static final int TTS_CHUNK_CHARS = 1500;

    // SpeechRecognizer error codes that only exist as constants on
    // newer APIs (language errors: API 31). Literals keep minSdk 21.
    private static final int ERR_LANGUAGE_NOT_SUPPORTED = 12;
    private static final int ERR_LANGUAGE_UNAVAILABLE = 13;

    private final Context appContext;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());

    private int state = STATE_IDLE;
    private boolean shutdown = false;
    private boolean preferOffline = false;
    /** Offline preference for the current session; dropped on fallback. */
    private boolean sessionPreferOffline = false;
    private boolean offlineFallbackTried = false;
    /** 0 = disabled; see setNoSpeechTimeoutMs. */
    private long noSpeechTimeoutMs = 0L;
    private boolean speechDetected = false;

    // ---- recognizer session ----
    private SpeechRecognizer recognizer;
    private int listenGeneration = 0;
    private String listenLanguage = "hi-IN";
    private boolean languageFallbackTried = false;
    private String lastPartial = "";
    private float smoothedLevel = 0f;

    // ---- TTS ----
    private TextToSpeech tts;
    private boolean ttsReady = false;
    private boolean ttsFailed = false;
    private int speakGeneration = 0;
    private String pendingSpeakText;
    private Runnable pendingSpeakDone;
    private Runnable speakingDone;
    private float pitch = 1.0f;
    private float rate = 0.95f;

    private final Runnable listenWatchdog = new Runnable() {
        @Override
        public void run() {
            if (state == STATE_LISTENING) stopListeningInternal();
        }
    };

    /** No speech heard in time: mic off, back to IDLE, friendly error. */
    private final Runnable noSpeechWatchdog = new Runnable() {
        @Override
        public void run() {
            if (state != STATE_LISTENING || speechDetected) return;
            listenGeneration++;
            main.removeCallbacks(listenWatchdog);
            destroyRecognizer();
            setState(STATE_IDLE);
            fireError("Kuch suna nahi. Mic dabakar phir se bolo.");
        }
    };

    private final Runnable processWatchdog = new Runnable() {
        @Override
        public void run() {
            if (state != STATE_PROCESSING) return;
            // The recognizer never delivered. A usable partial is
            // better than an error; otherwise fail cleanly.
            String partial = lastPartial == null ? "" : lastPartial.trim();
            destroyRecognizer();
            setState(STATE_IDLE);
            if (!partial.isEmpty()) {
                fireResult(partial);
            } else {
                fireError("Samajh nahi aaya. Mic dabakar phir se bolo.");
            }
        }
    };

    /** Fake-but-pleasant level pulses while TTS speaks (no mic to read). */
    private final Runnable speakingLevelPulse = new Runnable() {
        private int tick = 0;

        @Override
        public void run() {
            if (state != STATE_SPEAKING) return;
            tick++;
            double wave = 0.55 + 0.35 * Math.sin(tick * 1.7)
                    + 0.10 * Math.sin(tick * 4.3);
            fireLevel((float) Math.max(0.08, Math.min(1.0, wave)));
            main.postDelayed(this, 120L);
        }
    };

    private final Runnable speakingWatchdog = new Runnable() {
        @Override
        public void run() {
            if (state == STATE_SPEAKING) finishSpeaking(true);
        }
    };

    public VoiceEngine(Context context, Listener listener) {
        this.appContext = context.getApplicationContext();
        this.listener = listener;
        initTts();
    }

    // ------------------------------------------------------------ config

    /** Ask the recognizer to prefer on-device (offline) recognition. */
    public void setPreferOffline(boolean prefer) {
        preferOffline = prefer;
    }

    public boolean isPreferOffline() {
        return preferOffline;
    }

    /**
     * If > 0, a listening session in which no speech is detected
     * (no beginning-of-speech, no partial result) within this many
     * milliseconds is cancelled back to IDLE with an error, instead
     * of leaving the mic open. 0 (default) disables it.
     */
    public void setNoSpeechTimeoutMs(long ms) {
        noSpeechTimeoutMs = Math.max(0L, ms);
    }

    public void setPitch(float pitch) {
        this.pitch = Math.max(0.5f, Math.min(2.0f, pitch));
        if (ttsReady && tts != null) tts.setPitch(this.pitch);
    }

    public void setRate(float rate) {
        this.rate = Math.max(0.5f, Math.min(2.0f, rate));
        if (ttsReady && tts != null) tts.setSpeechRate(this.rate);
    }

    public int getState() {
        return state;
    }

    public boolean isSpeaking() {
        return state == STATE_SPEAKING
                || (tts != null && ttsReady && tts.isSpeaking());
    }

    public boolean isListening() {
        return state == STATE_LISTENING || state == STATE_PROCESSING;
    }

    // ---------------------------------------------------------- listening

    /**
     * Opens the mic. Ignored unless IDLE (strict state machine), so
     * callers may wire it straight to a tap handler without guarding.
     */
    public void startListening() {
        post(new Runnable() {
            @Override
            public void run() {
                if (shutdown || state != STATE_IDLE) return;
                if (!hasMicPermission()) {
                    fireError("Microphone permission chahiye. "
                            + "Settings mein mic allow karo.");
                    return;
                }
                if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
                    fireError("Is phone par voice recognition available nahi hai. "
                            + "Option tap karke jawab do.");
                    return;
                }
                languageFallbackTried = false;
                offlineFallbackTried = false;
                sessionPreferOffline = preferOffline;
                listenLanguage = "hi-IN";
                beginListeningSession();
            }
        });
    }

    /**
     * User tapped stop while talking: end capture and deliver whatever
     * was heard (PROCESSING, then onResult / onError). No-op unless
     * LISTENING.
     */
    public void stopListening() {
        post(new Runnable() {
            @Override
            public void run() {
                if (state == STATE_LISTENING) stopListeningInternal();
            }
        });
    }

    /**
     * Silent cancel: mic off, back to IDLE, no result and no error.
     * For onPause and for "tap an option instead" paths.
     */
    public void cancelListening() {
        post(new Runnable() {
            @Override
            public void run() {
                if (state != STATE_LISTENING && state != STATE_PROCESSING) return;
                listenGeneration++;
                main.removeCallbacks(listenWatchdog);
                main.removeCallbacks(processWatchdog);
                main.removeCallbacks(noSpeechWatchdog);
                destroyRecognizer();
                setState(STATE_IDLE);
            }
        });
    }

    private void beginListeningSession() {
        destroyRecognizer();
        lastPartial = "";
        speechDetected = false;
        smoothedLevel = 0f;
        final int gen = ++listenGeneration;
        try {
            recognizer = SpeechRecognizer.createSpeechRecognizer(appContext);
        } catch (Exception e) {
            recognizer = null;
            setState(STATE_IDLE);
            fireError("Voice recognition start nahi ho paya. Phir try karo.");
            return;
        }
        recognizer.setRecognitionListener(new RecognitionListener() {
            @Override
            public void onReadyForSpeech(Bundle params) {
                // mic is live; level callbacks drive the logo
            }

            @Override
            public void onBeginningOfSpeech() {
                if (!isCurrentSession(gen)) return;
                speechDetected = true;
                main.removeCallbacks(noSpeechWatchdog);
            }

            @Override
            public void onRmsChanged(float rmsDb) {
                if (!isCurrentSession(gen) || state != STATE_LISTENING) return;
                // rmsDb is roughly -2 (silence) .. 10 (loud).
                float level = (rmsDb + 2f) / 12f;
                if (level < 0f) level = 0f;
                if (level > 1f) level = 1f;
                smoothedLevel = smoothedLevel * 0.55f + level * 0.45f;
                fireLevel(smoothedLevel);
            }

            @Override
            public void onBufferReceived(byte[] buffer) {
            }

            @Override
            public void onEndOfSpeech() {
                if (!isCurrentSession(gen) || state != STATE_LISTENING) return;
                main.removeCallbacks(listenWatchdog);
                main.removeCallbacks(noSpeechWatchdog);
                setState(STATE_PROCESSING);
                armProcessWatchdog(PROCESS_TIMEOUT_MS);
            }

            @Override
            public void onError(int error) {
                if (!isCurrentSession(gen)) return;
                handleRecognitionError(error);
            }

            @Override
            public void onResults(Bundle results) {
                if (!isCurrentSession(gen)) return;
                String text = firstResult(results);
                main.removeCallbacks(listenWatchdog);
                main.removeCallbacks(processWatchdog);
                main.removeCallbacks(noSpeechWatchdog);
                destroyRecognizer();
                setState(STATE_IDLE);
                if (text != null && !text.trim().isEmpty()) {
                    fireResult(text.trim());
                } else if (lastPartial != null && !lastPartial.trim().isEmpty()) {
                    fireResult(lastPartial.trim());
                } else {
                    fireError("Kuch suna nahi. Mic dabakar phir se bolo.");
                }
            }

            @Override
            public void onPartialResults(Bundle partialResults) {
                if (!isCurrentSession(gen) || state != STATE_LISTENING) return;
                String text = firstResult(partialResults);
                if (text == null) return;
                if (!text.trim().isEmpty()) {
                    speechDetected = true;
                    main.removeCallbacks(noSpeechWatchdog);
                }
                lastPartial = text;
                if (listener != null) listener.onPartial(text);
            }

            @Override
            public void onEvent(int eventType, Bundle params) {
            }
        });

        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, listenLanguage);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, listenLanguage);
        // Let the recognizer also accept English words mid-sentence
        // (Hinglish). Literal key: the constant is not on every API.
        intent.putExtra("android.speech.extra.ADDITIONAL_LANGUAGES",
                new String[]{"en-IN"});
        intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5);
        intent.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE,
                appContext.getPackageName());
        // A little patience for slow speakers, but end the turn once
        // they clearly stop (these are hints; recognizers may ignore).
        intent.putExtra(
                RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS,
                1800L);
        intent.putExtra(
                RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS,
                1400L);
        if (sessionPreferOffline) {
            intent.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true);
        }

        setState(STATE_LISTENING);
        requestAudioFocus();
        try {
            recognizer.startListening(intent);
        } catch (Exception e) {
            destroyRecognizer();
            setState(STATE_IDLE);
            fireError("Mic start nahi ho paya. Phir try karo.");
            return;
        }
        main.removeCallbacks(listenWatchdog);
        main.postDelayed(listenWatchdog, LISTEN_TIMEOUT_MS);
        main.removeCallbacks(noSpeechWatchdog);
        if (noSpeechTimeoutMs > 0) {
            main.postDelayed(noSpeechWatchdog, noSpeechTimeoutMs);
        }
    }

    private void stopListeningInternal() {
        main.removeCallbacks(listenWatchdog);
        main.removeCallbacks(noSpeechWatchdog);
        setState(STATE_PROCESSING);
        armProcessWatchdog(STOP_RESULT_TIMEOUT_MS);
        if (recognizer != null) {
            try {
                recognizer.stopListening();
            } catch (Exception ignored) {
                // watchdog will settle the state
            }
        }
    }

    private void handleRecognitionError(int error) {
        main.removeCallbacks(listenWatchdog);
        main.removeCallbacks(processWatchdog);
        main.removeCallbacks(noSpeechWatchdog);

        // Language-pack ladder, all before bothering the user (the
        // error fires at session start, before they have spoken, so
        // each retry is invisible apart from a brief pause):
        //   hi-IN -> en-IN -> [drop offline] -> hi-IN -> en-IN
        // The offline drop is the Play fix: EXTRA_PREFER_OFFLINE on
        // a phone with no downloaded offline pack makes BOTH
        // languages report unavailable, even though online
        // recognition (Talk/Chats) works fine on the same phone.
        boolean languageError = error == ERR_LANGUAGE_NOT_SUPPORTED
                || error == ERR_LANGUAGE_UNAVAILABLE;
        if (languageError && !languageFallbackTried
                && "hi-IN".equals(listenLanguage)) {
            languageFallbackTried = true;
            listenLanguage = "en-IN";
            beginListeningSession();
            return;
        }
        if ((languageError
                || error == SpeechRecognizer.ERROR_NETWORK
                || error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT)
                && sessionPreferOffline && !offlineFallbackTried) {
            // Offline pack missing (it surfaces as a language error
            // on some phones, a network error on others): retry
            // online from hi-IN, the exact Talk/Chats configuration.
            offlineFallbackTried = true;
            sessionPreferOffline = false;
            languageFallbackTried = false;
            listenLanguage = "hi-IN";
            beginListeningSession();
            return;
        }

        // Recreate-after-error: destroy now, a fresh recognizer is
        // built by the next startListening(). This clears BUSY and
        // other wedged-session states.
        destroyRecognizer();

        // A partial transcript beats an error for the soft failures
        // (the user did say something; the recognizer just gave up).
        String partial = lastPartial == null ? "" : lastPartial.trim();
        boolean soft = error == SpeechRecognizer.ERROR_NO_MATCH
                || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                || error == SpeechRecognizer.ERROR_CLIENT;
        setState(STATE_IDLE);
        if (soft && !partial.isEmpty()) {
            fireResult(partial);
            return;
        }
        fireError(errorMessage(error));
    }

    private String errorMessage(int error) {
        switch (error) {
            case SpeechRecognizer.ERROR_NO_MATCH:
                return "Samajh nahi aaya. Thoda saaf bolkar phir try karo.";
            case SpeechRecognizer.ERROR_SPEECH_TIMEOUT:
                return "Kuch suna nahi. Mic dabakar bolo.";
            case SpeechRecognizer.ERROR_NETWORK:
            case SpeechRecognizer.ERROR_NETWORK_TIMEOUT:
                // Reaching here means the online retry (if any) also
                // failed, so this is a real connectivity problem.
                return "Internet nahi mil raha, isliye sun nahi paya. "
                        + "Connection check karke phir try karo.";
            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS:
                return "Microphone permission chahiye. Settings mein mic allow karo.";
            case SpeechRecognizer.ERROR_RECOGNIZER_BUSY:
                return "Mic busy tha. Ek second ruk kar phir bolo.";
            case SpeechRecognizer.ERROR_AUDIO:
                return "Mic se awaaz nahi aa rahi. Phir try karo.";
            case SpeechRecognizer.ERROR_SERVER:
                return "Voice server busy hai. Thodi der baad phir try karo.";
            case ERR_LANGUAGE_NOT_SUPPORTED:
            case ERR_LANGUAGE_UNAVAILABLE:
                // Only after hi-IN and en-IN failed both offline
                // (when requested) and online: genuinely unavailable.
                return "Voice recognition is phone par available nahi "
                        + "ho paya. Option tap karke jawab do.";
            default:
                return "Sun nahi paya. Mic dabakar phir se bolo.";
        }
    }

    private boolean isCurrentSession(int gen) {
        return !shutdown && gen == listenGeneration
                && (state == STATE_LISTENING || state == STATE_PROCESSING);
    }

    private void destroyRecognizer() {
        if (recognizer == null) return;
        SpeechRecognizer r = recognizer;
        recognizer = null;
        try {
            r.cancel();
        } catch (Exception ignored) {
        }
        try {
            r.destroy();
        } catch (Exception ignored) {
        }
    }

    private static String firstResult(Bundle results) {
        if (results == null) return null;
        ArrayList<String> list = results.getStringArrayList(
                SpeechRecognizer.RESULTS_RECOGNITION);
        if (list == null) return null;
        for (String s : list) {
            if (s != null && !s.trim().isEmpty()) return s;
        }
        return null;
    }

    private void armProcessWatchdog(long ms) {
        main.removeCallbacks(processWatchdog);
        main.postDelayed(processWatchdog, ms);
    }

    private boolean hasMicPermission() {
        if (Build.VERSION.SDK_INT < 23) return true;
        return appContext.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
    }

    // ------------------------------------------------------------- speaking

    /** Speaks text; onSpeakingDone fires when finished or stopped. */
    public void speak(final String text) {
        speak(text, null);
    }

    /**
     * Speaks text and runs onDone (main thread) exactly once when the
     * utterance finishes, is stopped, or fails. Any live mic session
     * is cancelled first: the mic is fully off while TTS speaks, so
     * the engine never hears itself. Calling speak() while already
     * speaking replaces the current utterance (its onDone still runs,
     * so callers waiting on it never hang).
     */
    public void speak(final String text, final Runnable onDone) {
        post(new Runnable() {
            @Override
            public void run() {
                if (shutdown) {
                    if (onDone != null) onDone.run();
                    return;
                }
                String clean = text == null ? "" : text.trim();
                if (clean.isEmpty()) {
                    if (onDone != null) onDone.run();
                    if (listener != null) listener.onSpeakingDone();
                    return;
                }
                // Mic fully off before the speaker opens.
                if (state == STATE_LISTENING || state == STATE_PROCESSING) {
                    listenGeneration++;
                    main.removeCallbacks(listenWatchdog);
                    main.removeCallbacks(processWatchdog);
                    main.removeCallbacks(noSpeechWatchdog);
                    destroyRecognizer();
                }
                // Replace any current utterance, settling its waiter.
                if (state == STATE_SPEAKING) {
                    Runnable previous = speakingDone;
                    speakingDone = null;
                    pendingSpeakText = null;
                    pendingSpeakDone = null;
                    if (tts != null) {
                        try {
                            tts.stop();
                        } catch (Exception ignored) {
                        }
                    }
                    if (previous != null) previous.run();
                }
                speakGeneration++;
                speakingDone = onDone;
                setState(STATE_SPEAKING);
                requestAudioFocus();
                main.removeCallbacks(speakingLevelPulse);
                main.post(speakingLevelPulse);
                armSpeakingWatchdog(clean);
                if (ttsFailed) {
                    finishSpeaking(true);
                    return;
                }
                if (!ttsReady) {
                    // TTS still initialising: speak as soon as it is.
                    pendingSpeakText = clean;
                    pendingSpeakDone = onDone;
                    return;
                }
                speakNow(clean);
            }
        });
    }

    /** Stops TTS now; onSpeakingDone and the speak() onDone still run. */
    public void stopSpeaking() {
        post(new Runnable() {
            @Override
            public void run() {
                if (state != STATE_SPEAKING) return;
                finishSpeaking(true);
            }
        });
    }

    /**
     * Silent stop of everything (mic + TTS) back to IDLE, without
     * result/error/done callbacks. For onPause: the screen is going
     * away, so nothing may advance a flow behind its back.
     */
    public void stopAll() {
        post(new Runnable() {
            @Override
            public void run() {
                listenGeneration++;
                speakGeneration++;
                main.removeCallbacks(listenWatchdog);
                main.removeCallbacks(processWatchdog);
                main.removeCallbacks(noSpeechWatchdog);
                main.removeCallbacks(speakingWatchdog);
                main.removeCallbacks(speakingLevelPulse);
                destroyRecognizer();
                pendingSpeakText = null;
                pendingSpeakDone = null;
                speakingDone = null;
                if (tts != null) {
                    try {
                        tts.stop();
                    } catch (Exception ignored) {
                    }
                }
                setState(STATE_IDLE);
            }
        });
    }

    /** Releases recognizer + TTS. The engine cannot be reused after. */
    public void shutdown() {
        post(new Runnable() {
            @Override
            public void run() {
                if (shutdown) return;
                shutdown = true;
                listenGeneration++;
                speakGeneration++;
                main.removeCallbacks(listenWatchdog);
                main.removeCallbacks(processWatchdog);
                main.removeCallbacks(noSpeechWatchdog);
                main.removeCallbacks(speakingWatchdog);
                main.removeCallbacks(speakingLevelPulse);
                destroyRecognizer();
                pendingSpeakText = null;
                pendingSpeakDone = null;
                speakingDone = null;
                if (tts != null) {
                    try {
                        tts.stop();
                    } catch (Exception ignored) {
                    }
                    try {
                        tts.shutdown();
                    } catch (Exception ignored) {
                    }
                    tts = null;
                }
                ttsReady = false;
                abandonAudioFocus();
                state = STATE_IDLE;
            }
        });
    }

    private void initTts() {
        try {
            tts = new TextToSpeech(appContext, new TextToSpeech.OnInitListener() {
                @Override
                public void onInit(final int status) {
                    post(new Runnable() {
                        @Override
                        public void run() {
                            if (shutdown) return;
                            if (status != TextToSpeech.SUCCESS || tts == null) {
                                ttsFailed = true;
                                if (state == STATE_SPEAKING) finishSpeaking(true);
                                return;
                            }
                            ttsReady = true;
                            tts.setPitch(pitch);
                            tts.setSpeechRate(rate);
                            tts.setOnUtteranceProgressListener(
                                    new UtteranceProgressListener() {
                                        @Override
                                        public void onStart(String utteranceId) {
                                        }

                                        @Override
                                        public void onDone(String utteranceId) {
                                            onUtteranceFinished(utteranceId);
                                        }

                                        @Override
                                        public void onError(String utteranceId) {
                                            onUtteranceFinished(utteranceId);
                                        }
                                    });
                            if (state == STATE_SPEAKING
                                    && pendingSpeakText != null) {
                                String text = pendingSpeakText;
                                pendingSpeakText = null;
                                pendingSpeakDone = null;
                                speakNow(text);
                            }
                        }
                    });
                }
            });
        } catch (Exception e) {
            tts = null;
            ttsFailed = true;
        }
    }

    private void speakNow(String text) {
        if (tts == null || !ttsReady) {
            finishSpeaking(true);
            return;
        }
        applyTtsLanguage(text);
        List<String> chunks = chunkText(text);
        int gen = speakGeneration;
        for (int i = 0; i < chunks.size(); i++) {
            boolean last = i == chunks.size() - 1;
            String utteranceId = "golu-" + gen + (last ? "-last" : "-" + i);
            int queueMode = i == 0
                    ? TextToSpeech.QUEUE_FLUSH : TextToSpeech.QUEUE_ADD;
            int result;
            if (Build.VERSION.SDK_INT >= 21) {
                result = tts.speak(chunks.get(i), queueMode, null, utteranceId);
            } else {
                result = tts.speak(chunks.get(i), queueMode, null);
            }
            if (result == TextToSpeech.ERROR) {
                finishSpeaking(true);
                return;
            }
        }
        if (chunks.isEmpty()) finishSpeaking(true);
    }

    private void onUtteranceFinished(final String utteranceId) {
        post(new Runnable() {
            @Override
            public void run() {
                if (shutdown || state != STATE_SPEAKING) return;
                if (utteranceId == null) return;
                // Only the final chunk of the current generation
                // completes the utterance; replaced/stopped ones are
                // settled by finishSpeaking() directly.
                if (!utteranceId.equals("golu-" + speakGeneration + "-last")) {
                    return;
                }
                finishSpeaking(false);
            }
        });
    }

    /**
     * Single exit from SPEAKING: stops TTS if asked, returns to IDLE,
     * then runs the waiters exactly once.
     */
    private void finishSpeaking(boolean stopTts) {
        if (state != STATE_SPEAKING) return;
        speakGeneration++;
        main.removeCallbacks(speakingWatchdog);
        main.removeCallbacks(speakingLevelPulse);
        pendingSpeakText = null;
        pendingSpeakDone = null;
        if (stopTts && tts != null) {
            try {
                tts.stop();
            } catch (Exception ignored) {
            }
        }
        Runnable done = speakingDone;
        speakingDone = null;
        setState(STATE_IDLE);
        if (listener != null) listener.onSpeakingDone();
        if (done != null) done.run();
    }

    private void armSpeakingWatchdog(String text) {
        main.removeCallbacks(speakingWatchdog);
        // ~13 chars/sec at rate 1, plus slack, capped at 3 minutes.
        long estimate = 4000L + (long) (text.length() * 110L / Math.max(0.5f, rate));
        if (estimate > 180000L) estimate = 180000L;
        main.postDelayed(speakingWatchdog, estimate);
    }

    /** Hindi voice for Devanagari text, Indian-English otherwise. */
    private void applyTtsLanguage(String text) {
        if (tts == null) return;
        boolean devanagari = false;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch >= '\u0900' && ch <= '\u097F') {
                devanagari = true;
                break;
            }
        }
        Locale first = devanagari
                ? new Locale("hi", "IN") : new Locale("en", "IN");
        Locale second = devanagari
                ? new Locale("en", "IN") : new Locale("hi", "IN");
        if (setLanguageIfAvailable(first)) return;
        if (setLanguageIfAvailable(second)) return;
        try {
            tts.setLanguage(Locale.getDefault());
        } catch (Exception ignored) {
        }
    }

    private boolean setLanguageIfAvailable(Locale locale) {
        try {
            int result = tts.setLanguage(locale);
            return result != TextToSpeech.LANG_MISSING_DATA
                    && result != TextToSpeech.LANG_NOT_SUPPORTED;
        } catch (Exception e) {
            return false;
        }
    }

    /** Splits long text at sentence/word boundaries for TTS limits. */
    static List<String> chunkText(String text) {
        List<String> chunks = new ArrayList<>();
        String rest = text == null ? "" : text.trim();
        while (rest.length() > TTS_CHUNK_CHARS) {
            int cut = -1;
            String window = rest.substring(0, TTS_CHUNK_CHARS);
            String[] marks = {". ", "! ", "? ", "। ", "\n", ", ", " "};
            for (String mark : marks) {
                int idx = window.lastIndexOf(mark);
                if (idx > TTS_CHUNK_CHARS / 3) {
                    cut = idx + mark.length();
                    break;
                }
            }
            if (cut <= 0) cut = TTS_CHUNK_CHARS;
            String piece = rest.substring(0, cut).trim();
            if (!piece.isEmpty()) chunks.add(piece);
            rest = rest.substring(cut).trim();
        }
        if (!rest.isEmpty()) chunks.add(rest);
        return chunks;
    }

    // -------------------------------------------------------------- helpers

    private void setState(int newState) {
        if (state == newState) return;
        state = newState;
        if (newState == STATE_IDLE) {
            smoothedLevel = 0f;
            abandonAudioFocus();
            fireLevel(0f);
        }
        if (listener != null && !shutdown) listener.onState(newState);
    }

    private void fireResult(String text) {
        if (listener != null && !shutdown) listener.onResult(text);
    }

    private void fireError(String message) {
        if (listener != null && !shutdown) listener.onError(message);
    }

    private void fireLevel(float level) {
        if (listener != null && !shutdown) listener.onLevel(level);
    }

    private void post(Runnable r) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            r.run();
        } else {
            main.post(r);
        }
    }

    private AudioManager audioManager() {
        try {
            return (AudioManager) appContext.getSystemService(Context.AUDIO_SERVICE);
        } catch (Exception e) {
            return null;
        }
    }

    private void requestAudioFocus() {
        AudioManager am = audioManager();
        if (am == null) return;
        try {
            // Deprecated overload on purpose: it exists on minSdk 21
            // and still works everywhere for transient focus.
            am.requestAudioFocus(null, AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT);
        } catch (Exception ignored) {
        }
    }

    private void abandonAudioFocus() {
        AudioManager am = audioManager();
        if (am == null) return;
        try {
            am.abandonAudioFocus(null);
        } catch (Exception ignored) {
        }
    }
}
