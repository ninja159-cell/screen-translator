package com.screentranslator.app;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** The floating circle and its pop-out menu. */
public class OverlayController {

    public interface Callbacks {
        void onSpeak();
        void onPauseToggle();
        void onLanguagePicked(String code);
        void onCloseRequested();
        void onMic();
    }

    private final Context ctx;
    private final Callbacks cb;
    private final WindowManager wm;
    private final WindowManager.LayoutParams lp;

    private final LinearLayout root;
    private final View bubble, ring, panel, actions;
    private final ScrollView langScroll;
    private final ImageView bubbleIcon, pauseIcon;
    private final TextView pill, langChip, panelStatus, pauseLabel;
    private final LinearLayout langList;

    private boolean onRight = true;
    private boolean menuOpen = false;
    private boolean attached = false;
    private ReaderEngine.State state = ReaderEngine.State.IDLE;
    private String statusText = null;
    private ObjectAnimator pulse;

    @SuppressLint("InflateParams")
    public OverlayController(Context context, int windowType, Callbacks callbacks) {
        ctx = new ContextThemeWrapper(context, R.style.Theme_ScreenTranslator);
        cb = callbacks;
        wm = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);

        root = (LinearLayout) LayoutInflater.from(ctx).inflate(R.layout.overlay, null);
        bubble = root.findViewById(R.id.bubble);
        ring = root.findViewById(R.id.ring);
        bubbleIcon = (ImageView) root.findViewById(R.id.bubbleBg);
        panel = root.findViewById(R.id.panel);
        actions = root.findViewById(R.id.actions);
        langScroll = (ScrollView) root.findViewById(R.id.langScroll);
        langList = (LinearLayout) root.findViewById(R.id.langList);
        pill = (TextView) root.findViewById(R.id.pill);
        langChip = (TextView) root.findViewById(R.id.langChip);
        panelStatus = (TextView) root.findViewById(R.id.panelStatus);
        pauseIcon = (ImageView) root.findViewById(R.id.actPauseIcon);
        pauseLabel = (TextView) root.findViewById(R.id.actPauseLabel);

        lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                windowType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.RIGHT;
        lp.x = 0;
        lp.y = dp(220);

        wireBubble();
        root.findViewById(R.id.actSpeak).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                closeMenuNow();
                cb.onSpeak();
            }
        });
        root.findViewById(R.id.actMic).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                closeMenuNow();
                cb.onMic();
            }
        });
        root.findViewById(R.id.actPause).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { cb.onPauseToggle(); }
        });
        root.findViewById(R.id.actLang).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showLanguages(true); }
        });
        langChip.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showLanguages(langScroll.getVisibility() != View.VISIBLE); }
        });
        root.findViewById(R.id.actClose).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { cb.onCloseRequested(); }
        });
        root.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, MotionEvent e) {
                if (e.getAction() == MotionEvent.ACTION_OUTSIDE && menuOpen) closeMenu();
                return false;
            }
        });
        refreshChip();
        refreshPause();
        arrange();
    }

    public boolean isShown() { return attached; }

    public void show() {
        if (attached) return;
        wm.addView(root, lp);
        attached = true;
        bubble.setScaleX(0.4f);
        bubble.setScaleY(0.4f);
        bubble.setAlpha(0f);
        bubble.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(Anim.LONG)
                .setInterpolator(new OvershootInterpolator(1.1f)).withLayer().start();
    }

    public void remove() {
        if (pulse != null) pulse.cancel();
        panel.animate().cancel();
        pill.animate().cancel();
        if (attached) {
            try { wm.removeView(root); } catch (Exception ignored) { }
            attached = false;
        }
        menuOpen = false;
        panel.setVisibility(View.GONE);
    }

    public void refreshChip() {
        langChip.setText(Langs.shortName(Langs.getTarget(ctx)));
    }

    // ------------------------------------------------------------ state from engine

    public void setState(ReaderEngine.State s) {
        state = s;
        boolean busy = s == ReaderEngine.State.SPEAKING || s == ReaderEngine.State.WORKING;
        bubbleIcon.setBackgroundResource(busy ? R.drawable.bg_bubble_active : R.drawable.bg_bubble);
        bubbleIcon.setImageResource(s == ReaderEngine.State.SPEAKING ? R.drawable.ic_volume
                : s == ReaderEngine.State.PAUSED ? R.drawable.ic_pause : R.drawable.ic_translate);
        setPulse(busy);
        refreshPause();
    }

    public void setStatus(String text) {
        statusText = text;
        panelStatus.setText(text);
        panelStatus.setVisibility(text == null ? View.GONE : View.VISIBLE);
        showPill(text);
    }

    // ------------------------------------------------------------ menu

    private void toggleMenu() {
        if (menuOpen) closeMenu(); else openMenu();
    }

    private void openMenu() {
        menuOpen = true;
        showLanguages(false);
        pill.setVisibility(View.GONE);
        panel.animate().cancel();
        panel.setVisibility(View.VISIBLE);
        panel.setPivotY(dp(36));
        panel.setPivotX(onRight ? dp(280) : 0);
        panel.setAlpha(0f);
        panel.setScaleX(0.92f);
        panel.setScaleY(0.92f);
        panel.setTranslationY(-dp(6));
        panel.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f).setDuration(Anim.MEDIUM)
                .setInterpolator(Anim.ENTER).withLayer().start();
        updateLayout();
    }

    private void closeMenu() {
        if (!menuOpen) return;
        menuOpen = false;
        panel.animate().cancel();
        panel.animate().alpha(0f).scaleX(0.94f).scaleY(0.94f).translationY(-dp(4)).setDuration(Anim.SHORT)
                .setInterpolator(Anim.EXIT).withLayer()
                .withEndAction(new Runnable() {
                    @Override public void run() {
                        if (menuOpen) return;
                        panel.setVisibility(View.GONE);
                        showPill(statusText);
                        updateLayout();
                    }
                }).start();
    }

    private void closeMenuNow() {
        menuOpen = false;
        panel.animate().cancel();
        panel.setVisibility(View.GONE);
        updateLayout();
    }

    private void showLanguages(boolean showList) {
        langScroll.setVisibility(showList ? View.VISIBLE : View.GONE);
        actions.setVisibility(showList ? View.GONE : View.VISIBLE);
        if (showList) buildLanguageList();
        updateLayout();
    }

    private void buildLanguageList() {
        langList.removeAllViews();
        String current = Langs.getTarget(ctx);
        int selected = 0;
        for (int i = 0; i < Langs.CODES.length; i++) {
            final String code = Langs.CODES[i];
            boolean sel = code.equals(current);
            TextView row = new TextView(ctx);
            row.setText(Langs.NAMES[i]);
            row.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            row.setTextColor(ctx.getColor(sel ? R.color.brand : R.color.text_1));
            row.setTypeface(null, sel ? Typeface.BOLD : Typeface.NORMAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(14), 0, dp(12), 0);
            row.setMinHeight(dp(46));
            row.setBackgroundResource(sel ? R.drawable.bg_row_selected : R.drawable.bg_row);
            if (sel) {
                row.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, R.drawable.ic_check, 0);
                row.setCompoundDrawableTintList(ColorStateList.valueOf(ctx.getColor(R.color.brand)));
                selected = i;
            }
            row.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    cb.onLanguagePicked(code);
                    refreshChip();
                    showLanguages(false);
                }
            });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            p.bottomMargin = dp(2);
            langList.addView(row, p);
        }
        final int y = Math.max(0, selected * dp(48) - dp(96));
        langScroll.post(new Runnable() {
            @Override public void run() { langScroll.scrollTo(0, y); }
        });
    }

    private void refreshPause() {
        if (state == ReaderEngine.State.PAUSED) {
            pauseIcon.setImageResource(R.drawable.ic_play);
            pauseLabel.setText(R.string.act_resume);
        } else if (state == ReaderEngine.State.SPEAKING || state == ReaderEngine.State.WORKING) {
            pauseIcon.setImageResource(R.drawable.ic_pause);
            pauseLabel.setText(R.string.act_pause);
        } else {
            pauseIcon.setImageResource(R.drawable.ic_replay);
            pauseLabel.setText(R.string.act_replay);
        }
    }

    private void showPill(String text) {
        if (text == null || menuOpen) {
            pill.setVisibility(View.GONE);
        } else {
            pill.setText(text);
            if (pill.getVisibility() != View.VISIBLE) {
                pill.setVisibility(View.VISIBLE);
                Anim.fadeUp(pill, dp(4), Anim.MEDIUM);
            }
        }
        updateLayout();
    }

    private void setPulse(boolean on) {
        if (on) {
            ring.setVisibility(View.VISIBLE);
            if (pulse == null) {
                // A slow "breathing" ring while reading; it only runs while busy.
                pulse = ObjectAnimator.ofPropertyValuesHolder(ring,
                        android.animation.PropertyValuesHolder.ofFloat(View.ALPHA, 0.9f, 0.2f),
                        android.animation.PropertyValuesHolder.ofFloat(View.SCALE_X, 0.92f, 1.08f),
                        android.animation.PropertyValuesHolder.ofFloat(View.SCALE_Y, 0.92f, 1.08f));
                pulse.setDuration(900);
                pulse.setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator());
                pulse.setRepeatMode(ValueAnimator.REVERSE);
                pulse.setRepeatCount(ValueAnimator.INFINITE);
            }
            if (!pulse.isStarted()) {
                ring.setLayerType(View.LAYER_TYPE_HARDWARE, null);
                pulse.start();
            }
        } else {
            if (pulse != null) pulse.cancel();
            ring.setLayerType(View.LAYER_TYPE_NONE, null);
            ring.setAlpha(1f);
            ring.setScaleX(1f);
            ring.setScaleY(1f);
            ring.setVisibility(View.INVISIBLE);
        }
    }

    // ------------------------------------------------------------ dragging & side

    @SuppressLint("ClickableViewAccessibility")
    private void wireBubble() {
        final int slop = ViewConfiguration.get(ctx).getScaledTouchSlop();
        bubbleIcon.setOnTouchListener(new View.OnTouchListener() {
            float downRawX, downRawY;
            int startLeft, startY;
            boolean dragging, longFired;
            final Runnable longPress = new Runnable() {
                @Override public void run() {
                    if (dragging) return;
                    longFired = true;
                    bubbleIcon.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
                    bubbleIcon.animate().scaleX(1f).scaleY(1f).setDuration(120).start();
                    closeMenuNow();
                    cb.onMic();
                }
            };

            @Override public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downRawX = e.getRawX();
                        downRawY = e.getRawY();
                        startLeft = currentLeft();
                        startY = lp.y;
                        dragging = false;
                        longFired = false;
                        v.postDelayed(longPress, 450);
                        v.animate().scaleX(0.9f).scaleY(0.9f).setDuration(80).start();
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx = e.getRawX() - downRawX, dy = e.getRawY() - downRawY;
                        if (!dragging && !longFired && Math.hypot(dx, dy) > slop) {
                            dragging = true;
                            v.removeCallbacks(longPress);
                            menuOpen = false;
                            panel.setVisibility(View.GONE);
                            pill.setVisibility(View.GONE);
                            lp.gravity = Gravity.TOP | Gravity.LEFT;
                            lp.x = startLeft;
                            updateLayout();
                        }
                        if (dragging) {
                            lp.x = clamp(startLeft + (int) dx, 0, screenWidth() - root.getWidth());
                            lp.y = clamp(startY + (int) dy, 0, screenHeight() - root.getHeight());
                            updateLayout();
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        v.removeCallbacks(longPress);
                        v.animate().scaleX(1f).scaleY(1f).setDuration(120).start();
                        if (dragging) snapToEdge();
                        else if (longFired) { /* the assistant is already listening */ }
                        else if (e.getActionMasked() == MotionEvent.ACTION_UP) toggleMenu();
                        return true;
                    default:
                        return false;
                }
            }
        });
    }

    private void snapToEdge() {
        int w = root.getWidth();
        final boolean right = lp.x + w / 2 > screenWidth() / 2;
        int target = right ? screenWidth() - w : 0;
        ValueAnimator a = ValueAnimator.ofInt(lp.x, target);
        a.setDuration(Anim.MEDIUM + 40);
        a.setInterpolator(Anim.MOVE);
        a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator an) {
                lp.x = (Integer) an.getAnimatedValue();
                updateLayout();
            }
        });
        a.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                onRight = right;
                lp.gravity = Gravity.TOP | (right ? Gravity.RIGHT : Gravity.LEFT);
                lp.x = 0;
                arrange();
                showPill(statusText);
                updateLayout();
            }
        });
        a.start();
    }

    /** The circle sits at the screen edge; the menu and status open towards the middle. */
    private void arrange() {
        root.removeView(bubble);
        root.removeView(pill);
        if (onRight) {
            root.addView(pill, 0);
            root.addView(bubble);
        } else {
            root.addView(bubble, 0);
            root.addView(pill);
        }
    }

    private int currentLeft() {
        int h = lp.gravity & Gravity.HORIZONTAL_GRAVITY_MASK;
        if (h == Gravity.LEFT || h == Gravity.START) return lp.x;
        return screenWidth() - root.getWidth() - lp.x;
    }

    private void updateLayout() {
        if (attached) {
            try { wm.updateViewLayout(root, lp); } catch (Exception ignored) { }
        }
    }

    private int screenWidth() { return ctx.getResources().getDisplayMetrics().widthPixels; }

    private int screenHeight() { return ctx.getResources().getDisplayMetrics().heightPixels; }

    private static int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(Math.max(lo, hi), v)); }

    private int dp(int v) {
        return Math.round(v * ctx.getResources().getDisplayMetrics().density);
    }
}
