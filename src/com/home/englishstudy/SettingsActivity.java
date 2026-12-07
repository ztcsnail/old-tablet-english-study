package com.home.englishstudy;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

public class SettingsActivity extends Activity {
    private ConfigStore cfg;
    private EditText etKey, etBaseUrl, etChatModel, etTtsModel, etVoice, etProxyHost, etProxyPort;
    private EditText etFallbackKey, etFallbackUrl, etFallbackModel;
    private CheckBox cbProxy, cbAutoPlay, cbPreferChina, cbAutoStop;
    private TextView tvTestResult;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        cfg = new ConfigStore(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#F8F6F1"));
        root.setPadding(dp(28), dp(24), dp(28), dp(24));

        // Top bar
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        Button btnBack = makePillButton("← 返回学习", "#E7ECE9", "#2C302E");
        btnBack.setOnClickListener(v -> finish());
        top.addView(btnBack);

        TextView title = new TextView(this);
        title.setText("学习机设置");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(Color.parseColor("#25362E"));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = dp(18);
        top.addView(title, tlp);

        Button btnSave = makePillButton("保存配置", "#4F8A6E", "#FFFFFF");
        btnSave.setOnClickListener(v -> {
            saveFields();
            Toast.makeText(this, "配置已保存", Toast.LENGTH_SHORT).show();
        });
        top.addView(btnSave);
        root.addView(top);

        ScrollView scroll = new ScrollView(this);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        slp.topMargin = dp(16);

        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(20), dp(20), dp(20));
        form.setBackground(makeCardBg("#FFFFFF", 18));

        etKey = addInput(form, "Gemini API Key", cfg.getApiKey(), true);
        etBaseUrl = addInput(form, "接口地址 (Base URL，默认谷歌官方，也可填反代域名)", cfg.getBaseUrl(), false);
        etChatModel = addInput(form, "对话与纠错模型", cfg.getChatModel(), false);
        etTtsModel = addInput(form, "真人朗读 TTS 模型", cfg.getTtsModel(), false);
        etVoice = addInput(form, "朗读音色 (Aoede / Kore / Puck / Charon)", cfg.getVoiceName(), false);

        TextView fbTitle = new TextView(this);
        fbTitle.setText("国内免梯子语音 API（推荐阿里云百炼 qwen3.8-omni-flash，与谷歌双向自动容灾）");
        fbTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        fbTitle.setTypeface(null, Typeface.BOLD);
        fbTitle.setTextColor(Color.parseColor("#4F8A6E"));
        LinearLayout.LayoutParams fbtLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        fbtLp.topMargin = dp(18);
        form.addView(fbTitle, fbtLp);

        etFallbackKey = addInput(form, "阿里云百炼 / DeepSeek API Key（sk-...）", cfg.getFallbackApiKey(), true);
        etFallbackUrl = addInput(form, "国内接口地址（百炼默认 https://dashscope.aliyuncs.com/compatible-mode）", cfg.getFallbackBaseUrl(), false);
        etFallbackModel = addInput(form, "国内模型名（语音直连填 qwen3.8-omni-flash，纯文字填 deepseek-chat）", cfg.getFallbackModel(), false);

        cbPreferChina = new CheckBox(this);
        cbPreferChina.setText("优先使用国内免梯子 API（勾选后无需开 Clash 梯子即可直接说话、纠错、朗读）");
        cbPreferChina.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        cbPreferChina.setTextColor(Color.parseColor("#2E6A4F"));
        cbPreferChina.setChecked(cfg.isPreferChinaApi());
        LinearLayout.LayoutParams pcLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        pcLp.topMargin = dp(10);
        form.addView(cbPreferChina, pcLp);

        cbAutoPlay = new CheckBox(this);
        cbAutoPlay.setText("翻译/纠错完成后自动朗读英文");
        cbAutoPlay.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        cbAutoPlay.setTextColor(Color.parseColor("#2C302E"));
        cbAutoPlay.setChecked(cfg.isAutoPlay());
        LinearLayout.LayoutParams cblp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cblp.topMargin = dp(14);
        form.addView(cbAutoPlay, cblp);

        cbAutoStop = new CheckBox(this);
        cbAutoStop.setText("说完话停顿约 1.8 秒自动结束录音（省去再点一次）");
        cbAutoStop.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        cbAutoStop.setTextColor(Color.parseColor("#2C302E"));
        cbAutoStop.setChecked(cfg.isAutoStopSilence());
        form.addView(cbAutoStop, cblp);

        cbProxy = new CheckBox(this);
        cbProxy.setText("启用 HTTP 代理（已装 Clash 时请保持关闭，勿勾选）");
        cbProxy.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        cbProxy.setTextColor(Color.parseColor("#2C302E"));
        cbProxy.setChecked(cfg.isUseProxy());
        form.addView(cbProxy, cblp);

        LinearLayout proxyRow = new LinearLayout(this);
        proxyRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams prlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        prlp.topMargin = dp(8);
        etProxyHost = makeEditText("代理 IP，如 192.168.1.10", cfg.getProxyHost(), false);
        etProxyPort = makeEditText("端口，如 7897", String.valueOf(cfg.getProxyPort()), false);
        etProxyPort.setInputType(InputType.TYPE_CLASS_NUMBER);
        proxyRow.addView(etProxyHost, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 2f));
        LinearLayout.LayoutParams portLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        portLp.leftMargin = dp(12);
        proxyRow.addView(etProxyPort, portLp);
        form.addView(proxyRow, prlp);

        // Test connection button
        LinearLayout actionRow = new LinearLayout(this);
        actionRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams arlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        arlp.topMargin = dp(20);
        Button btnTest = makePillButton("测试 Gemini 连接", "#3A7CA5", "#FFFFFF");
        btnTest.setOnClickListener(v -> runTest());
        actionRow.addView(btnTest);

        tvTestResult = new TextView(this);
        tvTestResult.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tvTestResult.setTextColor(Color.parseColor("#555555"));
        LinearLayout.LayoutParams trlp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        trlp.leftMargin = dp(16);
        trlp.gravity = Gravity.CENTER_VERTICAL;
        actionRow.addView(tvTestResult, trlp);
        form.addView(actionRow, arlp);

        // Divider + System maintenance
        View div = new View(this);
        div.setBackgroundColor(Color.parseColor("#E6E2D8"));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1));
        dlp.topMargin = dp(24);
        dlp.bottomMargin = dp(16);
        form.addView(div, dlp);

        TextView sysTitle = new TextView(this);
        sysTitle.setText("平板维护入口");
        sysTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        sysTitle.setTypeface(null, Typeface.BOLD);
        sysTitle.setTextColor(Color.parseColor("#6B726E"));
        form.addView(sysTitle);

        LinearLayout sysRow = new LinearLayout(this);
        sysRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams srlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        srlp.topMargin = dp(12);

        Button btnSys = makePillButton("打开系统设置 (Wi-Fi/音量)", "#EFECE4", "#2C302E");
        btnSys.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_SETTINGS)));
        sysRow.addView(btnSys);

        Button btnHome = makePillButton("切换默认桌面", "#EFECE4", "#2C302E");
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hlp.leftMargin = dp(12);
        btnHome.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_HOME_SETTINGS)));
        sysRow.addView(btnHome, hlp);

        Button btnClash = makePillButton("打开网络代理 (Clash)", "#E3F1FA", "#1D4E73");
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        clp.leftMargin = dp(12);
        btnClash.setOnClickListener(v -> {
            Intent ci = getPackageManager().getLaunchIntentForPackage("com.github.metacubex.clash.meta");
            if (ci != null) {
                startActivity(ci);
            } else {
                Toast.makeText(this, "未检测到 Clash Meta 应用", Toast.LENGTH_SHORT).show();
            }
        });
        sysRow.addView(btnClash, clp);
        form.addView(sysRow, srlp);

        scroll.addView(form);
        root.addView(scroll, slp);
        setContentView(root);
    }

    private void saveFields() {
        int port = 7897;
        try {
            port = Integer.parseInt(etProxyPort.getText().toString().trim());
        } catch (Exception ignored) {
        }
        cfg.save(
                etKey.getText().toString(),
                etBaseUrl.getText().toString(),
                etChatModel.getText().toString(),
                etTtsModel.getText().toString(),
                etVoice.getText().toString(),
                cbProxy.isChecked(),
                etProxyHost.getText().toString(),
                port,
                cbAutoPlay.isChecked(),
                etFallbackKey.getText().toString(),
                etFallbackUrl.getText().toString(),
                etFallbackModel.getText().toString(),
                cbPreferChina.isChecked(),
                cbAutoStop.isChecked()
        );
    }

    private void runTest() {
        saveFields();
        tvTestResult.setTextColor(Color.parseColor("#555555"));
        tvTestResult.setText("正在测试连接...");
        new Thread(() -> {
            try {
                String res = new GeminiClient(cfg).testConnection();
                runOnUiThread(() -> {
                    tvTestResult.setTextColor(Color.parseColor("#2E7D32"));
                    tvTestResult.setText(res);
                });
            } catch (Exception e) {
                String msg = e.getMessage();
                runOnUiThread(() -> {
                    tvTestResult.setTextColor(Color.parseColor("#C62828"));
                    tvTestResult.setText("连接失败：" + msg);
                });
            }
        }).start();
    }

    private EditText addInput(LinearLayout parent, String label, String val, boolean password) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tv.setTextColor(Color.parseColor("#5A6560"));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(12);
        parent.addView(tv, lp);

        EditText et = makeEditText("", val, password);
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        elp.topMargin = dp(4);
        parent.addView(et, elp);
        return et;
    }

    private EditText makeEditText(String hint, String val, boolean password) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setText(val);
        et.setSingleLine(true);
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        et.setTextColor(Color.parseColor("#222222"));
        et.setPadding(dp(14), dp(10), dp(14), dp(10));
        et.setBackground(makeCardBg("#F4F2EC", 10));
        if (password) {
            et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        }
        return et;
    }

    private Button makePillButton(String text, String bgHex, String fgHex) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        b.setTextColor(Color.parseColor(fgHex));
        b.setPadding(dp(18), dp(10), dp(18), dp(10));
        b.setBackground(makeCardBg(bgHex, 24));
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
