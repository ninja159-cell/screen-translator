package com.screentranslator.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.content.pm.PackageManager;
import android.provider.Settings;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.lang.ref.WeakReference;

public class MainActivity extends Activity {

    private static WeakReference<MainActivity> current = new WeakReference<MainActivity>(null);

    private View btnStart;
    private ImageView btnStartIcon;
    private TextView btnStartText, btnA11y, statusChip, langText, voiceText;
    private Switch switchOnline;
    private AppVoice localVoice;
    private boolean startAfterEnable = false;
    private TextToSpeech localTts;
    private TextView btnMic, asstMicText, asstApps, speedText, historySub;
    private static Assistant standalone;

    /** Used when screen control is off: the assistant can still open apps. */
    static Assistant standaloneAssistant(android.content.Context c) {
        final android.content.Context ctx = c.getApplicationContext();
        if (standalone == null) {
            standalone = new Assistant(c, null, new Assistant.Host() {
                @Override public void say(String hindi) { }
                @Override public void status(String text) { }
                @Override public void readScreen() { }
                @Override public void stopSpeaking() { }
                @Override public boolean replay() { return false; }
                @Override public String lastText() {
                    History.Item i = History.latest(ctx);
                    return i == null ? "" : i.text;
                }
            });
        }
        return standalone;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        btnStart = findViewById(R.id.btnStart);
        btnStartIcon = (ImageView) findViewById(R.id.btnStartIcon);
        btnStartText = (TextView) findViewById(R.id.btnStartText);
        btnA11y = (TextView) findViewById(R.id.btnA11y);
        statusChip = (TextView) findViewById(R.id.statusChip);
        langText = (TextView) findViewById(R.id.langText);
        voiceText = (TextView) findViewById(R.id.voiceText);
        switchOnline = (Switch) findViewById(R.id.switchOnline);
        switchOnline.setChecked(Langs.allowOnline(this));
        switchOnline.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean on) {
                Langs.setAllowOnline(MainActivity.this, on);
            }
        });
        findViewById(R.id.onlineRow).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { switchOnline.toggle(); }
        });
        findViewById(R.id.voiceSelect).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { pickVoice(); }
        });

        setupHowTo();

        findViewById(R.id.langSelect).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { pickLanguage(); }
        });
        findViewById(R.id.btnTestVoice).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { testVoice(); }
        });
        btnA11y.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openAccessibilitySettings(); }
        });
        findViewById(R.id.btnAppInfo).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + getPackageName())));
            }
        });
        if (Build.VERSION.SDK_INT < 33) {
            findViewById(R.id.restrictedHelp).setVisibility(View.GONE);
            findViewById(R.id.btnAppInfo).setVisibility(View.GONE);
        }
        btnStart.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onStartStop(); }
        });

        if (!Flavor.NATURAL) ((TextView) findViewById(R.id.voiceTip)).setText(R.string.voice_tip_lite);

        btnMic = (TextView) findViewById(R.id.btnMic);
        asstMicText = (TextView) findViewById(R.id.asstMicText);
        asstApps = (TextView) findViewById(R.id.asstApps);
        btnMic.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 11);
            }
        });
        findViewById(R.id.btnOfflineSpeech).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { offlineSpeech(); }
        });
        findViewById(R.id.btnTryAssistant).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                ScreenReaderService s = ScreenReaderService.get();
                if (s != null) {
                    s.startVoice();
                } else {
                    startActivity(new Intent(MainActivity.this, VoiceActivity.class));
                }
            }
        });
        speedText = (TextView) findViewById(R.id.speedText);
        historySub = (TextView) findViewById(R.id.historySub);
        findViewById(R.id.speedSelect).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { pickSpeed(); }
        });
        findViewById(R.id.historyOpen).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showHistory(); }
        });
        AppCatalog.refreshSoon(this, 60000);
    }

    // ------------------------------------------------------------ speed

    private void pickSpeed() {
        final String[] names = getResources().getStringArray(R.array.speed_names);
        new AlertDialog.Builder(this)
                .setTitle(R.string.pick_speed)
                .setSingleChoiceItems(names, Langs.speedIndex(this), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        Langs.setSpeedIndex(MainActivity.this, which);
                        d.dismiss();
                        refresh();
                    }
                })
                .show();
    }

    // ---------------------------------------------------------- history

    private void showHistory() {
        final java.util.List<History.Item> items = History.list(this);
        if (items.isEmpty()) {
            Toast.makeText(this, R.string.history_empty, Toast.LENGTH_LONG).show();
            return;
        }
        String[] rows = new String[items.size()];
        for (int i = 0; i < rows.length; i++) {
            History.Item it = items.get(i);
            rows[i] = when(it.time) + "\n" + preview(it.text, 90);
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.history_title)
                .setItems(rows, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        historyItem(items.get(which));
                    }
                })
                .setNegativeButton(R.string.history_close, null)
                .setNeutralButton(R.string.history_clear, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        History.clear(MainActivity.this);
                        Toast.makeText(MainActivity.this, R.string.history_cleared, Toast.LENGTH_SHORT).show();
                        refresh();
                    }
                })
                .show();
    }

    private void historyItem(final History.Item it) {
        new AlertDialog.Builder(this)
                .setTitle(when(it.time))
                .setMessage(preview(it.text, 600))
                .setPositiveButton(R.string.history_listen, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { speakText(it.text, it.lang); }
                })
                .setNeutralButton(R.string.history_copy, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { copyText(it.text); }
                })
                .setNegativeButton(R.string.history_share, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { shareText(it.text); }
                })
                .show();
    }

    private void copyText(String text) {
        try {
            android.content.ClipboardManager cm =
                    (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            cm.setPrimaryClip(android.content.ClipData.newPlainText("translation", text));
            if (Build.VERSION.SDK_INT < 33) Toast.makeText(this, R.string.copied, Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, R.string.as_share_failed, Toast.LENGTH_SHORT).show();
        }
    }

    private void shareText(String text) {
        try {
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("text/plain");
            send.putExtra(Intent.EXTRA_TEXT, text);
            startActivity(Intent.createChooser(send, getString(R.string.share_title)));
        } catch (Exception e) {
            Toast.makeText(this, R.string.as_share_failed, Toast.LENGTH_SHORT).show();
        }
    }

    private String when(long t) {
        return android.text.format.DateUtils.getRelativeTimeSpanString(t,
                System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS).toString();
    }

    private static String preview(String s, int max) {
        String t = s.replace('\n', ' ').trim();
        return t.length() <= max ? t : t.substring(0, max) + "…";
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        refresh();
    }

    private void offlineSpeech() {
        boolean asked = false;
        if (Build.VERSION.SDK_INT >= 33) {
            try {
                if (SpeechRecognizer.isOnDeviceRecognitionAvailable(this)) {
                    SpeechRecognizer r = SpeechRecognizer.createOnDeviceSpeechRecognizer(this);
                    Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
                    i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
                    i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN");
                    r.triggerModelDownload(i);
                    r.destroy();
                    asked = true;
                }
            } catch (Exception ignored) { }
        }
        String msg = getString(R.string.asst_offline_msg);
        if (asked) msg = getString(R.string.asst_offline_started) + "\n\n" + msg;
        new AlertDialog.Builder(this)
                .setTitle(R.string.asst_offline_title)
                .setMessage(msg)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    @Override
    protected void onResume() {
        super.onResume();
        current = new WeakReference<MainActivity>(this);
        ScreenReaderService s = ScreenReaderService.get();
        if (startAfterEnable && s != null) {
            startAfterEnable = false;
            s.showCircle();
            moveTaskToBack(true);
        }
        refresh();
    }

    @Override
    protected void onStop() {
        super.onStop();
        // Keep RAM low: the big voice model is freed as soon as this screen is hidden.
        if (localVoice != null && !isChangingConfigurations()) localVoice.releaseNatural();
    }

    @Override
    protected void onDestroy() {
        if (localTts != null) localTts.shutdown();
        if (localVoice != null) { localVoice.stopNow(); localVoice.releaseNatural(); }
        super.onDestroy();
    }

    /** Called by the service when something changes, so the screen stays current. */
    static void notifyChanged() {
        final MainActivity a = current.get();
        if (a != null && !a.isFinishing()) {
            a.runOnUiThread(new Runnable() {
                @Override public void run() { a.refresh(); }
            });
        }
    }

    // ----------------------------------------------------------------- actions

    private void onStartStop() {
        ScreenReaderService s = ScreenReaderService.get();
        if (s != null && s.isCircleShown()) {
            s.hideCircle();
            refresh();
            return;
        }
        if (s == null) {
            Toast.makeText(this, R.string.need_a11y, Toast.LENGTH_LONG).show();
            startAfterEnable = true;
            Langs.setOn(this, true);
            openAccessibilitySettings();
            return;
        }
        s.showCircle();
        refresh();
        moveTaskToBack(true);   // back to the phone; the circle stays on screen
    }

    private void pickLanguage() {
        int checked = Langs.indexOf(Langs.getTarget(this));
        new AlertDialog.Builder(this)
                .setTitle(R.string.pick_lang)
                .setSingleChoiceItems(Langs.NAMES, checked, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        Langs.setTarget(MainActivity.this, Langs.CODES[which]);
                        ScreenReaderService s = ScreenReaderService.get();
                        if (s != null) s.languageChanged();
                        refresh();
                        d.dismiss();
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void pickVoice() {
        final int first = Langs.firstVoiceChoice();
        int checked = Math.max(0, Langs.voiceIndex(Langs.getVoice(this)) - first);
        String[] all = getResources().getStringArray(R.array.voice_names);
        String[] names = java.util.Arrays.copyOfRange(all, first, all.length);
        new AlertDialog.Builder(this)
                .setTitle(R.string.pick_voice)
                .setSingleChoiceItems(names, checked,
                        new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        Langs.setVoice(MainActivity.this, Langs.VOICE_CODES[which + first]);
                        ScreenReaderService s = ScreenReaderService.get();
                        if (s != null) s.voiceChanged();
                        refresh();
                        d.dismiss();
                        testVoice();
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void testVoice() {
        String target = Langs.getTarget(this);
        String text = "hi".equals(target) ? getString(R.string.test_voice_text) : Langs.name(target);
        speakText(text, target);
    }

    private void speakText(final String text, String target) {
        if (target == null || target.length() == 0) target = Langs.getTarget(this);
        ScreenReaderService s = ScreenReaderService.get();
        if (s != null && target.equals(Langs.getTarget(this))) {
            s.testVoice(text);
            return;
        }
        final String voice = Langs.getVoice(this);
        boolean nat = Langs.isNatural(voice) && NeuralVoice.supports(target);
        if (!Langs.VOICE_PHONE.equals(voice) && (nat || AppVoice.voiceFor(target) != null)) {
            if (nat) Toast.makeText(this, R.string.status_loading_voice, Toast.LENGTH_SHORT).show();
            if (localVoice == null) localVoice = new AppVoice(this);
            final AppVoice v = localVoice;
            final String code = target;
            new Thread(new Runnable() {
                @Override public void run() {
                    boolean ok = v.speakBlocking(text, code, Langs.isFemale(voice), Langs.isNatural(voice),
                            Math.round(150 * Langs.speed(MainActivity.this)));
                    if (!ok) {
                        runOnUiThread(new Runnable() {
                            @Override public void run() {
                                Toast.makeText(MainActivity.this, R.string.err_app_voice, Toast.LENGTH_LONG).show();
                                testWithPhone(text, code);
                            }
                        });
                    }
                }
            }).start();
            return;
        }
        testWithPhone(text, target);
    }

    private void testWithPhone(final String text, final String code) {
        if (localTts != null) localTts.shutdown();
        localTts = new TextToSpeech(this, new TextToSpeech.OnInitListener() {
            @Override public void onInit(int status) {
                if (status != TextToSpeech.SUCCESS) {
                    Toast.makeText(MainActivity.this, R.string.err_tts, Toast.LENGTH_LONG).show();
                    return;
                }
                localTts.setSpeechRate(0.95f * Langs.speed(MainActivity.this));
                int r = localTts.setLanguage(Langs.locale(code));
                if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
                    Toast.makeText(MainActivity.this,
                            getString(R.string.err_voice_missing, Langs.name(code)), Toast.LENGTH_LONG).show();
                }
                localTts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "test");
            }
        });
    }

    private void openAccessibilitySettings() {
        try {
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        } catch (Exception e) {
            startActivity(new Intent(Settings.ACTION_SETTINGS));
        }
    }

    // ----------------------------------------------------------------- UI

    private void refresh() {
        boolean mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        asstMicText.setText(mic ? R.string.asst_mic_ok : R.string.asst_mic_need);
        btnMic.setText(mic ? R.string.allowed : R.string.asst_mic_btn);
        btnMic.setEnabled(!mic);
        btnMic.setBackgroundResource(mic ? R.drawable.bg_btn_done : R.drawable.bg_btn_tonal);
        btnMic.setTextColor(getColor(mic ? R.color.success : R.color.brand));
        int n = AppCatalog.count();
        asstApps.setText(n > 0 ? getString(R.string.asst_apps, n) : "");
        asstApps.setVisibility(n > 0 ? View.VISIBLE : View.GONE);
        langText.setText(Langs.name(Langs.getTarget(this)));
        speedText.setText(getString(R.string.speed_label,
                getResources().getStringArray(R.array.speed_names)[Langs.speedIndex(this)]));
        java.util.List<History.Item> hist = History.list(this);
        historySub.setText(hist.isEmpty() ? getString(R.string.history_empty)
                : getString(R.string.history_count, hist.size(), preview(hist.get(0).text, 60)));
        voiceText.setText(getResources().getStringArray(R.array.voice_names)[
                Langs.voiceIndex(Langs.getVoice(this))]);

        boolean enabled = ScreenReaderService.isEnabled(this);
        btnA11y.setText(enabled ? R.string.allowed : R.string.allow);
        btnA11y.setEnabled(!enabled);
        btnA11y.setBackgroundResource(enabled ? R.drawable.bg_btn_done : R.drawable.bg_btn_tonal);
        btnA11y.setTextColor(getColor(enabled ? R.color.success : R.color.brand));

        ScreenReaderService s = ScreenReaderService.get();
        boolean running = s != null && s.isCircleShown();
        btnStartText.setText(running ? R.string.stop : R.string.start);
        btnStartIcon.setImageResource(running ? R.drawable.ic_stop : R.drawable.ic_play);
        btnStart.setBackgroundResource(running ? R.drawable.bg_btn_danger : R.drawable.bg_btn_primary);
        statusChip.setText(running ? R.string.running : R.string.not_running);
        statusChip.setCompoundDrawablesRelativeWithIntrinsicBounds(
                running ? R.drawable.dot_on : R.drawable.dot_off, 0, 0, 0);
    }

    private void setupHowTo() {
        LinearLayout list = (LinearLayout) findViewById(R.id.howList);
        int[] steps = {R.string.how_1, R.string.how_2, R.string.how_3, R.string.how_4, R.string.how_5};
        for (int i = 0; i < steps.length; i++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(0, dp(12), 0, 0);

            TextView num = new TextView(this);
            num.setText(String.valueOf(i + 1));
            num.setGravity(Gravity.CENTER);
            num.setTextColor(getColor(R.color.brand));
            num.setTypeface(null, Typeface.BOLD);
            num.setBackgroundResource(R.drawable.bg_step);
            row.addView(num, new LinearLayout.LayoutParams(dp(28), dp(28)));

            TextView t = new TextView(this);
            t.setText(steps[i]);
            t.setTextColor(getColor(R.color.text_2));
            t.setTextSize(14);
            t.setLineSpacing(0, 1.15f);
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            tp.setMarginStart(dp(12));
            row.addView(t, tp);
            list.addView(row);
        }
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
