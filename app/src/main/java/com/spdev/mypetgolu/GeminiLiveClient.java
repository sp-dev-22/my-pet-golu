package com.spdev.mypetgolu;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URLEncoder;
import java.security.SecureRandom;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;

import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * Gemini Live client (v0.10.0) - real-time voice conversation for Talk.
 *
 * No third-party dependency: the WebSocket is implemented by hand over
 * an SSLSocket (HTTP upgrade, masked client frames, fragmented frames,
 * ping/pong, close). Protocol (v1beta BidiGenerateContent):
 *
 *   wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage
 *       .v1beta.GenerativeService.BidiGenerateContent?key=API_KEY
 *   -> {"setup": {model, generationConfig{AUDIO, voice}, systemInstruction,
 *                 tools, input/outputAudioTranscription, sessionResumption}}
 *   <- {"setupComplete": {...}}
 *   -> {"realtimeInput": {"audio": {mimeType "audio/pcm;rate=16000", data}}}
 *        mic PCM16 mono 16 kHz, base64, ~100 ms chunks
 *   <- {"serverContent": {modelTurn parts inlineData audio PCM16 24 kHz,
 *        inputTranscription, outputTranscription, interrupted, turnComplete}}
 *   <- {"toolCall": {functionCalls: [{id, name, args}]}}
 *   -> {"toolResponse": {functionResponses: [{id, name, response}]}}
 *   <- {"goAway": {...}} / {"sessionResumptionUpdate": {newHandle}}
 *
 * Playback runs on its own thread from a queue so a slow AudioTrack
 * write never blocks socket reads or tool calls. "interrupted" flushes
 * the queue at once (barge-in). Tool calls run on a single executor
 * thread, in order, and their responses carry the matching id/name.
 * On goAway the client reconnects once with the resumption handle
 * when the server gave one; mic/playback keep running across it.
 *
 * Lifecycle: start() once, stop() when the screen pauses/destroys.
 * All listener callbacks arrive on the main thread.
 */
public final class GeminiLiveClient {

    public static final String LIVE_MODEL = "gemini-3.8-live";
    private static final String HOST = "generativelanguage.googleapis.com";
    private static final String PATH =
            "/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent";

    private static final int MIC_RATE = 16000;
    private static final int PLAY_RATE = 24000;

    /**
     * Playback gain for the Live voice (v0.11.1: it was very quiet).
     * Applied in software with a soft limiter (see applyGain), on top
     * of routing playback as USAGE_MEDIA to the loudspeaker at full
     * track volume - the old USAGE_VOICE_COMMUNICATION route used
     * the quiet voice-call stream / earpiece path on many phones.
     */
    private static final float PLAYBACK_GAIN = 1.8f;

    public interface Listener {
        /** Human status line: Connecting, Listening, Thinking, Speaking... */
        void onStatus(String status);

        /** Avatar state (JarvisLogoView.STATE_*). */
        void onAvatarState(int state);

        /** Transcript fragments; isUser true for the student's speech. */
        void onTranscript(boolean isUser, String text, boolean turnComplete);

        /** Playback loudness 0..1 for the avatar's mouth. */
        void onMouthLevel(float level);

        /** Fatal error; the session is over. */
        void onError(String message);

        /** Session ended (user stop or server close). */
        void onClosed();
    }

    /** Runs a tool call off the UI thread; returns the response JSON. */
    public interface ToolHandler {
        JSONObject onToolCall(String name, JSONObject args);
    }

    private final Context appContext;
    private final String apiKey;
    private final String systemInstruction;
    private final String voiceName;
    private final JSONArray toolDeclarations;
    private final ToolHandler toolHandler;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());

    private volatile boolean running = false;
    private volatile boolean muted = false;
    private volatile boolean setupDone = false;
    private volatile boolean turnCompleteSeen = true;
    private volatile String resumptionHandle = null;
    private volatile boolean reconnectUsed = false;

    private SSLSocket socket;
    private OutputStream socketOut;
    private final Object sendLock = new Object();
    private final SecureRandom random = new SecureRandom();

    private AudioRecord recorder;
    private AudioTrack player;
    private Thread micThread;
    private Thread playThread;
    private Thread connectThread;
    private ExecutorService toolExecutor;
    private final BlockingQueue<byte[]> playQueue = new LinkedBlockingQueue<>();
    private AudioManager audioManager;
    private int previousAudioMode = AudioManager.MODE_NORMAL;
    private boolean previousSpeakerphone = false;

    public GeminiLiveClient(Context ctx, String apiKey, String systemInstruction,
                            String voiceName, JSONArray toolDeclarations,
                            ToolHandler toolHandler, Listener listener) {
        this.appContext = ctx.getApplicationContext();
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.systemInstruction = systemInstruction == null ? "" : systemInstruction;
        this.voiceName = voiceName == null || voiceName.isEmpty() ? "Puck" : voiceName;
        this.toolDeclarations = toolDeclarations;
        this.toolHandler = toolHandler;
        this.listener = listener;
    }

    public boolean isRunning() {
        return running;
    }

    public void setMuted(boolean muted) {
        this.muted = muted;
        if (running && setupDone) {
            postStatus(muted ? "Muted - tap Mic to unmute" : "Listening...");
            postState(muted ? JarvisLogoView.STATE_IDLE : JarvisLogoView.STATE_LISTENING);
        }
    }

    public boolean isMuted() {
        return muted;
    }

    // ------------------------------------------------------------- lifecycle

    public void start() {
        if (running) return;
        if (apiKey.isEmpty()) {
            postError("No API key.\n\nAdd your Gemini API key in Settings first, "
                    + "then come back to Talk.");
            return;
        }
        running = true;
        setupDone = false;
        reconnectUsed = false;
        toolExecutor = Executors.newSingleThreadExecutor();
        startAudio();
        postStatus("Connecting to Gemini Live...");
        postState(JarvisLogoView.STATE_THINKING);
        connectThread = new Thread(new Runnable() {
            @Override
            public void run() {
                connectLoop();
            }
        }, "golu-live-connect");
        connectThread.start();
    }

    /** Stops everything: socket, mic, playback, tool executor. Idempotent. */
    public void stop() {
        if (!running) return;
        running = false;
        setupDone = false;
        sendCloseFrameQuietly();
        closeSocketQuietly();
        stopAudio();
        if (toolExecutor != null) {
            toolExecutor.shutdownNow();
            toolExecutor = null;
        }
        postState(JarvisLogoView.STATE_IDLE);
        postMouth(0f);
        main.post(new Runnable() {
            @Override
            public void run() {
                listener.onClosed();
            }
        });
    }

    // -------------------------------------------------------------- connect

    private void connectLoop() {
        try {
            connectOnce();
            readLoop(); // returns on close / goAway-reconnect / error
        } catch (Exception e) {
            if (running) {
                postError(describe(e));
                stopFromWorker();
            }
        }
    }

    private void connectOnce() throws Exception {
        SSLSocketFactory factory = (SSLSocketFactory) SSLSocketFactory.getDefault();
        SSLSocket s = (SSLSocket) factory.createSocket(HOST, 443);
        s.setSoTimeout(0);
        s.startHandshake();
        InputStream in = s.getInputStream();
        OutputStream out = s.getOutputStream();

        byte[] keyBytes = new byte[16];
        random.nextBytes(keyBytes);
        String wsKey = Base64.encodeToString(keyBytes, Base64.NO_WRAP);
        String path = PATH + "?key=" + URLEncoder.encode(apiKey, "UTF-8");
        String request = "GET " + path + " HTTP/1.1\r\n"
                + "Host: " + HOST + "\r\n"
                + "Upgrade: websocket\r\n"
                + "Connection: Upgrade\r\n"
                + "Sec-WebSocket-Key: " + wsKey + "\r\n"
                + "Sec-WebSocket-Version: 13\r\n"
                + "\r\n";
        out.write(request.getBytes("UTF-8"));
        out.flush();

        // Read the HTTP response headers byte by byte so no WebSocket
        // frame bytes are swallowed by a buffered reader.
        String headers = readHeaders(in);
        if (!headers.contains(" 101")) {
            s.close();
            throw new IOException("Live connection refused: "
                    + firstLine(headers));
        }
        synchronized (sendLock) {
            socket = s;
            socketOut = out;
        }
        setupDone = false;
        sendText(setupMessage().toString());
        postStatus("Connected - starting session...");
    }

    private String readHeaders(InputStream in) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        int matched = 0;
        byte[] end = {'\r', '\n', '\r', '\n'};
        int b;
        while ((b = in.read()) != -1) {
            buf.write(b);
            if (buf.size() > 16384) throw new IOException("Oversized handshake response");
            if (b == end[matched]) {
                matched++;
                if (matched == end.length) break;
            } else {
                matched = b == '\r' ? 1 : 0;
            }
        }
        return new String(buf.toByteArray(), "UTF-8");
    }

    private static String firstLine(String s) {
        if (s == null) return "";
        int nl = s.indexOf('\n');
        return (nl >= 0 ? s.substring(0, nl) : s).trim();
    }

    private JSONObject setupMessage() throws Exception {
        JSONObject setup = new JSONObject();
        setup.put("model", "models/" + LIVE_MODEL);

        JSONObject voice = new JSONObject();
        voice.put("voiceName", voiceName);
        JSONObject voiceConfig = new JSONObject();
        voiceConfig.put("prebuiltVoiceConfig", voice);
        JSONObject speechConfig = new JSONObject();
        speechConfig.put("voiceConfig", voiceConfig);
        JSONObject generationConfig = new JSONObject();
        JSONArray modalities = new JSONArray();
        modalities.put("AUDIO");
        generationConfig.put("responseModalities", modalities);
        generationConfig.put("speechConfig", speechConfig);
        setup.put("generationConfig", generationConfig);

        if (!systemInstruction.isEmpty()) {
            JSONObject sys = new JSONObject();
            JSONArray parts = new JSONArray();
            JSONObject part = new JSONObject();
            part.put("text", systemInstruction);
            parts.put(part);
            sys.put("parts", parts);
            setup.put("systemInstruction", sys);
        }
        if (toolDeclarations != null && toolDeclarations.length() > 0) {
            JSONObject tool = new JSONObject();
            tool.put("functionDeclarations", toolDeclarations);
            JSONArray tools = new JSONArray();
            tools.put(tool);
            setup.put("tools", tools);
        }
        setup.put("inputAudioTranscription", new JSONObject());
        setup.put("outputAudioTranscription", new JSONObject());
        JSONObject resumption = new JSONObject();
        if (resumptionHandle != null && !resumptionHandle.isEmpty()) {
            resumption.put("handle", resumptionHandle);
        }
        setup.put("sessionResumption", resumption);

        JSONObject root = new JSONObject();
        root.put("setup", setup);
        return root;
    }

    // ------------------------------------------------------------- read loop

    private void readLoop() throws Exception {
        InputStream in = socket.getInputStream();
        ByteArrayOutputStream fragments = new ByteArrayOutputStream();
        int fragmentOpcode = -1;
        while (running) {
            Frame frame = readFrame(in);
            if (frame == null) { // clean EOF
                if (running) {
                    postError("Gemini Live closed the connection. Tap Start to talk again.");
                    stopFromWorker();
                }
                return;
            }
            switch (frame.opcode) {
                case 0x9: // ping -> pong with the same payload
                    sendFrame(0xA, frame.payload);
                    break;
                case 0xA: // pong
                    break;
                case 0x8: // close
                    if (running) {
                        String reason = closeReason(frame.payload);
                        postError("Gemini Live ended the session"
                                + (reason.isEmpty() ? "." : ": " + reason)
                                + "\n\nTap Start to talk again.");
                        stopFromWorker();
                    }
                    return;
                case 0x0: // continuation
                    fragments.write(frame.payload);
                    if (frame.fin) {
                        handleMessage(fragmentOpcode, fragments.toByteArray());
                        fragments.reset();
                        fragmentOpcode = -1;
                    }
                    break;
                default: // text 0x1 / binary 0x2
                    if (frame.fin) {
                        handleMessage(frame.opcode, frame.payload);
                    } else {
                        fragmentOpcode = frame.opcode;
                        fragments.reset();
                        fragments.write(frame.payload);
                    }
                    break;
            }
            if (goAwayReconnect) {
                goAwayReconnect = false;
                closeSocketQuietly();
                postStatus("Reconnecting...");
                connectOnce();
                in = socket.getInputStream();
                fragments.reset();
                fragmentOpcode = -1;
            }
        }
    }

    private volatile boolean goAwayReconnect = false;

    private String closeReason(byte[] payload) {
        try {
            if (payload != null && payload.length > 2) {
                return new String(payload, 2, payload.length - 2, "UTF-8").trim();
            }
        } catch (Exception ignored) {
        }
        return "";
    }

    private void handleMessage(int opcode, byte[] payload) {
        String text;
        try {
            text = new String(payload, "UTF-8");
        } catch (Exception e) {
            return;
        }
        JSONObject msg;
        try {
            msg = new JSONObject(text);
        } catch (Exception e) {
            return; // not JSON: nothing we can act on
        }
        try {
            if (msg.has("setupComplete")) {
                setupDone = true;
                postStatus(muted ? "Muted - tap Mic to unmute" : "Listening...");
                postState(muted ? JarvisLogoView.STATE_IDLE
                        : JarvisLogoView.STATE_LISTENING);
                return;
            }
            if (msg.has("error")) {
                JSONObject err = msg.optJSONObject("error");
                String m = err == null ? msg.optString("error", "")
                        : err.optString("message", "");
                postError("Gemini Live error"
                        + (m.isEmpty() ? "." : ": " + m)
                        + "\n\nModel: " + LIVE_MODEL);
                stopFromWorker();
                return;
            }
            JSONObject resumption = msg.optJSONObject("sessionResumptionUpdate");
            if (resumption != null) {
                String handle = resumption.optString("newHandle", "");
                if (!handle.isEmpty() && resumption.optBoolean("resumable", true)) {
                    resumptionHandle = handle;
                }
            }
            if (msg.has("goAway")) {
                if (resumptionHandle != null && !resumptionHandle.isEmpty()
                        && !reconnectUsed) {
                    reconnectUsed = true;
                    goAwayReconnect = true;
                } else {
                    postStatus("Session ending soon - tap Stop, then Start to continue");
                }
                return;
            }
            JSONObject toolCall = msg.optJSONObject("toolCall");
            if (toolCall != null) {
                handleToolCall(toolCall);
                return;
            }
            if (msg.has("toolCallCancellation")) {
                return; // nothing queued can be un-run; results are harmless
            }
            JSONObject content = msg.optJSONObject("serverContent");
            if (content != null) handleServerContent(content);
        } catch (Exception ignored) {
            // one malformed server message must not kill the session
        }
    }

    private void handleServerContent(JSONObject content) throws Exception {
        if (content.optBoolean("interrupted", false)) {
            flushPlayback();
            postMouth(0f);
            postStatus(muted ? "Muted - tap Mic to unmute" : "Listening...");
            postState(muted ? JarvisLogoView.STATE_IDLE : JarvisLogoView.STATE_LISTENING);
        }
        JSONObject inputTr = content.optJSONObject("inputTranscription");
        if (inputTr != null) {
            String t = inputTr.optString("text", "");
            if (!t.isEmpty()) postTranscript(true, t, false);
        }
        JSONObject outputTr = content.optJSONObject("outputTranscription");
        if (outputTr != null) {
            String t = outputTr.optString("text", "");
            if (!t.isEmpty()) postTranscript(false, t, false);
        }
        JSONObject turn = content.optJSONObject("modelTurn");
        if (turn != null) {
            JSONArray parts = turn.optJSONArray("parts");
            if (parts != null) {
                for (int i = 0; i < parts.length(); i++) {
                    JSONObject part = parts.optJSONObject(i);
                    if (part == null) continue;
                    JSONObject inline = part.optJSONObject("inlineData");
                    if (inline != null) {
                        String data = inline.optString("data", "");
                        if (!data.isEmpty()) {
                            byte[] pcm = Base64.decode(data, Base64.DEFAULT);
                            turnCompleteSeen = false;
                            playQueue.offer(pcm);
                            postStatus("Speaking...");
                            postState(JarvisLogoView.STATE_SPEAKING);
                        }
                    }
                    String t = part.optString("text", "");
                    if (!t.isEmpty() && outputTr == null) {
                        postTranscript(false, t, false);
                    }
                }
            }
        }
        if (content.optBoolean("turnComplete", false)
                || content.optBoolean("generationComplete", false)) {
            turnCompleteSeen = true;
            postTranscript(false, "", true);
            if (playQueue.isEmpty()) {
                postMouth(0f);
                postStatus(muted ? "Muted - tap Mic to unmute" : "Listening...");
                postState(muted ? JarvisLogoView.STATE_IDLE
                        : JarvisLogoView.STATE_LISTENING);
            }
        }
    }

    private void handleToolCall(JSONObject toolCall) {
        JSONArray calls = toolCall.optJSONArray("functionCalls");
        if (calls == null || calls.length() == 0) return;
        postStatus("Working on it...");
        postState(JarvisLogoView.STATE_THINKING);
        for (int i = 0; i < calls.length(); i++) {
            JSONObject call = calls.optJSONObject(i);
            if (call == null) continue;
            final String id = call.optString("id", "");
            final String name = call.optString("name", "");
            final JSONObject args = call.optJSONObject("args");
            ExecutorService exec = toolExecutor;
            if (exec == null || exec.isShutdown()) return;
            try {
                exec.execute(new Runnable() {
                    @Override
                    public void run() {
                    JSONObject response;
                    try {
                        response = toolHandler == null
                                ? new JSONObject().put("result", "No tool handler")
                                : toolHandler.onToolCall(name,
                                        args == null ? new JSONObject() : args);
                    } catch (Exception e) {
                        response = new JSONObject();
                        try {
                            response.put("ok", false);
                            response.put("result", "Tool failed: " + e.getMessage());
                        } catch (Exception ignored) {
                        }
                    }
                        sendToolResponse(id, name, response);
                    }
                });
            } catch (java.util.concurrent.RejectedExecutionException ignored) {
                // session stopped between the check and the submit
            }
        }
    }

    private void sendToolResponse(String id, String name, JSONObject response) {
        try {
            JSONObject fr = new JSONObject();
            if (id != null && !id.isEmpty()) fr.put("id", id);
            fr.put("name", name);
            fr.put("response", response == null ? new JSONObject() : response);
            JSONArray arr = new JSONArray();
            arr.put(fr);
            JSONObject toolResponse = new JSONObject();
            toolResponse.put("functionResponses", arr);
            JSONObject root = new JSONObject();
            root.put("toolResponse", toolResponse);
            sendText(root.toString());
        } catch (Exception ignored) {
            // socket already gone: the read loop will report it
        }
    }

    // ------------------------------------------------------------ WebSocket

    private static class Frame {
        boolean fin;
        int opcode;
        byte[] payload;
    }

    private Frame readFrame(InputStream in) throws IOException {
        int b0 = in.read();
        if (b0 == -1) return null;
        int b1 = readByte(in);
        Frame f = new Frame();
        f.fin = (b0 & 0x80) != 0;
        f.opcode = b0 & 0x0F;
        boolean masked = (b1 & 0x80) != 0;
        long len = b1 & 0x7F;
        if (len == 126) {
            len = ((long) readByte(in) << 8) | readByte(in);
        } else if (len == 127) {
            len = 0;
            for (int i = 0; i < 8; i++) len = (len << 8) | readByte(in);
        }
        if (len < 0 || len > 16 * 1024 * 1024) {
            throw new IOException("Oversized Live frame");
        }
        byte[] mask = null;
        if (masked) {
            mask = readFully(in, 4);
        }
        f.payload = readFully(in, (int) len);
        if (mask != null) {
            for (int i = 0; i < f.payload.length; i++) {
                f.payload[i] ^= mask[i % 4];
            }
        }
        return f;
    }

    private int readByte(InputStream in) throws IOException {
        int b = in.read();
        if (b == -1) throw new IOException("Connection closed");
        return b;
    }

    private byte[] readFully(InputStream in, int n) throws IOException {
        byte[] buf = new byte[n];
        int off = 0;
        while (off < n) {
            int r = in.read(buf, off, n - off);
            if (r == -1) throw new IOException("Connection closed");
            off += r;
        }
        return buf;
    }

    private void sendText(String text) throws IOException {
        sendFrame(0x1, text.getBytes("UTF-8"));
    }

    /** Client frames are always masked, per RFC 6455. */
    private void sendFrame(int opcode, byte[] payload) throws IOException {
        synchronized (sendLock) {
            OutputStream out = socketOut;
            if (out == null) throw new IOException("Not connected");
            ByteArrayOutputStream frame = new ByteArrayOutputStream(payload.length + 14);
            frame.write(0x80 | opcode);
            int len = payload.length;
            if (len < 126) {
                frame.write(0x80 | len);
            } else if (len <= 0xFFFF) {
                frame.write(0x80 | 126);
                frame.write((len >> 8) & 0xFF);
                frame.write(len & 0xFF);
            } else {
                frame.write(0x80 | 127);
                for (int i = 7; i >= 0; i--) {
                    frame.write((int) (((long) len >> (8 * i)) & 0xFF));
                }
            }
            byte[] mask = new byte[4];
            random.nextBytes(mask);
            frame.write(mask);
            for (int i = 0; i < len; i++) {
                frame.write(payload[i] ^ mask[i % 4]);
            }
            out.write(frame.toByteArray());
            out.flush();
        }
    }

    private void sendCloseFrameQuietly() {
        try {
            if (socketOut != null) sendFrame(0x8, new byte[0]);
        } catch (Exception ignored) {
        }
    }

    private void closeSocketQuietly() {
        synchronized (sendLock) {
            try {
                if (socket != null) socket.close();
            } catch (Exception ignored) {
            }
            socket = null;
            socketOut = null;
        }
    }

    private void stopFromWorker() {
        // stop() posts onClosed; safe to call from any thread
        stop();
    }

    private String describe(Exception e) {
        String m = e.getMessage();
        if (m != null && m.contains("Live connection refused")) {
            return "Gemini Live refused the connection.\n\n" + m
                    + "\n\nCheck your API key in Settings and that the key "
                    + "can use the Live model (" + LIVE_MODEL + ").";
        }
        return "Could not talk to Gemini Live.\n\n"
                + (m == null ? e.toString() : m)
                + "\n\nCheck your internet connection and API key, then tap Start again.";
    }

    // ---------------------------------------------------------------- audio

    private void startAudio() {
        audioManager = (AudioManager) appContext.getSystemService(Context.AUDIO_SERVICE);
        if (audioManager != null) {
            previousAudioMode = audioManager.getMode();
            previousSpeakerphone = audioManager.isSpeakerphoneOn();
            // v0.11.1: normal (media) mode + speakerphone, so the
            // Live voice plays loud on the loudspeaker. The mic
            // still uses the VOICE_COMMUNICATION source for its
            // echo/noise processing (see startMic).
            audioManager.setMode(AudioManager.MODE_NORMAL);
            audioManager.setSpeakerphoneOn(true);
        }
        startPlayer();
        startMic();
    }

    private void stopAudio() {
        if (recorder != null) {
            try {
                recorder.stop();
            } catch (Exception ignored) {
            }
            recorder.release();
            recorder = null;
        }
        playQueue.clear();
        playQueue.offer(new byte[0]); // wake the playback thread so it exits
        if (player != null) {
            try {
                player.pause();
                player.flush();
                player.stop();
            } catch (Exception ignored) {
            }
            player.release();
            player = null;
        }
        if (audioManager != null) {
            audioManager.setSpeakerphoneOn(previousSpeakerphone);
            audioManager.setMode(previousAudioMode);
        }
    }

    private void startMic() {
        int minBuf = AudioRecord.getMinBufferSize(MIC_RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        if (minBuf <= 0) minBuf = 6400;
        try {
            recorder = new AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                    MIC_RATE, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, Math.max(minBuf, 6400));
            if (recorder.getState() != AudioRecord.STATE_INITIALIZED) {
                recorder.release();
                recorder = new AudioRecord(MediaRecorder.AudioSource.MIC,
                        MIC_RATE, AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT, Math.max(minBuf, 6400));
            }
            recorder.startRecording();
        } catch (Exception e) {
            postError("Microphone could not start.\n\n" + e.getMessage());
            return;
        }
        micThread = new Thread(new Runnable() {
            @Override
            public void run() {
                byte[] buf = new byte[3200]; // 100 ms of 16 kHz PCM16
                while (running) {
                    AudioRecord rec = recorder;
                    if (rec == null) break;
                    int n;
                    try {
                        n = rec.read(buf, 0, buf.length);
                    } catch (Exception e) {
                        break;
                    }
                    if (n <= 0) continue;
                    if (!setupDone || muted) continue;
                    try {
                        JSONObject audio = new JSONObject();
                        audio.put("mimeType", "audio/pcm;rate=" + MIC_RATE);
                        audio.put("data", Base64.encodeToString(buf, 0, n, Base64.NO_WRAP));
                        JSONObject input = new JSONObject();
                        input.put("audio", audio);
                        JSONObject root = new JSONObject();
                        root.put("realtimeInput", input);
                        sendText(root.toString());
                    } catch (Exception e) {
                        if (running) {
                            // socket died; the read loop reports the error
                            try {
                                Thread.sleep(200);
                            } catch (InterruptedException ignored) {
                            }
                        }
                    }
                }
            }
        }, "golu-live-mic");
        micThread.start();
    }

    private void startPlayer() {
        int minBuf = AudioTrack.getMinBufferSize(PLAY_RATE,
                AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
        if (minBuf <= 0) minBuf = 9600;
        AudioAttributes attrs = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build();
        AudioFormat format = new AudioFormat.Builder()
                .setSampleRate(PLAY_RATE)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build();
        player = new AudioTrack(attrs, format, Math.max(minBuf, 19200),
                AudioTrack.MODE_STREAM, AudioManager.AUDIO_SESSION_ID_GENERATE);
        // Full track volume; loudness beyond that comes from the
        // soft-limited software gain in applyGain, not from asking
        // the track for more than 1.0 (which it cannot give).
        try {
            player.setVolume(1.0f);
        } catch (Exception ignored) {
        }
        player.play();
        playThread = new Thread(new Runnable() {
            @Override
            public void run() {
                while (running) {
                    byte[] chunk;
                    try {
                        chunk = playQueue.take();
                    } catch (InterruptedException e) {
                        break;
                    }
                    if (chunk.length == 0) break; // stop() poison
                    AudioTrack track = player;
                    if (track == null) break;
                    postMouth(rmsLevel(chunk));
                    byte[] loud = applyGain(chunk);
                    try {
                        track.write(loud, 0, loud.length);
                    } catch (Exception e) {
                        break;
                    }
                    if (playQueue.isEmpty()) {
                        postMouth(0f);
                        if (turnCompleteSeen && running) {
                            postStatus(muted ? "Muted - tap Mic to unmute"
                                    : "Listening...");
                            postState(muted ? JarvisLogoView.STATE_IDLE
                                    : JarvisLogoView.STATE_LISTENING);
                        }
                    }
                }
            }
        }, "golu-live-play");
        playThread.start();
    }

    private void flushPlayback() {
        playQueue.clear();
        AudioTrack track = player;
        if (track != null) {
            try {
                track.pause();
                track.flush();
                track.play();
            } catch (Exception ignored) {
            }
        }
    }

    /**
     * Returns a gained copy of a PCM16 little-endian chunk:
     * PLAYBACK_GAIN up to a 0.75-full-scale knee, then a soft
     * limiter compresses the rest 4:1 and hard-clamps at full
     * scale, so loud peaks get louder without harsh clipping.
     * The input chunk is never modified (mouth level uses it raw).
     */
    static byte[] applyGain(byte[] pcm) {
        if (pcm == null || pcm.length < 2) return pcm;
        byte[] out = new byte[pcm.length];
        final float knee = 24576f; // 0.75 * 32768
        for (int i = 0; i + 1 < pcm.length; i += 2) {
            int sample = (pcm[i] & 0xFF) | (pcm[i + 1] << 8);
            float gained = sample * PLAYBACK_GAIN;
            float abs = Math.abs(gained);
            if (abs > knee) {
                abs = knee + (abs - knee) * 0.25f;
                gained = gained < 0 ? -abs : abs;
            }
            int v = Math.round(gained);
            if (v > 32767) v = 32767;
            if (v < -32768) v = -32768;
            out[i] = (byte) (v & 0xFF);
            out[i + 1] = (byte) ((v >> 8) & 0xFF);
        }
        if ((pcm.length & 1) == 1) {
            out[pcm.length - 1] = pcm[pcm.length - 1];
        }
        return out;
    }

    /** RMS loudness of a PCM16 chunk, scaled to 0..1 for the mouth. */
    private static float rmsLevel(byte[] pcm) {
        if (pcm == null || pcm.length < 2) return 0f;
        long sum = 0;
        int samples = pcm.length / 2;
        for (int i = 0; i + 1 < pcm.length; i += 2) {
            int s = (pcm[i] & 0xFF) | (pcm[i + 1] << 8);
            sum += (long) s * s;
        }
        double rms = Math.sqrt((double) sum / samples);
        float level = (float) (rms / 9000.0);
        return level > 1f ? 1f : level;
    }

    // ----------------------------------------------------------- UI posting

    private void postStatus(final String status) {
        main.post(new Runnable() {
            @Override
            public void run() {
                listener.onStatus(status);
            }
        });
    }

    private void postState(final int state) {
        main.post(new Runnable() {
            @Override
            public void run() {
                listener.onAvatarState(state);
            }
        });
    }

    private void postTranscript(final boolean isUser, final String text,
                                final boolean turnComplete) {
        main.post(new Runnable() {
            @Override
            public void run() {
                listener.onTranscript(isUser, text, turnComplete);
            }
        });
    }

    private void postMouth(final float level) {
        main.post(new Runnable() {
            @Override
            public void run() {
                listener.onMouthLevel(level);
            }
        });
    }

    private void postError(final String message) {
        main.post(new Runnable() {
            @Override
            public void run() {
                listener.onError(message);
            }
        });
    }
}
