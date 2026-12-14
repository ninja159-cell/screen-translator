package com.screentranslator.app;

import android.Manifest;
import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * The small "सुन रहा हूँ…" card. Listening happens here, in the foreground, because
 * Android only lets an app use the microphone while it is on screen.
 */
public class VoiceActivity extends Activity {

    public static final String EXTRA_CONFIRM = "confirm";

    private static final int REQ_MIC = 7;
    private static final String GOOGLE_PKG = "com.google.android.googlequicksearchbox";
    private static final String GOOGLE_SVC = "com.google.android.voicesearch.serviceapi.GoogleRecognitionService";

    /** The phone's own offline recogniser could not do Hindi; skip it next time. */
    private static boolean onDeviceNoHindi = false;

    private final Handler main = new Handler(Looper.getMainLooper());
    private SpeechRecognizer rec;
    private int attempt = 0;            // 0 on-device, 1 default service, 2 Google service
    private boolean busyRetried = false;
    private boolean done = false;
    private boolean confirmMode = false;
    private boolean askYesMode = false;
    private boolean askingMic = false;

    private View ring, btnYes, btnAgain, btnClose;
    private float level = 0f;
    private TextView title, heardText, hint;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.voice);
        ring = findViewById(R.id.micRing);
        title = (TextView) findViewById(R.id.voiceTitle);
        heardText = (TextView) findViewById(R.id.voiceHeard);
        hint = (TextView) findViewById(R.id.voiceHint);
        btnYes = findViewById(R.id.btnYes);
        btnAgain = findViewById(R.id.btnAgain);
        btnClose = findViewById(R.id.btnClose);

        findViewById(R.id.voiceRoot).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { cancelAndClose(); }
        });
        View card = findViewById(R.id.voiceCard);
        card.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { }
        });
        if (b == null) Anim.fadeUp(card, 64 * getResources().getDisplayMetrics().density, Anim.LONG);
        btnClose.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { cancelAndClose(); }
        });
        btnAgain.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { listenFresh(); }
        });
        btnYes.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Assistant a = assistant();
                if (a == null) { finishSoon(); return; }
                stopRec();
                Assistant.Result r = a.confirm(null);
                show(r);
            }
        });
        findViewById(R.id.micBox).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { listenFresh(); }
        });

        AppCatalog.refreshSoon(this, 30000);
        Assistant a = assistant();
        confirmMode = getIntent().getBooleanExtra(EXTRA_CONFIRM, false) || (a != null && a.waitingForConfirm());
        if (confirmMode && a != null && a.pendingLabel() != null) {
            showConfirm(getString(R.string.as_confirm_q, a.pendingLabel()));
        }
        if (checkMic()) listenFresh();
    }

    private Assistant assistant() {
        ScreenReaderService s = ScreenReaderService.get();
        return s != null ? s.assistant() : MainActivity.standaloneAssistant(this);
    }

    // ------------------------------------------------------------ microphone permission

    private boolean checkMic() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) return true;
        title.setText(R.string.voice_need_mic);
        askingMic = true;
        requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
        return false;
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        if (code != REQ_MIC) return;
        askingMic = false;
        if (res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED) {
            listenFresh();
        } else {
            title.setText(R.string.voice_mic_denied);
            hint.setText(R.string.voice_mic_denied_help);
            btnAgain.setVisibility(View.VISIBLE);
            ((TextView) btnAgain).setText(R.string.open_app_info);
            btnAgain.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:" + getPackageName())));
                    finish();
                }
            });
        }
    }

    // ------------------------------------------------------------ listening

    private void listenFresh() {
        attempt = (Build.VERSION.SDK_INT >= 31 && !onDeviceNoHindi) ? 0 : 1;
        busyRetried = false;
        listen();
    }

    private void listen() {
        stopRec();
        done = false;
        btnAgain.setVisibility(View.GONE);
        heardText.setText("");
        if (!confirmMode) {
            title.setText(R.string.voice_listening);
            hint.setText(askYesMode ? getString(R.string.voice_hint_yes) : getString(R.string.voice_hint));
        }
        try {
            rec = makeRecognizer();
        } catch (Exception e) {
            rec = null;
        }
        if (rec == null) {
            fail(getString(R.string.voice_err_no_service), false);
            return;
        }
        rec.setRecognitionListener(listener);
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN");
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "hi-IN");
        i.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true);
        i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5);
        i.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, getPackageName());
        i.putExtra("android.speech.extra.EXTRA_ADDITIONAL_LANGUAGES", new String[]{"en-IN"});
        try {
            rec.startListening(i);
        } catch (Exception e) {
            nextAttemptOr(getString(R.string.voice_err_no_service));
        }
    }

    private SpeechRecognizer makeRecognizer() {
        if (attempt == 0) {
            if (Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(this)) {
                return SpeechRecognizer.createOnDeviceSpeechRecognizer(this);
            }
            attempt = 1;
        }
        if (attempt == 1) {
            if (SpeechRecognizer.isRecognitionAvailable(this)) return SpeechRecognizer.createSpeechRecognizer(this);
            attempt = 2;
        }
        if (attempt == 2 && hasGoogle()) {
            return SpeechRecognizer.createSpeechRecognizer(this, new ComponentName(GOOGLE_PKG, GOOGLE_SVC));
        }
        return null;
    }

    private boolean hasGoogle() {
        try {
            getPackageManager().getPackageInfo(GOOGLE_PKG, 0);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Tries the next recogniser, or shows the message when none is left. */
    private void nextAttemptOr(String message) {
        if (attempt == 0) onDeviceNoHindi = true;
        if (attempt < 2) {
            attempt++;
            listen();
        } else {
            fail(message, true);
        }
    }

    private final RecognitionListener listener = new RecognitionListener() {
        @Override public void onReadyForSpeech(Bundle params) {
            if (!confirmMode) title.setText(R.string.voice_listening);
        }
        @Override public void onBeginningOfSpeech() { }
        @Override public void onRmsChanged(float rms) {
            float target = Math.max(0f, Math.min(10f, rms));
            // Smooth the mic level so the ring glides instead of jumping.
            level = target > level ? level * 0.5f + target * 0.5f : level * 0.8f + target * 0.2f;
            float s = 1f + level / 22f;
            ring.setScaleX(s);
            ring.setScaleY(s);
        }
        @Override public void onBufferReceived(byte[] buffer) { }
        @Override public void onEndOfSpeech() {
            if (!confirmMode) title.setText(R.string.voice_thinking);
            level = 0f;
            ring.animate().scaleX(1f).scaleY(1f).setDuration(Anim.MEDIUM).setInterpolator(Anim.MOVE).start();
        }
        @Override public void onError(int error) {
            if (done) return;
            switch (error) {
                case SpeechRecognizer.ERROR_NO_MATCH:
                case SpeechRecognizer.ERROR_SPEECH_TIMEOUT:
                    fail(getString(R.string.as_not_heard), true);
                    return;
                case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS:
                    fail(getString(R.string.voice_mic_denied_help), false);
                    return;
                case SpeechRecognizer.ERROR_RECOGNIZER_BUSY:
                    if (!busyRetried) {
                        busyRetried = true;
                        main.postDelayed(new Runnable() { @Override public void run() { listen(); } }, 400);
                        return;
                    }
                    nextAttemptOr(getString(R.string.voice_err_busy));
                    return;
                case SpeechRecognizer.ERROR_AUDIO:
                    fail(getString(R.string.voice_err_audio), true);
                    return;
                default:
                    // network, server, language not available, client: try the next recogniser
                    nextAttemptOr(getString(R.string.voice_err_offline));
            }
        }
        @Override public void onResults(Bundle results) {
            if (done) return;
            done = true;
            ArrayList<String> list = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
            if (list == null || list.isEmpty()) {
                fail(getString(R.string.as_not_heard), true);
                return;
            }
            heardText.setText("“" + list.get(0) + "”");
            act(list);
        }
        @Override public void onPartialResults(Bundle partial) {
            ArrayList<String> list = partial.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
            if (list != null && !list.isEmpty() && list.get(0).length() > 0) heardText.setText("“" + list.get(0) + "”");
        }
        @Override public void onEvent(int eventType, Bundle params) { }
    };

    // ------------------------------------------------------------ acting

    private void act(List<String> heard) {
        Assistant a = assistant();
        if (a == null) { fail(getString(R.string.as_need_a11y), false); return; }
        List<String> clean = new ArrayList<String>();
        for (String h : heard) if (h != null && h.trim().length() > 0) clean.add(h.trim());
        Assistant.Result r = a.handle(clean, this);
        show(r);
    }

    private void show(Assistant.Result r) {
        if (r.confirm) {
            showConfirm(r.message);
            main.postDelayed(new Runnable() { @Override public void run() { listenFresh(); } }, 250);
            return;
        }
        confirmMode = false;
        btnYes.setVisibility(View.GONE);
        title.setText(r.message);
        if (r.askYes) {
            askYesMode = true;
            hint.setText(R.string.voice_hint_yes);
            main.postDelayed(new Runnable() { @Override public void run() { listenFresh(); } }, 250);
            return;
        }
        askYesMode = false;
        if (r.keepOpen) {
            btnAgain.setVisibility(r.retry ? View.VISIBLE : View.GONE);
            ((TextView) btnAgain).setText(R.string.voice_again);
            hint.setText(R.string.voice_hint);
            return;
        }
        finishSoon();
    }

    private void showConfirm(String question) {
        confirmMode = true;
        title.setText(question);
        hint.setText(R.string.voice_confirm_hint);
        btnYes.setVisibility(View.VISIBLE);
    }

    private void fail(String msg, boolean retry) {
        done = true;
        stopRec();
        title.setText(msg);
        if (getString(R.string.voice_err_offline).equals(msg)) hint.setText(R.string.voice_offline_help);
        btnAgain.setVisibility(retry ? View.VISIBLE : View.GONE);
        ((TextView) btnAgain).setText(R.string.voice_again);
        ring.setScaleX(1f);
        ring.setScaleY(1f);
    }

    private void cancelAndClose() {
        Assistant a = assistant();
        if (a != null && (confirmMode || askYesMode)) a.cancelPending();
        finishSoon();
    }

    private void finishSoon() {
        stopRec();
        View card = findViewById(R.id.voiceCard);
        card.animate().cancel();
        card.animate().alpha(0f).translationY(48f).setDuration(Anim.SHORT).setInterpolator(Anim.EXIT)
                .withLayer().start();
        main.postDelayed(new Runnable() {
            @Override public void run() {
                finish();
                overridePendingTransition(0, 0);
            }
        }, 150);
    }

    private void stopRec() {
        if (rec != null) {
            try { rec.cancel(); } catch (Exception ignored) { }
            try { rec.destroy(); } catch (Exception ignored) { }
            rec = null;
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        stopRec();
        // The permission dialog also pauses us; only close when the user really left.
        if (!askingMic && !isFinishing()) finish();
    }

    @Override
    protected void onDestroy() {
        stopRec();
        super.onDestroy();
    }
}
