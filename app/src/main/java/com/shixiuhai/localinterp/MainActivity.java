package com.shixiuhai.localinterp;

import android.Manifest;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import com.shixiuhai.localinterp.core.Langs;
import com.shixiuhai.localinterp.core.Segment;
import com.shixiuhai.localinterp.ui.Ui;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Single-screen console for the offline interpreter.
 *
 * Layout: per-tab title + settings icon, a global language-pair capsule, the active tab panel
 * (listen / face-to-face talk / text) and a three-item bottom navigation bar. Light and dark
 * palettes follow the system setting via {@link Ui#init(android.content.Context)}. Dialogs that
 * choose languages or change settings are implemented as bottom sheets; the debug WAV runner is
 * tucked into the settings sheet instead of cluttering the main text tab.
 */
public final class MainActivity extends Activity implements Pipeline.Listener {

    private static final String TAG = "LocalInterp";
    private static final int REQ_PERMS = 1001;
    private static final int TAB_LISTEN = 0;
    private static final int TAB_TALK = 1;
    private static final int TAB_READ = 2;

    private SharedPreferences prefs;
    private Pipeline pipeline;
    private ModelStore store;

    private int tab = TAB_LISTEN;
    private String pairA = Langs.ZH;
    private String pairB = Langs.EN;
    private String lockedLang = Pipeline.LOCK_AUTO;
    private boolean ttsEnabled = true;
    private boolean bargeInEnabled = true;
    private boolean talkFlip = false;
    private boolean readToB = true;
    private int pendingMode = -1;
    private boolean autoTestConsumed = false;
    private boolean readMode = false;
    private final List<Switch> ttsSwitches = new ArrayList<>();

    private FrameLayout rootFrame;
    private TextView headerTitle;
    private TextView headerSub;
    private FrameLayout settingsBtn;

    // extraction views
    private ProgressBar progressBar;
    private TextView progressPercent;
    private TextView progressDetail;

    // navigation / pair bar
    private final View[] panels = new View[3];
    private final FrameLayout[] navIconWraps = new FrameLayout[3];
    private final ImageView[] navIcons = new ImageView[3];
    private final TextView[] navLabels = new TextView[3];
    private TextView pairNameA;
    private TextView pairNameB;

    // listen panel
    private ScrollView listenScroll;
    private LinearLayout listenContent;
    private LinearLayout emptyState;
    private TextView emptySub;
    private TextView emptyPair;
    private LinearLayout liveCard;
    private TextView liveDir;
    private TextView liveSource;
    private TextView liveTrans;
    private LinearLayout transcriptBox;
    private TextView bottomStatus;
    private TextView listenCancel;
    private FrameLayout startBtn;
    private ImageView startIcon;
    private View listenPulse;
    private ValueAnimator pulseAnim;
    private ImageView ttsIcon;

    // conversation panel (face-to-face push-to-talk)
    private LinearLayout talkUpper;
    private LinearLayout talkLower;
    private TextView talkUpperLabel;
    private TextView talkLowerLabel;
    private TextView talkUpperMain;
    private TextView talkLowerMain;
    private TextView talkUpperCaption;
    private TextView talkLowerCaption;
    private TextView talkUpperTag;
    private TextView talkLowerTag;
    private TextView talkUpperMic;
    private TextView talkLowerMic;
    private View talkUpperDot;
    private View talkLowerDot;
    private TextView talkDividerHint;
    private FrameLayout talkFlipBtn;
    private int talkHoldingSide = -1;  // 0 = upper (对方), 1 = lower (我)
    private int talkBusySide = -1;
    private boolean talkCancelArmed = false;  // finger dragged off the hold button -> release cancels
    private static final int PENDING_TALK = -2;
    private static final int REQ_PICK_WAV = 2002;

    // read / text panel
    private EditText readInput;
    private TextView readOutput;
    private TextView readStatus;
    private final TextView[] readDirChips = new TextView[2];

    // debug dialog views (created on demand)
    private EditText filePathEdit;
    private TextView fileResult;

    private static final class Sheet {
        Dialog dialog;
        LinearLayout root;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Ui.init(this);
        prefs = getSharedPreferences("localinterp", MODE_PRIVATE);
        pairA = prefs.getString("pairA", Langs.ZH);
        pairB = prefs.getString("pairB", Langs.EN);
        if (!Langs.has(pairA)) pairA = Langs.ZH;
        if (!Langs.has(pairB)) pairB = Langs.EN;
        if (pairA.equals(pairB)) pairB = Langs.other(pairA, Langs.EN, pairA);
        Intent launch = getIntent();
        if (launch != null) {
            String pa = launch.getStringExtra("pairA");
            String pb = launch.getStringExtra("pairB");
            if (Langs.has(pa) && Langs.has(pb) && !pa.equals(pb)) {
                pairA = pa;
                pairB = pb;
            }
        }
        ttsEnabled = prefs.getBoolean("tts", true);
        bargeInEnabled = prefs.getBoolean("bargeIn", true);
        pipeline = Pipeline.get(this);
        store = pipeline.getStore();
        pipeline.setPair(pairA, pairB);
        pipeline.setTtsEnabled(ttsEnabled);
        pipeline.setBargeInEnabled(bargeInEnabled);
        pipeline.setListener(this);

        rootFrame = new FrameLayout(this);
        rootFrame.setBackgroundColor(Ui.BG);
        setContentView(rootFrame);
        applySystemBars();

        if (store.isReadyForPair(pairA, pairB)) {
            showMain();
            maybeRunAutoTest();
        } else {
            showExtraction();
        }
    }

    private void applySystemBars() {
        Window w = getWindow();
        w.setStatusBarColor(Ui.BG);
        w.setNavigationBarColor(Ui.BG);
        View decor = w.getDecorView();
        int flags = decor.getSystemUiVisibility();
        if (Ui.DARK) {
            flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (Build.VERSION.SDK_INT >= 26) flags &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        } else {
            flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (Build.VERSION.SDK_INT >= 26) flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        decor.setSystemUiVisibility(flags);
    }

    @Override
    protected void onResume() {
        super.onResume();
        pipeline.setListener(this);
        if (pipeline != null && panels[0] != null) {
            updateRunningUi(pipeline.isRunning());
            refreshTalkUi();
        }
    }

    @Override
    protected void onDestroy() {
        if (pipeline != null && talkHoldingSide >= 0) pipeline.stopPtt();
        pipeline.setListener(null);
        super.onDestroy();
    }

    private int dp(float v) {
        return Ui.dp(this, v);
    }

    // ------------------------------------------------------------------ model extraction

    private void showExtraction() {
        final String pa = pairA;
        final String pb = pairB;
        rootFrame.removeAllViews();
        LinearLayout box = Ui.col(this);
        box.setBackgroundColor(Ui.BG);
        box.setGravity(Gravity.CENTER);
        box.setPadding(dp(28), dp(40), dp(28), dp(40));

        TextView title = Ui.text(this, "正在准备离线模型", 24, Ui.TEXT, true);
        title.setGravity(Gravity.CENTER);
        box.addView(title);

        long missing = store.missingBytesForPair(pa, pb);
        if (missing == 0) {
            readyMain();
            return;
        }
        if (missing < 0) missing = 0;
        String pairName = Langs.name(pa) + " ⇄ " + Langs.name(pb);
        TextView sub = Ui.text(this, "当前语言对：" + pairName + "\n首次使用该语言对：从 APK 解压约 "
                + mb(missing) + " MB 到本机\n之后全程离线，不再联网", 14, Ui.MUTED, false);
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, dp(10), 0, dp(26));
        box.addView(sub);

        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(1000);
        progressBar.setProgress(0);
        progressBar.setProgressTintList(ColorStateList.valueOf(Ui.ACCENT));
        box.addView(progressBar, Ui.lp(LinearLayout.LayoutParams.MATCH_PARENT, dp(8)));

        progressPercent = Ui.text(this, "0%", 28, Ui.ACCENT, true);
        progressPercent.setGravity(Gravity.CENTER);
        progressPercent.setPadding(0, dp(16), 0, dp(6));
        box.addView(progressPercent);

        progressDetail = Ui.text(this, "读取清单…", 12, Ui.MUTED, false);
        progressDetail.setGravity(Gravity.CENTER);
        box.addView(progressDetail);

        rootFrame.addView(box, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        new Thread(() -> {
            try {
                store.ensureForPair(pa, pb, (done, total, name) -> runOnUiThread(() -> {
                    int permille = total > 0 ? (int) Math.min(1000, done * 1000 / total) : 0;
                    progressBar.setProgress(permille);
                    progressPercent.setText((permille / 10) + "%");
                    progressDetail.setText(name + " · " + mb(done) + " / " + mb(total) + " MB");
                }));
                runOnUiThread(this::readyMain);
            } catch (Exception e) {
                runOnUiThread(() -> showExtractionError(e.getMessage()));
            }
        }, "model-extract").start();
    }

    private void showExtractionError(String message) {
        rootFrame.removeAllViews();
        LinearLayout box = Ui.col(this);
        box.setBackgroundColor(Ui.BG);
        box.setGravity(Gravity.CENTER);
        box.setPadding(dp(28), dp(40), dp(28), dp(40));
        box.addView(Ui.text(this, "模型准备失败", 22, Ui.DANGER, true));
        TextView m = Ui.text(this, String.valueOf(message), 13, Ui.MUTED, false);
        m.setPadding(0, dp(12), 0, dp(20));
        box.addView(m);
        TextView retry = Ui.button(this, "重试", true);
        retry.setOnClickListener(v -> showExtraction());
        box.addView(retry);
        rootFrame.addView(box, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
    }

    private void readyMain() {
        showMain();
        maybeRunAutoTest();
    }

    private static String mb(long bytes) {
        return String.format(Locale.US, "%.1f", bytes / (1024.0 * 1024.0));
    }

    // ------------------------------------------------------------------ main UI

    private void showMain() {
        Ui.init(this);
        applySystemBars();
        rootFrame.removeAllViews();
        LinearLayout root = Ui.col(this);
        root.setBackgroundColor(Ui.BG);
        rootFrame.addView(root, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // top app bar
        LinearLayout top = Ui.row(this);
        top.setPadding(dp(20), dp(12), dp(12), dp(4));
        LinearLayout titleBox = Ui.col(this);
        headerTitle = Ui.text(this, "", 26, Ui.TEXT, true);
        headerSub = Ui.text(this, "", 12, Ui.MUTED, false);
        titleBox.addView(headerTitle);
        titleBox.addView(headerSub);
        top.addView(titleBox, Ui.lp(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        settingsBtn = Ui.iconButton(this, R.drawable.ic_settings, Ui.TEXT, Ui.SURFACE, 42, 21, true);
        settingsBtn.setContentDescription("设置");
        settingsBtn.setOnClickListener(v -> showSettingsSheet());
        top.addView(settingsBtn);
        root.addView(top);

        // global language pair pill
        LinearLayout pairBar = Ui.row(this);
        pairBar.setBackground(Ui.roundStroke(this, Ui.SURFACE, Ui.BORDER, 20));
        pairBar.setPadding(dp(6), dp(5), dp(6), dp(5));
        LinearLayout pillA = languagePill(true);
        FrameLayout swap = Ui.iconButton(this, R.drawable.ic_swap, Ui.MUTED, Ui.SURFACE_2, 38, 19, false);
        swap.setContentDescription("交换语言");
        swap.setOnClickListener(v -> {
            v.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP);
            changePair(pairB, pairA);
        });
        LinearLayout pillB = languagePill(false);
        pairBar.addView(pillA, Ui.lp(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        pairBar.addView(swap, Ui.margins(Ui.lp(dp(38), dp(38)), dp(6), 0, dp(6), 0));
        pairBar.addView(pillB, Ui.lp(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(pairBar, Ui.margins(Ui.lp(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT), dp(16), dp(6), dp(16), dp(6)));

        // content
        FrameLayout content = new FrameLayout(this);
        panels[0] = buildListenPanel();
        panels[1] = buildTalkPanel();
        panels[2] = buildReadPanel();
        for (int i = 0; i < 3; i++) {
            content.addView(panels[i], new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
            panels[i].setVisibility(i == tab ? View.VISIBLE : View.GONE);
        }
        root.addView(content, Ui.lp(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        // bottom navigation
        View divider = new View(this);
        divider.setBackgroundColor(Ui.BORDER);
        root.addView(divider, Ui.lp(LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, dp(0.6f))));
        LinearLayout nav = Ui.row(this);
        nav.setBackgroundColor(Ui.SURFACE);
        nav.setPadding(dp(10), dp(6), dp(10), dp(6));
        String[] labels = {"同传", "对话", "文本"};
        int[] icons = {R.drawable.ic_wave, R.drawable.ic_chat, R.drawable.ic_text};
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            LinearLayout item = Ui.col(this);
            item.setGravity(Gravity.CENTER);
            item.setPadding(0, dp(5), 0, dp(5));
            item.setBackground(Ui.ripple(this, Ui.round(this, Color.TRANSPARENT, 18), Ui.rippleColor()));
            item.setClickable(true);
            item.setFocusable(true);
            item.setContentDescription(labels[i]);
            FrameLayout wrap = new FrameLayout(this);
            ImageView icon = Ui.iconView(this, icons[i], Ui.MUTED, 21);
            wrap.addView(icon);
            TextView label = Ui.text(this, labels[i], 11, Ui.MUTED, true);
            label.setGravity(Gravity.CENTER);
            label.setPadding(0, dp(2), 0, 0);
            item.addView(wrap, Ui.lp(dp(54), dp(28)));
            item.addView(label, Ui.lp(LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT));
            item.setOnClickListener(v -> selectTab(idx));
            navIconWraps[i] = wrap;
            navIcons[i] = icon;
            navLabels[i] = label;
            nav.addView(item, Ui.lp(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        }
        root.addView(nav);

        int initialTab = tab;
        tab = -1;
        refreshPairUi();
        selectTab(initialTab);
        updateRunningUi(pipeline.isRunning());
    }

    private LinearLayout languagePill(boolean forA) {
        LinearLayout pill = Ui.row(this);
        pill.setGravity(Gravity.CENTER);
        pill.setPadding(dp(8), dp(4), dp(8), dp(4));
        pill.setBackground(Ui.ripple(this, Ui.round(this, Color.TRANSPARENT, 16), Ui.rippleColor()));
        pill.setMinimumHeight(dp(40));
        pill.setClickable(true);
        pill.setFocusable(true);
        TextView name = Ui.text(this, "", 17, Ui.TEXT, true);
        ImageView chevron = Ui.iconView(this, R.drawable.ic_chevron, Ui.MUTED, 18);
        pill.addView(name);
        pill.addView(chevron, Ui.margins(Ui.lp(dp(18), dp(18)), dp(2), 0, 0, 0));
        if (forA) pairNameA = name;
        else pairNameB = name;
        pill.setOnClickListener(v -> showLanguagePicker(forA));
        return pill;
    }

    private void refreshPairUi() {
        if (pairNameA != null) {
            pairNameA.setText(Langs.name(pairA));
            if (pairNameA.getParent() instanceof View) {
                ((View) pairNameA.getParent()).setContentDescription("语言 A：" + Langs.name(pairA));
            }
        }
        if (pairNameB != null) {
            pairNameB.setText(Langs.name(pairB));
            if (pairNameB.getParent() instanceof View) {
                ((View) pairNameB.getParent()).setContentDescription("语言 B：" + Langs.name(pairB));
            }
        }
        if (emptySub != null) {
            emptySub.setText("说 " + Langs.name(pairA) + " 或 " + Langs.name(pairB) + "，自动识别并翻成另一种语言");
        }
        if (emptyPair != null) {
            emptyPair.setText(Langs.name(pairA) + "  ⇄  " + Langs.name(pairB));
        }
        if (talkUpperLabel != null) {
            refreshTalkPlaceholders();
        }
        if (readDirChips[0] != null) {
            readDirChips[0].setText(Langs.name(pairA) + " → " + Langs.name(pairB));
            readDirChips[1].setText(Langs.name(pairB) + " → " + Langs.name(pairA));
            refreshReadDir();
        }
        if (headerTitle != null && tab == TAB_LISTEN) {
            headerTitle.setText("本地同传");
            headerSub.setText("说 " + Langs.name(pairA) + " 或 " + Langs.name(pairB) + " 自动互译");
        } else if (headerTitle != null && tab == TAB_TALK) {
            headerTitle.setText("面对面对话");
            headerSub.setText("按住说，松开翻译 · 上半屏可倒置");
        }
        updateTtsUi();
        updateRunningUi(pipeline.isRunning());
    }

    /**
     * 同传收听：空状态提示 → 说话中实时卡 → 结束后收入聊天气泡。底部居中的大圆形麦克风是唯一
     * 主操作（运行时显示脉冲环并变为停止图标），播报图标按钮在左侧。
     */
    private FrameLayout buildListenPanel() {
        FrameLayout panel = new FrameLayout(this);

        listenScroll = new ScrollView(this);
        listenScroll.setFillViewport(true);
        listenScroll.setClipToPadding(false);
        listenContent = Ui.col(this);
        listenContent.setPadding(dp(16), dp(8), dp(16), dp(186));
        listenScroll.addView(listenContent);
        panel.addView(listenScroll, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        emptyState = Ui.col(this);
        emptyState.setGravity(Gravity.CENTER_HORIZONTAL);
        emptyState.setPadding(0, dp(96), 0, dp(24));
        FrameLayout ring = new FrameLayout(this);
        ring.setBackground(Ui.round(this, Ui.ACCENT_SOFT, 999));
        ring.addView(Ui.iconView(this, R.drawable.ic_wave, Ui.ACCENT, 34));
        emptyState.addView(ring, Ui.lp(dp(82), dp(82)));
        TextView title = Ui.text(this, "准备好开始同传", 21, Ui.TEXT, true);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, dp(18), 0, 0);
        emptyState.addView(title);
        emptySub = Ui.text(this, "", 13, Ui.MUTED, false);
        emptySub.setGravity(Gravity.CENTER);
        emptySub.setPadding(dp(12), dp(8), dp(12), 0);
        emptyState.addView(emptySub);
        emptyPair = Ui.text(this, "", 13, Ui.ACCENT, true);
        emptyPair.setGravity(Gravity.CENTER);
        emptyPair.setPadding(0, dp(12), 0, 0);
        emptyState.addView(emptyPair);
        listenContent.addView(emptyState, Ui.lp(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        liveCard = Ui.card(this);
        liveCard.setVisibility(View.GONE);
        liveDir = Ui.text(this, "等待说话…", 12, Ui.ACCENT, true);
        liveCard.addView(liveDir);
        liveSource = Ui.text(this, "", 22, Ui.TEXT, false);
        liveSource.setPadding(0, dp(6), 0, dp(10));
        liveSource.setMinHeight(dp(40));
        liveCard.addView(liveSource);
        liveCard.addView(Ui.text(this, "译文", 11, Ui.MUTED, true));
        liveTrans = Ui.text(this, "", 24, Ui.TEXT, true);
        liveTrans.setPadding(0, dp(4), 0, 0);
        liveTrans.setMinHeight(dp(40));
        liveCard.addView(liveTrans);
        listenContent.addView(liveCard, Ui.margins(Ui.lp(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT), 0, 0, 0, dp(12)));

        transcriptBox = Ui.col(this);
        listenContent.addView(transcriptBox, Ui.lp(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        LinearLayout ctl = Ui.col(this);
        ctl.setGravity(Gravity.CENTER_HORIZONTAL);
        ctl.setPadding(dp(16), dp(2), dp(16), dp(10));
        bottomStatus = Ui.text(this, "轻点麦克风开始同传", 12, Ui.MUTED, false);
        bottomStatus.setGravity(Gravity.CENTER);
        bottomStatus.setSingleLine(true);
        bottomStatus.setEllipsize(TextUtils.TruncateAt.END);
        ctl.addView(bottomStatus, Ui.margins(Ui.lp(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT), 0, 0, 0, dp(4)));
        listenCancel = Ui.text(this, "取消本轮", 12, Ui.DANGER, true);
        listenCancel.setGravity(Gravity.CENTER);
        listenCancel.setPadding(dp(16), dp(6), dp(16), dp(6));
        listenCancel.setBackground(Ui.ripple(this, Ui.round(this, Ui.DANGER_SOFT, 999), Ui.rippleColor()));
        listenCancel.setContentDescription("取消本轮");
        listenCancel.setVisibility(View.GONE);
        listenCancel.setOnClickListener(v -> {
            v.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP);
            pipeline.cancelCurrentTurn();
            updateListenCancelUi();
        });
        ctl.addView(listenCancel, Ui.margins(Ui.lp(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT), 0, 0, 0, dp(4)));
        FrameLayout row = new FrameLayout(this);
        FrameLayout ttsBtn = Ui.iconButton(this, R.drawable.ic_volume, Ui.ACCENT, Ui.SURFACE, 48, 22, true);
        ttsIcon = (ImageView) ttsBtn.getChildAt(0);
        ttsBtn.setContentDescription("语音播报");
        ttsBtn.setOnClickListener(v -> setTtsEnabled(!ttsEnabled));
        row.addView(ttsBtn, new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.START | Gravity.CENTER_VERTICAL));
        FrameLayout micBox = new FrameLayout(this);
        listenPulse = new View(this);
        listenPulse.setBackground(Ui.ringStroke(this, 0x00000000, Ui.ACCENT, 2f));
        listenPulse.setVisibility(View.INVISIBLE);
        micBox.addView(listenPulse, new FrameLayout.LayoutParams(dp(72), dp(72), Gravity.CENTER));
        startBtn = new FrameLayout(this);
        startBtn.setContentDescription("开始同传");
        startBtn.setBackground(Ui.ripple(this, Ui.round(this, Ui.ACCENT, 999), Ui.rippleColor()));
        startBtn.setClickable(true);
        startBtn.setFocusable(true);
        startIcon = Ui.iconView(this, R.drawable.ic_mic, Ui.ON_ACCENT, 30);
        startBtn.addView(startIcon);
        startBtn.setOnClickListener(v -> {
            v.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP);
            toggleSession(Pipeline.MODE_LISTEN);
        });
        micBox.addView(startBtn, new FrameLayout.LayoutParams(dp(72), dp(72), Gravity.CENTER));
        row.addView(micBox, new FrameLayout.LayoutParams(dp(128), dp(98), Gravity.CENTER));
        row.addView(new View(this), new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.END | Gravity.CENTER_VERTICAL));
        ctl.addView(row, Ui.lp(LinearLayout.LayoutParams.MATCH_PARENT, dp(98)));
        panel.addView(ctl, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
        return panel;
    }

    /**
     * 面对面对话（按一下说、松开翻译）：上下两块等高的屏，上半屏给对面（可 180° 倒置），
     * 下半屏给自己。每侧一个「按住说 X」按钮——按下的瞬间只启动这一侧的固定语言，
     * 松开后识别→翻译→在另一侧显示并朗读；另一侧按钮不会跟着亮起。
     */
    private LinearLayout buildTalkPanel() {
        LinearLayout panel = Ui.col(this);
        panel.setBackgroundColor(Ui.BG);
        panel.setPadding(dp(12), dp(8), dp(12), dp(10));

        talkUpper = buildTalkHalf(true);
        panel.addView(talkUpper, Ui.lp(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout middle = Ui.row(this);
        middle.setBackgroundColor(Ui.BG);
        middle.setPadding(dp(18), dp(6), dp(14), dp(6));
        talkDividerHint = Ui.text(this, "按住说话 · 松开翻译", 12, Ui.MUTED, false);
        talkDividerHint.setSingleLine(true);
        talkDividerHint.setEllipsize(TextUtils.TruncateAt.END);
        middle.addView(talkDividerHint, Ui.lp(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        talkFlipBtn = Ui.iconButton(this, R.drawable.ic_flip, Ui.MUTED, Ui.SURFACE, 38, 19, true);
        talkFlipBtn.setContentDescription("翻转上半屏");
        talkFlipBtn.setAlpha(0.55f);
        talkFlipBtn.setOnClickListener(v -> {
            v.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP);
            talkFlip = !talkFlip;
            if (talkUpper != null) talkUpper.setRotation(talkFlip ? 180f : 0f);
            talkFlipBtn.setAlpha(talkFlip ? 1f : 0.55f);
        });
        middle.addView(talkFlipBtn, Ui.margins(Ui.lp(dp(38), dp(38)), dp(8), 0, 0, 0));
        panel.addView(middle, Ui.lp(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        talkLower = buildTalkHalf(false);
        panel.addView(talkLower, Ui.lp(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        refreshTalkUi();
        return panel;
    }

    private LinearLayout buildTalkHalf(boolean upper) {
        LinearLayout half = Ui.col(this);
        half.setGravity(Gravity.CENTER_HORIZONTAL);
        half.setBackground(Ui.roundStroke(this, Ui.SURFACE, Ui.BORDER, 26));
        half.setPadding(dp(18), dp(14), dp(18), dp(14));

        LinearLayout head = Ui.row(this);
        View dot = new View(this);
        dot.setBackground(Ui.round(this, Ui.MUTED, 999));
        head.addView(dot, Ui.lp(dp(8), dp(8)));
        TextView label = Ui.text(this, "", 13, Ui.MUTED, true);
        label.setPadding(dp(7), 0, 0, 0);
        head.addView(label, Ui.lp(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView sideTag = Ui.text(this, upper ? "对方" : "我", 11, Ui.MUTED, true);
        sideTag.setPadding(dp(9), dp(3), dp(9), dp(3));
        sideTag.setBackground(Ui.round(this, Ui.SURFACE_2, 999));
        head.addView(sideTag);
        half.addView(head, Ui.lp(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        TextView main = Ui.text(this, "", 25, Ui.TEXT, false);
        main.setGravity(Gravity.CENTER);
        main.setPadding(dp(2), dp(8), dp(2), dp(4));
        main.setMaxLines(6);
        main.setEllipsize(TextUtils.TruncateAt.END);
        half.addView(main, Ui.lp(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        TextView caption = Ui.text(this, "", 12, Ui.MUTED, false);
        caption.setGravity(Gravity.CENTER);
        caption.setSingleLine(true);
        caption.setEllipsize(TextUtils.TruncateAt.END);
        half.addView(caption, Ui.margins(Ui.lp(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT), 0, 0, 0, dp(8)));

        TextView hold = talkHoldButton(upper);
        half.addView(hold, Ui.lp(LinearLayout.LayoutParams.MATCH_PARENT, dp(54)));

        if (upper) {
            talkUpperLabel = label;
            talkUpperDot = dot;
            talkUpperMain = main;
            talkUpperCaption = caption;
            talkUpperMic = hold;
            talkUpperTag = sideTag;
        } else {
            talkLowerLabel = label;
            talkLowerDot = dot;
            talkLowerMain = main;
            talkLowerCaption = caption;
            talkLowerMic = hold;
            talkLowerTag = sideTag;
        }
        return half;
    }

    private TextView talkHoldButton(boolean upper) {
        TextView v = Ui.text(this, "", 16, Ui.ACCENT, true);
        v.setGravity(Gravity.CENTER);
        v.setCompoundDrawablePadding(dp(8));
        v.setPadding(dp(18), 0, dp(18), 0);
        v.setBackground(Ui.ripple(this, Ui.round(this, Ui.ACCENT_SOFT, 999), Ui.rippleColor()));
        v.setClickable(true);
        v.setFocusable(true);
        final int side = upper ? 0 : 1;
        v.setOnTouchListener((view, ev) -> {
            int action = ev.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                if (talkHoldingSide < 0 && talkBusySide == side) {
                    // The active side's button is "取消本轮" while recognizing/translating/speaking.
                    view.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP);
                    pipeline.cancelCurrentPtt();
                    talkBusySide = -1;
                    talkCancelArmed = false;
                    if (talkDividerHint != null) talkDividerHint.setText("已取消本轮");
                    refreshTalkUi();
                    return true;
                }
                if (!hasRecordPermission()) {
                    pendingMode = PENDING_TALK;
                    requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_PERMS);
                    return true;
                }
                if (pipeline.isPttHolding()) return true;
                String lang = upper ? pairB : pairA;
                boolean ok = pipeline.startPushToTalk(lang);
                if (ok) {
                    view.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP);
                    talkHoldingSide = side;
                    talkBusySide = -1;
                    talkCancelArmed = false;
                    if (talkDividerHint != null) talkDividerHint.setText("正在听… 松开结束 · 移出按钮取消");
                    refreshTalkUi();
                }
                return true;
            }
            if (action == MotionEvent.ACTION_MOVE) {
                if (talkHoldingSide == side) {
                    // Slide the finger off the button to cancel this utterance (WeChat/Parley style).
                    int margin = dp(18);
                    boolean outside = ev.getX() < -margin || ev.getY() < -margin
                            || ev.getX() > view.getWidth() + margin || ev.getY() > view.getHeight() + margin;
                    if (outside != talkCancelArmed) {
                        talkCancelArmed = outside;
                        view.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP);
                        if (talkDividerHint != null) {
                            talkDividerHint.setText(outside ? "松开取消" : "正在听… 松开结束 · 移出按钮取消");
                        }
                        refreshTalkUi();
                    }
                }
                return true;
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                if (talkHoldingSide == side) {
                    if (talkCancelArmed) {
                        pipeline.cancelPushToTalk();
                        talkHoldingSide = -1;
                        talkBusySide = -1;
                        if (talkDividerHint != null) talkDividerHint.setText("已取消");
                    } else {
                        pipeline.finishPushToTalk();
                        talkHoldingSide = -1;
                        talkBusySide = side;
                        if (talkDividerHint != null) talkDividerHint.setText("正在识别…");
                    }
                    talkCancelArmed = false;
                    refreshTalkUi();
                }
                return true;
            }
            return true;
        });
        return v;
    }

    private void refreshTalkPlaceholders() {
        if (talkUpperMain == null) return;
        talkHoldingSide = -1;
        talkBusySide = -1;
        talkCancelArmed = false;
        setTalkMain(talkUpperMain, "按住下方按钮说 " + Langs.name(pairB), true, false);
        talkUpperCaption.setText("对方说 " + Langs.name(pairB) + " · 译文显示在下方");
        setTalkMain(talkLowerMain, "按住下方按钮说 " + Langs.name(pairA), true, false);
        talkLowerCaption.setText("我说 " + Langs.name(pairA) + " · 译文显示在上方");
        if (talkDividerHint != null) talkDividerHint.setText("按住说话 · 松开翻译");
        refreshTalkUi();
    }

    private void setTalkMain(TextView tv, String text, boolean placeholder, boolean translated) {
        if (tv == null) return;
        String old = tv.getText() == null ? "" : tv.getText().toString();
        tv.setText(text == null ? "" : text);
        if (placeholder) {
            tv.setTextSize(18);
            tv.setTextColor(Ui.MUTED);
            tv.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
            tv.setAlpha(1f);
        } else {
            tv.setTextSize(translated ? 26 : 24);
            tv.setTextColor(Ui.TEXT);
            tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            if (!old.equals(text == null ? "" : text)) {
                tv.setAlpha(0f);
                tv.animate().alpha(1f).setDuration(180).start();
            } else {
                tv.setAlpha(1f);
            }
        }
    }

    private void refreshTalkUi() {
        if (talkUpperMic == null) return;
        styleTalkHold(talkUpperMic, 0, pairB);
        styleTalkHold(talkLowerMic, 1, pairA);
        boolean upActive = talkHoldingSide == 0 || talkBusySide == 0;
        boolean lowActive = talkHoldingSide == 1 || talkBusySide == 1;
        if (talkUpperLabel != null) {
            talkUpperLabel.setText("对方 · " + Langs.name(pairB)
                    + (talkHoldingSide == 0 ? " · 正在说…" : talkBusySide == 0 ? " · 处理中…" : ""));
            talkUpperLabel.setTextColor(upActive ? Ui.ACCENT : Ui.MUTED);
            talkUpperDot.setBackground(Ui.round(this, upActive ? Ui.ACCENT : Ui.MUTED, 999));
            talkLowerLabel.setText("我 · " + Langs.name(pairA)
                    + (talkHoldingSide == 1 ? " · 正在说…" : talkBusySide == 1 ? " · 处理中…" : ""));
            talkLowerLabel.setTextColor(lowActive ? Ui.ACCENT : Ui.MUTED);
            talkLowerDot.setBackground(Ui.round(this, lowActive ? Ui.ACCENT : Ui.MUTED, 999));
            if (talkUpperTag != null) {
                talkUpperTag.setTextColor(upActive ? Ui.ACCENT : Ui.MUTED);
                talkUpperTag.setBackground(Ui.round(this, upActive ? Ui.ACCENT_SOFT : Ui.SURFACE_2, 999));
                talkLowerTag.setTextColor(lowActive ? Ui.ACCENT : Ui.MUTED);
                talkLowerTag.setBackground(Ui.round(this, lowActive ? Ui.ACCENT_SOFT : Ui.SURFACE_2, 999));
            }
            if (talkUpper != null) {
                talkUpper.setBackground(Ui.roundStroke(this, Ui.SURFACE, upActive ? Ui.ACCENT : Ui.BORDER, 26));
                talkLower.setBackground(Ui.roundStroke(this, Ui.SURFACE, lowActive ? Ui.ACCENT : Ui.BORDER, 26));
            }
        }
    }

    private void styleTalkHold(TextView btn, int side, String lang) {
        if (btn == null) return;
        boolean holding = talkHoldingSide == side;
        boolean busy = talkBusySide == side && !holding;
        boolean otherHolding = talkHoldingSide >= 0 && talkHoldingSide != side;
        int fg;
        int bg;
        String text;
        if (holding && talkCancelArmed) {
            fg = Ui.ON_ACCENT;
            bg = Ui.DANGER;
            text = "松开取消";
        } else if (holding) {
            fg = Ui.ON_ACCENT;
            bg = Ui.ACCENT;
            text = "松开结束 · 正在听…";
        } else if (busy) {
            fg = Ui.DANGER;
            bg = Ui.DANGER_SOFT;
            text = "取消本轮";
        } else {
            fg = Ui.ACCENT;
            bg = Ui.ACCENT_SOFT;
            text = "按住说 " + Langs.name(lang);
        }
        btn.setText(text);
        btn.setTextColor(fg);
        btn.setCompoundDrawableTintList(ColorStateList.valueOf(fg));
        btn.setCompoundDrawablesRelativeWithIntrinsicBounds(
                holding ? (talkCancelArmed ? R.drawable.ic_close : R.drawable.ic_wave)
                        : (busy ? R.drawable.ic_close : R.drawable.ic_mic),
                0, 0, 0);
        btn.setBackground(Ui.ripple(this, Ui.round(this, bg, 999), Ui.rippleColor()));
        btn.setContentDescription(text);
        btn.setAlpha(otherHolding ? 0.38f : 1f);
        btn.setScaleX(holding ? 0.98f : 1f);
        btn.setScaleY(holding ? 0.98f : 1f);
        btn.setEnabled(!otherHolding);
    }

    /**
     * 文本翻译：A→B / B→A 方向、无边框大输入卡、翻译并朗读 / 仅朗读、译文卡。
     */
    private ScrollView buildReadPanel() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout content = Ui.col(this);
        content.setPadding(dp(16), dp(10), dp(16), dp(28));
        scroll.addView(content);

        LinearLayout dirRow = Ui.row(this);
        for (int i = 0; i < 2; i++) {
            final int idx = i;
            TextView chip = Ui.chip(this, "", i == 0);
            chip.setPadding(dp(12), dp(11), dp(12), dp(11));
            chip.setOnClickListener(v -> {
                readToB = idx == 0;
                refreshReadDir();
            });
            readDirChips[i] = chip;
            LinearLayout.LayoutParams p = Ui.lp(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            p.setMargins(i == 0 ? 0 : dp(8), 0, i == 0 ? dp(8) : 0, 0);
            dirRow.addView(chip, p);
        }
        content.addView(dirRow, Ui.margins(Ui.lp(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT), 0, 0, 0, dp(12)));

        LinearLayout inputCard = Ui.card(this);
        inputCard.setPadding(dp(16), dp(12), dp(16), dp(12));
        readInput = new EditText(this);
        readInput.setHint("输入要翻译或朗读的文字…");
        readInput.setTextSize(18);
        readInput.setTextColor(Ui.TEXT);
        readInput.setHintTextColor(Ui.MUTED);
        readInput.setBackground(null);
        readInput.setPadding(0, dp(4), 0, dp(4));
        readInput.setMinHeight(dp(112));
        readInput.setGravity(Gravity.TOP | Gravity.START);
        readInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        inputCard.addView(readInput, Ui.lp(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        content.addView(inputCard, Ui.margins(Ui.lp(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT), 0, 0, 0, dp(12)));

        LinearLayout btnRow = Ui.row(this);
        TextView trBtn = Ui.button(this, "翻译并朗读", true);
        trBtn.setContentDescription("翻译并朗读");
        trBtn.setCompoundDrawablePadding(dp(8));
        trBtn.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_volume, 0, 0, 0);
        trBtn.setCompoundDrawableTintList(ColorStateList.valueOf(Ui.ON_ACCENT));
        trBtn.setOnClickListener(v -> runRead(true));
        TextView speakBtn = Ui.button(this, "仅朗读", false);
        speakBtn.setContentDescription("仅朗读");
        speakBtn.setOnClickListener(v -> runRead(false));
        LinearLayout.LayoutParams p1 = Ui.lp(0, dp(52), 1f);
        p1.setMargins(0, 0, dp(6), 0);
        btnRow.addView(trBtn, p1);
        LinearLayout.LayoutParams p2 = Ui.lp(0, dp(52), 1f);
        p2.setMargins(dp(6), 0, 0, 0);
        btnRow.addView(speakBtn, p2);
        content.addView(btnRow, Ui.margins(Ui.lp(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT), 0, 0, 0, dp(14)));

        LinearLayout resultCard = Ui.card(this);
        resultCard.addView(Ui.text(this, "译文", 11, Ui.MUTED, true));
        readOutput = Ui.text(this, "", 22, Ui.TEXT, true);
        readOutput.setPadding(0, dp(6), 0, dp(2));
        readOutput.setMinHeight(dp(44));
        resultCard.addView(readOutput);
        readStatus = Ui.text(this, "翻译方向可选；结果自动保存为 WAV", 12, Ui.MUTED, false);
        readStatus.setPadding(0, dp(8), 0, 0);
        resultCard.addView(readStatus);
        content.addView(resultCard, Ui.lp(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        TextView voiceHint = Ui.text(this, "Piper 离线语音 · 22.05 kHz · 中文 pinyin / 其他 espeak 音素", 11, Ui.MUTED, false);
        voiceHint.setGravity(Gravity.CENTER);
        voiceHint.setPadding(0, dp(16), 0, 0);
        content.addView(voiceHint);
        return scroll;
    }

    private void refreshReadDir() {
        if (readDirChips[0] == null) return;
        for (int i = 0; i < 2; i++) {
            boolean sel = (i == 0) == readToB;
            readDirChips[i].setTextColor(sel ? (Ui.DARK ? Ui.ACCENT : Ui.ON_ACCENT) : Ui.MUTED);
            readDirChips[i].setBackground(Ui.ripple(this, (sel && !Ui.DARK)
                    ? Ui.round(this, Ui.ACCENT, 999)
                    : Ui.round(this, sel ? Ui.ACCENT_SOFT : Ui.SURFACE, 999), Ui.rippleColor()));
        }
        if (readStatus != null) {
            String src = readToB ? pairA : pairB;
            String tgt = readToB ? pairB : pairA;
            readStatus.setText("「翻译并朗读」：" + Langs.name(src) + " → " + Langs.name(tgt)
                    + "，并合成 " + Langs.name(tgt) + " 语音");
        }
    }

    private void selectTab(int idx) {
        if (idx == tab && panels[idx] != null && panels[idx].getVisibility() == View.VISIBLE
                && headerTitle != null) {
            return;
        }
        if (pipeline.isRunning()) stopSession();
        pipeline.stopPtt();
        talkHoldingSide = -1;
        talkBusySide = -1;
        talkCancelArmed = false;
        if (idx == TAB_TALK) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
        tab = idx;
        for (int i = 0; i < 3; i++) {
            if (panels[i] != null) panels[i].setVisibility(i == idx ? View.VISIBLE : View.GONE);
            if (navIconWraps[i] != null) {
                boolean active = i == idx;
                navIconWraps[i].setBackground(active ? Ui.round(this, Ui.ACCENT_SOFT, 999) : null);
                navIcons[i].setColorFilter(active ? Ui.ACCENT : Ui.MUTED);
                navLabels[i].setTextColor(active ? Ui.ACCENT : Ui.MUTED);
            }
        }
        if (headerTitle != null) {
            if (idx == TAB_LISTEN) {
                headerTitle.setText("本地同传");
                headerSub.setText("说 " + Langs.name(pairA) + " 或 " + Langs.name(pairB) + " 自动互译");
            } else if (idx == TAB_TALK) {
                headerTitle.setText("面对面对话");
                headerSub.setText("按住说，松开翻译 · 上半屏可倒置");
            } else {
                headerTitle.setText("文本翻译");
                headerSub.setText("翻译并朗读 · 离线语音");
            }
        }
        lockedLang = Pipeline.LOCK_AUTO;
        updateRunningUi(false);
        updateListenCancelUi();
    }

    // ------------------------------------------------------------------ bottom sheets

    /** Builds a rounded, bottom-gravity sheet used by the language picker and settings. */
    private Sheet showBottomSheet(String title) {
        Sheet s = new Sheet();
        s.dialog = new Dialog(this);
        s.dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        s.root = Ui.col(this);
        s.root.setBackground(Ui.roundTop(this, Ui.SURFACE, 26));
        s.root.setPadding(dp(18), dp(8), dp(18), dp(22));
        View handle = new View(this);
        handle.setBackground(Ui.round(this, Ui.BORDER, 999));
        LinearLayout.LayoutParams hp = Ui.lp(dp(38), dp(4));
        hp.gravity = Gravity.CENTER_HORIZONTAL;
        hp.setMargins(0, dp(2), 0, dp(14));
        s.root.addView(handle, hp);
        TextView t = Ui.text(this, title, 18, Ui.TEXT, true);
        t.setPadding(dp(4), 0, 0, dp(4));
        s.root.addView(t);
        s.dialog.setContentView(s.root);
        Window w = s.dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.BOTTOM);
        }
        return s;
    }

    private void showLanguagePicker(boolean forA) {
        final String current = forA ? pairA : pairB;
        final String other = forA ? pairB : pairA;
        final Sheet sheet = showBottomSheet((forA ? "选择语言 A" : "选择语言 B"));
        TextView sub = Ui.text(this, "与 " + Langs.name(other) + " 互译", 12, Ui.MUTED, false);
        sub.setPadding(dp(4), 0, 0, dp(6));
        sheet.root.addView(sub);

        ScrollView sc = new ScrollView(this);
        LinearLayout list = Ui.col(this);
        for (final String code : Langs.ORDER) {
            final Langs.Info info = Langs.info(code);
            boolean selected = code.equals(current);
            LinearLayout row = Ui.row(this);
            row.setPadding(dp(10), dp(11), dp(10), dp(11));
            row.setBackground(Ui.ripple(this, Ui.round(this, selected ? Ui.ACCENT_SOFT : Color.TRANSPARENT, 14),
                    Ui.rippleColor()));
            row.setClickable(true);
            LinearLayout texts = Ui.col(this);
            texts.addView(Ui.text(this, info.name, 16, selected ? Ui.ACCENT : Ui.TEXT, true));
            texts.addView(Ui.text(this, info.name.equals(info.english) ? "英语" : info.english, 12, Ui.MUTED, false));
            row.addView(texts, Ui.lp(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            if (selected) {
                row.addView(Ui.iconView(this, R.drawable.ic_check, Ui.ACCENT, 20));
            }
            row.setOnClickListener(v -> {
                sheet.dialog.dismiss();
                if (code.equals(other)) {
                    if (forA) changePair(code, current);
                    else changePair(current, code);
                } else {
                    if (forA) changePair(code, pairB);
                    else changePair(pairA, code);
                }
            });
            list.addView(row, Ui.lp(LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT));
        }
        sc.addView(list);
        int screenH = getResources().getDisplayMetrics().heightPixels;
        int maxH = (int) (screenH * 0.62f);
        int wantH = dp(9 * 58 + 16);
        sheet.root.addView(sc, Ui.lp(LinearLayout.LayoutParams.MATCH_PARENT, Math.min(maxH, wantH)));
        sheet.dialog.show();
    }

    private void showSettingsSheet() {
        final Sheet sheet = showBottomSheet("设置");
        sheet.root.addView(sheetRow(R.drawable.ic_swap, "语言 A", Langs.name(pairA), v -> {
            sheet.dialog.dismiss();
            showLanguagePicker(true);
        }));
        sheet.root.addView(sheetRow(R.drawable.ic_swap, "语言 B", Langs.name(pairB), v -> {
            sheet.dialog.dismiss();
            showLanguagePicker(false);
        }));
        sheet.root.addView(sheetRow(R.drawable.ic_swap, "交换 A ⇄ B", "", v -> {
            sheet.dialog.dismiss();
            changePair(pairB, pairA);
        }));

        LinearLayout ttsRow = sheetRow(R.drawable.ic_volume, "语音播报", "", null);
        ttsRow.setOnClickListener(null);
        ttsRow.setClickable(false);
        LinearLayout trow = Ui.row(this);
        trow.addView(ttsRow, Ui.lp(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        Switch sw = new Switch(this);
        sw.setChecked(ttsEnabled);
        sw.setOnCheckedChangeListener((buttonView, isChecked) -> setTtsEnabled(isChecked));
        ttsSwitches.add(sw);
        trow.addView(sw);
        sheet.root.addView(trow);

        LinearLayout bargeRow = sheetRow(R.drawable.ic_mic, "语音打断播报（AEC+VAD）", "", null);
        bargeRow.setOnClickListener(null);
        bargeRow.setClickable(false);
        LinearLayout brow = Ui.row(this);
        brow.addView(bargeRow, Ui.lp(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        Switch bsw = new Switch(this);
        bsw.setChecked(bargeInEnabled);
        bsw.setOnCheckedChangeListener((buttonView, isChecked) -> setBargeInEnabled(isChecked));
        brow.addView(bsw);
        sheet.root.addView(brow);

        sheet.root.addView(sheetRow(R.drawable.ic_text, "调试：WAV 文件测试", "", v -> {
            sheet.dialog.dismiss();
            showDebugDialog();
        }));
        sheet.root.addView(sheetRow(R.drawable.ic_settings, "关于本地同传", "", v -> {
            sheet.dialog.dismiss();
            showAbout();
        }));
        sheet.dialog.show();
    }

    private LinearLayout sheetRow(int iconRes, String title, String value, View.OnClickListener click) {
        LinearLayout row = Ui.row(this);
        row.setPadding(dp(8), dp(12), dp(8), dp(12));
        row.setBackground(Ui.ripple(this, Ui.round(this, Color.TRANSPARENT, 14), Ui.rippleColor()));
        row.addView(Ui.iconView(this, iconRes, Ui.MUTED, 20));
        TextView t = Ui.text(this, title, 15, Ui.TEXT, false);
        t.setPadding(dp(12), 0, 0, 0);
        row.addView(t, Ui.lp(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        if (value != null && !value.isEmpty()) {
            TextView val = Ui.text(this, value, 13, Ui.MUTED, false);
            val.setPadding(0, 0, dp(6), 0);
            row.addView(val);
        }
        if (click != null) {
            row.addView(Ui.iconView(this, R.drawable.ic_chevron, Ui.MUTED, 18));
            row.setClickable(true);
            row.setOnClickListener(click);
        }
        return row;
    }

    private void showDebugDialog() {
        File ext = getExternalFilesDir(null);
        File dir = ext == null ? getFilesDir() : ext;
        dir.mkdirs();
        LinearLayout box = Ui.col(this);
        box.setPadding(dp(20), dp(12), dp(20), dp(8));
        box.addView(Ui.text(this, "16 kHz 单声道 WAV，走完整链路：VAD → 等待窗 → TinyASR → 翻译 → Piper", 12, Ui.MUTED, false));

        // Built-in demo clips: always work, no file hunting on the phone.
        LinearLayout demoRow = Ui.row(this);
        TextView demoZh = Ui.button(this, "内置示例：中文", false);
        demoZh.setContentDescription("内置示例中文");
        demoZh.setOnClickListener(v -> loadDemoWav(R.raw.demo_zh_16k, "demo_zh_16k.wav"));
        TextView demoEn = Ui.button(this, "内置示例：English", false);
        demoEn.setContentDescription("内置示例English");
        demoEn.setOnClickListener(v -> loadDemoWav(R.raw.demo_en_16k, "demo_en_16k.wav"));
        LinearLayout.LayoutParams d1 = Ui.lp(0, dp(42), 1f);
        d1.setMargins(0, dp(8), dp(4), 0);
        LinearLayout.LayoutParams d2 = Ui.lp(0, dp(42), 1f);
        d2.setMargins(dp(4), dp(8), 0, 0);
        demoRow.addView(demoZh, d1);
        demoRow.addView(demoEn, d2);
        box.addView(demoRow);

        TextView pick = Ui.button(this, "选择手机里的 WAV 文件…", false);
        pick.setContentDescription("选择手机WAV");
        pick.setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("audio/*");
            try {
                startActivityForResult(intent, REQ_PICK_WAV);
            } catch (Exception e) {
                if (fileResult != null) fileResult.setText("无法打开系统文件选择器: " + e.getMessage());
            }
        });
        box.addView(pick, Ui.margins(Ui.lp(LinearLayout.LayoutParams.MATCH_PARENT, dp(42)), 0, dp(8), 0, dp(8)));

        // Existing WAV files in the app's external files directory (e.g. pushed via adb).
        File[] existing = dir.listFiles((d, name) -> name.toLowerCase(Locale.US).endsWith(".wav"));
        if (existing != null && existing.length > 0) {
            Arrays.sort(existing, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
            LinearLayout wavList = Ui.col(this);
            wavList.addView(Ui.text(this, "目录里已有的 WAV（点击选用）", 11, Ui.MUTED, true));
            int shown = 0;
            for (File f : existing) {
                if (shown++ >= 4) break;
                TextView row = Ui.text(this, f.getName(), 13, Ui.ACCENT, true);
                row.setPadding(dp(4), dp(6), dp(4), dp(6));
                row.setContentDescription("选用 " + f.getName());
                row.setOnClickListener(v -> {
                    filePathEdit.setText(f.getAbsolutePath());
                    if (fileResult != null) fileResult.setText("已选择 " + f.getName() + "，点「运行文件测试」");
                });
                wavList.addView(row);
            }
            box.addView(wavList, Ui.margins(Ui.lp(LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT), 0, 0, 0, dp(6)));
        }

        filePathEdit = new EditText(this);
        File defaultWav = new File(dir, "test_input.wav");
        filePathEdit.setHint("选择 WAV 后的文件路径（也可手动填写）");
        if (defaultWav.isFile()) filePathEdit.setText(defaultWav.getAbsolutePath());
        filePathEdit.setTextSize(12);
        filePathEdit.setTextColor(Ui.TEXT);
        filePathEdit.setHintTextColor(Ui.MUTED);
        filePathEdit.setBackground(Ui.roundStroke(this, Ui.SURFACE_2, Ui.BORDER, 12));
        filePathEdit.setPadding(dp(10), dp(8), dp(10), dp(8));
        box.addView(filePathEdit, Ui.margins(Ui.lp(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT), 0, dp(4), 0, dp(8)));

        TextView fileBtn = Ui.button(this, "运行文件测试", true);
        fileBtn.setContentDescription("运行文件测试");
        fileBtn.setOnClickListener(v -> runFileTest());
        box.addView(fileBtn, Ui.lp(LinearLayout.LayoutParams.MATCH_PARENT, dp(46)));
        fileResult = Ui.text(this, "结果与输出 WAV 保存在：" + dir.getAbsolutePath(), 11, Ui.MUTED, false);
        fileResult.setTypeface(Typeface.MONOSPACE);
        fileResult.setPadding(0, dp(10), 0, 0);
        box.addView(fileResult);

        ScrollView sc = new ScrollView(this);
        sc.addView(box);
        new AlertDialog.Builder(this)
                .setTitle("调试 · WAV 文件测试")
                .setView(sc)
                .setPositiveButton("关闭", null)
                .show();
    }

    /** Copies one of the bundled 16 kHz demo clips out of res/raw so the debug test always has a file. */
    private void loadDemoWav(int resId, String fileName) {
        File ext = getExternalFilesDir(null);
        File dir = ext == null ? getFilesDir() : ext;
        dir.mkdirs();
        final File out = new File(dir, fileName);
        new Thread(() -> {
            try (InputStream in = getResources().openRawResource(resId);
                 OutputStream os = new FileOutputStream(out)) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
                runOnUiThread(() -> {
                    if (filePathEdit != null) filePathEdit.setText(out.getAbsolutePath());
                    if (fileResult != null) fileResult.setText("已载入内置示例 " + fileName + "，点「运行文件测试」");
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (fileResult != null) fileResult.setText("载入示例失败: " + e.getMessage());
                });
            }
        }, "demo-wav").start();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PICK_WAV && resultCode == RESULT_OK && data != null && data.getData() != null) {
            final Uri uri = data.getData();
            new Thread(() -> {
                File ext = getExternalFilesDir(null);
                File dir = ext == null ? getFilesDir() : ext;
                dir.mkdirs();
                final File out = new File(dir, "picked_" + System.currentTimeMillis() + ".wav");
                try (InputStream in = getContentResolver().openInputStream(uri);
                     OutputStream os = new FileOutputStream(out)) {
                    if (in == null) throw new java.io.IOException("无法读取所选文件");
                    byte[] buf = new byte[16384];
                    int n;
                    long total = 0;
                    while ((n = in.read(buf)) > 0) {
                        total += n;
                        if (total > 50L * 1024 * 1024) throw new java.io.IOException("文件超过 50 MB");
                        os.write(buf, 0, n);
                    }
                    runOnUiThread(() -> {
                        if (filePathEdit != null) filePathEdit.setText(out.getAbsolutePath());
                        if (fileResult != null) fileResult.setText("已导入 " + out.getName() + "，点「运行文件测试」");
                    });
                } catch (Exception e) {
                    runOnUiThread(() -> {
                        if (fileResult != null) fileResult.setText("导入失败: " + e.getMessage());
                    });
                }
            }, "pick-wav").start();
        }
    }

    // ------------------------------------------------------------------ global pair / settings

    private void changePair(String newA, String newB) {
        if (newA.equals(newB)) return;
        if (pipeline.isRunning()) stopSession();
        pipeline.stopPtt();
        talkHoldingSide = -1;
        talkBusySide = -1;
        talkCancelArmed = false;
        pairA = newA;
        pairB = newB;
        prefs.edit().putString("pairA", pairA).putString("pairB", pairB).apply();
        pipeline.setPair(pairA, pairB);
        lockedLang = Pipeline.LOCK_AUTO;
        readToB = true;
        if (store.isReadyForPair(pairA, pairB)) {
            showMain();
        } else {
            showExtraction();
        }
    }

    // ------------------------------------------------------------------ actions

    private boolean hasRecordPermission() {
        return checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
    }

    private void toggleSession(int mode) {
        if (pipeline.isRunning()) {
            stopSession();
            return;
        }
        if (!hasRecordPermission()) {
            pendingMode = mode;
            List<String> perms = new ArrayList<>();
            perms.add(Manifest.permission.RECORD_AUDIO);
            if (Build.VERSION.SDK_INT >= 33) perms.add(Manifest.permission.POST_NOTIFICATIONS);
            requestPermissions(perms.toArray(new String[0]), REQ_PERMS);
            return;
        }
        startSession(mode);
    }

    private void startSession(int mode) {
        if (pipeline.isRunning()) stopSession();
        Intent i = new Intent(this, InterpreterService.class);
        i.setAction(InterpreterService.ACTION_START);
        i.putExtra(InterpreterService.EXTRA_MODE, mode);
        i.putExtra(InterpreterService.EXTRA_PAIR_A, pairA);
        i.putExtra(InterpreterService.EXTRA_PAIR_B, pairB);
        String lock = Pipeline.LOCK_AUTO;
        i.putExtra(InterpreterService.EXTRA_LOCK, lock);
        i.putExtra(InterpreterService.EXTRA_TTS, ttsEnabled);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i);
        else startService(i);
        if (mode == Pipeline.MODE_LISTEN) {
            if (emptyState != null) emptyState.setVisibility(View.GONE);
            if (liveCard != null) liveCard.setVisibility(View.VISIBLE);
            if (liveDir != null) liveDir.setText("等待说话…");
            if (liveSource != null) liveSource.setText("正在聆听…");
            if (liveTrans != null) liveTrans.setText("");
            if (bottomStatus != null) bottomStatus.setText("正在听…");
        }
        updateRunningUi(true);
    }

    private void stopSession() {
        stopService(new Intent(this, InterpreterService.class));
        pipeline.stop();
        updateRunningUi(false);
        updateListenCancelUi();
        if (tab == TAB_LISTEN) {
            if (bottomStatus != null) bottomStatus.setText("轻点麦克风开始同传");
            if (transcriptBox != null && transcriptBox.getChildCount() == 0) {
                if (liveCard != null) liveCard.setVisibility(View.GONE);
                if (emptyState != null) emptyState.setVisibility(View.VISIBLE);
            } else if (liveCard != null) {
                liveCard.setVisibility(View.GONE);
            }
        }
    }

    private void updateRunningUi(boolean running) {
        if (startBtn != null) startBtn.setContentDescription(running ? "停止同传" : "开始同传");
        if (startIcon != null) {
            startIcon.setImageResource(running ? R.drawable.ic_stop : R.drawable.ic_mic);
            int fg = running ? 0xFFFFFFFF : Ui.ON_ACCENT;
            startIcon.setColorFilter(fg);
            startBtn.setBackground(Ui.ripple(this,
                    Ui.round(this, running ? Ui.DANGER : Ui.ACCENT, 999), Ui.rippleColor()));
        }
        updatePulse(running);
        if (talkUpperMic != null) refreshTalkUi();
        updateListenCancelUi();
    }

    /** Shows the "取消本轮" pill only while a listen-mode segment is being translated/played. */
    private void updateListenCancelUi() {
        if (listenCancel == null) return;
        boolean show = pipeline.isRunning() && tab == TAB_LISTEN && pipeline.isBusyTurn();
        listenCancel.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    /** Subtle expanding ring behind the listen mic while the microphone is active. */
    private void updatePulse(boolean running) {
        if (listenPulse == null) return;
        if (running) {
            if (pulseAnim != null) return;
            listenPulse.setVisibility(View.VISIBLE);
            pulseAnim = ValueAnimator.ofFloat(0f, 1f);
            pulseAnim.setDuration(1500);
            pulseAnim.setRepeatCount(ValueAnimator.INFINITE);
            pulseAnim.setRepeatMode(ValueAnimator.RESTART);
            pulseAnim.addUpdateListener(a -> {
                float f = (float) a.getAnimatedValue();
                float s = 1f + 0.38f * f;
                listenPulse.setScaleX(s);
                listenPulse.setScaleY(s);
                listenPulse.setAlpha(0.55f * (1f - f));
            });
            pulseAnim.start();
        } else {
            if (pulseAnim != null) {
                pulseAnim.cancel();
                pulseAnim = null;
            }
            listenPulse.setScaleX(1f);
            listenPulse.setScaleY(1f);
            listenPulse.setAlpha(0f);
            listenPulse.setVisibility(View.INVISIBLE);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_PERMS) {
            boolean ok = false;
            for (int i = 0; i < permissions.length; i++) {
                if (Manifest.permission.RECORD_AUDIO.equals(permissions[i])
                        && grantResults[i] == PackageManager.PERMISSION_GRANTED) ok = true;
            }
            if (ok && pendingMode >= 0) {
                startSession(pendingMode);
            } else if (ok && pendingMode == PENDING_TALK) {
                Toast.makeText(this, "已授权，请再次按住按钮说话", Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(this, "需要麦克风权限才能使用语音", Toast.LENGTH_SHORT).show();
            }
            pendingMode = -1;
        }
    }

    private void setTtsEnabled(boolean enabled) {
        ttsEnabled = enabled;
        prefs.edit().putBoolean("tts", enabled).apply();
        pipeline.setTtsEnabled(enabled);
        for (Switch sw : ttsSwitches) {
            if (sw != null && sw.isChecked() != enabled) sw.setChecked(enabled);
        }
        updateTtsUi();
    }

    private void setBargeInEnabled(boolean enabled) {
        bargeInEnabled = enabled;
        prefs.edit().putBoolean("bargeIn", enabled).apply();
        pipeline.setBargeInEnabled(enabled);
    }

    private void updateTtsUi() {
        if (ttsIcon != null) {
            ttsIcon.setImageResource(ttsEnabled ? R.drawable.ic_volume : R.drawable.ic_volume_off);
            ttsIcon.setColorFilter(ttsEnabled ? Ui.ACCENT : Ui.MUTED);
        }
    }

    private void runRead(boolean translate) {
        String text = readInput.getText().toString().trim();
        if (text.isEmpty()) {
            Toast.makeText(this, "先输入一段文字", Toast.LENGTH_SHORT).show();
            return;
        }
        String src = readToB ? pairA : pairB;
        readMode = true;
        readStatus.setText(translate ? "翻译并合成中…" : "合成中…");
        readOutput.setText("");
        new Thread(() -> {
            try {
                String log = pipeline.runTextTest(text, src, translate, ttsEnabled, getExternalFilesDir(null), this);
                Log.i(TAG, log);
                runOnUiThread(() -> readStatus.setText(tail(log, 300)));
            } catch (Exception e) {
                Log.e(TAG, "read failed", e);
                runOnUiThread(() -> {
                    readStatus.setText("失败: " + e.getMessage());
                    readMode = false;
                });
            }
        }, "read-test").start();
    }

    private void runFileTest() {
        String path = filePathEdit == null ? "" : filePathEdit.getText().toString().trim();
        File outDir = getExternalFilesDir(null);
        if (outDir == null) outDir = getFilesDir();
        final File dir = outDir;
        if (path.isEmpty()) {
            if (fileResult != null) fileResult.setText("还没有选择文件：点上方「内置示例」或「选择手机里的 WAV」");
            return;
        }
        File wav = new File(path);
        if (!wav.isFile()) {
            if (fileResult != null) fileResult.setText("找不到文件：\n" + path
                    + "\n请点上方「内置示例」或「选择手机里的 WAV」重新选择");
            return;
        }
        readMode = false;
        if (fileResult != null) fileResult.setText("运行中：" + wav.getName() + " …");
        if (readStatus != null) readStatus.setText("文件测试运行中…");
        new Thread(() -> {
            try {
                String log = pipeline.runFileTest(wav, dir, pairA, pairB, lockedLang, this);
                Log.i(TAG, log);
                runOnUiThread(() -> {
                    if (fileResult != null) fileResult.setText(tail(log, 2500));
                    if (readStatus != null) readStatus.setText("文件测试完成 · 见 file_test.log");
                });
            } catch (Exception e) {
                Log.e(TAG, "file test failed", e);
                runOnUiThread(() -> {
                    if (fileResult != null) fileResult.setText("失败: " + e.getMessage());
                    if (readStatus != null) readStatus.setText("文件测试失败");
                });
            }
        }, "file-test").start();
    }

    private static String tail(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(s.length() - max);
    }

    private void showAbout() {
        String msg = "LocalInterp 0.3.0 · 离线同声传译\n\n"
                + "支持语言（" + Langs.ORDER.length + " 种）：中文、English、Oʻzbekcha（乌兹别克语）、"
                + "Русский、Українська、日本語、Español、Français、Deutsch。\n"
                + "全局语言对可任选两种，默认 中文 ⇄ English（乌兹别克语等 9 种语言可在语言卡片中选择）；同传页说 A 自动译成 B、说 B 自动译成 A（LID + 识别脚本校验 + 另一语言重试）。\n"
                + "面对面对话页：按住某一侧按钮说该侧语言，松开即识别、翻译并在另一侧显示与朗读。\n\n"
                + "模型（APK 内置，按语言对按需解压）：\n"
                + "· TinyASR 语言包（zh, en-ru-uk, uz, ja, en-es-it-pt, fr-de）+ tinylid + Silero VAD — Apache-2.0\n"
                + "· OPUS-MT zh↔en / mul（120 语）int8 ONNX — CC-BY 4.0（Helsinki-NLP）\n"
                + "· HPLT uz↔en Marian int8 ONNX — CC-BY 4.0（HPLT v2.0，转 ONNX）\n"
                + "· Piper VITS int8 九语种音色 + espeak-ng-data — 各音色 CC0/CC-BY 4.0（见 MODEL_CARD）\n"
                + "· sherpa-onnx 1.13.8 — Apache-2.0；ONNX Runtime — MIT；Silero VAD — MIT\n\n"
                + "运行链路：Silero VAD → 语言等待窗 → TinyASR → ONNX Runtime/OPUS-MT → Piper TTS。\n"
                + "标准能力：Silero VAD 人声检测；半双工播报（播报音频绝不进入识别）+ 播报尾音回声保护；\n"
                + "语音打断（需设备 AEC，可在设置关闭）；AudioFocus；前台服务通知可一键停止。\n"
                + "全程离线，不上传音频。";
        new AlertDialog.Builder(this)
                .setTitle("本地同传")
                .setMessage(msg)
                .setPositiveButton("关闭", null)
                .show();
    }

    // ------------------------------------------------------------------ Pipeline.Listener

    @Override
    public void onStatus(String status) {
        runOnUiThread(() -> {
            if (bottomStatus != null) bottomStatus.setText(status);
            updateListenCancelUi();
            if (tab == TAB_TALK && talkDividerHint != null && status != null
                    && (status.startsWith("正在听") || status.startsWith("正在识别")
                    || status.startsWith("正在翻译") || status.startsWith("正在合成")
                    || status.startsWith("正在加载") || status.startsWith("没听到")
                    || status.startsWith("没有识别") || status.startsWith("按住说话")
                    || status.startsWith("上一次"))) {
                talkDividerHint.setText(status);
            }
        });
    }

    @Override
    public void onPttState(boolean holding, boolean busy, String lang) {
        runOnUiThread(() -> {
            int side = lang == null ? -1 : (pairB.equals(lang) ? 0 : (pairA.equals(lang) ? 1 : -1));
            if (holding) {
                talkHoldingSide = side >= 0 ? side : 0;
                talkBusySide = -1;
                talkCancelArmed = false;
            } else if (busy) {
                talkHoldingSide = -1;
                if (side >= 0) talkBusySide = side;
            } else {
                talkHoldingSide = -1;
                talkBusySide = -1;
                if (tab == TAB_TALK && talkDividerHint != null) {
                    talkDividerHint.setText("按住说话 · 松开翻译");
                }
            }
            refreshTalkUi();
        });
    }

    @Override
    public void onPartial(String text, String lang) {
        runOnUiThread(() -> {
            String name = Langs.has(lang) ? Langs.name(lang) : "";
            if (liveSource != null) {
                boolean has = text != null && !text.isEmpty();
                if (has) {
                    if (emptyState != null) emptyState.setVisibility(View.GONE);
                    if (liveCard != null) liveCard.setVisibility(View.VISIBLE);
                    liveSource.setText(text);
                    if (Langs.has(lang)) {
                        String tgt = Langs.other(pairA, pairB, lang);
                        liveDir.setText("识别到 " + name + "  →  " + Langs.name(tgt));
                    }
                    liveTrans.setText("…");
                    liveTrans.setTextColor(Ui.MUTED);
                } else if (pipeline.isRunning()) {
                    liveSource.setText("正在聆听…");
                    liveDir.setText("等待说话…");
                    liveTrans.setText("");
                }
            }
        });
    }

    @Override
    public void onRecognized(String lang, String text) {
        runOnUiThread(() -> {
            String name = Langs.has(lang) ? Langs.name(lang) : "";
            if (liveSource != null && Langs.has(lang)) {
                if (emptyState != null) emptyState.setVisibility(View.GONE);
                if (liveCard != null) liveCard.setVisibility(View.VISIBLE);
                liveSource.setText(text);
                String tgt = Langs.other(pairA, pairB, lang);
                liveDir.setText("识别到 " + name + "  →  " + Langs.name(tgt));
                liveTrans.setText("翻译中…");
                liveTrans.setTextColor(Ui.MUTED);
            }
            if (talkUpperMain != null && Langs.has(lang)) {
                // Show the recognized source text on the speaker's side immediately.
                if (pairA.equals(lang)) {
                    setTalkMain(talkLowerMain, text, false, false);
                    talkLowerCaption.setText("原文 · " + name);
                    if (talkUpperCaption != null) talkUpperCaption.setText("正在翻译成 " + Langs.name(pairB) + "…");
                } else {
                    setTalkMain(talkUpperMain, text, false, false);
                    talkUpperCaption.setText("原文 · " + name);
                    if (talkLowerCaption != null) talkLowerCaption.setText("正在翻译成 " + Langs.name(pairA) + "…");
                }
            }
        });
    }

    @Override
    public void onTranslated(String srcLang, String tgtLang, String source, String translation) {
        runOnUiThread(() -> {
            String srcName = Langs.has(srcLang) ? Langs.name(srcLang) : "";
            String tgtName = Langs.has(tgtLang) ? Langs.name(tgtLang) : "";
            if (liveTrans != null && Langs.has(srcLang) && Langs.has(tgtLang)) {
                liveTrans.setText(translation);
                liveTrans.setTextColor(Ui.TEXT);
                liveDir.setText(srcName + "  →  " + tgtName);
            }
            if (talkUpperMain != null && Langs.has(srcLang) && Langs.has(tgtLang)) {
                // Show the translation on the listener's side before TTS synthesis/playback.
                if (pairA.equals(srcLang)) {
                    setTalkMain(talkUpperMain, translation, false, true);
                    talkUpperCaption.setText("译文 · 来自 " + srcName);
                } else {
                    setTalkMain(talkLowerMain, translation, false, true);
                    talkLowerCaption.setText("译文 · 来自 " + srcName);
                }
            }
        });
    }

    @Override
    public void onSegment(Segment seg) {
        runOnUiThread(() -> {
            String srcName = Langs.name(seg.srcLang);
            String tgtName = Langs.name(seg.tgtLang);
            if (liveSource != null) {
                if (emptyState != null) emptyState.setVisibility(View.GONE);
                if (liveCard != null) liveCard.setVisibility(View.GONE);
                liveSource.setText(seg.source);
                liveTrans.setText(seg.translation);
                liveTrans.setTextColor(Ui.TEXT);
                liveDir.setText(srcName + "  →  " + tgtName);
            }
            addTranscriptBubbles(seg, srcName, tgtName);
            if (talkUpperMain != null) {
                // Each half always shows text in its own language: the side that spoke sees its
                // own transcript, the opposite side sees the translation.
                if (pairA.equals(seg.srcLang)) {
                    setTalkMain(talkLowerMain, seg.source, false, false);
                    talkLowerCaption.setText("原文 · " + srcName);
                    setTalkMain(talkUpperMain, seg.translation, false, true);
                    talkUpperCaption.setText("译文 · 来自 " + srcName);
                } else {
                    setTalkMain(talkUpperMain, seg.source, false, false);
                    talkUpperCaption.setText("原文 · " + srcName);
                    setTalkMain(talkLowerMain, seg.translation, false, true);
                    talkLowerCaption.setText("译文 · 来自 " + srcName);
                }
                if (talkHoldingSide < 0 && talkBusySide >= 0) {
                    // Text is on screen; playback/remaining work is still cancellable.
                    if (talkDividerHint != null) talkDividerHint.setText("正在播报 · 点「取消本轮」可停止");
                } else {
                    talkHoldingSide = -1;
                    talkBusySide = -1;
                    talkCancelArmed = false;
                    if (talkDividerHint != null) talkDividerHint.setText("按住说话 · 松开翻译");
                }
                refreshTalkUi();
            }
            updateListenCancelUi();
            if (readMode) {
                if (readOutput != null) readOutput.setText(seg.translation);
                if (readStatus != null) {
                    readStatus.setText("完成 · 翻译 " + seg.mtMs + " ms · 合成 " + seg.ttsMs + " ms");
                }
                readMode = false;
            }
        });
    }

    /** Appends one utterance as a left source bubble and a right (accent) translation bubble. */
    private void addTranscriptBubbles(Segment seg, String srcName, String tgtName) {
        if (transcriptBox == null) return;
        LinearLayout block = Ui.col(this);
        block.setPadding(0, 0, 0, dp(2));

        LinearLayout srcRow = Ui.row(this);
        LinearLayout srcBubble = Ui.col(this);
        srcBubble.setBackground(Ui.round(this, Ui.DARK ? Ui.SURFACE_2 : Ui.SURFACE, 18));
        srcBubble.setPadding(dp(14), dp(10), dp(14), dp(10));
        TextView srcTag = Ui.text(this, srcName, 10, Ui.MUTED, true);
        srcBubble.addView(srcTag);
        TextView srcText = Ui.text(this, seg.source, 15, Ui.TEXT, false);
        srcText.setPadding(0, dp(2), 0, 0);
        srcText.setMaxWidth(dp(300));
        srcBubble.addView(srcText);
        srcRow.addView(srcBubble);
        block.addView(srcRow, Ui.margins(Ui.lp(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT), 0, 0, 0, dp(6)));

        LinearLayout trRow = Ui.row(this);
        trRow.setGravity(Gravity.END);
        LinearLayout trBubble = Ui.col(this);
        trBubble.setBackground(Ui.round(this, Ui.ACCENT_SOFT, 18));
        trBubble.setPadding(dp(14), dp(10), dp(14), dp(10));
        TextView trTag = Ui.text(this, tgtName, 10, Ui.DARK ? Ui.ACCENT : Ui.ACCENT, true);
        trBubble.addView(trTag);
        TextView trText = Ui.text(this, seg.translation, 16, Ui.TEXT, true);
        trText.setPadding(0, dp(2), 0, 0);
        trText.setMaxWidth(dp(300));
        trBubble.addView(trText);
        trRow.addView(trBubble);
        LinearLayout.LayoutParams trRowLp = Ui.lp(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        trRow.setGravity(Gravity.END);
        block.addView(trRow, trRowLp);
        transcriptBox.addView(block, Ui.margins(Ui.lp(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT), 0, 0, 0, dp(12)));
        listenScroll.post(() -> listenScroll.fullScroll(View.FOCUS_DOWN));
    }

    @Override
    public void onError(String message) {
        runOnUiThread(() -> {
            Toast.makeText(this, message, Toast.LENGTH_LONG).show();
            if (bottomStatus != null) bottomStatus.setText("错误: " + message);
            updateListenCancelUi();
            if (talkHoldingSide >= 0 || talkBusySide >= 0) {
                talkHoldingSide = -1;
                talkBusySide = -1;
                talkCancelArmed = false;
                refreshTalkUi();
            }
            updateRunningUi(pipeline.isRunning());
        });
    }

    // ------------------------------------------------------------------ adb auto tests

    private void maybeRunAutoTest() {
        Intent it = getIntent();
        String auto = it == null ? null : it.getStringExtra("autotest");
        if (auto == null || autoTestConsumed || !store.isReadyForPair(pairA, pairB)) return;
        autoTestConsumed = true;
        File dir = getExternalFilesDir(null);
        if (dir == null) dir = getFilesDir();
        final File outDir = dir;
        if ("mteval".equals(auto)) {
            String corpusPath = it.getStringExtra("corpus");
            if (corpusPath == null) corpusPath = new File(outDir, "mt_eval.tsv").getAbsolutePath();
            final File corpus = new File(corpusPath);
            if (readStatus != null) readStatus.setText("矩阵评测运行中…");
            new Thread(() -> {
                try {
                    String log = pipeline.runMtMatrixEval(corpus, outDir, this);
                    Log.i(TAG, "mt matrix eval done");
                    runOnUiThread(() -> {
                        if (readStatus != null) readStatus.setText("矩阵评测完成");
                        if (fileResult != null) fileResult.setText(tail(log, 2500));
                    });
                } catch (Exception e) {
                    Log.e(TAG, "mt matrix eval failed", e);
                    runOnUiThread(() -> {
                        if (readStatus != null) readStatus.setText("矩阵评测失败: " + e.getMessage());
                    });
                }
            }, "auto-mteval").start();
        } else if ("file".equals(auto)) {
            String wavPath = it.getStringExtra("wav");
            if (wavPath == null) wavPath = new File(outDir, "test_input.wav").getAbsolutePath();
            String lock = it.getStringExtra("lock");
            if (lock == null) lock = Pipeline.LOCK_AUTO;
            final File wav = new File(wavPath);
            final String lockFinal = lock;
            if (readStatus != null) readStatus.setText("自动测试：文件测试运行中…");
            new Thread(() -> {
                try {
                    String log = pipeline.runFileTest(wav, outDir, pairA, pairB, lockFinal, this);
                    Log.i(TAG, log);
                    runOnUiThread(() -> {
                        if (fileResult != null) fileResult.setText(tail(log, 2500));
                        if (readStatus != null) readStatus.setText("自动文件测试完成");
                    });
                } catch (Exception e) {
                    Log.e(TAG, "auto file test failed", e);
                    runOnUiThread(() -> {
                        if (fileResult != null) fileResult.setText("失败: " + e.getMessage());
                        if (readStatus != null) readStatus.setText("自动文件测试失败");
                    });
                }
            }, "auto-file-test").start();
        } else if ("ptt".equals(auto)) {
            String wavPath = it.getStringExtra("wav");
            if (wavPath == null) wavPath = new File(outDir, "test_input.wav").getAbsolutePath();
            String src = it.getStringExtra("src");
            final File wav = new File(wavPath);
            final String srcFinal = src;
            if (readStatus != null) readStatus.setText("自动测试：按住说话路径…");
            new Thread(() -> {
                try {
                    String log = pipeline.runPttFileTest(wav, outDir, srcFinal, this);
                    Log.i(TAG, log);
                    runOnUiThread(() -> {
                        if (readStatus != null) readStatus.setText("自动 PT 测试完成");
                        if (fileResult != null) fileResult.setText(tail(log, 2500));
                    });
                } catch (Exception e) {
                    Log.e(TAG, "auto ptt test failed", e);
                    runOnUiThread(() -> {
                        if (readStatus != null) readStatus.setText("自动 PT 测试失败: " + e.getMessage());
                    });
                }
            }, "auto-ptt-test").start();
        } else if ("text".equals(auto) || "tts".equals(auto)) {
            String text = it.getStringExtra("text");
            if (text == null) text = "Hello, how are you today?";
            String src = it.getStringExtra("src");
            final String textFinal = text;
            final String srcFinal = src;
            final boolean translate = "text".equals(auto);
            if (readStatus != null) readStatus.setText("自动测试运行中…");
            new Thread(() -> {
                try {
                    String log;
                    if (Langs.has(srcFinal)) {
                        log = pipeline.runTextTest(textFinal, srcFinal, translate, false, outDir, this);
                    } else {
                        log = pipeline.runTextTest(textFinal, translate, false, outDir, this);
                    }
                    Log.i(TAG, log);
                    runOnUiThread(() -> {
                        if (readStatus != null) readStatus.setText("自动文本测试完成");
                        if (readOutput != null) readOutput.setText(tail(log, 800));
                    });
                } catch (Exception e) {
                    Log.e(TAG, "auto text test failed", e);
                    runOnUiThread(() -> {
                        if (readStatus != null) readStatus.setText("自动文本测试失败: " + e.getMessage());
                    });
                }
            }, "auto-text-test").start();
        }
    }
}
