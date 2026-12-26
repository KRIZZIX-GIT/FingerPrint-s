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
    private static final String TG_URL = "https://t.me/petrovskiytechh";
    private boolean pendingAutoWallpaperAfterStoragePerm = false;
    private TextView profileBadge;
    private TextView scannerTitleView;
    private Button btnUltView;
    private Button btnOptView;
    private TextView rootStatusView;
    private Button btnRootModeView;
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

            glowPaint.setStyle(Paint.Style.FILL);
            glowPaint.setColor(0x18FFFFFF);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float r = iconSize * 0.48f;
            canvas.drawCircle(posX, posY, r, glowPaint);
            canvas.drawCircle(posX, posY, r, ringPaint);
        }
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
        int initialSpeed = prefs.getInt("anim_speed_pct", 100);
        previewDropView.setAnimSpeedMultiplier(initialSpeed / 100f);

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

        // Верхняя карточка Material You
        LinearLayout topCard = new LinearLayout(this);
        topCard.setOrientation(LinearLayout.VERTICAL);
        topCard.setPadding(dp(18), dp(13), dp(18), dp(15));
        topCard.setBackground(createRoundedBg(withAlpha(colSurfaceContainer, 236), dp(28), dp(1), withAlpha(colOutline, 55)));
        topCard.setElevation(dp(8));

        LinearLayout headerRow = new LinearLayout(this);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout titleBox = new LinearLayout(this);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        titleBox.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView appTitle = new TextView(this);
        appTitle.setText("Fingerprint's");
        appTitle.setTextColor(colOnSurface);
        appTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        appTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));

        TextView tgLink = new TextView(this);
        tgLink.setText(tr("Автор и отзывы: @petrovskiytechh", "Author & feedback: @petrovskiytechh"));
        tgLink.setTextColor(colPrimary);
        tgLink.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        tgLink.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tgLink.setOnClickListener(v -> openTelegramChannel());

        titleBox.addView(appTitle);
        titleBox.addView(tgLink);

        TextView fixedBy = new TextView(this);
        fixedBy.setText("fixed by KRIZZIX & GROK");
        fixedBy.setTextColor(colOnSurfaceVariant);
        fixedBy.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        fixedBy.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        titleBox.addView(fixedBy);

        profileBadge = new TextView(this);
        profileBadge.setTextColor(colPrimary);
        profileBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        profileBadge.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        profileBadge.setPadding(0, dp(2), 0, 0);
        profileBadge.setOnClickListener(v -> showSettingsDialog());
        titleBox.addView(profileBadge);

        statusBadge = new TextView(this);
        statusBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        statusBadge.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        statusBadge.setPadding(dp(11), dp(5), dp(11), dp(5));

        headerRow.addView(titleBox);
        Button langBtn = new Button(this);
        langBtn.setText("Language");
        langBtn.setAllCaps(false);
        langBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        langBtn.setTextColor(colOnSecondaryContainer);
        langBtn.setBackground(createRoundedBg(colSecondaryContainer, dp(12), 0, 0));
        langBtn.setPadding(dp(10), dp(4), dp(10), dp(4));
        langBtn.setMinWidth(0);
        langBtn.setMinimumWidth(0);
        langBtn.setMinHeight(0);
        langBtn.setMinimumHeight(0);
        langBtn.setStateListAnimator(null);
        langBtn.setOnClickListener(v -> openLanguagePicker());

        LinearLayout.LayoutParams langLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        langLp.rightMargin = dp(8);
        headerRow.addView(langBtn, langLp);
        headerRow.addView(statusBadge);

        Button settingsBtn = new Button(this);
        settingsBtn.setText("⚙");
        settingsBtn.setAllCaps(false);
        settingsBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        settingsBtn.setTextColor(colOnSecondaryContainer);
        settingsBtn.setBackground(createRoundedBg(colSecondaryContainer, dp(12), 0, 0));
        settingsBtn.setPadding(dp(8), dp(2), dp(8), dp(2));
        settingsBtn.setMinWidth(0);
        settingsBtn.setMinimumWidth(0);
        settingsBtn.setMinHeight(0);
        settingsBtn.setMinimumHeight(0);
        settingsBtn.setStateListAnimator(null);
        settingsBtn.setContentDescription(tr("Настройки", "Settings"));
        settingsBtn.setOnClickListener(v -> showSettingsDialog());

        LinearLayout.LayoutParams gearLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        gearLp.leftMargin = dp(6);
        headerRow.addView(settingsBtn, gearLp);

        LinearLayout.LayoutParams hrLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        hrLp.bottomMargin = dp(10);
        topCard.addView(headerRow, hrLp);

        HorizontalScrollView scrollChips = new HorizontalScrollView(this);
        scrollChips.setHorizontalScrollBarEnabled(false);
        scrollChips.setOverScrollMode(View.OVER_SCROLL_NEVER);

        LinearLayout chipRow = new LinearLayout(this);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);

        String[] names = new String[] {
            tr("Совместная", "Combined"),
            tr("Во весь экран", "Full screen"),
            tr("Рябь воды", "Water ripple"),
            tr("Кристалл", "Crystal"),
            tr("Огонь", "Fire"),
            tr("Ветер", "Wind"),
            tr("Гравитация", "Gravity"),
            tr("Молния", "Lightning"),
            tr("Эмодзи 👻", "Emoji 👻"),
            tr("Пружина", "Spring"),
            tr("Иней", "Frost")
        };

        modeChips.clear();
        for (int i = 0; i < names.length; i++) {
            TextView chip = createModeChip(names[i], i);
            modeChips.add(chip);
            LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(35)
            );
            if (i < names.length - 1) cLp.rightMargin = dp(8);
            chipRow.addView(chip, cLp);
        }
        updateChipStyles();
        scrollChips.addView(chipRow);

        LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        scLp.bottomMargin = dp(10);
        topCard.addView(scrollChips, scLp);

        // Ползунок 1: Размер значка / GIF
        LinearLayout iconSliderHeader = new LinearLayout(this);
        iconSliderHeader.setOrientation(LinearLayout.HORIZONTAL);
        TextView iconSizeTitle = new TextView(this);
        iconSizeTitle.setText(tr("Размер значка / GIF", "Icon / GIF size"));
        iconSizeTitle.setTextColor(colOnSurface);
        iconSizeTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        iconSizeTitle.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        iconSizeValueText = new TextView(this);
        iconSizeValueText.setText(iconSize + " px");
        iconSizeValueText.setTextColor(colPrimary);
        iconSizeValueText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        iconSizeValueText.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));

        iconSliderHeader.setGravity(Gravity.CENTER_VERTICAL);
        iconSliderHeader.addView(iconSizeTitle);
        Button sizeMinusBtn = createTinyStepButton("−");
        Button sizePlusBtn = createTinyStepButton("+");
        attachAutoRepeat(sizeMinusBtn, step -> adjustIconSize(-step), this::savePrefs);
        attachAutoRepeat(sizePlusBtn, step -> adjustIconSize(step), this::savePrefs);
        LinearLayout.LayoutParams smLp = new LinearLayout.LayoutParams(dp(28), dp(24));
        smLp.rightMargin = dp(6);
        LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(dp(28), dp(24));
        spLp.leftMargin = dp(6);
        iconSliderHeader.addView(sizeMinusBtn, smLp);
        iconSliderHeader.addView(iconSizeValueText);
        iconSliderHeader.addView(sizePlusBtn, spLp);
        topCard.addView(iconSliderHeader);

        iconSizeSlider = new SeekBar(this);
        iconSizeSlider.setMax(350);
        iconSizeSlider.setProgress(Math.max(0, iconSize - 150));
        iconSizeSlider.setProgressTintList(ColorStateList.valueOf(colPrimary));
        iconSizeSlider.setThumbTintList(ColorStateList.valueOf(colPrimary));
        iconSizeSlider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                iconSize = 150 + progress;
                iconSizeValueText.setText(iconSize + " px");
                previewDropView.setGeometry(posX, posY, iconSize, effectSize);
                targetRing.invalidate();
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                savePrefs();
            }
        });
        LinearLayout.LayoutParams isLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        isLp.topMargin = dp(2);
        isLp.bottomMargin = dp(6);
        topCard.addView(iconSizeSlider, isLp);

        // Точная калибровка X / Y по пикселям + кнопка «Центр X»
        LinearLayout xyRow = new LinearLayout(this);
        xyRow.setOrientation(LinearLayout.HORIZONTAL);
        xyRow.setGravity(Gravity.CENTER_VERTICAL);
        xyRow.setPadding(0, dp(2), 0, dp(6));

        Button xMinus = createTinyStepButton("−");
        posXValueText = new TextView(this);
        posXValueText.setText("X:" + posX);
        posXValueText.setTextColor(colPrimary);
        posXValueText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        posXValueText.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        posXValueText.setGravity(Gravity.CENTER);
        posXValueText.setMinWidth(dp(48));
        Button xPlus = createTinyStepButton("+");
        Button xCenter = createTinyStepButton("⌖");
        xCenter.setContentDescription(tr("Центр X", "Center X"));

        Button yMinus = createTinyStepButton("−");
        posYValueText = new TextView(this);
        posYValueText.setText("Y:" + posY);
        posYValueText.setTextColor(colPrimary);
        posYValueText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        posYValueText.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        posYValueText.setGravity(Gravity.CENTER);
        posYValueText.setMinWidth(dp(54));
        Button yPlus = createTinyStepButton("+");

        attachAutoRepeat(xMinus, step -> adjustPos(-step, 0), this::savePrefs);
        attachAutoRepeat(xPlus, step -> adjustPos(step, 0), this::savePrefs);
        xCenter.setOnClickListener(v -> {
            int[] sz = WallpaperExtractor.screenSize(this);
            posX = centerXForScreen(sz[0]);
            previewDropView.setGeometry(posX, posY, iconSize, effectSize);
            targetRing.invalidate();
            updatePrecisionReadouts();
            savePrefs();
            Toast.makeText(this, tr("Центр X: ", "Center X: ") + posX + " px", Toast.LENGTH_SHORT).show();
        });
        attachAutoRepeat(yMinus, step -> adjustPos(0, -step), this::savePrefs);
        attachAutoRepeat(yPlus, step -> adjustPos(0, step), this::savePrefs);

        LinearLayout.LayoutParams btnTiny = new LinearLayout.LayoutParams(dp(28), dp(26));
        LinearLayout.LayoutParams btnCenterLp = new LinearLayout.LayoutParams(dp(30), dp(26));
        btnCenterLp.leftMargin = dp(4);
        btnCenterLp.rightMargin = dp(10);
        LinearLayout.LayoutParams lblLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);

        xyRow.addView(xMinus, btnTiny);
        xyRow.addView(posXValueText, lblLp);
        xyRow.addView(xPlus, btnTiny);
        xyRow.addView(xCenter, btnCenterLp);
        xyRow.addView(yMinus, btnTiny);
        xyRow.addView(posYValueText, lblLp);
        xyRow.addView(yPlus, btnTiny);
        topCard.addView(xyRow);

        // Ползунок 2: Размер эффекта волны
        LinearLayout effectSliderHeader = new LinearLayout(this);
        effectSliderHeader.setOrientation(LinearLayout.HORIZONTAL);
        TextView effectSizeTitle = new TextView(this);
        effectSizeTitle.setText(tr("Размер эффекта волны", "Ripple effect size"));
        effectSizeTitle.setTextColor(colOnSurface);
        effectSizeTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        effectSizeTitle.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        effectSizeValueText = new TextView(this);
        effectSizeValueText.setText(effectSize + " px");
        effectSizeValueText.setTextColor(colPrimary);
        effectSizeValueText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        effectSizeValueText.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));

        effectSliderHeader.addView(effectSizeTitle);
        effectSliderHeader.addView(effectSizeValueText);
        topCard.addView(effectSliderHeader);

        effectSizeSlider = new SeekBar(this);
        effectSizeSlider.setMax(350);
        effectSizeSlider.setProgress(Math.max(0, effectSize - 150));
        effectSizeSlider.setProgressTintList(ColorStateList.valueOf(colPrimary));
        effectSizeSlider.setThumbTintList(ColorStateList.valueOf(colPrimary));
        effectSizeSlider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                effectSize = 150 + progress;
                effectSizeValueText.setText(effectSize + " px");
                previewDropView.setGeometry(posX, posY, iconSize, effectSize);
                targetRing.invalidate();
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                savePrefs();
            }
        });
        LinearLayout.LayoutParams esLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        esLp.topMargin = dp(2);
        esLp.bottomMargin = dp(8);
        topCard.addView(effectSizeSlider, esLp);

        // Ряды действий: 1) Автопозиция, Обои, Инструкция; 2) Значок, Эмодзи, Служба
        LinearLayout actionRow1 = new LinearLayout(this);
        actionRow1.setOrientation(LinearLayout.HORIZONTAL);
        actionRow1.setPadding(0, dp(3), 0, dp(3));

        Button autoCalibBtn = createPillButton(tr("Автопозиция", "Auto position"), colSecondaryContainer, colOnSecondaryContainer, false);
        autoCalibBtn.setOnClickListener(v -> {
            Intent pick = new Intent(Intent.ACTION_GET_CONTENT);
            pick.setType("image/*");
            startActivityForResult(Intent.createChooser(pick, "Выбери скриншот локскрина"), REQ_PICK_SCREENSHOT);
        });

        Button pickWpBtn = createPillButton(tr("Обои", "Wallpaper"), colSecondaryContainer, colOnSecondaryContainer, false);
        pickWpBtn.setOnClickListener(v -> showWallpaperChooserDialog());

        Button guideBtn = createPillButton(tr("Инструкция", "Guide"), colSecondaryContainer, colOnSecondaryContainer, false);
        guideBtn.setOnClickListener(v -> showInstructionDialog());

        LinearLayout.LayoutParams r1Lp1 = new LinearLayout.LayoutParams(0, dp(36), 1.15f);
        r1Lp1.rightMargin = dp(3);
        actionRow1.addView(autoCalibBtn, r1Lp1);

        LinearLayout.LayoutParams r1Lp2 = new LinearLayout.LayoutParams(0, dp(36), 0.9f);
        r1Lp2.leftMargin = dp(2);
        r1Lp2.rightMargin = dp(3);
        actionRow1.addView(pickWpBtn, r1Lp2);

        LinearLayout.LayoutParams r1Lp3 = new LinearLayout.LayoutParams(0, dp(36), 1.15f);
        r1Lp3.leftMargin = dp(2);
        actionRow1.addView(guideBtn, r1Lp3);

        LinearLayout actionRow2 = new LinearLayout(this);
        actionRow2.setOrientation(LinearLayout.HORIZONTAL);
        actionRow2.setPadding(0, dp(3), 0, dp(3));

        Button iconBtn = createPillButton(tr("Значок", "Icon"), colSecondaryContainer, colOnSecondaryContainer, false);
        iconBtn.setOnClickListener(v -> showIconPickerDialog());

        Button emojiBtn = createPillButton(tr("Эмодзи", "Emoji"), colSecondaryContainer, colOnSecondaryContainer, false);
        emojiBtn.setOnClickListener(v -> showEmojiBurstDialog());

        enableBtn = createPillButton(tr("Включить службу", "Enable service"), colPrimary, colOnPrimary, true);
        enableBtn.setOnClickListener(v -> {
            savePrefs();
            updateServiceStatus();
            showPostApplyGuidance(tr("Проверка и запуск службы", "Service & Setup Checklist"), true);
        });

        LinearLayout.LayoutParams r2Lp1 = new LinearLayout.LayoutParams(0, dp(36), 0.95f);
        r2Lp1.rightMargin = dp(3);
        actionRow2.addView(iconBtn, r2Lp1);

        LinearLayout.LayoutParams r2Lp2 = new LinearLayout.LayoutParams(0, dp(36), 0.95f);
        r2Lp2.leftMargin = dp(2);
        r2Lp2.rightMargin = dp(3);
        actionRow2.addView(emojiBtn, r2Lp2);

        LinearLayout.LayoutParams r2Lp3 = new LinearLayout.LayoutParams(0, dp(36), 1.6f);
        r2Lp3.leftMargin = dp(2);
        actionRow2.addView(enableBtn, r2Lp3);

        topCard.addView(actionRow1, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ));
        topCard.addView(actionRow2, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ));

        FrameLayout.LayoutParams tcLp = new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT
        );
        tcLp.topMargin = dp(24) + getStatusBarHeight();
        tcLp.leftMargin = dp(16);
        tcLp.rightMargin = dp(16);
        root.addView(topCard, tcLp);

        // Нижняя панель: Переключение режима сканера и Скорость
        SharedPreferences fpSp = prefs;
        int curScanner = fpSp.getInt("scanner_type", DeviceCompatProfile.resolve(this).defaultScannerType());
        int curSpeed = fpSp.getInt("anim_speed_pct", 100);

        LinearLayout bottomPanel = new LinearLayout(this);
        bottomPanel.setOrientation(LinearLayout.VERTICAL);
        bottomPanel.setBackground(createRoundedBg(withAlpha(colSurfaceContainer, 236), dp(24), dp(1), withAlpha(colOutline, 55)));
        bottomPanel.setPadding(dp(18), dp(12), dp(18), dp(14));
        bottomPanel.setElevation(dp(8));

        LinearLayout scannerHeaderRow = new LinearLayout(this);
        scannerHeaderRow.setOrientation(LinearLayout.HORIZONTAL);
        scannerHeaderRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView scannerTitle = new TextView(this);
        scannerTitleView = scannerTitle;
        scannerTitle.setText(tr(tr("Сканер: ", "Scanner: "), "Scanner: ") + (curScanner == 1 ? tr(tr("Ультразвук", "Ultrasonic"), "Ultrasonic") : tr(tr("Оптика", "Optical"), "Optical")));
        scannerTitle.setTextColor(colPrimary);
        scannerTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        scannerTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        scannerTitle.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView speedText = new TextView(this);
        speedText.setText(tr(tr("Скорость: ", "Speed: "), "Speed: ") + String.format(java.util.Locale.US, "%.1fx", curSpeed / 100f));
        speedText.setTextColor(colOnSurface);
        speedText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        speedText.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));

        scannerHeaderRow.addView(scannerTitle);
        scannerHeaderRow.addView(speedText);
        bottomPanel.addView(scannerHeaderRow);

        LinearLayout scannerBtnRow = new LinearLayout(this);
        scannerBtnRow.setOrientation(LinearLayout.HORIZONTAL);
        scannerBtnRow.setPadding(0, dp(6), 0, dp(6));

        Button btnUlt = createPillButton(curScanner == 1 ? "✓ Ультразвук" : tr("Ультразвук", "Ultrasonic"),
            curScanner == 1 ? colPrimary : colSecondaryContainer,
            curScanner == 1 ? colOnPrimary : colOnSecondaryContainer,
            curScanner == 1);
        Button btnOpt = createPillButton(curScanner == 0 ? "✓ Оптика" : tr("Оптика", "Optical"),
            curScanner == 0 ? colPrimary : colSecondaryContainer,
            curScanner == 0 ? colOnPrimary : colOnSecondaryContainer,
            curScanner == 0);

        btnUlt.setOnClickListener(v -> {
            fpSp.edit().putInt("scanner_type", 1).apply();
            scannerTitle.setText(tr("Сканер: Ультразвук", "Scanner: Ultrasonic"));
            btnUlt.setText(tr("✓ Ультразвук", "✓ Ultrasonic"));
            btnOpt.setText(tr(tr("Оптика", "Optical"), "Optical"));
            btnUlt.setBackground(createRoundedBg(colPrimary, dp(20), 0, 0));
            btnUlt.setTextColor(colOnPrimary);
            btnOpt.setBackground(createRoundedBg(colSecondaryContainer, dp(20), 0, 0));
            btnOpt.setTextColor(colOnSecondaryContainer);
            Toast.makeText(this, "Режим сканера: Ультразвук", Toast.LENGTH_SHORT).show();
        });

        btnOpt.setOnClickListener(v -> {
            fpSp.edit().putInt("scanner_type", 0).apply();
            scannerTitle.setText(tr("Сканер: Оптика", "Scanner: Optical"));
            btnOpt.setText(tr("✓ Оптика", "✓ Optical"));
            btnUlt.setText(tr(tr("Ультразвук", "Ultrasonic"), "Ultrasonic"));
            btnOpt.setBackground(createRoundedBg(colPrimary, dp(20), 0, 0));
            btnOpt.setTextColor(colOnPrimary);
            btnUlt.setBackground(createRoundedBg(colSecondaryContainer, dp(20), 0, 0));
            btnUlt.setTextColor(colOnSecondaryContainer);
            Toast.makeText(this, "Режим сканера: Оптика", Toast.LENGTH_SHORT).show();
        });

        LinearLayout.LayoutParams sBtnLp1 = new LinearLayout.LayoutParams(0, dp(36), 1f);
        sBtnLp1.rightMargin = dp(6);
        LinearLayout.LayoutParams sBtnLp2 = new LinearLayout.LayoutParams(0, dp(36), 1f);
        sBtnLp2.leftMargin = dp(6);
        btnUltView = btnUlt;
        btnOptView = btnOpt;
        scannerBtnRow.addView(btnUlt, sBtnLp1);
        scannerBtnRow.addView(btnOpt, sBtnLp2);
        bottomPanel.addView(scannerBtnRow);

        SeekBar speedSlider = new SeekBar(this);
        speedSlider.setMax(150);
        speedSlider.setProgress(Math.max(0, Math.min(150, curSpeed - 50)));
        speedSlider.setProgressTintList(ColorStateList.valueOf(colPrimary));
        speedSlider.setThumbTintList(ColorStateList.valueOf(colPrimary));
        speedSlider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                int pct = ((50 + p) / 5) * 5;
                fpSp.edit().putInt("anim_speed_pct", pct).apply();
                speedText.setText(tr(tr("Скорость: ", "Speed: "), "Speed: ") + String.format(java.util.Locale.US, "%.1fx", pct / 100f));
                previewDropView.setAnimSpeedMultiplier(pct / 100f);
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {
                int saved = fpSp.getInt("anim_speed_pct", 100);
                previewDropView.setAnimSpeedMultiplier(saved / 100f);
                previewDropView.triggerDrop(null);
                Toast.makeText(MainActivity.this, tr("Скорость: ", "Speed: ") + String.format(java.util.Locale.US, "%.1fx", saved / 100f), Toast.LENGTH_SHORT).show();
            }
        });
        bottomPanel.addView(speedSlider, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ));

        // Root-режим (Magisk) для обхода перехвата касаний системным UDFPS-оверлеем
        boolean curRootMode = fpSp.getBoolean(TouchDetectorOverlayService.PREF_ROOT_MODE, false);

        LinearLayout rootModeRow = new LinearLayout(this);
        rootModeRow.setOrientation(LinearLayout.HORIZONTAL);
        rootModeRow.setGravity(Gravity.CENTER_VERTICAL);
        rootModeRow.setPadding(0, dp(8), 0, 0);

        TextView rootStatusText = new TextView(this);
        rootStatusView = rootStatusText;
        rootStatusText.setText(curRootMode
            ? tr("Root (Magisk): Вкл", "Root (Magisk): On")
            : tr("Root (Magisk): Выкл (для Pixel / AOSP)", "Root (Magisk): Off (for Pixel / AOSP)"));
        rootStatusText.setTextColor(curRootMode ? colPrimary : colOnSurfaceVariant);
        rootStatusText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        rootStatusText.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        rootStatusText.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        Button btnRootMode = createPillButton(
            curRootMode ? tr("✓ Root", "✓ Root") : tr("Root", "Root"),
            curRootMode ? colPrimary : colSecondaryContainer,
            curRootMode ? colOnPrimary : colOnSecondaryContainer,
            curRootMode
        );

        btnRootModeView = btnRootMode;
        Runnable refreshRootUi = () -> {
            boolean enabled = fpSp.getBoolean(TouchDetectorOverlayService.PREF_ROOT_MODE, false);
            btnRootMode.setText(enabled ? tr("✓ Root", "✓ Root") : tr("Root", "Root"));
            btnRootMode.setBackground(createRoundedBg(enabled ? colPrimary : colSecondaryContainer, dp(20), 0, 0));
            btnRootMode.setTextColor(enabled ? colOnPrimary : colOnSecondaryContainer);
            if (!enabled) {
                rootStatusText.setText(tr("Root (Magisk): Выкл (для Pixel / AOSP)", "Root (Magisk): Off (for Pixel / AOSP)"));
                rootStatusText.setTextColor(colOnSurfaceVariant);
            }
            updateProfileBadge();
        };

        if (curRootMode) {
            bgExecutor.execute(() -> {
                RootTouchMonitor.RootCheckResult res = RootTouchMonitor.checkRootAndDiscover();
                mainHandler.post(() -> {
                    if (!fpSp.getBoolean(TouchDetectorOverlayService.PREF_ROOT_MODE, false)) return;
                    if (res.hasRoot && res.device != null) {
                        rootStatusText.setText(tr("Root: ", "Root: ") + res.device.shortLabel());
                        rootStatusText.setTextColor(colPrimary);
                    } else if (res.hasRoot) {
                        rootStatusText.setText(tr("Root: активен (поиск сенсора...)", "Root: active (scanning...)"));
                        rootStatusText.setTextColor(colPrimary);
                    } else {
                        rootStatusText.setText(tr("Root: нет доступа (Magisk)", "Root: access denied (Magisk)"));
                        rootStatusText.setTextColor(colOnSurfaceVariant);
                    }
                });
            });
        }

        btnRootMode.setOnClickListener(v -> {
            boolean currentlyEnabled = fpSp.getBoolean(TouchDetectorOverlayService.PREF_ROOT_MODE, false);
            if (currentlyEnabled) {
                fpSp.edit().putBoolean(TouchDetectorOverlayService.PREF_ROOT_MODE, false).apply();
                PrefsHelper.mirrorCriticalToDeviceProtected(this);
                refreshRootUi.run();
                Toast.makeText(this, tr("Root-режим выключен", "Root mode disabled"), Toast.LENGTH_SHORT).show();
                return;
            }
            btnRootMode.setEnabled(false);
            rootStatusText.setText(tr("Проверка Magisk Root...", "Checking Magisk Root..."));
            bgExecutor.execute(() -> {
                RootTouchMonitor.RootCheckResult res = RootTouchMonitor.checkRootAndDiscover();
                mainHandler.post(() -> {
                    btnRootMode.setEnabled(true);
                    if (res.hasRoot) {
                        fpSp.edit().putBoolean(TouchDetectorOverlayService.PREF_ROOT_MODE, true).apply();
                        PrefsHelper.mirrorCriticalToDeviceProtected(this);
                        refreshRootUi.run();
                        if (res.device != null) {
                            rootStatusText.setText(tr("Root: ", "Root: ") + res.device.shortLabel());
                            rootStatusText.setTextColor(colPrimary);
                            Toast.makeText(this,
                                tr("Root-режим включён: ", "Root mode enabled: ") + res.device.path,
                                Toast.LENGTH_SHORT).show();
                        } else {
                            rootStatusText.setText(tr("Root: включён (сенсор не найден)", "Root: enabled (sensor not found)"));
                            rootStatusText.setTextColor(colPrimary);
                            Toast.makeText(this,
                                tr("Root получен, но тачскрин не найден", "Root granted, touchscreen not found"),
                                Toast.LENGTH_LONG).show();
                        }
                    } else {
                        fpSp.edit().putBoolean(TouchDetectorOverlayService.PREF_ROOT_MODE, false).apply();
                        refreshRootUi.run();
                        rootStatusText.setText(tr("Root: нет доступа (проверьте Magisk)", "Root: denied (check Magisk)"));
                        Toast.makeText(this,
                            tr("Нет Root-доступа. Разрешите приложение в Magisk", "No Root access. Grant permission in Magisk"),
                            Toast.LENGTH_LONG).show();
                    }
                });
            });
        });

        LinearLayout.LayoutParams rootBtnLp = new LinearLayout.LayoutParams(dp(96), dp(34));
        rootBtnLp.leftMargin = dp(8);
        rootModeRow.addView(rootStatusText);
        rootModeRow.addView(btnRootMode, rootBtnLp);
        bottomPanel.addView(rootModeRow, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ));


        FrameLayout.LayoutParams bpLp = new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM
        );
        bpLp.bottomMargin = dp(24);
        bpLp.leftMargin = dp(16);
        bpLp.rightMargin = dp(16);
        root.addView(bottomPanel, bpLp);

        setContentView(root);
        updateServiceStatus();
        updateProfileBadge();

        if (!prefs.getBoolean(DeviceCompatProfile.PREF_SETUP_COMPLETED, false)) {
            prefs.edit().putBoolean("guide_shown_v2", true).apply();
            mainHandler.post(this::showSetupWizard);
        }
    }

    private void updateProfileBadge() {
        if (profileBadge == null) return;
        DeviceCompatProfile p = DeviceCompatProfile.resolve(this);
        boolean rootOn = WallpaperExtractor.rootModeEnabled(this);
        String modeLabel = rootOn ? "Root" : tr("Без Root", "Non-Root");
        String manualTag = p.isManualOverride ? tr(" (вручную)", " (manual)") : "";
        profileBadge.setText(p.shortName(isRussianUi()) + manualTag
            + " • Android " + Build.VERSION.RELEASE + " • " + modeLabel);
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

    private void syncRootModeUi(String detectedDeviceLabel) {
        boolean enabled = WallpaperExtractor.rootModeEnabled(this);
        if (btnRootModeView != null) {
            btnRootModeView.setText(enabled ? tr("✓ Root", "✓ Root") : tr("Root", "Root"));
            btnRootModeView.setBackground(createRoundedBg(enabled ? colPrimary : colSecondaryContainer, dp(20), 0, 0));
            btnRootModeView.setTextColor(enabled ? colOnPrimary : colOnSecondaryContainer);
        }
        if (rootStatusView != null) {
            if (enabled) {
                rootStatusView.setText(detectedDeviceLabel != null
                    ? (tr("Root: ", "Root: ") + detectedDeviceLabel)
                    : tr("Root (Magisk): Вкл", "Root (Magisk): On"));
                rootStatusView.setTextColor(colPrimary);
            } else {
                rootStatusView.setText(tr("Root (Magisk): Выкл (для Pixel / AOSP)", "Root (Magisk): Off (for Pixel / AOSP)"));
                rootStatusView.setTextColor(colOnSurfaceVariant);
            }
        }
        updateProfileBadge();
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
        showWizardStep1Root();
    }

    private void showWizardStep1Root() {
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(tr("Шаг 1 из 3 • Режим работы", "Step 1 of 3 • Mode"))
            .setMessage(tr(
                "Есть ли на телефоне Root (Magisk / KernelSU)?\n\n"
                    + "• Да, есть Root — максимальная точность: чтение тачскрина напрямую из ядра, авто-обои без лишних разрешений и автовосстановление после перезагрузки.\n\n"
                    + "• Нет, без Root — работа через Спецвозможности и адаптивный режим под вашу прошивку.",
                "Does this phone have Root (Magisk / KernelSU)?\n\n"
                    + "• Yes, I have Root — maximum accuracy: direct kernel touchscreen events, instant lockscreen wallpaper, and reboot auto-restore.\n\n"
                    + "• No, without Root — uses Accessibility + smart ROM-adapted fallback."
            ))
            .setCancelable(false)
            .setPositiveButton(tr("Да, есть Root", "Yes, I have Root"), (d, w) -> {
                Toast.makeText(this, tr("Проверка Root-доступа...", "Checking Root access..."), Toast.LENGTH_SHORT).show();
                bgExecutor.execute(() -> {
                    RootTouchMonitor.RootCheckResult res = RootTouchMonitor.checkRootAndDiscover();
                    mainHandler.post(() -> {
                        if (res.hasRoot) {
                            prefs.edit().putBoolean(TouchDetectorOverlayService.PREF_ROOT_MODE, true).apply();
                            PrefsHelper.mirrorCriticalToDeviceProtected(this);
                            syncRootModeUi(res.device != null ? res.device.shortLabel() : null);
                            refreshAutoWallpaper(false);
                            showWizardStep2Rom();
                        } else {
                            new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                                .setTitle(tr("Root-доступ не получен", "Root access not granted"))
                                .setMessage(tr(
                                    "Не удалось получить права суперпользователя (su). Проверьте Magisk / KernelSU и попробуйте снова или продолжите без Root.",
                                    "Could not obtain superuser (su) access. Check Magisk / KernelSU and retry, or continue without Root."
                                ))
                                .setCancelable(false)
                                .setPositiveButton(tr("Повторить", "Retry"), (d2, w2) -> showWizardStep1Root())
                                .setNegativeButton(tr("Продолжить без Root", "Continue without Root"), (d2, w2) -> {
                                    prefs.edit().putBoolean(TouchDetectorOverlayService.PREF_ROOT_MODE, false).apply();
                                    PrefsHelper.mirrorCriticalToDeviceProtected(this);
                                    syncRootModeUi(null);
                                    showWizardStep2Rom();
                                })
                                .show();
                        }
                    });
                });
            })
            .setNegativeButton(tr("Нет, без Root", "No, without Root"), (d, w) -> {
                prefs.edit().putBoolean(TouchDetectorOverlayService.PREF_ROOT_MODE, false).apply();
                PrefsHelper.mirrorCriticalToDeviceProtected(this);
                syncRootModeUi(null);
                showWizardStep2Rom();
            })
            .show();
    }

    private void showWizardStep2Rom() {
        DeviceCompatProfile auto = DeviceCompatProfile.detectAuto();
        String detectedLine = auto.displayName(isRussianUi())
            + " • Android " + Build.VERSION.RELEASE + " (API " + auto.sdkInt + ")";
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(tr("Шаг 2 из 3 • Прошивка", "Step 2 of 3 • ROM"))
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
            showWizardStep3Accessibility();
        }
    }

    private void showWizardStep3Accessibility() {
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(tr("Шаг 3 из 3 • Включение службы", "Step 3 of 3 • Enable Service"))
            .setMessage(tr(
                "Если Android блокирует включение службы в Спецвозможностях (кнопка серая):\n\n"
                    + "1. Нажмите «О приложении (⋮)» ниже.\n"
                    + "2. Нажмите три точки (⋮) в правом верхнем углу экрана.\n"
                    + "3. Выберите «Разрешить ограниченные настройки» и подтвердите отпечатком/PIN.\n"
                    + "4. Вернитесь и включите «Fingerprint's» в Спецвозможностях.",
                "If Android blocks enabling the Accessibility service (toggle is greyed out):\n\n"
                    + "1. Tap 'App Info (⋮)' below.\n"
                    + "2. Tap the three dots (⋮) in the top-right corner.\n"
                    + "3. Choose 'Allow restricted settings' and confirm with fingerprint/PIN.\n"
                    + "4. Return and enable 'Fingerprint's' in Accessibility."
            ))
            .setPositiveButton(tr("Спецвозможности", "Accessibility"), (d, w) -> {
                try {
                    startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                } catch (Throwable ignored) {}
            })
            .setNeutralButton(tr("О приложении (⋮)", "App Info (⋮)"), (d, w) -> openAppInfoSettings())
            .setNegativeButton(tr("Готово", "Done"), null)
            .show();
    }

    // ==================== Settings Dialog (⚙) ====================

    private void showSettingsDialog() {
        DeviceCompatProfile active = DeviceCompatProfile.resolve(this);
        boolean rootOn = WallpaperExtractor.rootModeEnabled(this);
        boolean a11yOk = isAccessibilityServiceEnabled();
        boolean batteryOk = isIgnoringBatteryOptimizations();
        boolean filesOk = Environment.isExternalStorageManager();
        boolean overlayOk = Settings.canDrawOverlays(this);

        String modeStr = rootOn ? "Root (Magisk / KernelSU)" : tr("Без Root", "Non-Root");
        String romModeStr = active.isManualOverride ? tr("вручную", "manual") : tr("авто", "auto");
        String statusLine = tr("Режим: ", "Mode: ") + modeStr
            + "\n" + tr("Прошивка: ", "ROM: ") + active.displayName(isRussianUi()) + " (" + romModeStr + ")"
            + "\nAndroid " + Build.VERSION.RELEASE + " (API " + active.sdkInt + ")"
            + "\n\n"
            + (a11yOk ? "✓ " : "✕ ") + tr("Спецвозможности", "Accessibility") + "   "
            + (batteryOk ? "✓ " : "✕ ") + tr("Батарея", "Battery") + "\n"
            + ((rootOn || filesOk) ? "✓ " : "✕ ") + tr("Авто-обои", "Auto-wallpaper") + "   "
            + (overlayOk ? "✓ " : "○ ") + tr("Поверх окон", "Overlay fallback");

        List<String> actions = new ArrayList<>();
        actions.add(rootOn
            ? tr("Переключить на режим «Без Root»", "Switch to Non-Root mode")
            : tr("Включить Root-режим (Magisk / KernelSU)", "Enable Root mode (Magisk / KernelSU)"));
        actions.add(tr("Выбрать прошивку вручную", "Choose ROM manually"));
        actions.add(tr("Определить прошивку автоматически заново", "Re-detect ROM automatically"));
        actions.add(tr("Запустить мастер настройки заново", "Re-run Setup Wizard"));
        actions.add(tr("Проверить разрешения и автозапуск", "Check permissions & autostart"));
        if (!a11yOk) {
            actions.add(tr("О приложении (3 точки ⋮ → ограниченные настройки)", "App Info (3 dots ⋮ → restricted settings)"));
        }
        if (active.rom == DeviceCompatProfile.RomFamily.HYPEROS_MIUI
            || active.rom == DeviceCompatProfile.RomFamily.OXYGEN_COLOR_OS) {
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

        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setCustomTitle(header)
            .setItems(actions.toArray(new String[0]), (d, which) -> {
                if (which == 0) {
                    toggleRootModeFromSettings(!rootOn);
                } else if (which == 1) {
                    showManualRomPicker(false);
                } else if (which == 2) {
                    prefs.edit().putString(DeviceCompatProfile.PREF_ROM_OVERRIDE, DeviceCompatProfile.OVERRIDE_AUTO).apply();
                    DeviceCompatProfile fresh = DeviceCompatProfile.detectAuto();
                    PrefsHelper.mirrorCriticalToDeviceProtected(this);
                    updateProfileBadge();
                    Toast.makeText(this,
                        tr("Определено: ", "Detected: ") + fresh.displayName(isRussianUi()) + " • Android " + Build.VERSION.RELEASE,
                        Toast.LENGTH_LONG).show();
                } else if (which == 3) {
                    showSetupWizard();
                } else if (which == 4) {
                    showPostApplyGuidance(tr("Разрешения и автозапуск", "Permissions & Autostart"), true);
                } else if (which == 5) {
                    if (!a11yOk) {
                        openAppInfoSettings();
                    } else {
                        tryOpenOemAutostart(active.rom);
                    }
                } else if (which == 6) {
                    tryOpenOemAutostart(active.rom);
                }
            })
            .setNegativeButton(tr("Закрыть", "Close"), null)
            .show();
    }

    private void toggleRootModeFromSettings(boolean enable) {
        if (!enable) {
            prefs.edit().putBoolean(TouchDetectorOverlayService.PREF_ROOT_MODE, false).apply();
            PrefsHelper.mirrorCriticalToDeviceProtected(this);
            syncRootModeUi(null);
            Toast.makeText(this, tr("Переключено на режим без Root", "Switched to Non-Root mode"), Toast.LENGTH_SHORT).show();
            return;
        }
        Toast.makeText(this, tr("Проверка Magisk Root...", "Checking Magisk Root..."), Toast.LENGTH_SHORT).show();
        bgExecutor.execute(() -> {
            RootTouchMonitor.RootCheckResult res = RootTouchMonitor.checkRootAndDiscover();
            mainHandler.post(() -> {
                if (res.hasRoot) {
                    prefs.edit().putBoolean(TouchDetectorOverlayService.PREF_ROOT_MODE, true).apply();
                    PrefsHelper.mirrorCriticalToDeviceProtected(this);
                    syncRootModeUi(res.device != null ? res.device.shortLabel() : null);
                    refreshAutoWallpaper(false);
                    Toast.makeText(this,
                        tr("Root-режим включён!", "Root mode enabled!"),
                        Toast.LENGTH_SHORT).show();
                } else {
                    prefs.edit().putBoolean(TouchDetectorOverlayService.PREF_ROOT_MODE, false).apply();
                    PrefsHelper.mirrorCriticalToDeviceProtected(this);
                    syncRootModeUi(null);
                    Toast.makeText(this,
                        tr("Нет Root-доступа. Проверьте Magisk / KernelSU", "No Root access. Check Magisk / KernelSU"),
                        Toast.LENGTH_LONG).show();
                }
            });
        });
    }

    private void tryOpenOemAutostart(DeviceCompatProfile.RomFamily rom) {
        Intent[] candidates;
        if (rom == DeviceCompatProfile.RomFamily.HYPEROS_MIUI) {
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

    private void showEmojiBurstDialog() {
        LinearLayout dialogBox = new LinearLayout(this);
        dialogBox.setOrientation(LinearLayout.VERTICAL);
        dialogBox.setPadding(dp(20), dp(14), dp(20), dp(6));

        TextView trailLabel = new TextView(this);
        trailLabel.setText(tr(tr("Траектория частиц:", "Particle trail:"), "Particle trail:"));
        trailLabel.setTextColor(colOnSurfaceVariant);
        trailLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);

        final int[] tempTrail = new int[] { emojiTrail };
        LinearLayout trailRow = new LinearLayout(this);
        trailRow.setOrientation(LinearLayout.HORIZONTAL);
        trailRow.setPadding(0, dp(6), 0, dp(12));

        String[] trailNames = new String[] { tr("Веер", "Fan"), tr("Вихрь", "Vortex"), tr("Подъём", "Rise") };
        final TextView[] trailBtns = new TextView[3];
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            TextView tb = new TextView(this);
            tb.setText(trailNames[i]);
            tb.setGravity(Gravity.CENTER);
            tb.setPadding(dp(10), dp(8), dp(10), dp(8));
            tb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            tb.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            tb.setOnClickListener(v -> {
                tempTrail[0] = idx;
                for (int j = 0; j < 3; j++) {
                    boolean sel = (j == tempTrail[0]);
                    trailBtns[j].setBackground(createRoundedBg(
                        sel ? colSecondaryContainer : withAlpha(colSurface, 180),
                        dp(16), sel ? 0 : dp(1), withAlpha(colOutline, 50)
                    ));
                    trailBtns[j].setTextColor(sel ? colOnSecondaryContainer : colOnSurfaceVariant);
                }
            });
            trailBtns[i] = tb;
            LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            if (i < 2) tLp.rightMargin = dp(6);
            trailRow.addView(tb, tLp);
        }
        for (int j = 0; j < 3; j++) {
            boolean sel = (j == tempTrail[0]);
            trailBtns[j].setBackground(createRoundedBg(
                sel ? colSecondaryContainer : withAlpha(colSurface, 180),
                dp(16), sel ? 0 : dp(1), withAlpha(colOutline, 50)
            ));
            trailBtns[j].setTextColor(sel ? colOnSecondaryContainer : colOnSurfaceVariant);
        }

        TextView presetLabel = new TextView(this);
        presetLabel.setText(tr(tr("Готовые наборы:", "Presets:"), "Presets:"));
        presetLabel.setTextColor(colOnSurfaceVariant);
        presetLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);

        EditText input = new EditText(this);
        input.setText(emojiBurstSet);
        input.setHint("👻 ✨ ✦ 💫 🫧");
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        input.setGravity(Gravity.CENTER);
        input.setSelection(input.getText().length());

        LinearLayout presetRow = new LinearLayout(this);
        presetRow.setOrientation(LinearLayout.HORIZONTAL);
        presetRow.setPadding(0, dp(6), 0, dp(4));

        String[] presets = new String[] { "👻 ✨ ✦", "🔥 ⚡ 💥", "❄️ 💎 ✧", "🖤 🕷️ 🌙" };
        for (String pr : presets) {
            TextView pb = new TextView(this);
            pb.setText(pr);
            pb.setGravity(Gravity.CENTER);
            pb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            pb.setPadding(dp(6), dp(8), dp(6), dp(8));
            pb.setBackground(createRoundedBg(withAlpha(colSurface, 180), dp(14), dp(1), withAlpha(colOutline, 50)));
            pb.setTextColor(colOnSurface);
            pb.setOnClickListener(v -> {
                input.setText(pr);
                input.setSelection(input.getText().length());
            });
            LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            pLp.rightMargin = dp(4);
            presetRow.addView(pb, pLp);
        }

        dialogBox.addView(trailLabel);
        dialogBox.addView(trailRow);
        dialogBox.addView(presetLabel);
        dialogBox.addView(presetRow);
        dialogBox.addView(input);

        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Настройка режима «Эмодзи»")
            .setView(dialogBox)
            .setPositiveButton(tr("Применить", "Apply"), (d, w) -> {
                String val = input.getText().toString().trim();
                if (val.isEmpty()) val = LiquidDropView.DEFAULT_EMOJI_SET;
                emojiBurstSet = val;
                emojiTrail = tempTrail[0];
                animMode = LiquidDropView.MODE_EMOJI;
                updateChipStyles();
                previewDropView.setAnimMode(animMode);
                previewDropView.setEmojiTrail(emojiTrail);
                previewDropView.setEmojiBurstSet(emojiBurstSet);
                previewDropView.triggerDrop(null);
                savePrefs();
            })
            .setNeutralButton(tr("Сток (👻 ✨)", "Default (👻 ✨)"), (d, w) -> {
                emojiBurstSet = LiquidDropView.DEFAULT_EMOJI_SET;
                emojiTrail = LiquidDropView.EMOJI_TRAIL_FAN;
                animMode = LiquidDropView.MODE_EMOJI;
                updateChipStyles();
                previewDropView.setAnimMode(animMode);
                previewDropView.setEmojiTrail(emojiTrail);
                previewDropView.setEmojiBurstSet(emojiBurstSet);
                previewDropView.triggerDrop(null);
                savePrefs();
            })
            .setNegativeButton(tr("Отмена", "Cancel"), null)
            .show();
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
            {"1. Включить спец. возможности", "Нажмите «Включить службу» и активируйте сервис Fingerprint's. Это необходимо для мгновенного отклика при касании сканера."},
            {"2. Выбрать обои", "Нажмите «Обои» и выберите картинку вашего экрана блокировки — это создаст реалистичный эффект преломления стеклянной капли."},
            {"3. Откалибровать по скриншоту", "Сделайте скриншот экрана блокировки со значком сканера и нажмите «Автопозиция». Алгоритм автоматически найдёт центр и точный размер сканера."},
            {"4. Настроить стиль и скорость", "Выберите тип сканера (Ультразвук / Оптика), стиль анимации, размер эффекта и желаемую скорость срабатывания."},
            {"5. Пользоваться!", "Заблокируйте экран и коснитесь сканера отпечатка пальца — анимация начнётся прямо в момент прикосновения!"}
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

        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("📖 Инструкция по настройке")
            .setView(content)
            .setPositiveButton(tr("Всё понятно", "Got it"), null)
            .show();
    }

    private void showWelcomeTelegramDialog() {
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Спасибо за установку!")
            .setMessage("Заглядывай в мой Telegram-канал @petrovskiytechh — там можно оставить отзыв, предложить новые анимации или просто поблагодарить.")
            .setPositiveButton("Открыть @petrovskiytechh", (d, w) -> openTelegramChannel())
            .setNegativeButton(tr("Позже", "Later"), null)
            .show();
    }

    private void openTelegramChannel() {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(TG_URL)));
        } catch (Exception e) {
            Toast.makeText(this, "Telegram: @petrovskiytechh", Toast.LENGTH_LONG).show();
        }
    }

    private void showIconPickerDialog() {
        File existingIcon = new File(getFilesDir(), "custom_fp_icon.gif");
        boolean hasSavedImg = existingIcon.exists() && existingIcon.length() > 0L;
        List<String> optList = new ArrayList<>();
        optList.add(tr("Стоковый отпечаток (чистый экран)", "Stock fingerprint (clean screen)"));
        optList.add(tr("Свой символ / Эмодзи", "Custom symbol / Emoji"));
        optList.add(tr("Своя GIF / Картинка из галереи", "Custom GIF / Image from gallery"));
        if (hasSavedImg) {
            optList.add(tr("Обрезать / масштабировать текущую картинку", "Crop / zoom current image"));
        }
        String[] options = optList.toArray(new String[0]);
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(tr("Значок сканера в оверлее", "Scanner icon in overlay"))
            .setItems(options, (dialog, which) -> {
                if (which == 0) {
                    iconType = LiquidDropView.ICON_NONE;
                    previewDropView.setCustomIcon(iconType, customSymbol, null);
                    savePrefs();
                    Toast.makeText(this, tr("Установлен стоковый режим", "Stock mode enabled"), Toast.LENGTH_SHORT).show();
                } else if (which == 1) {
                    showSymbolInputDialog();
                } else if (which == 2) {
                    Intent pick = new Intent(Intent.ACTION_GET_CONTENT);
                    pick.addCategory(Intent.CATEGORY_OPENABLE);
                    pick.setType("image/*");
                    pick.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivityForResult(
                        Intent.createChooser(pick, tr("Выбери GIF или картинку", "Pick a GIF or image")),
                        REQ_PICK_GIF
                    );
                } else if (which == 3 && hasSavedImg) {
                    openIconCropper(existingIcon);
                }
            })
            .show();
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
                "Чтобы приложение могло само брать обои экрана блокировки без рута, Android требует разрешение «Доступ ко всем файлам».\n\nНажмите «Открыть настройки», включите переключатель и вернитесь назад — обои подтянутся автоматически.",
                "To read your lockscreen wallpaper automatically without root, Android requires 'All files access'.\n\nTap 'Open settings', enable the toggle, and return — the wallpaper will load automatically."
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
        boolean rootOn = WallpaperExtractor.rootModeEnabled(this);

        if (!a11yOk) {
            new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(title)
                .setMessage(tr(
                    "Шаг 1: Включите службу «Fingerprint's» в Спецвозможностях.\n\nЕсли переключатель серый (Android 13–16): откройте Настройки → Приложения → Fingerprint's → меню (⋮) в правом верхнем углу → «Разрешить ограниченные настройки», затем вернитесь в Спецвозможности.",
                    "Step 1: Enable 'Fingerprint's' in Accessibility settings.\n\nIf greyed out on Android 13–16: open Settings → Apps → Fingerprint's → top-right menu (⋮) → 'Allow restricted settings', then return to Accessibility."
                ))
                .setPositiveButton(tr("Открыть Спецвозможности", "Open Accessibility"), (d, w) -> {
                    try {
                        startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                    } catch (Throwable ignored) {
                        try { startActivity(new Intent(Settings.ACTION_SETTINGS)); } catch (Throwable ignored2) {}
                    }
                })
                .setNeutralButton(tr("О приложении (3 точки ⋮)", "App Info (3 dots ⋮)"), (d, w) -> openAppInfoSettings())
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
        if (!rootOn && (rf == DeviceCompatProfile.RomFamily.ONE_UI || rf == DeviceCompatProfile.RomFamily.HYPEROS_MIUI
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
        final boolean allowRoot = WallpaperExtractor.rootModeEnabled(this);
        bgExecutor.execute(() -> {
            try {
                Bitmap bmp = WallpaperExtractor.extractAndSave(this, allowRoot);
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
                            if (!allowRoot && !Environment.isExternalStorageManager()) {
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

    private void updateChipStyles() {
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
                    statusBadge.setText(tr(tr("Служба активна", "Service active"), "Service active"));
                    statusBadge.setTextColor(Color.parseColor("#A6F7BD"));
                    statusBadge.setBackground(createRoundedBg(Color.parseColor("#1B3B28"), dp(12), 0, 0));
                } else {
                    statusBadge.setText(tr(tr("Служба отключена", "Service off"), "Service off"));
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
                        iconSize = calibrated;
                        effectSize = calibrated;

                        iconSizeSlider.setProgress(Math.max(0, iconSize - 150));
                        effectSizeSlider.setProgress(Math.max(0, effectSize - 150));
                        iconSizeValueText.setText(iconSize + " px");
                        effectSizeValueText.setText(effectSize + " px");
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
        try { bgExecutor.shutdownNow(); } catch (Exception ignored) {}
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