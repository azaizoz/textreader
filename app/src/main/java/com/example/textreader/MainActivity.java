package com.example.textreader;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.animation.ArgbEvaluator;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import android.text.Editable;
import android.text.Spannable;
import android.text.TextWatcher;
import android.text.style.BackgroundColorSpan;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.ViewAnimationUtils;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.core.content.FileProvider;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.google.android.material.textfield.TextInputEditText;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity {
    private static final String PREFS_NAME = "reader";
    private static final String KEY_DARK = "dark";
    private static final String KEY_VOICE = "voice";

    private enum PlaybackState { STOPPED, PLAYING, PAUSED }

    private TextToSpeech tts;
    private SharedPreferences prefs;
    private TextInputEditText editText;
    private View emptyState;
    private TextView tvVoiceName;
    private View statusDot;
    private MaterialButton btnRead;
    private MaterialButton btnPause;
    private MaterialButton btnStop;
    private LinearProgressIndicator progressIndicator;
    private TextView tvFileName;
    private TextView tvCharCount;
    private TextView tvStatus;
    private MaterialButton btnPasteText;
    private MaterialButton btnClearText;

    private final List<Voice> voices = new ArrayList<>();
    private int selectedVoicePosition = -1;
    private boolean ttsReady = false;

    private PlaybackState currentPlaybackState = PlaybackState.STOPPED;
    private List<String> currentChunks = new ArrayList<>();
    private int currentChunkIndex = 0;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    // --- Animations (dense but lite; all loops pause in background) ---
    private static boolean splashShown = false;
    private static boolean revealPending = false;
    private static int revealCenterX = 0;
    private static int revealCenterY = 0;
    private final Handler animHandler = new Handler(Looper.getMainLooper());
    private TextView tvBannerSubtitle;
    private AnimViews.BorderBeamView borderBeam;
    private AnimViews.ShimmerView shimmerView;
    private View textCardView;
    private ValueAnimator beamAnimator;
    private ValueAnimator shimmerAnimator;
    private ObjectAnimator pulseAnimator;
    private ObjectAnimator heroWaveAnimator;
    private ObjectAnimator emptyFloatAnimator;
    private int heroPhraseIndex = 0;
    private int lastCharCount = 0;
    private boolean resumed = false;
    private ValueAnimator charCountTicker;
    private BackgroundColorSpan highlightSpan;
    private int highlightSearchFrom = 0;

    private final Runnable rotatingTextRunnable = new Runnable() {
        @Override public void run() {
            rotateHeroPhrase();
            animHandler.postDelayed(this, 3000);
        }
    };
    private final Runnable sheenRunnable = new Runnable() {
        @Override public void run() {
            playButtonSheen();
            animHandler.postDelayed(this, 3800);
        }
    };

    private final ActivityResultLauncher<Intent> filePickerLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                    Uri uri = result.getData().getData();
                    if (uri != null) {
                        openAndExtractFile(uri);
                    }
                }
            });

    private Uri cameraPhotoUri;

    private final ActivityResultLauncher<PickVisualMediaRequest> imagePickerLauncher =
            registerForActivityResult(new ActivityResultContracts.PickVisualMedia(), uri -> {
                if (uri != null) {
                    runOcr(uri, getString(R.string.ocr_label_image));
                }
            });

    private final ActivityResultLauncher<Uri> cameraLauncher =
            registerForActivityResult(new ActivityResultContracts.TakePicture(), success -> {
                if (Boolean.TRUE.equals(success) && cameraPhotoUri != null) {
                    runOcr(cameraPhotoUri, getString(R.string.ocr_label_camera));
                }
            });

    @Override
    protected void onCreate(Bundle state) {
        prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        boolean dark = prefs.getBoolean(KEY_DARK, false);
        AppCompatDelegate.setDefaultNightMode(dark
                ? AppCompatDelegate.MODE_NIGHT_YES : AppCompatDelegate.MODE_NIGHT_NO);

        super.onCreate(state);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_main);

        progressIndicator = findViewById(R.id.progressIndicator);
        tvFileName = findViewById(R.id.tvFileName);
        editText = findViewById(R.id.editText);
        emptyState = findViewById(R.id.emptyState);
        tvVoiceName = findViewById(R.id.tvVoiceName);
        statusDot = findViewById(R.id.statusDot);
        btnRead = findViewById(R.id.btnRead);
        btnPause = findViewById(R.id.btnPause);
        btnStop = findViewById(R.id.btnStop);
        tvCharCount = findViewById(R.id.tvCharCount);
        tvStatus = findViewById(R.id.tvStatus);
        btnPasteText = findViewById(R.id.btnPasteText);
        btnClearText = findViewById(R.id.btnClearText);

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.rootLayout), (v, windowInsets) -> {
            Insets systemBars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars());
            Insets ime = windowInsets.getInsets(WindowInsetsCompat.Type.ime());

            findViewById(R.id.appBarLayout).setPadding(0, systemBars.top, 0, 0);

            int bottomInset = Math.max(systemBars.bottom, ime.bottom);
            findViewById(R.id.bottomPanel).setPadding(dp(16), dp(4), dp(16), dp(12) + bottomInset);

            return WindowInsetsCompat.CONSUMED;
        });

        ImageButton btnThemeToggle = findViewById(R.id.btnThemeToggle);
        btnThemeToggle.setImageResource(dark ? R.drawable.ic_sun : R.drawable.ic_moon);
        btnThemeToggle.setOnClickListener(v -> toggleTheme());
        findViewById(R.id.btnOpenImport).setOnClickListener(v -> showImportSheet());
        findViewById(R.id.voiceRow).setOnClickListener(v -> showVoiceSheet());

        String savedText = TextStorageManager.loadText(this);
        editText.setText(savedText);
        updateCharCount(savedText);
        updateEmptyState();

        emptyState.setOnClickListener(v -> {
            editText.requestFocus();
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(editText, InputMethodManager.SHOW_IMPLICIT);
        });
        editText.setOnFocusChangeListener((v, hasFocus) -> updateEmptyState());

        editText.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                updateCharCount(s);
                updateEmptyState();
            }

            @Override
            public void afterTextChanged(Editable s) {}
        });

        if (btnClearText != null) {
            btnClearText.setOnClickListener(v -> {
                editText.setText("");
                tvFileName.setVisibility(View.GONE);
                stopSpeech();
            });
        }

        if (btnPasteText != null) {
            btnPasteText.setOnClickListener(v -> pasteTextFromClipboard());
        }

        tts = new TextToSpeech(this, status -> runOnUiThread(() -> {
            if (status == TextToSpeech.SUCCESS) {
                ttsReady = true;
                loadVoices();
                setupTtsProgressListener();
                btnRead.setEnabled(true);
            } else {
                Toast.makeText(this, getString(R.string.tts_not_available), Toast.LENGTH_LONG).show();
            }
        }));

        btnRead.setOnClickListener(v -> startFreshReading());
        btnPause.setOnClickListener(v -> togglePauseResume());
        btnStop.setOnClickListener(v -> stopSpeech());

        updatePlaybackState(PlaybackState.STOPPED);
        setupAnimations();
    }

    // ------------------------------------------------------------------
    // Animations
    // ------------------------------------------------------------------

    private void setupAnimations() {
        tvBannerSubtitle = findViewById(R.id.tvBannerSubtitle);
        View heroCard = findViewById(R.id.heroWrap);
        View textCard = findViewById(R.id.textCardWrap);

        // Border Beam travelling around the hero card only. It is an
        // overlay view with its own hardware layer inside heroWrap, so
        // its per-frame redraw never repaints the hero content (as a
        // foreground drawable it invalidated the whole card each frame).
        if (heroCard instanceof android.widget.FrameLayout) {
            borderBeam = new AnimViews.BorderBeamView(this, getColor(R.color.primary));
            // Height must track the card exactly: MATCH_PARENT inside a
            // wrap_content FrameLayout would stretch the overlay (and
            // the wrap) to the whole scroll viewport.
            android.widget.FrameLayout.LayoutParams beamLp =
                    new android.widget.FrameLayout.LayoutParams(
                            android.view.ViewGroup.LayoutParams.MATCH_PARENT, 0);
            ((android.widget.FrameLayout) heroCard).addView(borderBeam, beamLp);
            View heroInner = findViewById(R.id.heroCard);
            heroInner.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, orr, ob) -> {
                if (beamLp.height != b - t) {
                    beamLp.height = b - t;
                    borderBeam.setLayoutParams(beamLp);
                }
            });
        }
        // Shimmer overlay on the text card, shown while importing / OCR.
        textCardView = findViewById(R.id.textCard);
        if (textCard instanceof android.widget.FrameLayout && textCardView != null) {
            shimmerView = new AnimViews.ShimmerView(this);
            shimmerView.setVisibility(View.GONE);
            android.widget.FrameLayout.LayoutParams shimmerLp =
                    new android.widget.FrameLayout.LayoutParams(
                            android.view.ViewGroup.LayoutParams.MATCH_PARENT, 0);
            ((android.widget.FrameLayout) textCard).addView(shimmerView, shimmerLp);
            textCardView.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, orr, ob) -> {
                if (shimmerLp.height != b - t) {
                    shimmerLp.height = b - t;
                    shimmerView.setLayoutParams(shimmerLp);
                }
            });
        }
        // Transform/alpha loops get their own layers so they composite
        // instead of redrawing their parents every frame.
        View emptyIconView = findViewById(R.id.emptyIcon);
        if (emptyIconView != null) {
            emptyIconView.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        }
        if (tvBannerSubtitle != null) {
            tvBannerSubtitle.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        }

        // Press-scale feedback everywhere it makes sense.
        Anim.pressScale(btnRead);
        Anim.pressScale(btnPause);
        Anim.pressScale(btnStop);
        Anim.pressScale(btnPasteText);
        Anim.pressScale(btnClearText);
        Anim.pressScale(findViewById(R.id.voiceRow));
        Anim.pressScale(findViewById(R.id.btnOpenImport));
        Anim.pressScale(findViewById(R.id.btnThemeToggle));

        // BlurFade staggered entrance.
        List<View> entrance = new ArrayList<>();
        entrance.add(findViewById(R.id.appBarLayout));
        entrance.add(heroCard);
        entrance.add(textCard);
        entrance.add(findViewById(R.id.bottomPanel));
        // No RenderEffect blur on the big cards: it left the text card
        // invisible on the emulator. Fade + rise only here.
        Anim.stagger(entrance, 60, 90, false);

        if (!splashShown) {
            splashShown = true;
            showSplash();
        }
        if (revealPending) {
            revealPending = false;
            View root = findViewById(R.id.rootLayout);
            root.post(() -> {
                if (Anim.reducedMotion(this)) return;
                float radius = (float) Math.hypot(root.getWidth(), root.getHeight());
                android.animation.Animator reveal = ViewAnimationUtils
                        .createCircularReveal(root, revealCenterX, revealCenterY, 0, radius);
                reveal.setDuration(520);
                reveal.setInterpolator(new DecelerateInterpolator(1.4f));
                reveal.start();
            });
        }
    }

    /** Threads-style logo line-draw splash, ~1.4s, tap to skip. */
    private void showSplash() {
        if (Anim.reducedMotion(this)) return;
        FrameLayout overlay = new FrameLayout(this);
        overlay.setBackgroundColor(getColor(R.color.background));
        overlay.setClickable(true);

        AnimViews.LogoDrawView logo =
                new AnimViews.LogoDrawView(this, getColor(R.color.primary));
        FrameLayout.LayoutParams logoParams = new FrameLayout.LayoutParams(dp(220), dp(220));
        logoParams.gravity = Gravity.CENTER;
        logoParams.bottomMargin = dp(70);
        overlay.addView(logo, logoParams);

        TextView name = new TextView(this);
        name.setText(R.string.app_name);
        name.setTextColor(getColor(R.color.text_primary));
        name.setTextSize(26);
        name.setTypeface(name.getTypeface(), android.graphics.Typeface.BOLD);
        name.setAlpha(0f);
        FrameLayout.LayoutParams nameParams = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        nameParams.gravity = Gravity.CENTER;
        nameParams.topMargin = dp(190);
        overlay.addView(name, nameParams);

        FrameLayout decor = (FrameLayout) getWindow().getDecorView();
        decor.addView(overlay, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        ValueAnimator draw = ValueAnimator.ofFloat(0f, 1f);
        draw.setDuration(1050);
        draw.setInterpolator(new DecelerateInterpolator(1.2f));
        draw.addUpdateListener(a -> {
            float p = (float) a.getAnimatedValue();
            logo.setProgress(p);
            if (p > 0.55f) name.setAlpha(Math.min(1f, (p - 0.55f) / 0.35f));
        });
        Runnable dismiss = () -> {
            draw.cancel();
            overlay.animate().alpha(0f).setDuration(300)
                    .withEndAction(() -> decor.removeView(overlay)).start();
        };
        draw.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator a) {
                animHandler.postDelayed(dismiss, 220);
            }
        });
        overlay.setOnClickListener(v -> dismiss.run());
        draw.start();
    }

    private void startAnimationLoops() {
        if (Anim.reducedMotion(this)) return;
        if (borderBeam != null && beamAnimator == null) {
            beamAnimator = ValueAnimator.ofFloat(0f, 1f);
            beamAnimator.setDuration(4200);
            beamAnimator.setRepeatCount(ValueAnimator.INFINITE);
            beamAnimator.setInterpolator(new android.view.animation.LinearInterpolator());
            beamAnimator.addUpdateListener(a ->
                    borderBeam.setPhase((float) a.getAnimatedValue()));
        }
        if (beamAnimator != null) beamAnimator.start();

        View emptyIcon = findViewById(R.id.emptyIcon);
        if (emptyIcon != null && emptyFloatAnimator == null) {
            emptyFloatAnimator = ObjectAnimator.ofFloat(
                    emptyIcon, View.TRANSLATION_Y, -dp(5), dp(5));
            emptyFloatAnimator.setDuration(1600);
            emptyFloatAnimator.setRepeatMode(ValueAnimator.REVERSE);
            emptyFloatAnimator.setRepeatCount(ValueAnimator.INFINITE);
            emptyFloatAnimator.setInterpolator(
                    new android.view.animation.AccelerateDecelerateInterpolator());
        }
        if (emptyFloatAnimator != null
                && emptyState.getVisibility() == View.VISIBLE) {
            if (!emptyFloatAnimator.isRunning()) emptyFloatAnimator.start();
        }

        animHandler.removeCallbacks(rotatingTextRunnable);
        animHandler.removeCallbacks(sheenRunnable);
        animHandler.postDelayed(rotatingTextRunnable, 3000);
        animHandler.postDelayed(sheenRunnable, 1600);
        if (currentPlaybackState == PlaybackState.PLAYING) startReadingAnimations();
    }

    private void stopAnimationLoops() {
        animHandler.removeCallbacks(rotatingTextRunnable);
        animHandler.removeCallbacks(sheenRunnable);
        if (beamAnimator != null) beamAnimator.cancel();
        if (emptyFloatAnimator != null) emptyFloatAnimator.cancel();
        if (shimmerAnimator != null) shimmerAnimator.cancel();
        stopReadingAnimations();
    }

    private void rotateHeroPhrase() {
        if (tvBannerSubtitle == null || Anim.reducedMotion(this)) return;
        int[] phrases = {R.string.hero_phrase_1, R.string.hero_phrase_2,
                R.string.hero_phrase_3, R.string.hero_phrase_4};
        heroPhraseIndex = (heroPhraseIndex + 1) % phrases.length;
        tvBannerSubtitle.animate().alpha(0f).translationY(-14f).setDuration(240)
                .withEndAction(() -> {
                    tvBannerSubtitle.setText(phrases[heroPhraseIndex]);
                    tvBannerSubtitle.setTranslationY(14f);
                    tvBannerSubtitle.animate().alpha(1f).translationY(0f)
                            .setDuration(320)
                            .setInterpolator(new OvershootInterpolator(1.4f)).start();
                }).start();
    }

    private void playButtonSheen() {
        if (btnRead == null || Anim.reducedMotion(this)) return;
        int from = getColor(R.color.primary);
        int glow = Color.rgb(139, 124, 255);
        ValueAnimator sheen = ValueAnimator.ofObject(new ArgbEvaluator(), from, glow, from);
        sheen.setDuration(700);
        sheen.addUpdateListener(a -> btnRead.setBackgroundTintList(
                android.content.res.ColorStateList.valueOf((int) a.getAnimatedValue())));
        sheen.start();
    }

    private void startReadingAnimations() {
        if (!resumed || Anim.reducedMotion(this)) return;
        if (pulseAnimator == null && statusDot != null) {
            pulseAnimator = Anim.pulse(statusDot, 1f, 1.7f, 520);
        }
        if (pulseAnimator != null && !pulseAnimator.isRunning()) pulseAnimator.start();
        View heroGraphic = findViewById(R.id.ivBannerGraphic);
        if (heroWaveAnimator == null && heroGraphic != null) {
            heroWaveAnimator = ObjectAnimator.ofFloat(
                    heroGraphic, View.SCALE_Y, 1f, 1.07f);
            heroWaveAnimator.setDuration(430);
            heroWaveAnimator.setRepeatMode(ValueAnimator.REVERSE);
            heroWaveAnimator.setRepeatCount(ValueAnimator.INFINITE);
            heroWaveAnimator.addUpdateListener(a -> {
                float v = (float) a.getAnimatedValue();
                heroGraphic.setScaleX(2f - v);
                heroGraphic.setRotation((v - 1f) * 34f);
            });
        }
        if (heroWaveAnimator != null && !heroWaveAnimator.isRunning()) {
            heroWaveAnimator.start();
        }
    }

    private void stopReadingAnimations() {
        if (pulseAnimator != null) pulseAnimator.cancel();
        if (statusDot != null) { statusDot.setScaleX(1f); statusDot.setScaleY(1f); }
        if (heroWaveAnimator != null) heroWaveAnimator.cancel();
        View heroGraphic = findViewById(R.id.ivBannerGraphic);
        if (heroGraphic != null) {
            heroGraphic.setScaleX(1f);
            heroGraphic.setScaleY(1f);
            heroGraphic.setRotation(0f);
        }
    }

    private void setLoading(boolean loading) {
        progressIndicator.setVisibility(loading ? View.VISIBLE : View.GONE);
        if (shimmerView == null || textCardView == null) return;
        if (loading && resumed && !Anim.reducedMotion(this)) {
            shimmerView.setVisibility(View.VISIBLE);
            if (shimmerAnimator == null) {
                shimmerAnimator = ValueAnimator.ofFloat(0f, 1f);
                shimmerAnimator.setDuration(1150);
                shimmerAnimator.setRepeatCount(ValueAnimator.INFINITE);
                shimmerAnimator.setInterpolator(
                        new android.view.animation.LinearInterpolator());
                shimmerAnimator.addUpdateListener(a ->
                        shimmerView.setPhase((float) a.getAnimatedValue()));
            }
            if (!shimmerAnimator.isRunning()) shimmerAnimator.start();
        } else {
            if (shimmerAnimator != null) shimmerAnimator.cancel();
            shimmerView.setVisibility(View.GONE);
        }
    }

    private void showFilePill(String label) {
        tvFileName.setText(label);
        tvFileName.setVisibility(View.VISIBLE);
        Anim.slideInFromBottom(tvFileName);
    }

    /** Sliding in-app success banner (nicer than a toast). */
    private void showSuccessBanner(String message) {
        FrameLayout decor = (FrameLayout) getWindow().getDecorView();
        TextView banner = new TextView(this);
        banner.setText("✓  " + message);
        banner.setTextColor(Color.WHITE);
        banner.setTextSize(14);
        banner.setTypeface(banner.getTypeface(), android.graphics.Typeface.BOLD);
        banner.setPadding(dp(18), dp(11), dp(18), dp(11));
        android.graphics.drawable.GradientDrawable bg =
                new android.graphics.drawable.GradientDrawable();
        bg.setColor(getColor(R.color.primary));
        bg.setCornerRadius(dp(999));
        banner.setBackground(bg);
        banner.setElevation(dp(6));
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        params.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        params.bottomMargin = dp(150);
        decor.addView(banner, params);
        banner.setAlpha(0f);
        banner.setTranslationY(dp(46));
        banner.animate().alpha(1f).translationY(0f).setDuration(380)
                .setInterpolator(new OvershootInterpolator(1.3f)).start();
        animHandler.postDelayed(() -> banner.animate().alpha(0f)
                .translationY(dp(30)).setDuration(300)
                .withEndAction(() -> decor.removeView(banner)).start(), 2300);
    }

    private void staggerSheetRows(BottomSheetDialog dialog, int... rowIds) {
        List<View> rows = new ArrayList<>();
        for (int id : rowIds) {
            View row = dialog.findViewById(id);
            if (row != null) { rows.add(row); Anim.pressScale(row); }
        }
        Anim.stagger(rows, 70, 65);
    }

    private void highlightChunk(int index) {
        if (index < 0 || index >= currentChunks.size()) return;
        Editable editable = editText.getText();
        if (editable == null) return;
        clearHighlight();
        String chunk = currentChunks.get(index).trim();
        String probe = chunk.substring(0, Math.min(24, chunk.length()));
        // Bounded forward search on the Editable (no whole-text copy per
        // chunk); the window is generous because cleaning may have
        // rewritten some words between chunks.
        int from = Math.min(highlightSearchFrom, editable.length());
        int windowEnd = Math.min(editable.length(), from + 8192);
        int start = android.text.TextUtils.indexOf(editable, probe, from, windowEnd);
        if (start < 0) {
            start = android.text.TextUtils.indexOf(editable, probe, 0, editable.length());
        }
        if (start < 0) return;
        int end = Math.min(editable.length(), start + chunk.length());
        highlightSpan = new BackgroundColorSpan(getColor(R.color.primary_container));
        editable.setSpan(highlightSpan, start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        highlightSearchFrom = end;
        try { editText.setSelection(start); } catch (Exception ignored) {}
    }

    private void clearHighlight() {
        Editable editable = editText != null ? editText.getText() : null;
        if (editable != null && highlightSpan != null) {
            editable.removeSpan(highlightSpan);
        }
        highlightSpan = null;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private Boolean emptyStateShown;

    private void updateEmptyState() {
        boolean empty = editText.getText() == null || editText.getText().length() == 0;
        boolean showEmpty = empty && !editText.hasFocus();
        if (emptyStateShown != null && emptyStateShown == showEmpty) return;
        emptyStateShown = showEmpty;
        emptyState.setVisibility(showEmpty ? View.VISIBLE : View.GONE);
        editText.setHint(showEmpty ? "" : getString(R.string.hint_write_text));
        if (emptyFloatAnimator != null) {
            if (showEmpty && resumed && !Anim.reducedMotion(this)) {
                if (!emptyFloatAnimator.isRunning()) emptyFloatAnimator.start();
            } else if (!showEmpty) {
                emptyFloatAnimator.cancel();
            }
        }
    }

    private BottomSheetDialog createSheet(int layoutId) {
        BottomSheetDialog dialog = new BottomSheetDialog(this);
        dialog.setContentView(layoutId);
        View sheet = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
        if (sheet != null) {
            sheet.setBackgroundResource(android.R.color.transparent);
        }
        return dialog;
    }

    private void showImportSheet() {
        if (isFinishing() || isDestroyed()) return;
        BottomSheetDialog dialog = createSheet(R.layout.sheet_import);
        dialog.findViewById(R.id.btnCloseImportSheet).setOnClickListener(v -> dialog.dismiss());
        dialog.findViewById(R.id.rowImportPdf).setOnClickListener(v -> {
            dialog.dismiss();
            openFilePicker("application/pdf");
        });
        dialog.findViewById(R.id.rowImportWord).setOnClickListener(v -> {
            dialog.dismiss();
            openFilePicker(
                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                    "application/msword");
        });
        dialog.findViewById(R.id.rowImportTxt).setOnClickListener(v -> {
            dialog.dismiss();
            openFilePicker("text/plain");
        });
        dialog.findViewById(R.id.rowImportImage).setOnClickListener(v -> {
            dialog.dismiss();
            imagePickerLauncher.launch(new PickVisualMediaRequest.Builder()
                    .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE)
                    .build());
        });
        dialog.findViewById(R.id.rowImportCamera).setOnClickListener(v -> {
            dialog.dismiss();
            openCamera();
        });
        dialog.show();
        staggerSheetRows(dialog, R.id.rowImportPdf, R.id.rowImportWord,
                R.id.rowImportTxt, R.id.rowImportImage, R.id.rowImportCamera);
    }

    private void showVoiceSheet() {
        if (isFinishing() || isDestroyed()) return;
        BottomSheetDialog dialog = createSheet(R.layout.sheet_voice);
        dialog.findViewById(R.id.btnCloseVoiceSheet).setOnClickListener(v -> dialog.dismiss());
        LinearLayout container = dialog.findViewById(R.id.voicesContainer);

        if (voices.isEmpty()) {
            TextView message = new TextView(this);
            message.setText(ttsReady ? R.string.voice_none : R.string.voice_loading);
            message.setTextColor(getColor(R.color.text_secondary));
            message.setTextSize(14);
            message.setPadding(0, dp(16), 0, dp(8));
            container.addView(message);
            dialog.show();
            Anim.blurFadeIn(message, 60);
            return;
        }

        String[] languages = {"ar", "fr", "en"};
        int[] groupTitles = {R.string.voice_group_ar, R.string.voice_group_fr, R.string.voice_group_en};
        LayoutInflater inflater = LayoutInflater.from(this);
        for (int g = 0; g < languages.length; g++) {
            List<Integer> positions = new ArrayList<>();
            for (int i = 0; i < voices.size(); i++) {
                if (languages[g].equals(voices.get(i).getLocale().getLanguage())) positions.add(i);
            }
            if (positions.isEmpty()) continue;

            TextView header = new TextView(this);
            header.setText(groupTitles[g]);
            header.setTextColor(getColor(R.color.primary));
            header.setTextSize(14);
            header.setTypeface(header.getTypeface(), android.graphics.Typeface.BOLD);
            header.setPadding(0, dp(18), 0, dp(8));
            container.addView(header);

            for (int n = 0; n < positions.size(); n++) {
                int position = positions.get(n);
                Voice voice = voices.get(position);
                View row = inflater.inflate(R.layout.item_voice, container, false);
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
                if (n > 0) params.topMargin = dp(8);
                row.setLayoutParams(params);

                boolean selected = position == selectedVoicePosition;
                if (selected) row.setBackgroundResource(R.drawable.bg_voice_row_selected);
                ImageView check = row.findViewById(R.id.ivVoiceCheck);
                check.setImageResource(selected
                        ? R.drawable.ic_check_circle : R.drawable.ic_radio_unchecked);
                TextView name = row.findViewById(R.id.tvVoiceRowName);
                name.setText(voiceDisplayName(voice, n, positions.size()));
                TextView sub = row.findViewById(R.id.tvVoiceRowSub);
                sub.setText(voiceSubtitle(voice));

                row.setOnClickListener(v -> {
                    selectVoice(position);
                    dialog.dismiss();
                });
                row.findViewById(R.id.btnVoicePreview)
                        .setOnClickListener(v -> previewVoice(voice));
                container.addView(row);
            }
        }
        dialog.show();
        List<View> rows = new ArrayList<>();
        for (int i = 0; i < container.getChildCount(); i++) {
            View child = container.getChildAt(i);
            rows.add(child);
            Anim.pressScale(child);
        }
        Anim.stagger(rows, 60, 45);
    }

    private String voiceDisplayName(Voice voice, int indexInGroup, int groupSize) {
        if (groupSize == 1) return getString(R.string.voice_system);
        return getString(R.string.voice_number_format, indexInGroup + 1);
    }

    private String voiceSubtitle(Voice voice) {
        String localeName = voice.getLocale().getDisplayName(getResources().getConfiguration().getLocales().get(0));
        String availability = getString(voice.isNetworkConnectionRequired()
                ? R.string.voice_online : R.string.voice_on_device);
        return localeName + " · " + availability;
    }

    private String voiceGroupTitle(String language) {
        switch (language) {
            case "fr": return getString(R.string.voice_group_fr);
            case "en": return getString(R.string.voice_group_en);
            default: return getString(R.string.voice_group_ar);
        }
    }

    private void selectVoice(int position) {
        if (position < 0 || position >= voices.size()) return;
        selectedVoicePosition = position;
        Voice chosen = voices.get(position);
        prefs.edit().putString(KEY_VOICE, chosen.getName()).apply();
        updateVoiceLabel();
    }

    private void updateVoiceLabel() {
        Voice voice = getSelectedVoice();
        if (voice == null) {
            tvVoiceName.setText(R.string.default_voice_name);
            return;
        }
        String language = voice.getLocale().getLanguage();
        int indexInGroup = 0;
        int groupSize = 0;
        for (int i = 0; i < voices.size(); i++) {
            if (!language.equals(voices.get(i).getLocale().getLanguage())) continue;
            if (i == selectedVoicePosition) indexInGroup = groupSize;
            groupSize++;
        }
        tvVoiceName.setText(getString(R.string.voice_panel_format,
                voiceGroupTitle(language), voiceDisplayName(voice, indexInGroup, groupSize)));
    }

    private void previewVoice(Voice voice) {
        if (tts == null || !ttsReady) return;
        boolean wasPaused = currentPlaybackState == PlaybackState.PAUSED;
        int savedChunkIndex = currentChunkIndex;
        stopSpeech();
        if (wasPaused) {
            // Keep the paused reading position so resume still works after preview.
            currentChunkIndex = savedChunkIndex;
            updatePlaybackState(PlaybackState.PAUSED);
        }
        tts.setVoice(voice);
        int sample;
        switch (voice.getLocale().getLanguage()) {
            case "fr": sample = R.string.voice_sample_fr; break;
            case "en": sample = R.string.voice_sample_en; break;
            default: sample = R.string.voice_sample_ar; break;
        }
        tts.speak(getString(sample), TextToSpeech.QUEUE_FLUSH, null, "preview");
    }

    private void toggleTheme() {
        View icon = findViewById(R.id.btnThemeToggle);
        if (icon != null && !Anim.reducedMotion(this)) {
            int[] location = new int[2];
            icon.getLocationOnScreen(location);
            revealCenterX = location[0] + icon.getWidth() / 2;
            revealCenterY = location[1] + icon.getHeight() / 2;
            revealPending = true;
            icon.animate().rotationBy(180f).scaleX(0.7f).scaleY(0.7f)
                    .setDuration(210)
                    .withEndAction(this::applyThemeToggle).start();
            return;
        }
        applyThemeToggle();
    }

    private void applyThemeToggle() {
        boolean currentDark = prefs.getBoolean(KEY_DARK, false);
        boolean newDark = !currentDark;
        String currentText = editText.getText() != null ? editText.getText().toString() : "";
        TextStorageManager.saveText(this, currentText);
        prefs.edit().putBoolean(KEY_DARK, newDark).apply();
        AppCompatDelegate.setDefaultNightMode(newDark
                ? AppCompatDelegate.MODE_NIGHT_YES : AppCompatDelegate.MODE_NIGHT_NO);
    }

    private void openFilePicker(String... mimeTypes) {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes);
        filePickerLauncher.launch(intent);
    }

    private void openAndExtractFile(Uri uri) {
        setLoading(true);
        executor.execute(() -> {
            FileTextExtractor.ExtractionResult result = FileTextExtractor.extractText(this, uri);
            runOnUiThread(() -> {
                setLoading(false);
                if (result.isSuccess()) {
                    editText.setText(result.text);
                    showFilePill(result.fileName);
                    TextStorageManager.saveText(this, result.text);
                    showSuccessBanner(getString(R.string.success_import));
                } else {
                    Toast.makeText(this, result.errorMessage, Toast.LENGTH_LONG).show();
                }
            });
        });
    }

    private void openCamera() {
        try {
            File cameraDir = new File(getCacheDir(), "camera");
            if (!cameraDir.exists() && !cameraDir.mkdirs()) {
                Toast.makeText(this, R.string.ocr_failed, Toast.LENGTH_LONG).show();
                return;
            }
            File photo = new File(cameraDir, "ocr_capture.jpg");
            cameraPhotoUri = FileProvider.getUriForFile(
                    this, getPackageName() + ".fileprovider", photo);
            cameraLauncher.launch(cameraPhotoUri);
        } catch (Exception e) {
            Toast.makeText(this, R.string.ocr_failed, Toast.LENGTH_LONG).show();
        }
    }

    private void runOcr(Uri uri, String label) {
        stopSpeech();
        setLoading(true);
        Toast.makeText(this, R.string.ocr_running, Toast.LENGTH_SHORT).show();
        executor.execute(() -> {
            OcrEngine.OcrResult result = OcrEngine.recognize(this, uri);
            runOnUiThread(() -> {
                setLoading(false);
                if (isFinishing() || isDestroyed()) return;
                if (result.success && !result.text.isEmpty()) {
                    editText.setText(result.text);
                    showFilePill(label);
                    TextStorageManager.saveText(this, result.text);
                    showSuccessBanner(getString(R.string.success_ocr));
                } else if (result.success) {
                    Toast.makeText(this, R.string.ocr_no_text, Toast.LENGTH_LONG).show();
                } else {
                    Toast.makeText(this, R.string.ocr_failed, Toast.LENGTH_LONG).show();
                }
            });
        });
    }

    private void loadVoices() {
        // Filtering/sorting the (potentially long) system voice list runs
        // off the UI thread so startup and the splash never wait on it.
        executor.execute(() -> {
            Set<Voice> all = tts != null ? tts.getVoices() : null;
            if (all == null) return;
            List<String> wanted = Arrays.asList("ar", "fr", "en");
            List<Voice> filtered = new ArrayList<>();
            for (Voice v : all) {
                if (v.getLocale() != null
                        && wanted.contains(v.getLocale().getLanguage())) {
                    filtered.add(v);
                }
            }
            filtered.sort(Comparator
                    .comparingInt((Voice v) -> wanted.indexOf(v.getLocale().getLanguage()))
                    .thenComparing(Voice::getName));
            String saved = prefs.getString(KEY_VOICE, "");
            runOnUiThread(() -> {
                voices.clear();
                voices.addAll(filtered);
                selectedVoicePosition = voices.isEmpty() ? -1 : 0;
                for (int i = 0; i < voices.size(); i++) {
                    if (Objects.equals(voices.get(i).getName(), saved)) {
                        selectedVoicePosition = i;
                        break;
                    }
                }
                updateVoiceLabel();
            });
        });
    }

    private void setupTtsProgressListener() {
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override
            public void onStart(String utteranceId) {
                if (utteranceId != null && utteranceId.startsWith("chunk_")) {
                    try {
                        int index = Integer.parseInt(utteranceId.substring(6));
                        currentChunkIndex = index;
                        runOnUiThread(() -> highlightChunk(index));
                    } catch (NumberFormatException ignored) { }
                }
            }

            @Override
            public void onDone(String utteranceId) {
                if (utteranceId != null && utteranceId.startsWith("chunk_")) {
                    try {
                        int index = Integer.parseInt(utteranceId.substring(6));
                        if (index >= currentChunks.size() - 1) {
                            runOnUiThread(() -> {
                                clearHighlight();
                                updatePlaybackState(PlaybackState.STOPPED);
                            });
                        }
                    } catch (NumberFormatException ignored) { }
                }
            }

            @Override
            public void onError(String utteranceId) { }
        });
    }

    private void startFreshReading() {
        stopSpeech();
        String rawText = editText.getText() != null ? editText.getText().toString() : "";
        Voice selectedVoice = getSelectedVoice();
        boolean isArabicVoice = selectedVoice != null && selectedVoice.getLocale() != null &&
                "ar".equalsIgnoreCase(selectedVoice.getLocale().getLanguage());

        String cleaned = TextCleaner.cleanForSpeech(rawText, isArabicVoice);
        if (cleaned.isEmpty()) {
            editText.setError(getString(R.string.write_something));
            return;
        }

        int maxLen = Math.min(TextToSpeech.getMaxSpeechInputLength(), 240);
        currentChunks = TextCleaner.splitIntoChunks(cleaned, maxLen);
        currentChunkIndex = 0;
        highlightSearchFrom = 0;
        clearHighlight();

        if (selectedVoice != null) {
            tts.setVoice(selectedVoice);
        }

        speakFromCurrentChunk();
    }

    private void togglePauseResume() {
        if (currentPlaybackState == PlaybackState.PLAYING) {
            if (tts != null) {
                tts.stop();
            }
            updatePlaybackState(PlaybackState.PAUSED);
        } else if (currentPlaybackState == PlaybackState.PAUSED) {
            speakFromCurrentChunk();
        }
    }

    private void speakFromCurrentChunk() {
        if (currentChunks.isEmpty() || currentChunkIndex >= currentChunks.size()) {
            updatePlaybackState(PlaybackState.STOPPED);
            return;
        }

        Voice selectedVoice = getSelectedVoice();
        if (selectedVoice != null) {
            tts.setVoice(selectedVoice);
        }

        for (int i = currentChunkIndex; i < currentChunks.size(); i++) {
            tts.speak(currentChunks.get(i), TextToSpeech.QUEUE_ADD, null, "chunk_" + i);
        }

        updatePlaybackState(PlaybackState.PLAYING);
    }

    private void stopSpeech() {
        if (tts != null) {
            tts.stop();
        }
        currentChunkIndex = 0;
        updatePlaybackState(PlaybackState.STOPPED);
    }

    /** Locale-aware character count: plural form + grouped digits. */
    private String formatCharCount(int count) {
        java.util.Locale locale = getResources().getConfiguration().getLocales().get(0);
        String number = java.text.NumberFormat.getIntegerInstance(locale).format(count);
        return getResources().getQuantityString(R.plurals.character_count, count, number);
    }

    private void updateCharCount(CharSequence s) {
        if (tvCharCount == null) return;
        int count = s != null ? s.length() : 0;
        int previous = lastCharCount;
        lastCharCount = count;
        if (charCountTicker != null) charCountTicker.cancel();
        if (Math.abs(count - previous) >= 20 && !Anim.reducedMotion(this)) {
            Anim.pop(tvCharCount);
            charCountTicker = ValueAnimator.ofInt(previous, count);
            charCountTicker.setDuration(450);
            charCountTicker.addUpdateListener(a -> tvCharCount.setText(
                    formatCharCount((int) a.getAnimatedValue())));
            charCountTicker.start();
        } else {
            tvCharCount.setText(formatCharCount(count));
        }
    }

    private void pasteTextFromClipboard() {
        ClipboardManager clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (clipboard != null && clipboard.hasPrimaryClip()) {
            ClipData clip = clipboard.getPrimaryClip();
            if (clip != null && clip.getItemCount() > 0) {
                CharSequence text = clip.getItemAt(0).getText();
                if (text != null) {
                    editText.setText(text);
                    tvFileName.setVisibility(View.GONE);
                    showSuccessBanner(getString(R.string.success_paste));
                }
            }
        }
    }

    private void updatePlaybackState(PlaybackState state) {
        currentPlaybackState = state;
        if (state == PlaybackState.PLAYING) {
            startReadingAnimations();
        } else {
            stopReadingAnimations();
            if (state == PlaybackState.STOPPED) clearHighlight();
        }
        switch (state) {
            case PLAYING -> {
                btnRead.setEnabled(true);
                btnPause.setEnabled(true);
                btnPause.setText(R.string.pause);
                btnPause.setIconResource(R.drawable.ic_pause);
                btnStop.setEnabled(true);
                if (tvStatus != null) tvStatus.setText(R.string.status_playing);
                if (statusDot != null) statusDot.setBackgroundResource(R.drawable.bg_status_dot_playing);
            }
            case PAUSED -> {
                btnRead.setEnabled(true);
                btnPause.setEnabled(true);
                btnPause.setText(R.string.resume);
                btnPause.setIconResource(R.drawable.ic_play);
                btnStop.setEnabled(true);
                if (tvStatus != null) tvStatus.setText(R.string.status_paused);
                if (statusDot != null) statusDot.setBackgroundResource(R.drawable.bg_status_dot_paused);
            }
            case STOPPED -> {
                btnRead.setEnabled(true);
                btnPause.setEnabled(false);
                btnPause.setText(R.string.pause);
                btnPause.setIconResource(R.drawable.ic_pause);
                btnStop.setEnabled(false);
                if (tvStatus != null) tvStatus.setText(R.string.status_ready);
                if (statusDot != null) statusDot.setBackgroundResource(R.drawable.bg_status_dot);
            }
        }
    }

    private Voice getSelectedVoice() {
        if (selectedVoicePosition >= 0 && selectedVoicePosition < voices.size()) {
            return voices.get(selectedVoicePosition);
        }
        return null;
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        startAnimationLoops();
    }

    @Override
    protected void onPause() {
        resumed = false;
        stopAnimationLoops();
        super.onPause();
        if (editText.getText() != null) {
            TextStorageManager.saveText(this, editText.getText().toString());
        }
    }

    @Override
    protected void onDestroy() {
        animHandler.removeCallbacksAndMessages(null);
        if (beamAnimator != null) beamAnimator.cancel();
        if (shimmerAnimator != null) shimmerAnimator.cancel();
        if (emptyFloatAnimator != null) emptyFloatAnimator.cancel();
        if (charCountTicker != null) charCountTicker.cancel();
        stopReadingAnimations();
        executor.shutdown();
        if (tts != null) {
            tts.stop();
            tts.shutdown();
        }
        super.onDestroy();
    }
}
