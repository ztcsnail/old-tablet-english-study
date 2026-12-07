package com.home.englishstudy;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.media.PlaybackParams;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {
    private static final int REQ_AUDIO = 1001;
    private static final int REQ_NOTEBOOK = 1002;

    private ConfigStore cfg;
    private NoteStore store;

    private TextView tvTodayBadge, tvStatus, tvShadowBanner;
    private Button btnNotebook, btnRecord, btnPlay, btnSlow, btnShadow, btnChat, btnBreakdown;
    private MochiView mochiView;

    private LinearLayout cardContainer;
    private TextView tvModeTag, tvSavedTag, tvUserText, tvEnglishText, tvAltText, tvFeedback;

    private WavRecorder wavRecorder = new WavRecorder();
    private MediaPlayer player;
    private final ExecutorService recorderQueue = Executors.newSingleThreadExecutor();
    private long recordingGeneration;
    private GeminiClient studyRequest;
    private GeminiClient playbackRequest;
    private boolean foreground;
    private boolean isRecording = false;
    private boolean isBusy = false;
    private volatile long activeRequestToken = 0;
    private long recordStartMs = 0;

    private NoteStore.Note currentNote = null;
    private String shadowTargetEnglish = null;
    private boolean inChatMode = false;
    private final List<String> chatTurns = new ArrayList<>();

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable meterRunnable = new Runnable() {
        @Override
        public void run() {
            if (!isRecording) return;
            try {
                mochiView.setAmplitude(wavRecorder.getAmplitude());
                long elapsed = SystemClock.elapsedRealtime() - recordStartMs;
                long sec = Math.max(1, elapsed / 1000L);
                btnRecord.setText("■  说完点我  (" + sec + "s)");
                if (elapsed >= WavRecorder.MAX_RECORD_MS ||
                        (cfg.isAutoStopSilence() && elapsed >= 1200 && wavRecorder.shouldAutoStopOnSilence(1800))) {
                    stopRecordingAndAnalyze();
                    return;
                }
            } catch (Exception ignored) {
            }
            handler.postDelayed(this, 100);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        cfg = new ConfigStore(this);
        store = new NoteStore(this);
        buildUi();
        refreshHeaderStats();
    }

    @Override
    protected void onResume() {
        super.onResume();
        foreground = true;
        refreshHeaderStats();
    }

    @Override
    protected void onPause() {
        foreground = false;
        boolean interrupted = isRecording || isBusy;
        stopRecordingQuietly();
        cancelStudy();
        cancelPlayback();
        if (inChatMode && chatTurns.size() == 1) exitChatMode();
        if (interrupted) setBusy(false, "已停止当前练习，可以继续");
        mochiView.setState(MochiView.State.IDLE);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        recorderQueue.shutdown();
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (shadowTargetEnglish != null) {
            exitShadowMode();
        } else if (inChatMode) {
            exitChatMode();
        }
        // As a dedicated Home launcher, ignore back press on root screen.
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_NOTEBOOK && resultCode == RESULT_OK && data != null) {
            String en = data.getStringExtra(NotebookActivity.EXTRA_PRACTICE_ENGLISH);
            if (en != null && !en.trim().isEmpty()) {
                enterShadowMode(en.trim());
            }
        }
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#F8F6F1"));
        root.setPadding(dp(28), dp(22), dp(28), dp(22));

        // 1. Top bar
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        String dateStr = new SimpleDateFormat("M月d日 EEEE", Locale.CHINA).format(new Date());
        tvTodayBadge = new TextView(this);
        tvTodayBadge.setText(dateStr + " · 今日 0 句");
        tvTodayBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        tvTodayBadge.setTypeface(null, Typeface.BOLD);
        tvTodayBadge.setTextColor(Color.parseColor("#4F8A6E"));
        tvTodayBadge.setPadding(dp(14), dp(8), dp(14), dp(8));
        tvTodayBadge.setBackground(makeCardBg("#E8F3ED", 20));
        top.addView(tvTodayBadge);

        View spacer = new View(this);
        top.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        btnNotebook = makePillButton("📒 手记本 (0)", "#FFFFFF", "#25362E");
        btnNotebook.setOnClickListener(v -> {
            stopAudio();
            startActivityForResult(new Intent(this, NotebookActivity.class), REQ_NOTEBOOK);
        });
        top.addView(btnNotebook);

        Button btnSettings = makePillButton("⚙ 设置", "#EFECE4", "#2C302E");
        LinearLayout.LayoutParams setLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        setLp.leftMargin = dp(10);
        btnSettings.setOnClickListener(v -> {
            stopAudio();
            startActivity(new Intent(this, SettingsActivity.class));
        });
        top.addView(btnSettings, setLp);
        root.addView(top);

        // 2. Middle scrollable content
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        scrollLp.topMargin = dp(12);
        scrollLp.bottomMargin = dp(12);

        LinearLayout center = new LinearLayout(this);
        center.setOrientation(LinearLayout.VERTICAL);
        center.setGravity(Gravity.CENTER_HORIZONTAL);

        // Companion avatar
        mochiView = new MochiView(this);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(dp(150), dp(135));
        mlp.topMargin = dp(4);
        center.addView(mochiView, mlp);

        tvStatus = new TextView(this);
        tvStatus.setText("点下方按钮，说一句中文，我教你地道英文并存进手记");
        tvStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        tvStatus.setTextColor(Color.parseColor("#5C6862"));
        tvStatus.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        stLp.topMargin = dp(4);
        stLp.bottomMargin = dp(14);
        center.addView(tvStatus, stLp);

        // Shadow mode banner (hidden by default)
        tvShadowBanner = new TextView(this);
        tvShadowBanner.setVisibility(View.GONE);
        tvShadowBanner.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        tvShadowBanner.setTextColor(Color.parseColor("#1D4E73"));
        tvShadowBanner.setBackground(makeCardBg("#E3F1FA", 14));
        tvShadowBanner.setPadding(dp(16), dp(10), dp(16), dp(10));
        tvShadowBanner.setOnClickListener(v -> {
            if (shadowTargetEnglish != null) exitShadowMode();
            else if (inChatMode) exitChatMode();
        });
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sbLp.bottomMargin = dp(12);
        center.addView(tvShadowBanner, sbLp);

        // Main learning card
        cardContainer = new LinearLayout(this);
        cardContainer.setOrientation(LinearLayout.VERTICAL);
        cardContainer.setBackground(makeCardBg("#FFFFFF", 22));
        cardContainer.setPadding(dp(24), dp(20), dp(24), dp(20));
        cardContainer.setVisibility(View.GONE);

        LinearLayout cardHdr = new LinearLayout(this);
        cardHdr.setOrientation(LinearLayout.HORIZONTAL);
        cardHdr.setGravity(Gravity.CENTER_VERTICAL);

        tvModeTag = new TextView(this);
        tvModeTag.setText("中译英");
        tvModeTag.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tvModeTag.setTextColor(Color.parseColor("#4F8A6E"));
        tvModeTag.setPadding(dp(10), dp(4), dp(10), dp(4));
        tvModeTag.setBackground(makeCardBg("#E8F3ED", 10));
        cardHdr.addView(tvModeTag);

        View hSpacer = new View(this);
        cardHdr.addView(hSpacer, new LinearLayout.LayoutParams(0, 1, 1f));

        tvSavedTag = new TextView(this);
        tvSavedTag.setText("✓ 已自动存入手记");
        tvSavedTag.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tvSavedTag.setTextColor(Color.parseColor("#6E7B74"));
        cardHdr.addView(tvSavedTag);
        cardContainer.addView(cardHdr);

        tvUserText = new TextView(this);
        tvUserText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        tvUserText.setTextColor(Color.parseColor("#5B6560"));
        LinearLayout.LayoutParams utLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        utLp.topMargin = dp(14);
        cardContainer.addView(tvUserText, utLp);

        tvEnglishText = new TextView(this);
        tvEnglishText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28);
        tvEnglishText.setTypeface(null, Typeface.BOLD);
        tvEnglishText.setTextColor(Color.parseColor("#1A2921"));
        tvEnglishText.setLineSpacing(dp(4), 1.0f);
        LinearLayout.LayoutParams enLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        enLp.topMargin = dp(10);
        cardContainer.addView(tvEnglishText, enLp);

        tvAltText = new TextView(this);
        tvAltText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        tvAltText.setTextColor(Color.parseColor("#4F8A6E"));
        LinearLayout.LayoutParams altLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        altLp.topMargin = dp(8);
        cardContainer.addView(tvAltText, altLp);

        // Card audio & shadow controls
        LinearLayout ctrlRow = new LinearLayout(this);
        ctrlRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams crLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        crLp.topMargin = dp(16);

        btnPlay = makePillButton("🔊 朗读", "#4F8A6E", "#FFFFFF");
        btnPlay.setOnClickListener(v -> playCurrentNote(1.0f));
        ctrlRow.addView(btnPlay);

        btnSlow = makePillButton("🐢 慢速 0.75x", "#EFECE4", "#2C302E");
        LinearLayout.LayoutParams slwLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        slwLp.leftMargin = dp(10);
        btnSlow.setOnClickListener(v -> playCurrentNote(0.75f));
        ctrlRow.addView(btnSlow, slwLp);

        btnShadow = makePillButton("🎤 跟读纠错", "#E3F1FA", "#1D4E73");
        LinearLayout.LayoutParams shLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        shLp.leftMargin = dp(10);
        btnShadow.setOnClickListener(v -> {
            if (isBusy || isRecording) return;
            if (currentNote != null && currentNote.englishText != null && !currentNote.englishText.isEmpty()) {
                enterShadowMode(currentNote.englishText);
            }
        });
        ctrlRow.addView(btnShadow, shLp);

        btnChat = makePillButton("💬 接着聊", "#E8F3ED", "#2E6A4F");
        LinearLayout.LayoutParams chLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        chLp.leftMargin = dp(10);
        btnChat.setOnClickListener(v -> startOrContinueRoleplay());
        ctrlRow.addView(btnChat, chLp);

        btnBreakdown = makePillButton("🔍 拆解词句", "#F6EFE2", "#7A5218");
        LinearLayout.LayoutParams bkLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        bkLp.leftMargin = dp(10);
        btnBreakdown.setOnClickListener(v -> showWordBreakdown());
        ctrlRow.addView(btnBreakdown, bkLp);
        cardContainer.addView(ctrlRow, crLp);

        // Feedback / correction box
        tvFeedback = new TextView(this);
        tvFeedback.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        tvFeedback.setTextColor(Color.parseColor("#3B4540"));
        tvFeedback.setLineSpacing(dp(4), 1.0f);
        tvFeedback.setPadding(dp(16), dp(14), dp(16), dp(14));
        tvFeedback.setBackground(makeCardBg("#F7F4EC", 14));
        LinearLayout.LayoutParams fbLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        fbLp.topMargin = dp(16);
        cardContainer.addView(tvFeedback, fbLp);

        center.addView(cardContainer, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        scroll.addView(center);
        root.addView(scroll, scrollLp);

        // 3. Bottom controls
        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.HORIZONTAL);
        bottom.setGravity(Gravity.CENTER_VERTICAL);

        Button btnType = makePillButton("⌨ 打字输入", "#FFFFFF", "#2C302E");
        btnType.setOnClickListener(v -> showTypeDialog());
        bottom.addView(btnType);

        btnRecord = new Button(this);
        btnRecord.setText("🎤  点我开始说话（说中文或英文）");
        btnRecord.setAllCaps(false);
        btnRecord.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        btnRecord.setTypeface(null, Typeface.BOLD);
        btnRecord.setTextColor(Color.WHITE);
        btnRecord.setPadding(dp(24), dp(18), dp(24), dp(18));
        btnRecord.setBackground(makeCardBg("#4F8A6E", 36));
        btnRecord.setOnClickListener(v -> toggleRecording());
        LinearLayout.LayoutParams recLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        recLp.leftMargin = dp(14);
        recLp.rightMargin = dp(14);
        bottom.addView(btnRecord, recLp);

        Button btnClear = makePillButton("🔄 下一句", "#EFECE4", "#2C302E");
        btnClear.setOnClickListener(v -> resetForNext());
        bottom.addView(btnClear);

        root.addView(bottom);
        setContentView(root);
    }

    private void refreshHeaderStats() {
        String dateStr = new SimpleDateFormat("M月d日 EEEE", Locale.CHINA).format(new Date());
        int today = store.countToday();
        int total = store.countAll();
        tvTodayBadge.setText(dateStr + " · 今日 " + today + " 句");
        btnNotebook.setText("📒 手记本 (" + total + ")");
    }

    private void enterShadowMode(String targetEnglish) {
        cancelPlayback();
        inChatMode = false;
        chatTurns.clear();
        shadowTargetEnglish = targetEnglish;
        tvShadowBanner.setBackground(makeCardBg("#E3F1FA", 14));
        tvShadowBanner.setTextColor(Color.parseColor("#1D4E73"));
        tvShadowBanner.setText("🎯 跟读纠错模式：请点击下方按钮朗读「" + targetEnglish + "」（点此处退出跟读）");
        tvShadowBanner.setVisibility(View.VISIBLE);
        tvStatus.setText("准备好后点下方按钮，大声把这句英文读出来");
        btnRecord.setText("🎤  点我开始跟读");
        if (currentNote == null || !targetEnglish.equals(currentNote.englishText)) {
            cardContainer.setVisibility(View.VISIBLE);
            tvModeTag.setText("跟读练习");
            tvSavedTag.setText("");
            tvUserText.setText("目标句：");
            tvEnglishText.setText(targetEnglish);
            tvAltText.setVisibility(View.GONE);
            tvFeedback.setText("点击「🔊 朗读」先听一遍示范，再点下方按钮跟读，我会帮你纠正发音和流利度。");
            NoteStore.Note tmp = new NoteStore.Note();
            tmp.englishText = targetEnglish;
            currentNote = tmp;
        }
    }

    private void exitShadowMode() {
        cancelStudy();
        stopRecordingQuietly();
        isBusy = false;
        shadowTargetEnglish = null;
        tvShadowBanner.setVisibility(View.GONE);
        tvStatus.setText("点下方按钮，说一句中文，我教你地道英文并存进手记");
        restoreRecordButton();
    }

    private void exitChatMode() {
        cancelStudy();
        stopRecordingQuietly();
        isBusy = false;
        inChatMode = false;
        chatTurns.clear();
        tvShadowBanner.setVisibility(View.GONE);
        tvStatus.setText("已结束情景对话，可以重新说一句中文或英文");
        restoreRecordButton();
    }

    private void updateChatBanner() {
        tvShadowBanner.setBackground(makeCardBg("#E8F3ED", 14));
        tvShadowBanner.setTextColor(Color.parseColor("#245940"));
        int rounds = Math.max(1, chatTurns.size() / 2);
        tvShadowBanner.setText("💬 情景对话模式（第 " + rounds + " 轮）：直接开口接着聊英文或中文 · 点此处结束对话");
        tvShadowBanner.setVisibility(View.VISIBLE);
    }

    private String buildChatHistoryText() {
        if (!inChatMode || chatTurns.isEmpty()) return null;
        int start = Math.max(0, chatTurns.size() - 6);
        StringBuilder sb = new StringBuilder();
        for (int i = start; i < chatTurns.size(); i++) {
            sb.append(chatTurns.get(i)).append("\n");
        }
        return sb.toString();
    }

    private void startOrContinueRoleplay() {
        if (isBusy || isRecording) return;
        if (currentNote == null || currentNote.englishText == null || currentNote.englishText.trim().isEmpty()) {
            return;
        }
        shadowTargetEnglish = null;
        final String seed = currentNote.englishText.trim();
        inChatMode = true;
        chatTurns.clear();
        chatTurns.add("User: " + seed);
        updateChatBanner();
        final GeminiClient client = beginStudy();
        final long myToken = activeRequestToken;
        setBusy(true, "正在进入情景对话，对方正在回应你...");
        new Thread(() -> {
            try {
                deliverStudyResult(client.startRoleplayTurn(seed), myToken, true, true);
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (myToken != activeRequestToken) return;
                    exitChatMode();
                    setBusy(false, "进入情景对话失败：" + e.getMessage());
                    mochiView.setState(MochiView.State.IDLE);
                });
            }
        }, "RoleplayStartBg").start();
    }

    private void showWordBreakdown() {
        if (isBusy || isRecording || currentNote == null || currentNote.englishText == null
                || currentNote.englishText.trim().isEmpty()) return;
        final String sentence = currentNote.englishText.trim();
        final GeminiClient client = beginStudy();
        final long token = activeRequestToken;
        setBusy(true, "正在拆解重点词句...");
        new Thread(() -> {
            try {
                String text = client.breakdownSentence(sentence);
                runOnUiThread(() -> {
                    if (token != activeRequestToken || !foreground) return;
                    studyRequest = null;
                    setBusy(false, "词句拆解已完成");
                    mochiView.setState(MochiView.State.IDLE);
                    new AlertDialog.Builder(this)
                            .setTitle("🔍 词句拆解")
                            .setMessage(sentence + "\n\n" + text)
                            .setPositiveButton("明白了", null)
                            .show();
                });
            } catch (Exception e) {
                studyFailed(token, "拆解失败：" + e.getMessage());
            }
        }, "BreakdownBg").start();
    }

    private void resetForNext() {
        cancelPlayback();
        exitShadowMode();
        inChatMode = false;
        chatTurns.clear();
        currentNote = null;
        cardContainer.setVisibility(View.GONE);
        mochiView.setState(MochiView.State.IDLE);
    }

    private void toggleRecording() {
        if (isBusy) {
            // Allow user to cancel a slow network request at any time so UI never feels stuck
            cancelStudy();
            if (inChatMode && chatTurns.size() == 1) exitChatMode();
            setBusy(false, "已取消等待，可以重新说话");
            mochiView.setState(MochiView.State.IDLE);
            return;
        }
        if (!isRecording) {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_AUDIO);
                return;
            }
            startRecording();
        } else {
            stopRecordingAndAnalyze();
        }
    }

    private void startRecording() {
        cancelPlayback();
        File dir = new File(getCacheDir(), "rec");
        if (!dir.exists()) dir.mkdirs();
        final long generation = ++recordingGeneration;
        final File targetFile = new File(dir, "rec_" + java.util.UUID.randomUUID() + ".wav");

        isRecording = true;
        recordStartMs = SystemClock.elapsedRealtime();
        mochiView.setState(MochiView.State.LISTENING);
        tvStatus.setText(shadowTargetEnglish != null ? "正在听你跟读英文..." : "正在听你说话...");
        btnRecord.setBackground(makeCardBg("#D9534F", 36));
        btnRecord.setText("■  说完点我  (1s)");
        handler.postDelayed(meterRunnable, 100);

        recorderQueue.execute(() -> {
            try {
                wavRecorder.start(targetFile);
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (generation != recordingGeneration || !isRecording) return;
                    stopRecordingQuietly();
                    mochiView.setState(MochiView.State.IDLE);
                    restoreRecordButton();
                    Toast.makeText(this, "无法开启麦克风：" + e.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void stopRecordingAndAnalyze() {
        handler.removeCallbacks(meterRunnable);
        final long dur = SystemClock.elapsedRealtime() - recordStartMs;
        isRecording = false;
        final String target = shadowTargetEnglish;
        final String history = buildChatHistoryText();
        final GeminiClient client = beginStudy();
        final long myToken = activeRequestToken;
        setBusy(true, history != null ? "对方正在听并回复你..." : (target != null ? "正在听你的发音并纠错..." : "正在理解并生成地道英文..."));

        recorderQueue.execute(() -> {
            try {
                File saved = wavRecorder.stopAndSaveOnBg();
                if (myToken != activeRequestToken || dur < 400 || saved == null) {
                    if (saved != null) saved.delete();
                    studyFailed(myToken, "说话时间太短或未录到声音，再试一次吧");
                    return;
                }
                new Thread(() -> {
                    try {
                        deliverStudyResult(client.analyzeAudio(saved, target, history),
                                myToken, history != null, false);
                    } catch (Exception e) {
                        studyFailed(myToken, "出错了：" + e.getMessage());
                    } finally {
                        saved.delete();
                    }
                }, "AnalyzeAudio").start();
            } catch (Exception e) {
                studyFailed(myToken, "录音保存失败：" + e.getMessage());
            }
        });
    }

    private GeminiClient beginStudy() {
        cancelStudy();
        cancelPlayback();
        studyRequest = new GeminiClient(cfg);
        return studyRequest;
    }

    private void cancelStudy() {
        activeRequestToken++;
        if (studyRequest != null) studyRequest.cancel();
        studyRequest = null;
    }

    private void studyFailed(long token, String message) {
        runOnUiThread(() -> {
            if (token != activeRequestToken || !foreground) return;
            studyRequest = null;
            setBusy(false, message);
            mochiView.setState(MochiView.State.IDLE);
        });
    }

    private void deliverStudyResult(GeminiClient.StudyResult result, long token,
                                    boolean chat, boolean openingTurn) {
        runOnUiThread(() -> {
            if (token != activeRequestToken || !foreground) return;
            studyRequest = null;
            if (chat && result.englishText != null && !result.englishText.trim().isEmpty()) {
                if (!openingTurn) chatTurns.add("User: " + result.userText);
                chatTurns.add("AI: " + result.englishText);
            }
            handleStudyResult(result);
        });
    }

    private void showTypeDialog() {
        if (isBusy || isRecording) return;
        EditText et = new EditText(this);
        et.setHint("输入一句中文（帮你说英文）或英文（帮你纠错）");
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        et.setPadding(dp(18), dp(14), dp(18), dp(14));
        new AlertDialog.Builder(this)
                .setTitle(shadowTargetEnglish != null ? "输入英文进行对照纠错" : "打字输入")
                .setView(et)
                .setPositiveButton("提交", (d, w) -> {
                    String text = et.getText().toString().trim();
                    if (text.isEmpty()) return;
                    final String target = shadowTargetEnglish;
                    final String history = buildChatHistoryText();
                    final GeminiClient client = beginStudy();
                    final long token = activeRequestToken;
                    setBusy(true, history != null ? "对方正在回复你..." : "正在思考最地道的表达...");
                    new Thread(() -> {
                        try {
                            deliverStudyResult(client.analyzeText(text, target, history),
                                    token, history != null, false);
                        } catch (Exception e) {
                            studyFailed(token, "出错了：" + e.getMessage());
                        }
                    }, "AnalyzeText").start();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void handleStudyResult(GeminiClient.StudyResult res) {
        NoteStore.Note note = new NoteStore.Note();
        note.createdAt = System.currentTimeMillis();
        note.mode = res.mode;
        note.userText = res.userText;
        note.englishText = res.englishText;
        note.altEnglish = res.altEnglish;
        note.feedback = res.feedback;
        note.mastered = false;

        if (note.englishText == null || note.englishText.trim().isEmpty()
                || "（未听清）".equals(note.userText)) {
            setBusy(false, "没有得到可练习的句子，请再试一次");
            mochiView.setState(MochiView.State.IDLE);
            return;
        }
        boolean saved;
        try {
            saved = store.insert(note) > 0;
        } catch (RuntimeException e) {
            saved = false;
        }
        currentNote = note;
        renderNoteCard(note, saved);
        if (saved) refreshHeaderStats();
        if (!saved) {
            setBusy(false, "练习完成，手记保存失败");
        } else if ("shadow".equals(note.mode)) {
            setBusy(false, "跟读点评完成！可以再听一遍示范或再读一次");
        } else if ("chat".equals(note.mode)) {
            updateChatBanner();
            setBusy(false, "情景对话中：听完直接开口接着回复对方吧！");
        } else {
            setBusy(false, "已存进手记！点「🎤 跟读纠错」或「💬 接着聊」继续练");
        }
        mochiView.setState(MochiView.State.HAPPY);
        if (cfg.isAutoPlay()) playCurrentNote(1.0f);
    }

    private void renderNoteCard(NoteStore.Note n, boolean saved) {
        cardContainer.setVisibility(View.VISIBLE);
        if ("en_fix".equals(n.mode)) tvModeTag.setText("英文纠错");
        else if ("shadow".equals(n.mode)) tvModeTag.setText("跟读纠错");
        else if ("chat".equals(n.mode)) tvModeTag.setText("情景对话");
        else tvModeTag.setText("中译英");

        tvSavedTag.setText(saved ? "✓ 已自动存入手记" : "");
        tvUserText.setText("你说：" + n.userText);
        tvEnglishText.setText(n.englishText);
        if (n.altEnglish != null && !n.altEnglish.trim().isEmpty()) {
            tvAltText.setVisibility(View.VISIBLE);
            tvAltText.setText(("chat".equals(n.mode) ? "中文意思：" : "也可以说：") + n.altEnglish);
        } else {
            tvAltText.setVisibility(View.GONE);
        }
        tvFeedback.setText(n.feedback != null ? n.feedback : "");
    }

    private void playCurrentNote(float speed) {
        final NoteStore.Note note = currentNote;
        if (!foreground || isBusy || isRecording || note == null || note.englishText == null
                || note.englishText.trim().isEmpty()) return;
        cancelPlayback();
        if (note.audioPath != null && !note.audioPath.isEmpty() && new File(note.audioPath).isFile()) {
            playFile(note.audioPath, speed);
            return;
        }
        final GeminiClient client = new GeminiClient(cfg);
        playbackRequest = client;
        tvStatus.setText("正在生成朗读...");
        new Thread(() -> {
            try {
                File dir = note.id > 0 ? getFilesDir() : getCacheDir();
                String name = note.id > 0 ? "note_" + note.id : "practice_" + java.util.UUID.randomUUID();
                File out = new File(new File(dir, "audio"), name + ".wav");
                client.synthesizeEnglishToWav(note.englishText, out);
                runOnUiThread(() -> {
                    if (playbackRequest != client || !foreground || isRecording || currentNote != note) return;
                    playbackRequest = null;
                    note.audioPath = out.getAbsolutePath();
                    if (note.id > 0) store.updateAudioPath(note.id, note.audioPath);
                    tvStatus.setText("朗读已就绪");
                    playFile(note.audioPath, speed);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (playbackRequest != client || !foreground) return;
                    playbackRequest = null;
                    tvStatus.setText("文字已就绪（朗读暂不可用：" + e.getMessage() + "）");
                });
            }
        }, "StudyTts").start();
    }

    private void cancelPlayback() {
        if (playbackRequest != null) playbackRequest.cancel();
        playbackRequest = null;
        stopAudio();
    }

    private void playFile(String path, float speed) {
        stopAudio();
        try {
            player = new MediaPlayer();
            player.setDataSource(path);
            player.prepare();
            try {
                PlaybackParams pp = player.getPlaybackParams();
                pp.setSpeed(speed);
                player.setPlaybackParams(pp);
            } catch (Exception ignored) {
            }
            mochiView.setState(MochiView.State.SPEAKING);
            player.setOnCompletionListener(mp -> mochiView.setState(MochiView.State.IDLE));
            player.start();
        } catch (Exception e) {
            mochiView.setState(MochiView.State.IDLE);
            Toast.makeText(this, "播放失败：" + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void stopAudio() {
        if (player != null) {
            try { player.stop(); } catch (Exception ignored) {}
            try { player.release(); } catch (Exception ignored) {}
            player = null;
        }
    }

    private void stopRecordingQuietly() {
        handler.removeCallbacks(meterRunnable);
        recordingGeneration++;
        isRecording = false;
        recorderQueue.execute(wavRecorder::stopQuietlyOnBg);
    }

    private void setBusy(boolean busy, String statusMsg) {
        isBusy = busy;
        tvStatus.setText(statusMsg);
        btnRecord.setEnabled(true);
        if (busy) {
            mochiView.setState(MochiView.State.THINKING);
            btnRecord.setBackground(makeCardBg("#8E9E95", 36));
            btnRecord.setText("思考中...（点我可取消）");
        } else {
            restoreRecordButton();
        }
    }

    private void restoreRecordButton() {
        btnRecord.setBackground(makeCardBg("#4F8A6E", 36));
        if (shadowTargetEnglish != null) btnRecord.setText("🎤  点我开始跟读");
        else if (inChatMode) btnRecord.setText("🎤  点我接着聊（说英文或中文）");
        else btnRecord.setText("🎤  点我开始说话（说中文或英文）");
    }

    private Button makePillButton(String text, String bgHex, String fgHex) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        b.setTextColor(Color.parseColor(fgHex));
        b.setPadding(dp(16), dp(10), dp(16), dp(10));
        b.setBackground(makeCardBg(bgHex, 22));
        return b;
    }

    private GradientDrawable makeCardBg(String hex, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(Color.parseColor(hex));
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}
