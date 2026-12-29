package com.custom.glassfp;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.PowerManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity {

    private static final int REQ_PICK_WALLPAPER = 101;
    private static final int REQ_PICK_SCREENSHOT = 102;
    private static final int REQ_PICK_GIF = 103;
    private boolean pendingAutoWallpaperAfterStoragePerm = false;
    private TextView profileBadge;
    private TextView scannerTitleView;
    private Button btnUltView;
    private Button btnOptView;
    private TextView posXValueText;
    private TextView posYValueText;

    private int posX;
    private int posY;
    private int iconSize;
    private int effectSize;
    private int animMode;
    private int emojiTrail;
    private int iconType;
    private String customSymbol;
    private String emojiBurstSet;

    private LiquidDropView previewDropView;
    private ImageView bgView;
    private TargetRingView targetRing;
    private SeekBar iconSizeSlider;
    private SeekBar effectSizeSlider;
    private TextView iconSizeValueText;
    private TextView effectSizeValueText;
    private TextView statusBadge;
    private Button enableBtn;

    private final List<TextView> modeChips = new ArrayList<>();

    private SharedPreferences prefs;
    private boolean isDragging = false;

    private final java.util.concurrent.ExecutorService bgExecutor = java.util.concurrent.Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private int colSurface;
    private int colSurfaceContainer;
    private int colPrimary;
    private int colOnPrimary;
    private int colSecondaryContainer;
    private int colOnSecondaryContainer;
    private int colOnSurface;
    private int colOnSurfaceVariant;
    private int colOutline;

    private class TargetRingView extends View {
        final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        public TargetRingView(Context ctx) {
            super(ctx);
            ringPaint.setStyle(Paint.Style.STROKE);
            ringPaint.setStrokeWidth(dp(1.8f));
            ringPaint.setColor(0x99FFFFFF);
            areaPaint.setStyle(Paint.Style.STROKE);
            areaPaint.setStrokeWidth(dp(2f));
            areaPaint.setColor(0xEEFFC107);
            areaPaint.setPathEffect(new android.graphics.DashPathEffect(new float[]{dp(8), dp(6)}, 0f));
            areaFillPaint.setStyle(Paint.Style.FILL);
            areaFillPaint.setColor(0x22FFC107);

            glowPaint.setStyle(Paint.Style.FILL);
            glowPaint.setColor(0x18FFFFFF);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float r = iconSize * 0.48f;
            canvas.drawCircle(posX, posY, r, glowPaint);
            canvas.drawCircle(posX, posY, r, ringPaint);
            if (shouldShowTouchAreaOutline()) {
                TouchAreaSpec a = currentTouchAreaSpec();
                float half = a.size / 2f;
                canvas.drawRect(a.cx - half, a.cy - half, a.cx + half, a.cy + half, areaFillPaint);
                canvas.drawRect(a.cx - half, a.cy - half, a.cx + half, a.cy + half, areaPaint);
                float c = Math.min(half, dp(14));
                canvas.drawLine(a.cx - c, a.cy, a.cx + c, a.cy, areaPaint);
                canvas.drawLine(a.cx, a.cy - c, a.cx, a.cy + c, areaPaint);
            }
        }
    }

    private final Paint areaPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint areaFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean touchAreaEditing = false;
    private boolean areaDragging = false;

    private TouchAreaSpec currentTouchAreaSpec() {
        int cx = prefs.contains(TouchAreaSpec.PREF_X) ? prefs.getInt(TouchAreaSpec.PREF_X, posX) : posX;
        int cy = prefs.contains(TouchAreaSpec.PREF_Y) ? prefs.getInt(TouchAreaSpec.PREF_Y, posY) : posY;
        return new TouchAreaSpec(cx, cy, prefs.getInt(TouchAreaSpec.PREF_SIZE, TouchAreaSpec.defaultSize(iconSize)));
    }

    private boolean shouldShowTouchAreaOutline() {
        return touchAreaEditing
            || PrefsHelper.detectionMode(prefs) == DetectionMode.TOUCH_AREA;
    }

    private void saveTouchArea(int cx, int cy, int size) {
        prefs.edit().putInt(TouchAreaSpec.PREF_X, cx).putInt(TouchAreaSpec.PREF_Y, cy)
            .putInt(TouchAreaSpec.PREF_SIZE, TouchAreaSpec.clampSize(size)).apply();
        if (targetRing != null) targetRing.invalidate();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        initMaterialYouPalette();
        setupEdgeToEdge();

        prefs = getSharedPreferences("fp_prefs", MODE_PRIVATE);
        posX = prefs.getInt("pos_x", 540);
        posY = prefs.getInt("pos_y", 1750);
        int legacySize = prefs.getInt("size", 260);
        iconSize = prefs.getInt("icon_size", legacySize);
        effectSize = prefs.getInt("effect_size", legacySize);
        animMode = prefs.getInt("anim_mode", LiquidDropView.MODE_EMOJI);
        emojiTrail = prefs.getInt("emoji_trail", LiquidDropView.EMOJI_TRAIL_FAN);
        iconType = prefs.getInt("icon_type", LiquidDropView.ICON_NONE);
        customSymbol = prefs.getString("custom_symbol", "👻");
        emojiBurstSet = prefs.getString("emoji_burst_set", LiquidDropView.DEFAULT_EMOJI_SET);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(colSurface);

        bgView = new ImageView(this);
        bgView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        root.addView(bgView, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ));

        targetRing = new TargetRingView(this);
        root.addView(targetRing, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ));

        previewDropView = new LiquidDropView(this);
        previewDropView.setPreviewMode(true);
        previewDropView.setAnimMode(animMode);
        previewDropView.setEmojiTrail(emojiTrail);
        previewDropView.setEmojiBurstSet(emojiBurstSet);
        previewDropView.setGeometry(posX, posY, iconSize, effectSize);
        PrefsHelper.applyTiming(this, previewDropView);

        previewDropView.setIconCrop(
            prefs.getFloat("icon_crop_scale", 1f),
            prefs.getFloat("icon_crop_dx", 0f),
            prefs.getFloat("icon_crop_dy", 0f)
        );
        File gifFile = new File(getFilesDir(), "custom_fp_icon.gif");
        previewDropView.setCustomIcon(iconType, customSymbol, gifFile);

        File savedWp = new File(getFilesDir(), "wallpaper_source.png");
        if (savedWp.exists()) {
            DisplayMetrics dm = new DisplayMetrics();
            getWindowManager().getDefaultDisplay().getRealMetrics(dm);
            final int screenW = dm.widthPixels;
            final int screenH = dm.heightPixels;
            bgExecutor.execute(() -> {
                try {
                    Bitmap bmp = decodeSampledBitmapFromFile(savedWp, screenW, screenH);
                    if (bmp != null) {
                        mainHandler.post(() -> {
                            bgView.setImageBitmap(bmp);
                            previewDropView.setBackground(bmp, screenW, screenH, 0f, 0f);
                        });
                    }
                } catch (Throwable ignored) {}
            });
        }

        previewDropView.setOnTouchListener((v, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    if (touchAreaEditing) {
                        areaDragging = true;
                        int[] sz0 = WallpaperExtractor.screenSize(this);
                        TouchAreaSpec a0 = currentTouchAreaSpec();
                        saveTouchArea(clampCoord((int) event.getX(), 0, sz0[0]), clampCoord((int) event.getY(), 0, sz0[1]), a0.size);
                        return true;
                    }
                    if (previewControls != null && previewControls.isEyeMode()) {
                        PrefsHelper.applyTiming(MainActivity.this, previewDropView);
                        previewDropView.triggerDrop(null);
                        return true;
                    }
                    float dx = event.getX() - posX;
                    float dy = event.getY() - posY;
                    float hitR = Math.max(iconSize, effectSize) * 0.55f;
                    if (dx * dx + dy * dy <= hitR * hitR) {
                        isDragging = true;
                        previewDropView.triggerDrop(null);
                        return true;
                    }
                    return false;
                case MotionEvent.ACTION_MOVE:
                    if (touchAreaEditing && areaDragging) {
                        int[] sz1 = WallpaperExtractor.screenSize(this);
                        saveTouchArea(clampCoord((int) event.getX(), 0, sz1[0]), clampCoord((int) event.getY(), 0, sz1[1]), currentTouchAreaSpec().size);
                        if (touchAreaReadoutRefresh != null) touchAreaReadoutRefresh.run();
                        return true;
                    }
                    if (isDragging) {
                        int[] sz = WallpaperExtractor.screenSize(this);
                        posX = clampCoord((int) event.getX(), 0, sz[0]);
                        posY = clampCoord((int) event.getY(), 0, sz[1]);
                        previewDropView.setGeometry(posX, posY, iconSize, effectSize);
                        targetRing.invalidate();
                        updatePrecisionReadouts();
                        return true;
                    }
                    return false;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (areaDragging) {
                        areaDragging = false;
                        return true;
                    }
                    if (isDragging) {
                        isDragging = false;
                        savePrefs();
                        return true;
                    }
                    return false;
            }
            return false;
        });

        root.addView(previewDropView, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ));

        // Единая компактная стеклянная карточка сверху; низ экрана свободен для живого превью
        LinearLayout topCard = new LinearLayout(this);
        topCard.setOrientation(LinearLayout.VERTICAL);
        topCard.setPadding(dp(14), dp(12), dp(14), dp(14));
        topCard.setBackground(HomeUi.glass(this, 28));

        LinearLayout headerRow = new LinearLayout(this);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout titleBox = new LinearLayout(this);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        titleBox.setGravity(Gravity.CENTER_VERTICAL);
        TextView appTitle = new TextView(this);
        appTitle.setText("Fingerprint's");
        appTitle.setTextColor(colOnSurface);
        appTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        appTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        appTitle.setSingleLine(true);
        titleBox.addView(appTitle);

        statusBadge = new TextView(this);
        statusBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        statusBadge.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        statusBadge.setSingleLine(true);
        statusBadge.setPadding(dp(8), dp(2), dp(8), dp(2));
        statusBadge.setOnClickListener(v -> {
            if (!isAccessibilityServiceEnabled()) {
                showPostApplyGuidance(tr("Включение службы", "Enable service"), true);
            }
        });
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sbLp.topMargin = dp(3);
        titleBox.addView(statusBadge, sbLp);
        headerRow.addView(titleBox, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        previewControls = new PreviewControls(this, isRussianUi(), root, previewDropView, bgView);
        previewControls.setScannerGuide(targetRing);
        TextView eyeBtn = HomeUi.squareButton(this, "👁", 19, tr("Полноэкранный предпросмотр", "Fullscreen preview"));
        eyeBtn.setOnClickListener(v -> previewControls.enter());
        headerRow.addView(eyeBtn);

        TextView langBtn = HomeUi.squareButton(this, isRussianUi() ? "RU" : "EN", 13, tr("Язык", "Language"));
        langBtn.setOnClickListener(v -> openLanguagePicker());
        LinearLayout.LayoutParams langLp = new LinearLayout.LayoutParams(dp(42), dp(42));
        langLp.leftMargin = dp(8);
        headerRow.addView(langBtn, langLp);

        TextView settingsBtn = HomeUi.squareButton(this, "⚙", 19, tr("Настройки", "Settings"));
        settingsBtn.setOnClickListener(v -> showSettingsDialog());
        LinearLayout.LayoutParams gearLp = new LinearLayout.LayoutParams(dp(42), dp(42));
        gearLp.leftMargin = dp(8);
        headerRow.addView(settingsBtn, gearLp);

        LinearLayout.LayoutParams hrLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hrLp.bottomMargin = dp(12);
        topCard.addView(headerRow, hrLp);

        TextView[] animSub = new TextView[1];
        LinearLayout animRow = HomeUi.heroRow(this, "✦",
            tr("Каталог анимаций", "Animation Catalog") + " (" + AnimationCatalog.all().size() + ")", animSub);
        animRow.setOnClickListener(v -> openAnimationCatalog());
        catalogSubtitle = animSub[0];
        topCard.addView(animRow, new LinearLayout.LayoutParams(-1, -2));

        TextView[] iconSub = new TextView[1];
        LinearLayout iconRow = HomeUi.heroRow(this, "◉", tr("Иконка отпечатка", "Fingerprint Icon"), iconSub);
        iconRow.setOnClickListener(v -> showIconPickerDialog());
        iconSubtitle = iconSub[0];
        LinearLayout.LayoutParams iconRowLp = new LinearLayout.LayoutParams(-1, -2);
        iconRowLp.topMargin = dp(8);
        topCard.addView(iconRow, iconRowLp);

        // Contextual 3rd hero row: only visible while the "Emoji" animation is selected.
        TextView[] emojiSub = new TextView[1];
        emojiSettingsRow = HomeUi.heroRow(this, "✨", tr("Настройка анимации", "Animation settings"), emojiSub);
        emojiSettingsSubtitle = emojiSub[0];
        emojiSettingsRow.setOnClickListener(v -> showEmojiBurstDialog());
        emojiSettingsRow.setVisibility(animMode == LiquidDropView.MODE_EMOJI ? View.VISIBLE : View.GONE);
        LinearLayout.LayoutParams emojiRowLp = new LinearLayout.LayoutParams(-1, -2);
        emojiRowLp.topMargin = dp(8);
        topCard.addView(emojiSettingsRow, emojiRowLp);

        LinearLayout tiles = new LinearLayout(this);
        tiles.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout tilePos = HomeUi.tile(this, "⌖", tr("Позиция\nи размер", "Position\n& size"));
        tilePos.setOnClickListener(v -> showPositionSheet());
        LinearLayout tileSpeed = HomeUi.tile(this, "⚡", tr("Скорость\nи хвост", "Speed\n& tail"));
        tileSpeed.setOnClickListener(v -> showSpeedSheet());
        LinearLayout tileTools = HomeUi.tile(this, "🛠", tr("Инструменты", "Tools"));
        tileTools.setOnClickListener(v -> showToolsSheet());
        LinearLayout[] tileArr = {tilePos, tileSpeed, tileTools};
        for (int i = 0; i < tileArr.length; i++) {
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, -1, 1f);
            if (i > 0) tlp.leftMargin = dp(8);
            tiles.addView(tileArr[i], tlp);
        }
        LinearLayout.LayoutParams tilesLp = new LinearLayout.LayoutParams(-1, -2);
        tilesLp.topMargin = dp(8);
        topCard.addView(tiles, tilesLp);

        FrameLayout.LayoutParams tcLp = new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP);
        tcLp.topMargin = dp(10) + getStatusBarHeight();
        tcLp.leftMargin = dp(12);
        tcLp.rightMargin = dp(12);
        root.addView(topCard, tcLp);

        // Главная кнопка теста внизу экрана
        TextView testCta = HomeUi.pillButton(this, tr("▶  Тест анимации", "▶  Test animation"), true);
        testCta.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        testCta.setOnClickListener(v -> {
            savePrefs();
            PrefsHelper.applyTiming(this, previewDropView);
            previewDropView.triggerDrop(null);
        });
        FrameLayout.LayoutParams ctaLp = new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, dp(54), Gravity.BOTTOM);
        ctaLp.leftMargin = dp(16);
        ctaLp.rightMargin = dp(16);
        ctaLp.bottomMargin = dp(18);
        root.addView(testCta, ctaLp);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            android.graphics.Insets in = insets.getInsets(
                android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.displayCutout());
            FrameLayout.LayoutParams t = (FrameLayout.LayoutParams) topCard.getLayoutParams();
            t.topMargin = in.top + dp(10);
            topCard.setLayoutParams(t);
            FrameLayout.LayoutParams b = (FrameLayout.LayoutParams) testCta.getLayoutParams();
            b.bottomMargin = in.bottom + dp(14);
            testCta.setLayoutParams(b);
            return insets;
        });

        setContentView(root);
        updateServiceStatus();
        updateProfileBadge();
        refreshHomeSummaries();

        if (!prefs.getBoolean(DeviceCompatProfile.PREF_SETUP_COMPLETED, false)) {
            prefs.edit().putBoolean("guide_shown_v2", true).apply();
            mainHandler.post(this::showSetupWizard);
        }
    }

    private void updateProfileBadge() {
        if (profileBadge == null) return;
        DeviceCompatProfile p = DeviceCompatProfile.resolve(this);
        String manualTag = p.isManualOverride ? tr(" (вручную)", " (manual)") : "";
        profileBadge.setText(p.shortName(isRussianUi()) + manualTag
            + " • Android " + Build.VERSION.RELEASE);
    }

    private void syncScannerButtonsUi() {
        if (scannerTitleView == null || btnUltView == null || btnOptView == null) return;
        int cur = prefs.getInt("scanner_type", DeviceCompatProfile.resolve(this).defaultScannerType());
        boolean ult = (cur == TouchDetectorOverlayService.SCANNER_ULTRASONIC);
        scannerTitleView.setText(ult
            ? tr("Сканер: Ультразвук", "Scanner: Ultrasonic")
            : tr("Сканер: Оптика", "Scanner: Optical"));
        btnUltView.setText(ult ? tr("✓ Ультразвук", "✓ Ultrasonic") : tr("Ультразвук", "Ultrasonic"));
        btnOptView.setText(!ult ? tr("✓ Оптика", "✓ Optical") : tr("Оптика", "Optical"));
        btnUltView.setBackground(createRoundedBg(ult ? colPrimary : colSecondaryContainer, dp(20), 0, 0));
        btnUltView.setTextColor(ult ? colOnPrimary : colOnSecondaryContainer);
        btnOptView.setBackground(createRoundedBg(!ult ? colPrimary : colSecondaryContainer, dp(20), 0, 0));
        btnOptView.setTextColor(!ult ? colOnPrimary : colOnSecondaryContainer);
    }

    // ==================== Precision X / Y / Size Calibration ====================

    static int clampCoord(int val, int min, int max) {
        if (max < min) return min;
        return Math.max(min, Math.min(max, val));
    }

    static int centerXForScreen(int screenWidth) {
        return Math.max(0, screenWidth / 2);
    }

    private Button createTinyStepButton(String label) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        b.setTextColor(colOnSecondaryContainer);
        b.setBackground(createRoundedBg(colSecondaryContainer, dp(10), 0, 0));
        b.setPadding(0, 0, 0, 0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setGravity(Gravity.CENTER);
        b.setStateListAnimator(null);
        return b;
    }

    private interface StepConsumer {
        void accept(int stepPx);
    }

    private void attachAutoRepeat(View btn, StepConsumer onStep, Runnable onRelease) {
        final boolean[] holding = new boolean[]{false};
        final int[] ticks = new int[]{0};
        final Runnable repeat = new Runnable() {
            @Override
            public void run() {
                if (!holding[0]) return;
                ticks[0]++;
                int step = (ticks[0] > 30) ? 6 : (ticks[0] > 12 ? 3 : 1);
                onStep.accept(step);
                mainHandler.postDelayed(this, 45L);
            }
        };
        btn.setOnTouchListener((v, ev) -> {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    v.setPressed(true);
                    holding[0] = true;
                    ticks[0] = 0;
                    onStep.accept(1);
                    mainHandler.removeCallbacks(repeat);
                    mainHandler.postDelayed(repeat, 350L);
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    v.setPressed(false);
                    if (holding[0]) {
                        holding[0] = false;
                        mainHandler.removeCallbacks(repeat);
                        if (onRelease != null) onRelease.run();
                    }
                    return true;
            }
            return false;
        });
    }

    private void adjustPos(int dx, int dy) {
        int[] sz = WallpaperExtractor.screenSize(this);
        posX = clampCoord(posX + dx, 0, sz[0]);
        posY = clampCoord(posY + dy, 0, sz[1]);
        previewDropView.setGeometry(posX, posY, iconSize, effectSize);
        targetRing.invalidate();
        updatePrecisionReadouts();
    }

    private void adjustIconSize(int delta) {
        iconSize = clampCoord(iconSize + delta, 150, 500);
        if (iconSizeSlider != null) {
            iconSizeSlider.setProgress(Math.max(0, Math.min(350, iconSize - 150)));
        }
        if (iconSizeValueText != null) {
            iconSizeValueText.setText(iconSize + " px");
        }
        previewDropView.setGeometry(posX, posY, iconSize, effectSize);
        targetRing.invalidate();
    }

    private void updatePrecisionReadouts() {
        if (posXValueText != null) posXValueText.setText("X:" + posX);
        if (posYValueText != null) posYValueText.setText("Y:" + posY);
    }

    private void openAppInfoSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + getPackageName())));
        } catch (Throwable ignored) {}
    }

    // ==================== First-Launch Onboarding Wizard ====================

    private void showSetupWizard() {
        showWizardStep1Rom();
    }

    private void showWizardStep1Rom() {
        DeviceCompatProfile auto = DeviceCompatProfile.detectAuto();
        String detectedLine = auto.displayName(isRussianUi())
            + " • Android " + Build.VERSION.RELEASE + " (API " + auto.sdkInt + ")";
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(tr("Шаг 1 из 2 • Прошивка", "Step 1 of 2 • ROM"))
            .setMessage(tr("Обнаружено:\n", "Detected:\n")
                + detectedLine + "\n\n"
                + auto.shortSummary(isRussianUi()) + "\n\n"
                + tr("Прошивка определена правильно?", "Was your ROM detected correctly?"))
            .setCancelable(false)
            .setPositiveButton(tr("Да, верно", "Yes, correct"), (d, w) -> {
                applyRomSelection(DeviceCompatProfile.OVERRIDE_AUTO, true);
            })
            .setNegativeButton(tr("Нет, выбрать вручную", "No, choose manually"), (d, w) -> {
                showManualRomPicker(true);
            })
            .show();
    }

    private void showManualRomPicker(boolean completingWizard) {
        final DeviceCompatProfile.RomFamily[] families = DeviceCompatProfile.RomFamily.values();
        DeviceCompatProfile current = DeviceCompatProfile.resolve(this);
        String[] labels = new String[families.length];
        for (int i = 0; i < families.length; i++) {
            String prefix = (families[i] == current.rom) ? "✓ " : "";
            labels[i] = prefix + DeviceCompatProfile.displayName(families[i], isRussianUi());
        }
        AlertDialog.Builder b = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(tr("Выберите прошивку", "Choose your ROM"))
            .setItems(labels, (d, which) -> {
                applyRomSelection(families[which].name(), completingWizard);
            });
        if (completingWizard) {
            b.setCancelable(false);
        } else {
            b.setNegativeButton(tr("Отмена", "Cancel"), null);
        }
        b.show();
    }

    private void applyRomSelection(String romOverride, boolean completingWizard) {
        SharedPreferences.Editor ed = prefs.edit()
            .putString(DeviceCompatProfile.PREF_ROM_OVERRIDE, romOverride);
        if (completingWizard) {
            ed.putBoolean(DeviceCompatProfile.PREF_SETUP_COMPLETED, true);
        }
        ed.apply();

        DeviceCompatProfile resolved = DeviceCompatProfile.resolve(this);
        if (!prefs.contains("scanner_type") || !DeviceCompatProfile.OVERRIDE_AUTO.equals(romOverride)) {
            prefs.edit().putInt("scanner_type", resolved.defaultScannerType()).apply();
        }
        PrefsHelper.mirrorCriticalToDeviceProtected(this);
        syncScannerButtonsUi();
        updateProfileBadge();

        Toast.makeText(this,
            tr("Профиль: ", "Profile: ") + resolved.displayName(isRussianUi()),
            Toast.LENGTH_SHORT).show();

        if (completingWizard) {
            showWizardStep2Accessibility();
        }
    }

    static String accessibilityStepsText(boolean ru) {
        if (ru) {
            return "1. Сначала откройте «Спец. возможности» и нажмите на «Fingerprint's».\n\n"
                + "2. Если переключатель серый или Android пишет «Настройка с ограниченным доступом»: только ПОСЛЕ того, как вы нажали на «Fingerprint's» в «Спец. возможностях», откройте «О приложении» → нажмите три точки ⋮ в правом верхнем углу → выберите «Разрешить настройки с ограниченным доступом».\n"
                + "Важно: если сначала не зайти в «Спец. возможности» и не нажать на приложение, пункт ⋮ на многих прошивках просто не появится!\n\n"
                + "3. Вернитесь в «Спец. возможности» и включите «Fingerprint's».";
        }
        return "1. First open Accessibility and tap 'Fingerprint's'.\n\n"
            + "2. If the switch is grey or Android says 'Restricted setting': only AFTER you tapped 'Fingerprint's' in Accessibility, open App info → tap the three dots ⋮ in the top-right corner → choose 'Allow restricted settings'.\n"
            + "Important: if you don't open Accessibility and tap the app first, the ⋮ menu item simply won't appear on many ROMs!\n\n"
            + "3. Go back to Accessibility and turn on 'Fingerprint's'.";
    }

    private void showWizardStep2Accessibility() {
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(tr("Шаг 2 из 2 • Включение службы", "Step 2 of 2 • Enable Service"))
            .setMessage(accessibilityStepsText(isRussianUi()))
            .setPositiveButton(tr("1. Открыть Спец. возможности", "1. Open Accessibility"), (d, w) -> {
                try {
                    startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                } catch (Throwable ignored) {}
            })
            .setNeutralButton(tr("2. О приложении (если заблокировано)", "2. App info (if blocked)"), (d, w) -> openAppInfoSettings())
            .setNegativeButton(tr("Готово", "Done"), null)
            .show();
    }

    // ==================== Settings Dialog (⚙) ====================

    private void showSettingsDialog() {
        DeviceCompatProfile active = DeviceCompatProfile.resolve(this);
        boolean a11yOk = isAccessibilityServiceEnabled();
        boolean batteryOk = isIgnoringBatteryOptimizations();
        boolean filesOk = Environment.isExternalStorageManager();
        boolean overlayOk = Settings.canDrawOverlays(this);

        String romModeStr = active.isManualOverride ? tr("вручную", "manual") : tr("авто", "auto");
        int curDetMode = PrefsHelper.detectionMode(prefs);
        int curRenderMode = PrefsHelper.renderMode(prefs);
        String statusLine = tr("Прошивка: ", "ROM: ") + active.displayName(isRussianUi()) + " (" + romModeStr + ")"
            + "\nAndroid " + Build.VERSION.RELEASE + " (API " + active.sdkInt + ")"
            + "\n" + tr("Распознавание: ", "Detection: ") + DetectionMode.shortName(curDetMode, isRussianUi())
            + "\n" + tr("Отрисовка: ", "Render: ") + OverlayRenderMode.shortName(curRenderMode, isRussianUi())
            + "\n\n"
            + (a11yOk ? "✓ " : "✕ ") + tr("Спецвозможности", "Accessibility") + "   "
            + (batteryOk ? "✓ " : "✕ ") + tr("Батарея", "Battery") + "\n"
            + (filesOk ? "✓ " : "✕ ") + tr("Авто-обои", "Auto-wallpaper") + "   "
            + (overlayOk ? "✓ " : "○ ") + tr("Поверх окон", "Overlay fallback");

        List<String> actions = new ArrayList<>();
        actions.add(tr("Способ распознавания нажатия", "Scanner press detection mode"));
        actions.add(tr("Режим отрисовки (HyperOS)", "Overlay render mode (HyperOS)"));
        actions.add(tr("Диагностика (окна и триггеры)", "Diagnostics (windows & triggers)"));
        actions.add(tr("Выбрать прошивку вручную", "Choose ROM manually"));
        actions.add(tr("Определить прошивку автоматически заново", "Re-detect ROM automatically"));
        actions.add(tr("Запустить мастер настройки заново", "Re-run Setup Wizard"));
        actions.add(tr("Проверить разрешения и автозапуск", "Check permissions & autostart"));
        if (!a11yOk) {
            actions.add(tr("2. О приложении (если спец. возможности заблокированы)", "2. App info (if Accessibility is blocked)"));
        }
        if (active.rom == DeviceCompatProfile.RomFamily.HYPEROS_MIUI
            || active.rom == DeviceCompatProfile.RomFamily.OXYGEN_COLOR_OS
            || active.rom == DeviceCompatProfile.RomFamily.ONE_UI) {
            actions.add(tr("Открыть Автозапуск прошивки (OEM)", "Open ROM Autostart settings (OEM)"));
        }

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(dp(22), dp(14), dp(22), dp(8));

        TextView titleTv = new TextView(this);
        titleTv.setText(tr("⚙ Настройки и совместимость", "⚙ Settings & Compatibility"));
        titleTv.setTextColor(colOnSurface);
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        titleTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        header.addView(titleTv);

        TextView infoTv = new TextView(this);
        infoTv.setText(statusLine);
        infoTv.setTextColor(colOnSurfaceVariant);
        infoTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        infoTv.setPadding(0, dp(8), 0, dp(4));
        header.addView(infoTv);

        final AlertDialog[] settingsDlg = new AlertDialog[1];
        LinearLayout settingsBox = new LinearLayout(this);
        settingsBox.setOrientation(LinearLayout.VERTICAL);
        settingsBox.addView(header, new LinearLayout.LayoutParams(-1, -2));
        for (int i = 0; i < actions.size(); i++) {
            final int which = i;
            TextView item = HomeUi.pillButton(this, actions.get(i), false);
            item.setGravity(Gravity.CENTER_VERTICAL);
            item.setPadding(dp(16), dp(6), dp(16), dp(6));
            item.setOnClickListener(v -> {
                if (settingsDlg[0] != null) settingsDlg[0].dismiss();
                handleSettingsAction(which, a11yOk, active);
            });
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(-1, -2);
            ilp.setMargins(dp(16), dp(3), dp(16), dp(3));
            settingsBox.addView(item, ilp);
        }
        settingsBox.addView(createCreditsFooter(), new LinearLayout.LayoutParams(-1, -2));
        ScrollView settingsScroll = new ScrollView(this);
        settingsScroll.addView(settingsBox);
        settingsDlg[0] = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setView(settingsScroll)
            .setNegativeButton(tr("Закрыть", "Close"), null)
            .create();
        settingsDlg[0].show();
    }

    private void handleSettingsAction(int which, boolean a11yOk, DeviceCompatProfile active) {
        if (which == 0) {
            showDetectionModePicker(null);
        } else if (which == 1) {
            showRenderModePicker(null);
        } else if (which == 2) {
            showDiagnosticsDialog();
        } else if (which == 3) {
            showManualRomPicker(false);
        } else if (which == 4) {
            prefs.edit().putString(DeviceCompatProfile.PREF_ROM_OVERRIDE, DeviceCompatProfile.OVERRIDE_AUTO).apply();
            DeviceCompatProfile fresh = DeviceCompatProfile.detectAuto();
            PrefsHelper.mirrorCriticalToDeviceProtected(this);
            updateProfileBadge();
            Toast.makeText(this,
                tr("Определено: ", "Detected: ") + fresh.displayName(isRussianUi()) + " • Android " + Build.VERSION.RELEASE,
                Toast.LENGTH_LONG).show();
        } else if (which == 5) {
            showSetupWizard();
        } else if (which == 6) {
            showPermissionsChecklist();
        } else if (which == 7) {
            if (!a11yOk) {
                openAppInfoSettings();
            } else {
                tryOpenOemAutostart(active.rom);
            }
        } else if (which == 8) {
            tryOpenOemAutostart(active.rom);
        }
    }

    private void showDetectionModePicker(Runnable onChanged) {
        boolean ru = isRussianUi();
        int cur = PrefsHelper.detectionMode(prefs);
        CharSequence[] items = new CharSequence[DetectionMode.COUNT];
        for (int i = 0; i < DetectionMode.COUNT; i++) {
            items[i] = DetectionMode.shortName(i, ru) + "\n" + DetectionMode.description(i, ru);
        }
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(tr("Способ распознавания нажатия", "Scanner press detection mode"))
            .setSingleChoiceItems(items, cur, (d, which) -> {
                int chosen = DetectionMode.normalize(which);
                prefs.edit().putInt(PrefsHelper.PREF_DETECTION_MODE, chosen).apply();
                PrefsHelper.mirrorCriticalToDeviceProtected(this);
                try {
                    sendBroadcast(new Intent(TouchDetectorOverlayService.ACTION_REFRESH_STATE).setPackage(getPackageName()));
                } catch (Throwable ignored) {}
                Toast.makeText(this,
                    tr("Режим: ", "Mode: ") + DetectionMode.shortName(chosen, ru),
                    Toast.LENGTH_SHORT).show();
                d.dismiss();
                if (onChanged != null) onChanged.run();
            })
            .setNegativeButton(tr("Отмена", "Cancel"), null)
            .show();
    }

    private void showRenderModePicker(Runnable onChanged) {
        boolean ru = isRussianUi();
        int cur = PrefsHelper.renderMode(prefs);
        CharSequence[] items = new CharSequence[OverlayRenderMode.COUNT];
        for (int i = 0; i < OverlayRenderMode.COUNT; i++) {
            items[i] = OverlayRenderMode.shortName(i, ru) + "\n" + OverlayRenderMode.description(i, ru);
        }
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(tr("Режим отрисовки (HyperOS)", "Overlay render mode (HyperOS)"))
            .setSingleChoiceItems(items, cur, (d, which) -> {
                int chosen = OverlayRenderMode.normalize(which);
                prefs.edit().putInt(PrefsHelper.PREF_RENDER_MODE, chosen).apply();
                PrefsHelper.mirrorCriticalToDeviceProtected(this);
                try {
                    sendBroadcast(new Intent(TouchDetectorOverlayService.ACTION_REFRESH_STATE).setPackage(getPackageName()));
                } catch (Throwable ignored) {}
                Toast.makeText(this,
                    tr("Отрисовка: ", "Render: ") + OverlayRenderMode.shortName(chosen, ru),
                    Toast.LENGTH_SHORT).show();
                d.dismiss();
                if (onChanged != null) onChanged.run();
            })
            .setNegativeButton(tr("Отмена", "Cancel"), null)
            .show();
    }

    private void showDiagnosticsDialog() {
        String saved = PrefsHelper.loadDiagnosticsReport(this);
        final String report;
        if (saved == null || saved.trim().isEmpty()) {
            DeviceCompatProfile p = DeviceCompatProfile.resolve(this);
            boolean optical = prefs.getInt("scanner_type", p.defaultScannerType())
                == TouchDetectorOverlayService.SCANNER_OPTICAL;
            int dm = PrefsHelper.detectionMode(prefs);
            StringBuilder warnSb = new StringBuilder();
            for (String w : LockscreenDiagnosticsBuffer.buildConfigWarnings(p.hyperOsFodHandling(), optical, dm, false)) {
                warnSb.append(w).append("\n");
            }
            report = "=== FingerPrint-s Diagnostics ===\n"
                + "App: 2.9.4-nonroot (API " + Build.VERSION.SDK_INT + ", Android " + Build.VERSION.RELEASE + ")\n"
                + "Device: " + Build.MANUFACTURER + " / " + Build.BRAND + " / " + Build.MODEL + "\n"
                + "ROM profile: " + p.rom + " (hyperOsFod=" + p.hyperOsFodHandling() + ")\n"
                + "Detection: " + DetectionMode.shortName(dm, false)
                + " | Render: " + OverlayRenderMode.shortName(PrefsHelper.renderMode(prefs), false) + "\n"
                + "Scanner: type=" + (optical ? "optical" : "ultrasonic") + "\n"
                + warnSb.toString() + "\n"
                + tr(
                    "Данных с экрана блокировки пока нет.\n"
                    + "1. Заблокируйте телефон.\n"
                    + "2. Приложите палец к сканеру отпечатка и разблокируйте.\n"
                    + "3. Снова откройте «Диагностика» и нажмите «Скопировать».",
                    "No lockscreen capture yet.\n"
                    + "1. Lock your phone.\n"
                    + "2. Touch the fingerprint scanner and unlock.\n"
                    + "3. Re-open Diagnostics and tap Copy."
                );
        } else {
            report = saved;
        }

        ScrollView scroll = new ScrollView(this);
        TextView tv = new TextView(this);
        tv.setText(report);
        tv.setTextColor(colOnSurface);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setTextIsSelectable(true);
        tv.setPadding(dp(18), dp(14), dp(18), dp(14));
        scroll.addView(tv);

        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(tr("📋 Диагностика экрана блокировки", "📋 Lockscreen Diagnostics"))
            .setView(scroll)
            .setPositiveButton(tr("Скопировать", "Copy"), (d, w) -> {
                try {
                    android.content.ClipboardManager cm =
                        (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    if (cm != null) {
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("FingerPrint-s Diagnostics", report));
                        Toast.makeText(this, tr("Диагностика скопирована", "Diagnostics copied"), Toast.LENGTH_SHORT).show();
                    }
                } catch (Throwable ignored) {}
            })
            .setNeutralButton(tr("Очистить", "Clear"), (d, w) -> {
                PrefsHelper.clearDiagnosticsReport(this);
                Toast.makeText(this, tr("Очищено", "Cleared"), Toast.LENGTH_SHORT).show();
            })
            .setNegativeButton(tr("Закрыть", "Close"), null)
            .show();
    }

    /** Attribution moved out of the main header into Settings → About. */
    private LinearLayout createCreditsFooter() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(dp(20), dp(14), dp(20), dp(6));
        View divider = new View(this);
        divider.setBackgroundColor(withAlpha(colOutline, 70));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-1, Math.max(1, dp(1)));
        dlp.bottomMargin = dp(10);
        box.addView(divider, dlp);
        TextView about = new TextView(this);
        about.setText(tr("О приложении", "About"));
        about.setTextColor(colOnSurfaceVariant);
        about.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        about.setGravity(Gravity.CENTER);
        box.addView(about);
        TextView fixed = new TextView(this);
        fixed.setText("by KRIZZIX & GROK");
        fixed.setTextColor(colOnSurfaceVariant);
        fixed.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        fixed.setGravity(Gravity.CENTER);
        box.addView(fixed);
        DeviceCompatProfile p = DeviceCompatProfile.resolve(this);
        TextView dev = new TextView(this);
        dev.setText(p.shortName(isRussianUi()) + (p.isManualOverride ? tr(" (вручную)", " (manual)") : "")
            + " • Android " + Build.VERSION.RELEASE + " • v" + versionName());
        dev.setTextColor(colOnSurfaceVariant);
        dev.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        dev.setGravity(Gravity.CENTER);
        dev.setPadding(0, dp(2), 0, 0);
        box.addView(dev);
        return box;
    }

    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Throwable t) {
            return "";
        }
    }


    private void showPermissionsChecklist() {
        DeviceCompatProfile.RomFamily rom = DeviceCompatProfile.resolve(this).rom;
        boolean a11y = isAccessibilityServiceEnabled();
        boolean battery = isIgnoringBatteryOptimizations();
        boolean overlay = Settings.canDrawOverlays(this);
        boolean files = Environment.isExternalStorageManager();

        String tips;
        switch (rom) {
            case HYPEROS_MIUI:
                tips = tr("Xiaomi HyperOS / MIUI: включите «Автозапуск» и выберите для батареи «Нет ограничений». Разрешите показывать всплывающие окна, если прошивка это предлагает.",
                          "Xiaomi HyperOS / MIUI: enable Autostart and set battery saver to 'No restrictions'. Allow pop-up windows if the ROM offers this option.");
                break;
            case OXYGEN_COLOR_OS:
                tips = tr("OnePlus / OPPO / Realme: разрешите автозапуск и фоновую активность в настройках батареи приложения.",
                          "OnePlus / OPPO / Realme: allow auto launch and background activity in the app's battery settings.");
                break;
            case ONE_UI:
                tips = tr("Samsung One UI: Настройки → Приложения → Fingerprint's → Батарея → «Без ограничений». Добавьте приложение в список «Никогда не спящие приложения».",
                          "Samsung One UI: Settings → Apps → Fingerprint's → Battery → 'Unrestricted'. Add the app to 'Never sleeping apps'.");
                break;
            default:
                tips = tr("Чтобы служба работала после перезагрузки, отключите оптимизацию батареи для приложения.",
                          "To keep the service running after a reboot, disable battery optimization for this app.");
        }

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(16), dp(20), dp(8));
        TextView title = new TextView(this);
        title.setText(tr("Разрешения и автозапуск", "Permissions & Autostart"));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        title.setTextColor(colOnSurface);
        box.addView(title);

        TextView tip = new TextView(this);
        tip.setText(accessibilityStepsText(isRussianUi())
            + "\n\n" + tips);
        tip.setTextColor(colOnSurfaceVariant);
        tip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tip.setPadding(0, dp(10), 0, dp(10));
        box.addView(tip);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        AlertDialog dlg = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setView(scroll)
            .setNegativeButton(tr("Закрыть", "Close"), null)
            .create();

        String[] labels = {
            (a11y ? "✓ " : "✕ ") + tr("1. Спец. возможности", "1. Accessibility"),
            tr("2. О приложении (если заблокировано)", "2. App info (if blocked)"),
            (battery ? "✓ " : "✕ ") + tr("Без оптимизации батареи", "Unrestricted battery"),
            (overlay ? "✓ " : "○ ") + tr("Поверх других окон (резерв)", "Display over other apps (fallback)"),
            (files ? "✓ " : "○ ") + tr("Доступ к автоматическим обоям", "Automatic wallpaper access"),
            tr("Автозапуск прошивки", "ROM autostart")
        };
        for (int i = 0; i < labels.length; i++) {
            final int index = i;
            Button b = new Button(this);
            b.setAllCaps(false);
            b.setText(labels[i]);
            b.setOnClickListener(v -> {
                dlg.dismiss();
                Uri pkg = Uri.parse("package:" + getPackageName());
                switch (index) {
                    case 0: openChecklistIntent(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); break;
                    case 1: openAppInfoSettings(); break;
                    case 2:
                        openChecklistIntent(battery
                            ? new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                            : new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg));
                        break;
                    case 3: openChecklistIntent(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkg)); break;
                    case 4: openChecklistIntent(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, pkg)); break;
                    default: tryOpenOemAutostart(rom); break;
                }
            });
            box.addView(b, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        }
        dlg.show();
    }

    private void openChecklistIntent(Intent intent) {
        try {
            startActivity(intent);
        } catch (Throwable t) {
            openAppInfoSettings();
        }
    }

    private void tryOpenOemAutostart(DeviceCompatProfile.RomFamily rom) {
        Intent[] candidates;
        if (rom == DeviceCompatProfile.RomFamily.ONE_UI) {
            candidates = new Intent[]{
                new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))
            };
        } else if (rom == DeviceCompatProfile.RomFamily.HYPEROS_MIUI) {
            candidates = new Intent[]{
                new Intent().setComponent(new ComponentName("com.miui.securitycenter",
                    "com.miui.permcenter.autostart.AutoStartManagementActivity")),
                new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))
            };
        } else {
            candidates = new Intent[]{
                new Intent().setComponent(new ComponentName("com.coloros.safecenter",
                    "com.coloros.safecenter.permission.startup.StartupAppListActivity")),
                new Intent().setComponent(new ComponentName("com.oplus.battery",
                    "com.oplus.powermanager.fuelgaue.PowerUsageModelActivity")),
                new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))
            };
        }
        for (Intent intent : candidates) {
            try {
                startActivity(intent);
                return;
            } catch (Throwable ignored) {}
        }
    }

    private String emojiTrailName(int trail) {
        if (trail == LiquidDropView.EMOJI_TRAIL_VORTEX) return tr("Вихрь", "Vortex");
        if (trail == LiquidDropView.EMOJI_TRAIL_RISE) return tr("Вверх", "Rise");
        return tr("Веер", "Fan");
    }

    private String emojiSettingsSummary() {
        String set = prefs.getString("emoji_burst_set", LiquidDropView.DEFAULT_EMOJI_SET);
        if (set == null || set.trim().isEmpty()) set = LiquidDropView.DEFAULT_EMOJI_SET;
        int trail = prefs.getInt("emoji_trail", LiquidDropView.EMOJI_TRAIL_FAN);
        return set.trim() + "  ·  " + emojiTrailName(trail) + "  ›";
    }

    private void applyEmojiBurst(String set, int trail) {
        if (set == null || set.trim().isEmpty()) set = LiquidDropView.DEFAULT_EMOJI_SET;
        prefs.edit()
            .putString("emoji_burst_set", set.trim())
            .putInt("emoji_trail", trail)
            .apply();
        PrefsHelper.mirrorCriticalToDeviceProtected(this);
        emojiBurstSet = set.trim();
        emojiTrail = trail;
        previewDropView.setEmojiTrail(trail);
        previewDropView.setEmojiBurstSet(set.trim());
        refreshHomeSummaries();
        previewDropView.triggerDrop(null);
    }

    /** Dark-glass editor for the "Emoji" animation: custom emoji set, quick presets and trajectory. */
    private void showEmojiBurstDialog() {
        final HomeUi.Sheet sheet = new HomeUi.Sheet(this, tr("✨  Настройка анимации «Эмодзи»", "✨  \"Emoji\" animation settings"), tr("Закрыть", "Close"));
        final String currentSet = prefs.getString("emoji_burst_set", LiquidDropView.DEFAULT_EMOJI_SET);
        final int[] tempTrail = new int[] { prefs.getInt("emoji_trail", LiquidDropView.EMOJI_TRAIL_FAN) };

        sheet.add(HomeUi.sectionLabel(this, tr("Свои эмодзи (через пробел или подряд)", "Your emojis (space-separated or continuous)")), 6);
        final android.widget.EditText input = new android.widget.EditText(this);
        input.setText(currentSet == null || currentSet.trim().isEmpty() ? LiquidDropView.DEFAULT_EMOJI_SET : currentSet);
        input.setHint(LiquidDropView.DEFAULT_EMOJI_SET);
        input.setHintTextColor(HomeUi.SUB);
        input.setTextColor(HomeUi.TEXT);
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        input.setGravity(Gravity.CENTER);
        input.setSingleLine(true);
        input.setPadding(dp(12), dp(10), dp(12), dp(10));
        input.setBackground(HomeUi.shape(this, HomeUi.TILE, 16, HomeUi.TILE_STROKE, 1));
        input.setSelection(input.getText().length());
        sheet.add(input, 2);

        sheet.add(HomeUi.sectionLabel(this, tr("Готовые наборы", "Quick presets")), 12);
        String[] presets = new String[] { "👻 ✨ ✦ 💫 🫧", "🔥 ⚡ 💥 ✨", "🌸 🦋 ✨ 💗", "❄️ 💎 ✦ 🩵", "💀 👾 ⚡ 🟣" };
        LinearLayout presetRow = null;
        for (int i = 0; i < presets.length; i++) {
            if (i % 3 == 0) {
                presetRow = HomeUi.hrow(this);
                sheet.add(presetRow, i == 0 ? 2 : 6);
            }
            final String pr = presets[i];
            TextView pb = HomeUi.text(this, pr, 14, HomeUi.TEXT, false);
            pb.setGravity(Gravity.CENTER);
            pb.setSingleLine(true);
            pb.setBackground(HomeUi.ripple(this, HomeUi.TILE, 14, HomeUi.TILE_STROKE, 1));
            pb.setClickable(true);
            pb.setMinHeight(dp(42));
            pb.setOnClickListener(v -> {
                input.setText(pr);
                input.setSelection(input.getText().length());
            });
            LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(0, dp(42), 1f);
            if (i % 3 != 0) pLp.leftMargin = dp(6);
            presetRow.addView(pb, pLp);
        }
        // Pad the last row so the two remaining chips keep the same width as the first row.
        if (presetRow != null && presets.length % 3 != 0) {
            for (int k = presets.length % 3; k < 3; k++) {
                LinearLayout.LayoutParams pad = new LinearLayout.LayoutParams(0, dp(42), 1f);
                pad.leftMargin = dp(6);
                presetRow.addView(new View(this), pad);
            }
        }

        sheet.add(HomeUi.sectionLabel(this, tr("Траектория частиц", "Particle trajectory")), 12);
        LinearLayout trailRow = HomeUi.hrow(this);
        String[] trailNames = new String[] { tr("Веер", "Fan"), tr("Вихрь", "Vortex"), tr("Вверх", "Rise") };
        final TextView[] trailBtns = new TextView[3];
        final Runnable paintTrail = () -> {
            for (int j = 0; j < 3; j++) {
                boolean sel = j == tempTrail[0];
                trailBtns[j].setBackground(HomeUi.ripple(this, sel ? HomeUi.ACCENT : HomeUi.TILE, 16, sel ? HomeUi.ACCENT : HomeUi.TILE_STROKE, 1));
                trailBtns[j].setTextColor(sel ? HomeUi.ON_ACCENT : HomeUi.TEXT);
            }
        };
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            TextView tb = HomeUi.pillButton(this, trailNames[i], false);
            tb.setOnClickListener(v -> {
                tempTrail[0] = idx;
                paintTrail.run();
                previewDropView.setEmojiTrail(idx);
                previewDropView.triggerDrop(null);
            });
            trailBtns[i] = tb;
            LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(0, dp(44), 1f);
            if (i > 0) tLp.leftMargin = dp(6);
            trailRow.addView(tb, tLp);
        }
        paintTrail.run();
        sheet.add(trailRow, 2);

        LinearLayout actions = HomeUi.hrow(this);
        TextView reset = HomeUi.pillButton(this, tr("Сброс", "Reset"), false);
        TextView apply = HomeUi.pillButton(this, tr("Применить", "Apply"), true);
        reset.setOnClickListener(v -> {
            sheet.dialog.dismiss();
            applyEmojiBurst(LiquidDropView.DEFAULT_EMOJI_SET, LiquidDropView.EMOJI_TRAIL_FAN);
        });
        apply.setOnClickListener(v -> {
            sheet.dialog.dismiss();
            applyEmojiBurst(input.getText().toString(), tempTrail[0]);
        });
        LinearLayout.LayoutParams a1 = new LinearLayout.LayoutParams(0, dp(48), 1f);
        a1.rightMargin = dp(8);
        actions.addView(reset, a1);
        actions.addView(apply, new LinearLayout.LayoutParams(0, dp(48), 2f));
        sheet.add(actions, 14);
        sheet.dialog.setOnDismissListener(d -> {
            // Restore the saved trajectory if the sheet was closed without applying.
            previewDropView.setEmojiTrail(prefs.getInt("emoji_trail", LiquidDropView.EMOJI_TRAIL_FAN));
            refreshHomeSummaries();
        });
        sheet.show(0.15f);
    }

    private void showInstructionDialog() {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20), dp(12), dp(20), dp(4));

        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);

        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);

        String[][] steps = new String[][] {
            {tr("1. Включите службу", "1. Enable the service"), accessibilityStepsText(isRussianUi())},
            {tr("2. Батарея и автозапуск", "2. Battery & autostart"),
                tr("Разрешите работу без ограничений батареи: ⚙ → «Проверить разрешения и автозапуск». На Xiaomi / OnePlus / Samsung дополнительно включите автозапуск приложения.",
                   "Allow unrestricted battery usage: ⚙ → 'Check permissions & autostart'. On Xiaomi / OnePlus / Samsung also enable app autostart.")},
            {tr("3. Выберите анимацию и иконку", "3. Choose animation & icon"),
                tr("Откройте «Каталог анимаций» и «Иконка отпечатка». В каталоге иконок есть стили прошивок, своя картинка / GIF с обрезкой и эмодзи.",
                   "Open 'Animation Catalog' and 'Fingerprint Icon'. The icon catalog offers ROM styles, your own image / GIF with cropping, and emoji.")},
            {tr("4. Совместите позицию и проверьте", "4. Align position & test"),
                tr("Откройте «Позиция и размер» (или «Инструменты» → «Автопозиция» по скриншоту экрана блокировки) и совместите значок со сканером. Проверьте кнопкой «▶ Тест анимации» или в полноэкранном режиме 👁. Скорость и затухание — в «Скорость и хвост».",
                   "Open 'Position & size' (or 'Tools' → 'Auto position' from a lockscreen screenshot) and align the icon with the scanner. Check with '▶ Test animation' or fullscreen 👁. Speed and fade live in 'Speed & tail'.")},
            {tr("5. Синхронизация обоев", "5. Wallpaper sync"),
                tr("«Инструменты» → «Обои»: обновите обои экрана блокировки, чтобы стеклянные эффекты преломляли именно их.",
                   "'Tools' → 'Wallpaper': refresh the lockscreen wallpaper so glass effects refract your actual wallpaper.")}
        };

        for (String[] step : steps) {
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setPadding(0, dp(6), 0, dp(10));

            TextView title = new TextView(this);
            title.setText(step[0]);
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            title.setTextColor(colPrimary);

            TextView desc = new TextView(this);
            desc.setText(step[1]);
            desc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            desc.setTextColor(colOnSurfaceVariant);
            desc.setPadding(0, dp(2), 0, 0);

            item.addView(title);
            item.addView(desc);
            list.addView(item);
        }

        scroll.addView(list);
        content.addView(scroll);

        AlertDialog.Builder b = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(tr("📖 Инструкция по настройке", "📖 Setup guide"))
            .setView(content)
            .setPositiveButton(tr("Всё понятно", "Got it"), null);
        if (!isAccessibilityServiceEnabled()) {
            b.setNeutralButton(tr("1. Открыть Спец. возможности", "1. Open Accessibility"), (d, w) -> {
                try {
                    startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                } catch (Throwable ignored) {}
            });
        }
        b.show();
    }

    private void showIconPickerDialog() {
        File existingIcon = new File(getFilesDir(), "custom_fp_icon.gif");
        boolean hasSavedImg = existingIcon.exists() && existingIcon.length() > 0L;
        IconCatalogDialog.showMenu(this, isRussianUi(), hasSavedImg, new IconCatalogDialog.Actions() {
            @Override public void onPreset(int id) {
                iconType = LiquidDropView.ICON_PRESET;
                previewDropView.setCustomIcon(iconType, customSymbol, null);
                previewDropView.setIconPreset(id);
                savePrefs();
                refreshHomeSummaries();
            }
            @Override public void onImage() {
                Intent pick = new Intent(Intent.ACTION_GET_CONTENT);
                pick.addCategory(Intent.CATEGORY_OPENABLE);
                pick.setType("image/*");
                pick.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivityForResult(
                    Intent.createChooser(pick, tr("Выбери GIF или картинку", "Pick a GIF or image")),
                    REQ_PICK_GIF
                );
            }
            @Override public void onCrop() { openIconCropper(existingIcon); }
            @Override public void onSymbol() { showSymbolInputDialog(); }
            @Override public void onNone() {
                iconType = LiquidDropView.ICON_NONE;
                previewDropView.setCustomIcon(iconType, customSymbol, null);
                savePrefs();
                Toast.makeText(MainActivity.this, tr("Установлен стоковый режим", "Stock mode enabled"), Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void openIconCropper(File iconFile) {
        float curScale = prefs.getFloat("icon_crop_scale", 1f);
        float curDx = prefs.getFloat("icon_crop_dx", 0f);
        float curDy = prefs.getFloat("icon_crop_dy", 0f);
        IconCropDialog.show(this, iconFile, curScale, curDx, curDy, isRussianUi(), (scale, dx, dy) -> {
            iconType = LiquidDropView.ICON_GIF;
            prefs.edit()
                .putFloat("icon_crop_scale", scale)
                .putFloat("icon_crop_dx", dx)
                .putFloat("icon_crop_dy", dy)
                .putLong("icon_updated_ms", System.currentTimeMillis())
                .apply();
            previewDropView.setIconCrop(scale, dx, dy);
            previewDropView.setCustomIcon(iconType, customSymbol, iconFile);
            savePrefs();
            previewDropView.triggerDrop(null);
            showPostApplyGuidance(tr("Значок применён", "Icon applied"), false);
        });
    }

    private void showSymbolInputDialog() {
        EditText input = new EditText(this);
        input.setText(customSymbol);
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        input.setGravity(Gravity.CENTER);
        input.setSelection(input.getText().length());

        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(tr("Введи символ или эмодзи", "Enter symbol or emoji"))
            .setView(input)
            .setPositiveButton(tr("Применить", "Apply"), (d, w) -> {
                String val = input.getText().toString().trim();
                if (!val.isEmpty()) {
                    customSymbol = val;
                    iconType = LiquidDropView.ICON_SYMBOL;
                    previewDropView.setCustomIcon(iconType, customSymbol, null);
                    savePrefs();
                    showPostApplyGuidance(tr("Символ сохранён", "Symbol saved"), false);
                }
            })
            .setNegativeButton(tr("Отмена", "Cancel"), null)
            .show();
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateServiceStatus();
        refreshHomeSummaries();
        if (pendingAutoWallpaperAfterStoragePerm && Environment.isExternalStorageManager()) {
            pendingAutoWallpaperAfterStoragePerm = false;
            refreshAutoWallpaper(true);
        } else {
            refreshAutoWallpaper(false);
        }
    }

    private void showWallpaperChooserDialog() {
        File saved = new File(getFilesDir(), WallpaperExtractor.SOURCE_FILE);
        List<String> items = new ArrayList<>();
        items.add(tr("Авто: взять обои с телефона", "Auto: grab wallpaper from phone"));
        items.add(tr("Выбрать фото из галереи", "Pick photo from gallery"));
        if (saved.exists()) {
            items.add(tr("Обновить обои сейчас", "Refresh wallpaper now"));
        }
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(tr("Источник обоев для анимации", "Wallpaper source for animation"))
            .setItems(items.toArray(new String[0]), (d, which) -> {
                if (which == 0) {
                    prefs.edit().putBoolean("has_custom_wallpaper", false).apply();
                    refreshAutoWallpaper(true);
                } else if (which == 1) {
                    Intent pick = new Intent(Intent.ACTION_GET_CONTENT);
                    pick.addCategory(Intent.CATEGORY_OPENABLE);
                    pick.setType("image/*");
                    pick.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivityForResult(
                        Intent.createChooser(pick, tr("Выбери обои локскрина", "Pick lockscreen wallpaper")),
                        REQ_PICK_WALLPAPER
                    );
                } else if (which == 2) {
                    prefs.edit().putBoolean("has_custom_wallpaper", false).apply();
                    refreshAutoWallpaper(true);
                }
            })
            .setNegativeButton(tr("Отмена", "Cancel"), null)
            .show();
    }

    private void showAllFilesPermissionDialog() {
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(tr("Нужен доступ для авто-обоев", "Permission needed for auto-wallpaper"))
            .setMessage(tr(
                "Чтобы приложение могло само брать обои экрана блокировки Android требует разрешение «Доступ ко всем файлам».\n\nНажмите «Открыть настройки», включите переключатель и вернитесь назад — обои подтянутся автоматически.",
                "To read your lockscreen wallpaper automatically Android requires 'All files access'.\n\nTap 'Open settings', enable the toggle, and return — the wallpaper will load automatically."
            ))
            .setPositiveButton(tr("Открыть настройки", "Open settings"), (d, w) -> {
                pendingAutoWallpaperAfterStoragePerm = true;
                try {
                    Intent i = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:" + getPackageName()));
                    startActivity(i);
                } catch (Throwable err) {
                    try {
                        startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
                    } catch (Throwable ignored) {}
                }
            })
            .setNegativeButton(tr("Выбрать вручную", "Pick manually"), (d, w) -> {
                Intent pick = new Intent(Intent.ACTION_GET_CONTENT);
                pick.addCategory(Intent.CATEGORY_OPENABLE);
                pick.setType("image/*");
                startActivityForResult(
                    Intent.createChooser(pick, tr("Выбери обои локскрина", "Pick lockscreen wallpaper")),
                    REQ_PICK_WALLPAPER
                );
            })
            .show();
    }

    private boolean isIgnoringBatteryOptimizations() {
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            return pm == null || pm.isIgnoringBatteryOptimizations(getPackageName());
        } catch (Throwable ignored) {
            return true;
        }
    }

    /**
     * Shows a clear, actionable popup telling the user exactly what step (if any) is still needed.
     */
    private void showPostApplyGuidance(String title, boolean alwaysShowChecklist) {
        boolean a11yOk = isAccessibilityServiceEnabled();
        boolean batteryOk = isIgnoringBatteryOptimizations();
        boolean overlayOk = Settings.canDrawOverlays(this);

        if (!a11yOk) {
            new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(title)
                .setMessage(accessibilityStepsText(isRussianUi()))
                .setPositiveButton(tr("1. Открыть Спец. возможности", "1. Open Accessibility"), (d, w) -> {
                    try {
                        startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                    } catch (Throwable ignored) {
                        try { startActivity(new Intent(Settings.ACTION_SETTINGS)); } catch (Throwable ignored2) {}
                    }
                })
                .setNeutralButton(tr("2. О приложении (если заблокировано)", "2. App info (if blocked)"), (d, w) -> openAppInfoSettings())
                .setNegativeButton(tr("Позже", "Later"), null)
                .show();
            return;
        }

        if (!batteryOk && alwaysShowChecklist) {
            new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(title)
                .setMessage(tr(
                    "Служба активна! Для надёжной работы после перезагрузки и на One UI / HyperOS / Nothing OS рекомендуем отключить оптимизацию батареи («Без ограничений»).",
                    "Service is active! For reliable auto-start after reboot (and on One UI / HyperOS / Nothing OS), we recommend disabling battery optimization ('Unrestricted')."
                ))
                .setPositiveButton(tr("Отключить ограничение", "Disable optimization"), (d, w) -> {
                    try {
                        Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                            Uri.parse("package:" + getPackageName()));
                        startActivity(i);
                    } catch (Throwable err) {
                        try { startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)); } catch (Throwable ignored) {}
                    }
                })
                .setNeutralButton(tr("Пропустить", "Skip"), null)
                .show();
            return;
        }

        if (!overlayOk && alwaysShowChecklist) {
            new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(title)
                .setMessage(tr(
                    "Служба и автозапуск готовы! Дополнительно можно выдать «Поверх других окон» — это резервный слой оверлея для прошивок One UI / HyperOS.",
                    "Service & auto-start ready! Optionally grant 'Display over other apps' as a fallback overlay layer for One UI / HyperOS."
                ))
                .setPositiveButton(tr("Открыть разрешение", "Open permission"), (d, w) -> {
                    try {
                        startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:" + getPackageName())));
                    } catch (Throwable ignored) {}
                })
                .setNegativeButton(tr("Готово", "Done"), null)
                .show();
            return;
        }

        String romHint = "";
        DeviceCompatProfile.RomFamily rf = DeviceCompatProfile.resolve(this).rom;
        if ((rf == DeviceCompatProfile.RomFamily.ONE_UI || rf == DeviceCompatProfile.RomFamily.HYPEROS_MIUI
            || rf == DeviceCompatProfile.RomFamily.OXYGEN_COLOR_OS)) {
            romHint = tr(
                "\n\nСовет для вашей прошивки: включите «Автозапуск» приложения в настройках батареи, чтобы система не выгружала его после перезагрузки.",
                "\n\nTip for your ROM: enable 'Autostart' in battery settings so the system keeps the service alive after reboot."
            );
        }
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(title)
            .setMessage(tr(
                "Всё готово! Настройки применены сразу (перезапускать службу не нужно).\n\nЗаблокируйте экран и приложите палец к сканеру для проверки.",
                "All set! Changes apply immediately (no need to restart the service).\n\nLock your screen and unlock with your fingerprint to test."
            ) + romHint)
            .setPositiveButton(tr("Отлично", "Got it"), null)
            .show();
    }

    /** Auto-extracts the lockscreen wallpaper for the preview unless the user picked a manual photo. */
    private void refreshAutoWallpaper(boolean userInitiated) {
        if (prefs.getBoolean("has_custom_wallpaper", false)) return;
        bgExecutor.execute(() -> {
            try {
                Bitmap bmp = WallpaperExtractor.extractAndSave(this);
                if (bmp == null && !userInitiated) {
                    File saved = new File(getFilesDir(), WallpaperExtractor.SOURCE_FILE);
                    if (saved.exists()) {
                        int[] sz = WallpaperExtractor.screenSize(this);
                        bmp = decodeSampledBitmapFromFile(saved, sz[0], sz[1]);
                    }
                }
                if (bmp == null) {
                    if (userInitiated) {
                        mainHandler.post(() -> {
                            if (!Environment.isExternalStorageManager()) {
                                showAllFilesPermissionDialog();
                            } else {
                                Toast.makeText(MainActivity.this,
                                    tr("Не удалось получить обои автоматически", "Could not read wallpaper automatically"),
                                    Toast.LENGTH_LONG).show();
                            }
                        });
                    }
                    return;
                }
                final Bitmap ready = bmp;
                int[] sz = WallpaperExtractor.screenSize(this);
                mainHandler.post(() -> {
                    bgView.setImageBitmap(ready);
                    previewDropView.setBackground(ready, sz[0], sz[1], 0f, 0f);
                    if (userInitiated) {
                        Toast.makeText(MainActivity.this,
                            tr("Обои экрана блокировки подтянуты!", "Lockscreen wallpaper loaded!"),
                            Toast.LENGTH_SHORT).show();
                    }
                });
            } catch (Throwable ignored) {}
        });
    }

    private int resolveSystemColor(String name, String fallbackHex) {
        int id = getResources().getIdentifier(name, "color", "android");
        if (id != 0) {
            try {
                return getColor(id);
            } catch (Exception ignored) {}
        }
        return Color.parseColor(fallbackHex);
    }

    private void initMaterialYouPalette() {
        colSurface = resolveSystemColor("system_neutral1_900", "#111318");
        colSurfaceContainer = resolveSystemColor("system_neutral1_800", "#1E2026");
        colPrimary = resolveSystemColor("system_accent1_200", "#A8C7FA");
        colOnPrimary = resolveSystemColor("system_accent1_900", "#062E6F");
        colSecondaryContainer = resolveSystemColor("system_accent2_700", "#33445C");
        colOnSecondaryContainer = resolveSystemColor("system_accent2_100", "#D3E3FD");
        colOnSurface = resolveSystemColor("system_neutral1_100", "#E2E2E9");
        colOnSurfaceVariant = resolveSystemColor("system_neutral2_300", "#C4C6D0");
        colOutline = resolveSystemColor("system_neutral2_500", "#8E9099");
    }

    private void setupEdgeToEdge() {
        Window w = getWindow();
        w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            w.setDecorFitsSystemWindows(false);
        }
    }

    private TextView createModeChip(String title, final int mode) {
        TextView tv = new TextView(this);
        tv.setText(title);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(15), 0, dp(15), 0);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tv.setOnClickListener(v -> {
            animMode = mode;
            updateChipStyles();
            previewDropView.setAnimMode(animMode);
            previewDropView.triggerDrop(null);
            savePrefs();
        });
        return tv;
    }

    private PreviewControls previewControls;

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (previewControls != null && previewControls.exit()) return;
        super.onBackPressed();
    }

    private TextView catalogButton;
    private AnimationCatalogDialog animationCatalogDialog;

    private void openAnimationCatalog() {
        if (animationCatalogDialog != null) animationCatalogDialog.dismiss();
        Bitmap wallpaper = null;
        if (bgView.getDrawable() instanceof android.graphics.drawable.BitmapDrawable) {
            wallpaper = ((android.graphics.drawable.BitmapDrawable) bgView.getDrawable()).getBitmap();
        }
        animationCatalogDialog = new AnimationCatalogDialog(this, isRussianUi(), animMode, wallpaper, mode -> {
            animMode = mode;
            previewDropView.setAnimMode(mode);
            updateChipStyles();
            savePrefs();
            previewDropView.triggerDrop(null);
        });
        animationCatalogDialog.show();
    }

    private void updateChipStyles() {
        refreshHomeSummaries();
        for (int i = 0; i < modeChips.size(); i++) {
            TextView chip = modeChips.get(i);
            boolean selected = (i == animMode);
            if (selected) {
                chip.setBackground(createRoundedBg(colSecondaryContainer, dp(18), 0, 0));
                chip.setTextColor(colOnSecondaryContainer);
            } else {
                chip.setBackground(createRoundedBg(withAlpha(colSurface, 190), dp(18), dp(1), withAlpha(colOutline, 50)));
                chip.setTextColor(colOnSurfaceVariant);
            }
        }
    }

    private Button createPillButton(String text, int bgColor, int textColor, boolean bold) {
        Button btn = new Button(this);
        btn.setText(text);
        btn.setAllCaps(false);
        btn.setTextColor(textColor);
        btn.setPadding(dp(4), 0, dp(4), 0);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        btn.setTypeface(Typeface.create(bold ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        btn.setStateListAnimator(null);

        GradientDrawable shape = createRoundedBg(bgColor, dp(20), 0, 0);
        RippleDrawable ripple = new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), shape, null);
        btn.setBackground(ripple);
        return btn;
    }

    private GradientDrawable createRoundedBg(int fillColor, float radiusPx, int strokePx, int strokeColor) {
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.RECTANGLE);
        gd.setColor(fillColor);
        gd.setCornerRadius(radiusPx);
        if (strokePx > 0) {
            gd.setStroke(strokePx, strokeColor);
        }
        return gd;
    }

    private void updateServiceStatus() {
        try {
            boolean active = isAccessibilityServiceEnabled();
            if (statusBadge != null) {
                if (active) {
                    statusBadge.setText(tr("● Активна", "● Active"));
                    statusBadge.setTextColor(Color.parseColor("#A6F7BD"));
                    statusBadge.setBackground(createRoundedBg(Color.parseColor("#1B3B28"), dp(12), 0, 0));
                } else {
                    statusBadge.setText(tr("● Выкл · нажмите, чтобы включить", "● Off · tap to enable"));
                    statusBadge.setTextColor(Color.parseColor("#FFB4AB"));
                    statusBadge.setBackground(createRoundedBg(Color.parseColor("#411D1B"), dp(12), 0, 0));
                }
            }
            if (enableBtn != null) {
                enableBtn.setText(active ? tr(tr("Обновить службу", "Refresh service"), "Refresh service") : tr(tr("Включить службу", "Enable service"), "Enable service"));
            }
        } catch (Throwable ignored) {}
    }

    private boolean isAccessibilityServiceEnabled() {
        AccessibilityManager am = (AccessibilityManager) getSystemService(Context.ACCESSIBILITY_SERVICE);
        if (am == null) return false;
        List<AccessibilityServiceInfo> enabled = am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK);
        ComponentName myComponent = new ComponentName(this, TouchDetectorOverlayService.class);
        for (AccessibilityServiceInfo info : enabled) {
            if (info.getResolveInfo() != null && info.getResolveInfo().serviceInfo != null) {
                ComponentName cn = new ComponentName(
                    info.getResolveInfo().serviceInfo.packageName,
                    info.getResolveInfo().serviceInfo.name
                );
                if (cn.equals(myComponent)) return true;
            }
        }
        return false;
    }

    private int dp(float val) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, val, getResources().getDisplayMetrics()));
    }

    private int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (alpha << 24);
    }

    private int getStatusBarHeight() {
        int resId = getResources().getIdentifier("status_bar_height", "dimen", "android");
        return resId > 0 ? getResources().getDimensionPixelSize(resId) : dp(28);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;

        if (requestCode == REQ_PICK_WALLPAPER) {
            saveWallpaperImage(data.getData());
        } else if (requestCode == REQ_PICK_SCREENSHOT) {
            calibrateFromScreenshot(data.getData());
        } else if (requestCode == REQ_PICK_GIF) {
            saveCustomGif(data.getData());
        }
    }

    private void saveCustomGif(Uri uri) {
        Toast.makeText(this, tr("Загрузка значка...", "Loading icon..."), Toast.LENGTH_SHORT).show();
        bgExecutor.execute(() -> {
            File tmpFile = new File(getFilesDir(), "custom_fp_icon.tmp");
            File outFile = new File(getFilesDir(), "custom_fp_icon.gif");
            try (InputStream is = getContentResolver().openInputStream(uri)) {
                if (is == null) {
                    mainHandler.post(() -> Toast.makeText(this,
                        tr("Не удалось открыть файл", "Could not open file"), Toast.LENGTH_SHORT).show());
                    return;
                }
                try (FileOutputStream fos = new FileOutputStream(tmpFile)) {
                    byte[] buf = new byte[16384];
                    int len;
                    while ((len = is.read(buf)) > 0) {
                        fos.write(buf, 0, len);
                    }
                    fos.flush();
                }
                if (!tmpFile.renameTo(outFile)) {
                    //noinspection ResultOfMethodCallIgnored
                    outFile.delete();
                    //noinspection ResultOfMethodCallIgnored
                    tmpFile.renameTo(outFile);
                }
                mainHandler.post(() -> {
                    iconType = LiquidDropView.ICON_GIF;
                    prefs.edit()
                        .putFloat("icon_crop_scale", 1f)
                        .putFloat("icon_crop_dx", 0f)
                        .putFloat("icon_crop_dy", 0f)
                        .putLong("icon_updated_ms", System.currentTimeMillis())
                        .apply();
                    previewDropView.setIconCrop(1f, 0f, 0f);
                    boolean ok = previewDropView.setCustomIcon(iconType, customSymbol, outFile);
                    if (ok) {
                        savePrefs();
                        openIconCropper(outFile);
                    } else {
                        iconType = LiquidDropView.ICON_NONE;
                        previewDropView.setCustomIcon(iconType, customSymbol, null);
                        Toast.makeText(this,
                            tr("Формат изображения не поддерживается", "Unsupported image format"),
                            Toast.LENGTH_LONG).show();
                    }
                });
            } catch (Throwable e) {
                //noinspection ResultOfMethodCallIgnored
                tmpFile.delete();
                mainHandler.post(() -> Toast.makeText(this,
                    tr("Ошибка загрузки значка: ", "Failed to load icon: ") + e.getMessage(),
                    Toast.LENGTH_SHORT).show());
            }
        });
    }

    private void saveWallpaperImage(Uri uri) {
        Toast.makeText(this, "Загрузка обоев...", Toast.LENGTH_SHORT).show();
        DisplayMetrics dm = new DisplayMetrics();
        getWindowManager().getDefaultDisplay().getRealMetrics(dm);
        final int screenW = dm.widthPixels;
        final int screenH = dm.heightPixels;

        bgExecutor.execute(() -> {
            try {
                Bitmap bmp = decodeSampledBitmapFromUri(uri, screenW, screenH);
                if (bmp == null) {
                    mainHandler.post(() -> Toast.makeText(MainActivity.this, "Не удалось открыть изображение", Toast.LENGTH_SHORT).show());
                    return;
                }

                File outFile = new File(getFilesDir(), "wallpaper_source.png");
                try (FileOutputStream fos = new FileOutputStream(outFile)) {
                    bmp.compress(Bitmap.CompressFormat.JPEG, 92, fos);
                }

                prefs.edit().putBoolean("has_custom_wallpaper", true).apply();

                mainHandler.post(() -> {
                    bgView.setImageBitmap(bmp);
                    previewDropView.setBackground(bmp, screenW, screenH, 0f, 0f);
                    previewDropView.triggerDrop(null);
                    Toast.makeText(MainActivity.this, "Обои успешно применены!", Toast.LENGTH_SHORT).show();
                });
            } catch (Throwable t) {
                t.printStackTrace();
                mainHandler.post(() -> Toast.makeText(MainActivity.this, "Ошибка обработки: " + t.getMessage(), Toast.LENGTH_SHORT).show());
            }
        });
    }

    private Bitmap decodeSampledBitmapFromUri(Uri uri, int maxW, int maxH) {
        try {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            try (InputStream is = getContentResolver().openInputStream(uri)) {
                if (is == null) return null;
                BitmapFactory.decodeStream(is, null, options);
            }
            if (options.outWidth <= 0 || options.outHeight <= 0) return null;

            int inSampleSize = 1;
            while ((options.outWidth / inSampleSize) > maxW * 1.25f || (options.outHeight / inSampleSize) > maxH * 1.25f) {
                inSampleSize *= 2;
            }
            options.inSampleSize = Math.max(1, inSampleSize);
            options.inJustDecodeBounds = false;
            options.inPreferredConfig = Bitmap.Config.ARGB_8888;

            Bitmap decoded;
            try (InputStream is = getContentResolver().openInputStream(uri)) {
                if (is == null) return null;
                decoded = BitmapFactory.decodeStream(is, null, options);
            }
            if (decoded == null) return null;

            float scale = Math.max((float) maxW / decoded.getWidth(), (float) maxH / decoded.getHeight());
            int targetW = Math.max(1, Math.round(decoded.getWidth() * scale));
            int targetH = Math.max(1, Math.round(decoded.getHeight() * scale));
            if (targetW != decoded.getWidth() || targetH != decoded.getHeight()) {
                Bitmap scaled = Bitmap.createScaledBitmap(decoded, targetW, targetH, true);
                if (scaled != decoded) {
                    decoded.recycle();
                    decoded = scaled;
                }
            }
            return decoded;
        } catch (Throwable t) {
            t.printStackTrace();
            return null;
        }
    }

    private Bitmap decodeSampledBitmapFromFile(File file, int maxW, int maxH) {
        try {
            if (!file.exists()) return null;
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), options);
            if (options.outWidth <= 0 || options.outHeight <= 0) return null;

            int inSampleSize = 1;
            while ((options.outWidth / inSampleSize) > maxW * 1.25f || (options.outHeight / inSampleSize) > maxH * 1.25f) {
                inSampleSize *= 2;
            }
            options.inSampleSize = Math.max(1, inSampleSize);
            options.inJustDecodeBounds = false;
            options.inPreferredConfig = Bitmap.Config.ARGB_8888;

            Bitmap decoded = BitmapFactory.decodeFile(file.getAbsolutePath(), options);
            if (decoded == null) return null;

            float scale = Math.max((float) maxW / decoded.getWidth(), (float) maxH / decoded.getHeight());
            int targetW = Math.max(1, Math.round(decoded.getWidth() * scale));
            int targetH = Math.max(1, Math.round(decoded.getHeight() * scale));
            if (targetW != decoded.getWidth() || targetH != decoded.getHeight()) {
                Bitmap scaled = Bitmap.createScaledBitmap(decoded, targetW, targetH, true);
                if (scaled != decoded) {
                    decoded.recycle();
                    decoded = scaled;
                }
            }
            return decoded;
        } catch (Throwable t) {
            t.printStackTrace();
            return null;
        }
    }

    private void calibrateFromScreenshot(Uri uri) {
        Toast.makeText(this, "Анализ скриншота...", Toast.LENGTH_SHORT).show();
        DisplayMetrics dm = new DisplayMetrics();
        getWindowManager().getDefaultDisplay().getRealMetrics(dm);
        final int screenW = dm.widthPixels;
        final int screenH = dm.heightPixels;

        bgExecutor.execute(() -> {
            try {
                Bitmap bmp = decodeSampledBitmapFromUri(uri, screenW, screenH);
                if (bmp == null) {
                    mainHandler.post(() -> Toast.makeText(MainActivity.this, "Не удалось открыть скриншот", Toast.LENGTH_SHORT).show());
                    return;
                }

                int w = bmp.getWidth();
                int h = bmp.getHeight();
                int startX = (int) (w * 0.35f);
                int endX = (int) (w * 0.65f);
                int startY = (int) (h * 0.60f);
                int endY = (int) (h * 0.92f);

                long sumX = 0, sumY = 0, count = 0;
                int minX = endX, maxX = startX, minY = endY, maxY = startY;

                for (int y = startY; y < endY; y += 2) {
                    for (int x = startX; x < endX; x += 2) {
                        int pixel = bmp.getPixel(x, y);
                        if (Color.red(pixel) > 215 && Color.green(pixel) > 215 && Color.blue(pixel) > 215) {
                            sumX += x;
                            sumY += y;
                            count++;
                            if (x < minX) minX = x;
                            if (x > maxX) maxX = x;
                            if (y < minY) minY = y;
                            if (y > maxY) maxY = y;
                        }
                    }
                }

                if (count > 30) {
                    float scaleX = (float) screenW / w;
                    float scaleY = (float) screenH / h;

                    final int newPosX = Math.round((sumX / (float) count) * scaleX);
                    final int newPosY = Math.round((sumY / (float) count) * scaleY);
                    int iconDiameter = Math.max(maxX - minX, maxY - minY);
                    final int calibrated = Math.max(220, Math.min(480, Math.round(iconDiameter * scaleX * 2.15f)));

                    mainHandler.post(() -> {
                        posX = newPosX;
                        posY = newPosY;
                        prefs.edit().putInt("auto_pos_x", newPosX).putInt("auto_pos_y", newPosY).apply();
                        iconSize = calibrated;
                        effectSize = calibrated;

                        if (iconSizeSlider != null) iconSizeSlider.setProgress(Math.max(0, iconSize - 150));
                        if (effectSizeSlider != null) effectSizeSlider.setProgress(Math.max(0, effectSize - 150));
                        if (iconSizeValueText != null) iconSizeValueText.setText(iconSize + " px");
                        if (effectSizeValueText != null) effectSizeValueText.setText(effectSize + " px");
                        refreshHomeSummaries();
                        previewDropView.setGeometry(posX, posY, iconSize, effectSize);
                        targetRing.invalidate();
                        previewDropView.triggerDrop(null);
                        updatePrecisionReadouts();
                        savePrefs();
                        Toast.makeText(MainActivity.this, "Откалибровано: X=" + posX + ", Y=" + posY, Toast.LENGTH_SHORT).show();
                    });
                } else {
                    mainHandler.post(() -> Toast.makeText(MainActivity.this, "Не удалось найти иконку на скриншоте", Toast.LENGTH_SHORT).show());
                }
            } catch (Throwable t) {
                mainHandler.post(() -> Toast.makeText(MainActivity.this, "Ошибка калибровки: " + t.getMessage(), Toast.LENGTH_SHORT).show());
            }
        });
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (animationCatalogDialog != null) animationCatalogDialog.dismiss();
        try { bgExecutor.shutdownNow(); } catch (Exception ignored) {}
    }


    // ==================== Compact home summaries & popup sheets ====================

    private TextView catalogSubtitle;
    private LinearLayout emojiSettingsRow;
    private TextView emojiSettingsSubtitle;
    private TextView iconSubtitle;
    private HomeUi.Sheet positionSheet;
    private Runnable positionRefresh;

    private String iconStateText() {
        int type = prefs.getInt("icon_type", iconType);
        if (type == LiquidDropView.ICON_PRESET) {
            IconPresetCatalog.Entry e = IconPresetCatalog.findById(prefs.getInt("icon_preset_id", 0));
            return e.title(isRussianUi()) + "  ·  " + tr("Каталог", "Catalog");
        }
        if (type == LiquidDropView.ICON_GIF) return tr("Своя картинка / GIF", "Custom image / GIF");
        if (type == LiquidDropView.ICON_SYMBOL) {
            String sym = prefs.getString("custom_symbol", customSymbol);
            return tr("Эмодзи / символ ", "Emoji / symbol ") + (sym == null ? "" : sym);
        }
        return tr("Выкл · стоковый вид", "Off · stock look");
    }

    private void refreshHomeSummaries() {
        if (catalogSubtitle != null) {
            AnimationCatalog.Entry e = AnimationCatalog.findById(animMode);
            catalogSubtitle.setText(e.title(isRussianUi()) + "   ·   " + e.category.title(isRussianUi()));
        }
        if (iconSubtitle != null) iconSubtitle.setText(iconStateText());
        if (emojiSettingsRow != null) {
            emojiSettingsRow.setVisibility(animMode == LiquidDropView.MODE_EMOJI ? View.VISIBLE : View.GONE);
            if (emojiSettingsSubtitle != null) emojiSettingsSubtitle.setText(emojiSettingsSummary());
        }
        if (positionRefresh != null && positionSheet != null && positionSheet.dialog.isShowing()) {
            positionRefresh.run();
        }
    }

    private Runnable touchAreaReadoutRefresh;

    private void addTouchAreaSection(HomeUi.Sheet sheet) {
        sheet.add(HomeUi.sectionLabel(this, tr("Область нажатия (режим «Область нажатия») · жёлтый пунктир",
            "Touch area ('Touch area' mode) · yellow dashed outline")), 10);
        TextView info = HomeUi.text(this, "", 13, HomeUi.ACCENT, true);
        sheet.add(info, 2);
        LinearLayout row = HomeUi.hrow(this);
        TextView minus = HomeUi.stepButton(this, "−");
        SeekBar sizeSlider = new SeekBar(this);
        sizeSlider.setMax(TouchAreaSpec.MAX_SIZE - TouchAreaSpec.MIN_SIZE);
        sizeSlider.setProgressTintList(ColorStateList.valueOf(colPrimary));
        sizeSlider.setThumbTintList(ColorStateList.valueOf(colPrimary));
        TextView plus = HomeUi.stepButton(this, "+");
        row.addView(minus, new LinearLayout.LayoutParams(dp(40), dp(40)));
        row.addView(sizeSlider, new LinearLayout.LayoutParams(0, dp(40), 1f));
        row.addView(plus, new LinearLayout.LayoutParams(dp(40), dp(40)));
        sheet.add(row, 2);
        LinearLayout btns = HomeUi.hrow(this);
        TextView dragBtn = HomeUi.pillButton(this, "", false);
        TextView resetBtn = HomeUi.pillButton(this, tr("К сканеру", "To scanner"), false);
        LinearLayout.LayoutParams b1 = new LinearLayout.LayoutParams(0, dp(44), 1.4f);
        b1.rightMargin = dp(8);
        btns.addView(dragBtn, b1);
        btns.addView(resetBtn, new LinearLayout.LayoutParams(0, dp(44), 1f));
        sheet.add(btns, 6);
        final boolean[] updating = {false};
        Runnable refresh = () -> {
            TouchAreaSpec a = currentTouchAreaSpec();
            info.setText(tr("Центр: ", "Centre: ") + a.cx + ", " + a.cy + tr("   Размер: ", "   Size: ") + a.size);
            updating[0] = true;
            sizeSlider.setProgress(a.size - TouchAreaSpec.MIN_SIZE);
            updating[0] = false;
            dragBtn.setText(touchAreaEditing
                ? tr("✋ Коснитесь превью, чтобы поставить центр (вкл.)", "✋ Tap preview to place centre (on)")
                : tr("✋ Переместить область касанием превью", "✋ Move area by tapping the preview"));
        };
        touchAreaReadoutRefresh = refresh;
        refresh.run();
        sizeSlider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (!fromUser || updating[0]) return;
                TouchAreaSpec a = currentTouchAreaSpec();
                saveTouchArea(a.cx, a.cy, p + TouchAreaSpec.MIN_SIZE);
                TouchAreaSpec b = currentTouchAreaSpec();
                info.setText(tr("Центр: ", "Centre: ") + b.cx + ", " + b.cy + tr("   Размер: ", "   Size: ") + b.size);
            }
            @Override public void onStartTrackingTouch(SeekBar sb) { touchAreaEditing = true; refresh.run(); }
            @Override public void onStopTrackingTouch(SeekBar sb) {}
        });
        minus.setOnClickListener(v -> { TouchAreaSpec a = currentTouchAreaSpec(); saveTouchArea(a.cx, a.cy, a.size - 10); refresh.run(); });
        plus.setOnClickListener(v -> { TouchAreaSpec a = currentTouchAreaSpec(); saveTouchArea(a.cx, a.cy, a.size + 10); refresh.run(); });
        dragBtn.setOnClickListener(v -> { touchAreaEditing = !touchAreaEditing; refresh.run(); targetRing.invalidate(); });
        resetBtn.setOnClickListener(v -> {
            saveTouchArea(posX, posY, TouchAreaSpec.defaultSize(iconSize));
            refresh.run();
        });
        sheet.dialog.setOnDismissListener(d -> {
            touchAreaEditing = false;
            touchAreaReadoutRefresh = null;
            targetRing.invalidate();
            refreshHomeSummaries();
        });
    }

    private void showPositionSheet() {
        final HomeUi.Sheet sheet = new HomeUi.Sheet(this, tr("⌖  Позиция и размер", "⌖  Position & size"), tr("Закрыть", "Close"));
        positionSheet = sheet;

        // Icon size
        LinearLayout iconHeader = HomeUi.hrow(this);
        iconHeader.addView(HomeUi.text(this, tr("Размер значка / GIF", "Icon / GIF size"), 13, HomeUi.TEXT, false),
            new LinearLayout.LayoutParams(0, -2, 1f));
        TextView iconVal = HomeUi.text(this, "", 13, HomeUi.ACCENT, true);
        iconHeader.addView(iconVal);
        sheet.add(iconHeader, 4);

        LinearLayout iconRow = HomeUi.hrow(this);
        TextView iconMinus = HomeUi.stepButton(this, "−");
        TextView iconPlus = HomeUi.stepButton(this, "+");
        SeekBar iconSlider = new SeekBar(this);
        iconSlider.setMax(350);
        iconSlider.setProgressTintList(ColorStateList.valueOf(colPrimary));
        iconSlider.setThumbTintList(ColorStateList.valueOf(colPrimary));
        iconRow.addView(iconMinus, new LinearLayout.LayoutParams(dp(40), dp(40)));
        iconRow.addView(iconSlider, new LinearLayout.LayoutParams(0, dp(40), 1f));
        iconRow.addView(iconPlus, new LinearLayout.LayoutParams(dp(40), dp(40)));
        sheet.add(iconRow, 2);

        // Position X / Y
        LinearLayout xy = HomeUi.hrow(this);
        TextView xMinus = HomeUi.stepButton(this, "−");
        TextView xVal = HomeUi.text(this, "", 13, HomeUi.ACCENT, true);
        xVal.setGravity(Gravity.CENTER);
        TextView xPlus = HomeUi.stepButton(this, "+");
        TextView center = HomeUi.stepButton(this, "⌖");
        center.setContentDescription(tr("Центр X", "Center X"));
        TextView yMinus = HomeUi.stepButton(this, "−");
        TextView yVal = HomeUi.text(this, "", 13, HomeUi.ACCENT, true);
        yVal.setGravity(Gravity.CENTER);
        TextView yPlus = HomeUi.stepButton(this, "+");
        int st = dp(38);
        xy.addView(xMinus, new LinearLayout.LayoutParams(st, st));
        xy.addView(xVal, new LinearLayout.LayoutParams(0, -2, 1f));
        xy.addView(xPlus, new LinearLayout.LayoutParams(st, st));
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(dp(42), st);
        cLp.leftMargin = dp(6);
        cLp.rightMargin = dp(6);
        xy.addView(center, cLp);
        xy.addView(yMinus, new LinearLayout.LayoutParams(st, st));
        xy.addView(yVal, new LinearLayout.LayoutParams(0, -2, 1f));
        xy.addView(yPlus, new LinearLayout.LayoutParams(st, st));
        addTouchAreaSection(sheet);
        sheet.add(HomeUi.sectionLabel(this, tr("Положение · можно перетащить значок пальцем", "Position · you can also drag the icon")), 10);
        sheet.add(xy);

        // Effect size
        LinearLayout effHeader = HomeUi.hrow(this);
        effHeader.addView(HomeUi.text(this, tr("Размер эффекта волны", "Wave effect size"), 13, HomeUi.TEXT, false),
            new LinearLayout.LayoutParams(0, -2, 1f));
        TextView effVal = HomeUi.text(this, "", 13, HomeUi.ACCENT, true);
        effHeader.addView(effVal);
        sheet.add(effHeader, 10);
        LinearLayout effRow = HomeUi.hrow(this);
        TextView effMinus = HomeUi.stepButton(this, "−");
        TextView effPlus = HomeUi.stepButton(this, "+");
        SeekBar effSlider = new SeekBar(this);
        effSlider.setMax(350);
        effSlider.setProgressTintList(ColorStateList.valueOf(colPrimary));
        effSlider.setThumbTintList(ColorStateList.valueOf(colPrimary));
        effRow.addView(effMinus, new LinearLayout.LayoutParams(dp(40), dp(40)));
        effRow.addView(effSlider, new LinearLayout.LayoutParams(0, dp(40), 1f));
        effRow.addView(effPlus, new LinearLayout.LayoutParams(dp(40), dp(40)));
        sheet.add(effRow, 2);

        final boolean[] syncing = {false};
        Runnable refresh = () -> {
            syncing[0] = true;
            iconVal.setText(iconSize + " px");
            effVal.setText(effectSize + " px");
            xVal.setText("X:" + posX);
            yVal.setText("Y:" + posY);
            iconSlider.setProgress(clampCoord(iconSize - 150, 0, 350));
            effSlider.setProgress(clampCoord(effectSize - 150, 0, 350));
            syncing[0] = false;
        };
        positionRefresh = refresh;

        iconSlider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                if (!fromUser || syncing[0]) return;
                iconSize = 150 + p;
                iconVal.setText(iconSize + " px");
                previewDropView.setGeometry(posX, posY, iconSize, effectSize);
                targetRing.invalidate();
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) { savePrefs(); }
        });
        effSlider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                if (!fromUser || syncing[0]) return;
                effectSize = 150 + p;
                effVal.setText(effectSize + " px");
                previewDropView.setGeometry(posX, posY, iconSize, effectSize);
                targetRing.invalidate();
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) { savePrefs(); }
        });
        attachAutoRepeat(iconMinus, step -> { adjustIconSize(-step); refresh.run(); }, this::savePrefs);
        attachAutoRepeat(iconPlus, step -> { adjustIconSize(step); refresh.run(); }, this::savePrefs);
        attachAutoRepeat(effMinus, step -> { adjustEffectSize(-step); refresh.run(); }, this::savePrefs);
        attachAutoRepeat(effPlus, step -> { adjustEffectSize(step); refresh.run(); }, this::savePrefs);
        attachAutoRepeat(xMinus, step -> { adjustPos(-step, 0); refresh.run(); }, this::savePrefs);
        attachAutoRepeat(xPlus, step -> { adjustPos(step, 0); refresh.run(); }, this::savePrefs);
        attachAutoRepeat(yMinus, step -> { adjustPos(0, -step); refresh.run(); }, this::savePrefs);
        attachAutoRepeat(yPlus, step -> { adjustPos(0, step); refresh.run(); }, this::savePrefs);
        center.setContentDescription(tr("Отцентровать", "Re-center"));
        center.setOnClickListener(v -> recenterToDefault());

        sheet.add(recenterButton(tr("⌖  Автопозиция / Отцентровать", "⌖  Auto position / Re-center"),
            this::recenterToDefault), 10);
        sheet.add(recenterButton(tr("🖼  Автопозиция по скриншоту", "🖼  Auto position from screenshot"),
            this::pickScreenshotForCalibration), 8);

        LinearLayout footer = HomeUi.hrow(this);
        TextView test = HomeUi.pillButton(this, tr("▶ Тест", "▶ Test"), false);
        test.setOnClickListener(v -> {
            PrefsHelper.applyTiming(this, previewDropView);
            previewDropView.triggerDrop(null);
        });
        TextView done = HomeUi.pillButton(this, tr("Готово", "Done"), true);
        done.setOnClickListener(v -> sheet.dialog.dismiss());
        LinearLayout.LayoutParams f1 = new LinearLayout.LayoutParams(0, dp(46), 1f);
        f1.rightMargin = dp(8);
        footer.addView(test, f1);
        footer.addView(done, new LinearLayout.LayoutParams(0, dp(46), 1.4f));
        sheet.add(footer, 12);

        sheet.dialog.setOnDismissListener(d -> {
            savePrefs();
            positionRefresh = null;
            positionSheet = null;
        });
        refresh.run();
        sheet.show(0.0f);
    }

    private TextView recenterButton(String label, Runnable action) {
        TextView b = HomeUi.pillButton(this, label, false);
        b.setGravity(Gravity.CENTER);
        b.setOnClickListener(v -> action.run());
        b.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(46)));
        return b;
    }

    private void pickScreenshotForCalibration() {
        Intent pick = new Intent(Intent.ACTION_GET_CONTENT);
        pick.setType("image/*");
        startActivityForResult(Intent.createChooser(pick, tr("Выбери скриншот локскрина", "Pick a lockscreen screenshot")), REQ_PICK_SCREENSHOT);
    }

    /**
     * Snaps the icon back to the scanner center: the last position detected from a lockscreen
     * screenshot, or the default profile position (screen center X, ~73% of the height).
     */
    private void recenterToDefault() {
        int[] sz = WallpaperExtractor.screenSize(this);
        boolean detected = prefs.contains("auto_pos_x") && prefs.contains("auto_pos_y");
        posX = clampCoord(detected ? prefs.getInt("auto_pos_x", sz[0] / 2) : centerXForScreen(sz[0]), 0, sz[0]);
        posY = clampCoord(detected ? prefs.getInt("auto_pos_y", Math.round(sz[1] * 0.73f))
            : Math.round(sz[1] * 0.73f), 0, sz[1]);
        previewDropView.setGeometry(posX, posY, iconSize, effectSize);
        targetRing.invalidate();
        if (positionRefresh != null) positionRefresh.run();
        updatePrecisionReadouts();
        savePrefs();
        Toast.makeText(this, tr("Отцентровано", "Re-centered") + ": X=" + posX + ", Y=" + posY
            + (detected ? tr(" (по скриншоту)", " (from screenshot)") : ""), Toast.LENGTH_SHORT).show();
    }

    private void adjustEffectSize(int delta) {
        effectSize = clampCoord(effectSize + delta, 150, 500);
        previewDropView.setGeometry(posX, posY, iconSize, effectSize);
        targetRing.invalidate();
    }

    private void showSpeedSheet() {
        final HomeUi.Sheet sheet = new HomeUi.Sheet(this, tr("⚡  Скорость и хвост", "⚡  Speed & tail"), tr("Закрыть", "Close"));
        View timing = PreviewControls.createTimingSection(this, isRussianUi(), previewDropView);
        // Expand the collapsible timing body right away inside the popup.
        if (timing instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) timing;
            if (g.getChildCount() > 0) g.getChildAt(0).performClick();
        }
        sheet.add(timing, 4);

        LinearLayout footer = HomeUi.hrow(this);
        TextView test = HomeUi.pillButton(this, tr("▶ Тест", "▶ Test"), false);
        test.setOnClickListener(v -> {
            PrefsHelper.applyTiming(this, previewDropView);
            previewDropView.triggerDrop(null);
        });
        TextView done = HomeUi.pillButton(this, tr("Готово", "Done"), true);
        done.setOnClickListener(v -> sheet.dialog.dismiss());
        LinearLayout.LayoutParams f1 = new LinearLayout.LayoutParams(0, dp(46), 1f);
        f1.rightMargin = dp(8);
        footer.addView(test, f1);
        footer.addView(done, new LinearLayout.LayoutParams(0, dp(46), 1.4f));
        sheet.add(footer, 12);
        sheet.show(0.12f);
    }

    private TextView sheetAction(String label, Runnable action, HomeUi.Sheet sheet, boolean dismiss) {
        TextView b = HomeUi.pillButton(this, label, false);
        b.setGravity(Gravity.CENTER_VERTICAL);
        b.setPadding(dp(16), 0, dp(16), 0);
        b.setOnClickListener(v -> {
            if (dismiss) sheet.dialog.dismiss();
            action.run();
        });
        return b;
    }

    private void showToolsSheet() {
        final HomeUi.Sheet sheet = new HomeUi.Sheet(this, tr("🛠  Инструменты", "🛠  Tools"), tr("Закрыть", "Close"));
        sheet.add(HomeUi.sectionLabel(this, tr("Тип сканера", "Scanner type")), 4);
        LinearLayout scannerRow = HomeUi.hrow(this);
        TextView ult = HomeUi.pillButton(this, "", false);
        TextView opt = HomeUi.pillButton(this, "", false);
        Runnable paintScanner = () -> {
            boolean u = prefs.getInt("scanner_type", DeviceCompatProfile.resolve(this).defaultScannerType())
                == TouchDetectorOverlayService.SCANNER_ULTRASONIC;
            ult.setText(u ? tr("✓ Ультразвук", "✓ Ultrasonic") : tr("Ультразвук", "Ultrasonic"));
            opt.setText(!u ? tr("✓ Оптика", "✓ Optical") : tr("Оптика", "Optical"));
            ult.setBackground(HomeUi.ripple(this, u ? HomeUi.ACCENT : HomeUi.TILE, 22, HomeUi.TILE_STROKE, 1));
            opt.setBackground(HomeUi.ripple(this, !u ? HomeUi.ACCENT : HomeUi.TILE, 22, HomeUi.TILE_STROKE, 1));
            ult.setTextColor(u ? HomeUi.ON_ACCENT : HomeUi.TEXT);
            opt.setTextColor(!u ? HomeUi.ON_ACCENT : HomeUi.TEXT);
        };
        final Runnable[] warnRef = new Runnable[1];
        ult.setOnClickListener(v -> {
            prefs.edit().putInt("scanner_type", TouchDetectorOverlayService.SCANNER_ULTRASONIC).apply();
            PrefsHelper.mirrorCriticalToDeviceProtected(this);
            paintScanner.run();
            if (warnRef[0] != null) warnRef[0].run();
        });
        opt.setOnClickListener(v -> {
            prefs.edit().putInt("scanner_type", TouchDetectorOverlayService.SCANNER_OPTICAL).apply();
            PrefsHelper.mirrorCriticalToDeviceProtected(this);
            paintScanner.run();
            if (warnRef[0] != null) warnRef[0].run();
        });
        paintScanner.run();
        LinearLayout.LayoutParams s1 = new LinearLayout.LayoutParams(0, dp(46), 1f);
        s1.rightMargin = dp(8);
        scannerRow.addView(ult, s1);
        scannerRow.addView(opt, new LinearLayout.LayoutParams(0, dp(46), 1f));
        sheet.add(scannerRow);

        final TextView configWarnView = new TextView(this);
        configWarnView.setTextColor(0xFFFFB74D);
        configWarnView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        configWarnView.setPadding(dp(12), dp(8), dp(12), dp(8));
        configWarnView.setBackground(HomeUi.ripple(this, 0x26FFB74D, 14, 0x66FFB74D, 1));
        final Runnable paintConfigWarn = () -> {
            DeviceCompatProfile p = DeviceCompatProfile.resolve(this);
            boolean optical = prefs.getInt("scanner_type", p.defaultScannerType())
                == TouchDetectorOverlayService.SCANNER_OPTICAL;
            int dm = PrefsHelper.detectionMode(prefs);
            java.util.List<String> ws = LockscreenDiagnosticsBuffer.buildConfigWarnings(
                p.hyperOsFodHandling(), optical, dm, isRussianUi());
            if (ws.isEmpty()) {
                configWarnView.setVisibility(View.GONE);
            } else {
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < ws.size(); i++) {
                    if (i > 0) sb.append("\n");
                    sb.append(ws.get(i));
                }
                configWarnView.setText(sb.toString());
                configWarnView.setVisibility(View.VISIBLE);
            }
        };

        sheet.add(HomeUi.sectionLabel(this, tr("Способ распознавания нажатия", "Press detection mode")), 10);
        TextView detBtn = HomeUi.pillButton(this, "", false);
        detBtn.setGravity(Gravity.CENTER_VERTICAL);
        detBtn.setPadding(dp(16), dp(6), dp(16), dp(6));
        Runnable paintDet = () -> {
            detBtn.setText("🎯  " + DetectionMode.shortName(PrefsHelper.detectionMode(prefs), isRussianUi()) + "   ›");
            paintConfigWarn.run();
        };
        warnRef[0] = paintConfigWarn;
        paintDet.run();
        detBtn.setOnClickListener(v -> showDetectionModePicker(paintDet));
        sheet.add(detBtn, 4);
        sheet.add(configWarnView, 6);

        TextView heurBtn = HomeUi.pillButton(this, "", false);
        heurBtn.setGravity(Gravity.CENTER_VERTICAL);
        heurBtn.setPadding(dp(16), dp(6), dp(16), dp(6));
        Runnable paintHeur = () -> heurBtn.setText(tr("🧪  Фильтр ложных касаний HyperOS: ", "🧪  HyperOS false-touch filter: ")
            + (prefs.getBoolean(TouchDetectorOverlayService.PREF_HYPEROS_HEURISTICS, true) ? tr("ВКЛ", "ON") : tr("ВЫКЛ", "OFF")));
        paintHeur.run();
        heurBtn.setOnClickListener(v -> {
            boolean next = !prefs.getBoolean(TouchDetectorOverlayService.PREF_HYPEROS_HEURISTICS, true);
            prefs.edit().putBoolean(TouchDetectorOverlayService.PREF_HYPEROS_HEURISTICS, next).apply();
            paintHeur.run();
        });
        sheet.add(heurBtn, 4);
        TextView areaBtn = HomeUi.pillButton(this, tr("🟨  Настроить область нажатия", "🟨  Configure touch area"), false);
        areaBtn.setOnClickListener(v -> {
            sheet.dialog.dismiss();
            showPositionSheet();
            touchAreaEditing = true;
            targetRing.invalidate();
        });
        sheet.add(areaBtn, 4);

        sheet.add(HomeUi.sectionLabel(this, tr("Режим отрисовки (HyperOS)", "Render mode (HyperOS)")), 10);
        TextView renderBtn = HomeUi.pillButton(this, "", false);
        renderBtn.setGravity(Gravity.CENTER_VERTICAL);
        renderBtn.setPadding(dp(16), dp(6), dp(16), dp(6));
        Runnable paintRender = () -> renderBtn.setText("🪟  " + OverlayRenderMode.shortName(PrefsHelper.renderMode(prefs), isRussianUi()) + "   ›");
        paintRender.run();
        renderBtn.setOnClickListener(v -> showRenderModePicker(paintRender));
        sheet.add(renderBtn, 4);

        sheet.add(sheetAction(tr("📋  Диагностика (окна HyperOS)", "📋  Diagnostics (HyperOS windows)"),
            this::showDiagnosticsDialog, sheet, true), 8);

        sheet.add(sheetAction(tr("⌖  Автопозиция / Отцентровать", "⌖  Auto position / Re-center"),
            this::recenterToDefault, sheet, false), 10);
        sheet.add(sheetAction(tr("🖼  Автопозиция по скриншоту", "🖼  Auto position from screenshot"),
            this::pickScreenshotForCalibration, sheet, true), 8);
        sheet.add(sheetAction(tr("🖼  Обои", "🖼  Wallpaper"), this::showWallpaperChooserDialog, sheet, true), 8);
        sheet.add(sheetAction(tr("✨  Настроить частицы «Эмодзи»", "✨  Configure emoji particles"), this::showEmojiBurstDialog, sheet, true), 8);
        sheet.add(sheetAction(tr("📖  Инструкция", "📖  Guide"), this::showInstructionDialog, sheet, true), 8);
        if (!isAccessibilityServiceEnabled()) {
            TextView a11y = HomeUi.pillButton(this, tr("♿  Открыть спецвозможности", "♿  Open Accessibility"), true);
            a11y.setOnClickListener(v -> {
                sheet.dialog.dismiss();
                try {
                    startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                } catch (Throwable ignored) {}
            });
            sheet.add(a11y, 8);
        }
        TextView done = HomeUi.pillButton(this, tr("Готово", "Done"), false);
        done.setOnClickListener(v -> sheet.dialog.dismiss());
        sheet.add(done, 12);
        sheet.dialog.setOnDismissListener(d -> refreshHomeSummaries());
        sheet.show(0.15f);
    }

    private void savePrefs() {
        prefs.edit()
            .putInt("pos_x", posX)
            .putInt("pos_y", posY)
            .putInt("size", iconSize)
            .putInt("icon_size", iconSize)
            .putInt("effect_size", effectSize)
            .putInt("anim_mode", animMode)
            .putInt("emoji_trail", emojiTrail)
            .putInt("icon_type", iconType)
            .putString("custom_symbol", customSymbol)
            .putString("emoji_burst_set", emojiBurstSet)
            .putLong("icon_updated_ms", System.currentTimeMillis())
            .apply();
        PrefsHelper.mirrorCriticalToDeviceProtected(this);
        refreshHomeSummaries();
    }


    private boolean isRussianUi() {
        String saved = LocaleManager.getSavedLanguage(this);
        if (LocaleManager.LANG_RU.equals(saved)) return true;
        if (LocaleManager.LANG_EN.equals(saved)) return false;
        java.util.Locale loc = LocaleManager.resolveLocale(saved);
        return loc != null && "ru".equalsIgnoreCase(loc.getLanguage());
    }

    private String tr(String ru, String en) {
        return isRussianUi() ? ru : en;
    }
    @Override
    protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(LocaleManager.applyLocale(base));
    }

    public void openLanguagePicker() {
        LanguagePickerHelper.showLanguageDialog(this, this::recreate);
    }
}