package com.home.englishstudy;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.media.PlaybackParams;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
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
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class NotebookActivity extends Activity {
    public static final String EXTRA_PRACTICE_ENGLISH = "practice_english";

    private NoteStore store;
    private ConfigStore cfg;
    private LinearLayout listContainer;
    private EditText etSearch;
    private int filterMode = 0; // 0=all, 1=unmastered, 2=mastered
    private Button btnAll, btnUnmastered, btnMastered, btnPlayAll, btnExport;
    private MediaPlayer player;
    private static final int PAGE_SIZE = 24;
    private final ExecutorService queries = Executors.newSingleThreadExecutor();
    private final Handler searchHandler = new Handler(Looper.getMainLooper());
    private final Runnable firstPage = () -> loadPage(0);
    private int queryGeneration;
    private GeminiClient pendingTts;
    private volatile boolean isAutoLoopPlaying = false;
    private volatile int loopToken = 0;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final SimpleDateFormat sdf = new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA);

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = new NoteStore(this);
        cfg = new ConfigStore(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#F8F6F1"));
        root.setPadding(dp(24), dp(20), dp(24), dp(20));

        // Top bar
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        Button btnBack = makePillButton("← 返回对话", "#E7ECE9", "#2C302E");
        btnBack.setOnClickListener(v -> finish());
        top.addView(btnBack);

        TextView title = new TextView(this);
        title.setText("英语学习手记");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(Color.parseColor("#25362E"));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = dp(16);
        top.addView(title, tlp);

        btnAll = makePillButton("全部", "#4F8A6E", "#FFFFFF");
        btnUnmastered = makePillButton("待复习", "#EFECE4", "#2C302E");
        btnMastered = makePillButton("已掌握", "#EFECE4", "#2C302E");
        btnAll.setOnClickListener(v -> setFilter(0));
        btnUnmastered.setOnClickListener(v -> setFilter(1));
        btnMastered.setOnClickListener(v -> setFilter(2));

        top.addView(btnAll);
        top.addView(btnUnmastered, marginLeft(8));
        top.addView(btnMastered, marginLeft(8));
        root.addView(top);

        // Quick review & export bar
        LinearLayout subBar = new LinearLayout(this);
        subBar.setOrientation(LinearLayout.HORIZONTAL);
        subBar.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(12);

        btnPlayAll = makePillButton("▶ 磨耳朵连播（常速+慢速）", "#4F8A6E", "#FFFFFF");
        btnPlayAll.setOnClickListener(v -> toggleAutoLoop());
        subBar.addView(btnPlayAll);

        btnExport = makePillButton("📤 导出手记", "#FFFFFF", "#2C302E");
        btnExport.setOnClickListener(v -> exportNotesToFile());
        subBar.addView(btnExport, marginLeft(10));

        etSearch = new EditText(this);
        etSearch.setHint("搜索中文、英文或纠错笔记...");
        etSearch.setSingleLine(true);
        etSearch.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        etSearch.setPadding(dp(14), dp(9), dp(14), dp(9));
        etSearch.setBackground(makeCardBg("#FFFFFF", 18));
        LinearLayout.LayoutParams searchLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        searchLp.leftMargin = dp(12);
        etSearch.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            public void afterTextChanged(Editable s) { reloadList(); }
        });
        subBar.addView(etSearch, searchLp);
        subLp.bottomMargin = dp(14);
        root.addView(subBar, subLp);

        ScrollView scroll = new ScrollView(this);
        listContainer = new LinearLayout(this);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(listContainer);
        root.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
        reloadList();
    }

    @Override
    protected void onPause() {
        stopAutoLoop();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        queryGeneration++;
        searchHandler.removeCallbacksAndMessages(null);
        queries.shutdownNow();
        super.onDestroy();
    }

    private void setFilter(int mode) {
        this.filterMode = mode;
        styleFilter(btnAll, mode == 0);
        styleFilter(btnUnmastered, mode == 1);
        styleFilter(btnMastered, mode == 2);
        reloadList();
    }

    private void styleFilter(Button b, boolean active) {
        b.setBackground(makeCardBg(active ? "#4F8A6E" : "#EFECE4", 20));
        b.setTextColor(Color.parseColor(active ? "#FFFFFF" : "#2C302E"));
    }

    private void reloadList() {
        stopAutoLoop();
        queryGeneration++;
        searchHandler.removeCallbacks(firstPage);
        listContainer.removeAllViews();
        btnPlayAll.setEnabled(false);
        searchHandler.postDelayed(firstPage, 180);
    }

    private void loadPage(int offset) {
        final int generation = queryGeneration;
        final int filter = filterMode;
        final String query = etSearch.getText().toString();
        queries.execute(() -> {
            try {
                List<NoteStore.Note> notes = store.listPage(filter, query, offset, PAGE_SIZE + 1);
                runOnUiThread(() -> {
                    if (generation != queryGeneration) return;
                    if (offset == 0) btnPlayAll.setEnabled(!notes.isEmpty());
                    if (offset == 0 && notes.isEmpty()) {
                        TextView empty = new TextView(this);
                        empty.setText("没有找到符合条件的手记");
                        empty.setGravity(Gravity.CENTER);
                        empty.setPadding(dp(20), dp(36), dp(20), dp(36));
                        listContainer.addView(empty);
                        return;
                    }
                    for (int i = 0; i < Math.min(notes.size(), PAGE_SIZE); i++) {
                        listContainer.addView(buildNoteCard(notes.get(i)));
                    }
                    if (notes.size() > PAGE_SIZE) {
                        Button more = makePillButton("加载更多", "#EFECE4", "#2C302E");
                        more.setOnClickListener(v -> {
                            listContainer.removeView(more);
                            loadPage(offset + PAGE_SIZE);
                        });
                        listContainer.addView(more);
                    }
                });
            } catch (RuntimeException e) {
                runOnUiThread(() -> {
                    if (generation == queryGeneration) {
                        Toast.makeText(this, "手记加载失败", Toast.LENGTH_SHORT).show();
                    }
                });
            }
        });
    }

    private View buildNoteCard(NoteStore.Note n) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(makeCardBg("#FFFFFF", 16));
        card.setPadding(dp(20), dp(16), dp(20), dp(16));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        clp.bottomMargin = dp(12);
        card.setLayoutParams(clp);

        // Header line
        LinearLayout hdr = new LinearLayout(this);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);

        String tagText = "中译英";
        if ("en_fix".equals(n.mode)) tagText = "英文纠错";
        else if ("shadow".equals(n.mode)) tagText = "跟读纠错";
        else if ("chat".equals(n.mode)) tagText = "情景对话";

        TextView tag = new TextView(this);
        tag.setText(tagText);
        tag.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tag.setTextColor(Color.parseColor("#4F8A6E"));
        tag.setPadding(dp(10), dp(3), dp(10), dp(3));
        tag.setBackground(makeCardBg("#E8F3ED", 10));
        hdr.addView(tag);

        TextView time = new TextView(this);
        time.setText(sdf.format(new Date(n.createdAt)));
        time.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        time.setTextColor(Color.parseColor("#9AA39E"));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = dp(10);
        hdr.addView(time, tlp);

        if (n.mastered) {
            TextView mBadge = new TextView(this);
            mBadge.setText("✓ 已掌握");
            mBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            mBadge.setTextColor(Color.parseColor("#2E7D32"));
            hdr.addView(mBadge);
        }
        card.addView(hdr);

        // User text
        TextView tvUser = new TextView(this);
        tvUser.setText("你说：" + n.userText);
        tvUser.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        tvUser.setTextColor(Color.parseColor("#555E5A"));
        LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        ulp.topMargin = dp(10);
        card.addView(tvUser, ulp);

        // English text
        TextView tvEn = new TextView(this);
        tvEn.setText(n.englishText);
        tvEn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        tvEn.setTypeface(null, Typeface.BOLD);
        tvEn.setTextColor(Color.parseColor("#1E2E26"));
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        elp.topMargin = dp(6);
        card.addView(tvEn, elp);

        if (n.altEnglish != null && !n.altEnglish.trim().isEmpty()) {
            TextView tvAlt = new TextView(this);
            tvAlt.setText("备选：" + n.altEnglish);
            tvAlt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            tvAlt.setTextColor(Color.parseColor("#4F8A6E"));
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            alp.topMargin = dp(4);
            card.addView(tvAlt, alp);
        }

        if (n.feedback != null && !n.feedback.trim().isEmpty()) {
            TextView tvFb = new TextView(this);
            tvFb.setText(n.feedback);
            tvFb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            tvFb.setTextColor(Color.parseColor("#4A524E"));
            tvFb.setPadding(dp(12), dp(8), dp(12), dp(8));
            tvFb.setBackground(makeCardBg("#F7F5EE", 10));
            LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            flp.topMargin = dp(8);
            card.addView(tvFb, flp);
        }

        // Action buttons
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams aclp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        aclp.topMargin = dp(12);

        Button bPlay = makeSmallBtn("🔊 朗读", "#E8F3ED", "#2E6A4F");
        bPlay.setOnClickListener(v -> playNoteAudio(n, 1.0f));
        actions.addView(bPlay);

        Button bSlow = makeSmallBtn("🐢 慢速", "#EFECE4", "#2C302E");
        bSlow.setOnClickListener(v -> playNoteAudio(n, 0.75f));
        actions.addView(bSlow, marginLeft(8));

        Button bShadow = makeSmallBtn("🎤 跟读练这句", "#E6F0F7", "#2A5B7C");
        bShadow.setOnClickListener(v -> {
            Intent res = new Intent();
            res.putExtra(EXTRA_PRACTICE_ENGLISH, n.englishText);
            setResult(RESULT_OK, res);
            finish();
        });
        actions.addView(bShadow, marginLeft(8));

        Button bMaster = makeSmallBtn(n.mastered ? "取消掌握" : "✓ 已掌握", "#EFECE4", "#2C302E");
        bMaster.setOnClickListener(v -> {
            store.setMastered(n.id, !n.mastered);
            reloadList();
        });
        actions.addView(bMaster, marginLeft(8));

        Button bDel = makeSmallBtn("删除", "#FCEAEA", "#B71C1C");
        bDel.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setMessage("确定删除这条学习手记吗？")
                .setPositiveButton("删除", (d, w) -> {
                    store.delete(n.id, n.audioPath);
                    reloadList();
                })
                .setNegativeButton("取消", null)
                .show());
        actions.addView(bDel, marginLeft(8));

        card.addView(actions, aclp);
        return card;
    }

    private void toggleAutoLoop() {
        if (isAutoLoopPlaying) {
            stopAutoLoop();
            return;
        }
        stopAutoLoop();
        isAutoLoopPlaying = true;
        final int myToken = ++loopToken;
        final int filter = filterMode;
        final String query = etSearch.getText().toString();
        btnPlayAll.setBackground(makeCardBg("#D9534F", 20));
        btnPlayAll.setText("■ 停止连播");
        queries.execute(() -> {
            try {
                List<NoteStore.Note> queue = store.list(filter, query);
                runOnUiThread(() -> playLoopStep(queue, 0, false, myToken));
            } catch (RuntimeException e) {
                runOnUiThread(() -> {
                    if (myToken != loopToken) return;
                    stopAutoLoop();
                    Toast.makeText(this, "无法加载连播列表", Toast.LENGTH_SHORT).show();
                });
            }
        });
    }

    private void stopAutoLoop() {
        isAutoLoopPlaying = false;
        loopToken++;
        if (pendingTts != null) pendingTts.cancel();
        pendingTts = null;
        handler.removeCallbacksAndMessages(null);
        stopAudio();
        if (btnPlayAll != null) {
            btnPlayAll.setBackground(makeCardBg("#4F8A6E", 20));
            btnPlayAll.setText("▶ 磨耳朵连播（常速+慢速）");
        }
    }

    private void playLoopStep(List<NoteStore.Note> queue, int index, boolean slowPhase, int myToken) {
        if (!isAutoLoopPlaying || myToken != loopToken) return;
        if (index >= queue.size()) {
            runOnUiThread(() -> {
                stopAutoLoop();
                Toast.makeText(this, "本轮磨耳朵连播完成！", Toast.LENGTH_SHORT).show();
            });
            return;
        }
        NoteStore.Note n = queue.get(index);
        runOnUiThread(() -> {
            if (!isAutoLoopPlaying || myToken != loopToken) return;
            String phase = slowPhase ? "慢速" : "常速";
            btnPlayAll.setText("■ 停止连播 (" + (index + 1) + "/" + queue.size() + " · " + phase + ")");
        });

        Runnable playReady = () -> {
            if (!isAutoLoopPlaying || myToken != loopToken) return;
            float speed = slowPhase ? 0.75f : 1.0f;
            playFileWithCallback(n.audioPath, speed, () -> {
                if (!isAutoLoopPlaying || myToken != loopToken) return;
                if (!slowPhase) {
                    handler.postDelayed(() -> playLoopStep(queue, index, true, myToken), 1800);
                } else {
                    handler.postDelayed(() -> playLoopStep(queue, index + 1, false, myToken), 1200);
                }
            });
        };

        if (n.audioPath != null && !n.audioPath.isEmpty() && new File(n.audioPath).exists()) {
            runOnUiThread(playReady);
        } else {
            final GeminiClient client = new GeminiClient(cfg);
            pendingTts = client;
            new Thread(() -> {
                try {
                    File dir = new File(getFilesDir(), "audio");
                    File out = new File(dir, "note_" + n.id + ".wav");
                    client.synthesizeEnglishToWav(n.englishText, out);
                    runOnUiThread(() -> {
                        if (myToken != loopToken) return;
                        pendingTts = null;
                        rememberAudio(n, out);
                        playReady.run();
                    });
                } catch (Exception e) {
                    // Skip failed item and continue next
                    handler.postDelayed(() -> playLoopStep(queue, index + 1, false, myToken), 600);
                }
            }, "LoopTtsFetch").start();
        }
    }

    private void playFileWithCallback(String path, float speed, Runnable onDone) {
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
            player.setOnCompletionListener(mp -> {
                if (onDone != null) onDone.run();
            });
            player.setOnErrorListener((mp, what, extra) -> {
                if (onDone != null) onDone.run();
                return true;
            });
            player.start();
        } catch (Exception e) {
            if (onDone != null) onDone.run();
        }
    }

    private void exportNotesToFile() {
        List<NoteStore.Note> all = store.list(0, "");
        if (all.isEmpty()) {
            Toast.makeText(this, "手记本里还没有内容可导出", Toast.LENGTH_SHORT).show();
            return;
        }
        String day = new SimpleDateFormat("yyyyMMdd", Locale.CHINA).format(new Date());
        StringBuilder sb = new StringBuilder();
        sb.append("# 英语学习手记 (共 ").append(all.size()).append(" 句)\n\n");
        SimpleDateFormat fullFmt = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA);
        for (int i = 0; i < all.size(); i++) {
            NoteStore.Note n = all.get(i);
            sb.append("## ").append(i + 1).append(". ").append(n.englishText).append("\n");
            sb.append("- 时间：").append(fullFmt.format(new Date(n.createdAt)))
              .append(n.mastered ? "（✓ 已掌握）\n" : "（待复习）\n");
            sb.append("- 你说：").append(n.userText).append("\n");
            if (n.altEnglish != null && !n.altEnglish.trim().isEmpty()) {
                sb.append("- 备选/释义：").append(n.altEnglish).append("\n");
            }
            if (n.feedback != null && !n.feedback.trim().isEmpty()) {
                sb.append("- 纠错解析：").append(n.feedback.replace("\n", " ")).append("\n");
            }
            sb.append("\n");
        }
        try {
            File dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
            if (!dl.exists()) dl.mkdirs();
            File out = new File(dl, "英语学习手记_" + day + ".md");
            try (FileOutputStream fos = new FileOutputStream(out)) {
                fos.write(sb.toString().getBytes(StandardCharsets.UTF_8));
            }
            new AlertDialog.Builder(this)
                    .setTitle("📤 导出成功")
                    .setMessage("已导出 " + all.size() + " 条学习手记到：\n\n" + out.getAbsolutePath())
                    .setPositiveButton("好的", null)
                    .show();
        } catch (Exception e) {
            Toast.makeText(this, "导出失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void playNoteAudio(NoteStore.Note n, float speed) {
        stopAutoLoop();
        if (n.audioPath != null && !n.audioPath.isEmpty() && new File(n.audioPath).exists()) {
            playFile(n.audioPath, speed);
            return;
        }
        Toast.makeText(this, "正在生成朗读...", Toast.LENGTH_SHORT).show();
        final GeminiClient client = new GeminiClient(cfg);
        pendingTts = client;
        new Thread(() -> {
            try {
                File dir = new File(getFilesDir(), "audio");
                File out = new File(dir, "note_" + n.id + ".wav");
                client.synthesizeEnglishToWav(n.englishText, out);
                runOnUiThread(() -> {
                    if (pendingTts != client) return;
                    pendingTts = null;
                    rememberAudio(n, out);
                    playFile(n.audioPath, speed);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (pendingTts != client) return;
                    pendingTts = null;
                    Toast.makeText(this, "朗读生成失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        }).start();
    }

    private void rememberAudio(NoteStore.Note note, File file) {
        note.audioPath = file.getAbsolutePath();
        store.updateAudioPath(note.id, note.audioPath);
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
            player.start();
        } catch (Exception e) {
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

    private LinearLayout.LayoutParams marginLeft(int dpVal) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(dpVal);
        return lp;
    }

    private Button makePillButton(String text, String bgHex, String fgHex) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        b.setTextColor(Color.parseColor(fgHex));
        b.setPadding(dp(16), dp(8), dp(16), dp(8));
        b.setBackground(makeCardBg(bgHex, 20));
        return b;
    }

    private Button makeSmallBtn(String text, String bgHex, String fgHex) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        b.setTextColor(Color.parseColor(fgHex));
        b.setPadding(dp(14), dp(6), dp(14), dp(6));
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setBackground(makeCardBg(bgHex, 14));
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
