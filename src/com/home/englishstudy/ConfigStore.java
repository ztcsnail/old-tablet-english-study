package com.home.englishstudy;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONObject;
import java.io.File;
import java.io.FileInputStream;
import java.nio.charset.StandardCharsets;

public class ConfigStore {
    private static final String PREF = "english_study_cfg";
    public static final String DEFAULT_BASE_URL = "https://generativelanguage.googleapis.com";
    public static final String DEFAULT_CHAT_MODEL = "gemini-3.5-flash-lite";
    public static final String DEFAULT_TTS_MODEL = "gemini-2.5-flash-preview-tts";
    public static final String DEFAULT_VOICE = "Aoede";
    public static final String DEFAULT_FALLBACK_URL = "https://dashscope.aliyuncs.com/compatible-mode";
    public static final String DEFAULT_FALLBACK_MODEL = "qwen3.8-omni-flash";

    private final SharedPreferences sp;
    private final Context ctx;

    public ConfigStore(Context context) {
        this.ctx = context.getApplicationContext();
        this.sp = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE);
        importProvisionFileIfPresent();
    }

    /**
     * Allows one-time provisioning via adb push to app's private files dir (provision.json),
     * then immediately deletes the plain file after importing into SharedPreferences.
     */
    private void importProvisionFileIfPresent() {
        try {
            File f = new File(ctx.getFilesDir(), "provision.json");
            if (!f.exists() || !f.isFile()) return;
            byte[] buf = new byte[(int) f.length()];
            try (FileInputStream fis = new FileInputStream(f)) {
                int n = fis.read(buf);
                if (n <= 0) return;
            }
            JSONObject obj = new JSONObject(new String(buf, StandardCharsets.UTF_8));
            SharedPreferences.Editor ed = sp.edit();
            if (obj.has("apiKey")) ed.putString("apiKey", obj.optString("apiKey", "").trim());
            if (obj.has("baseUrl")) ed.putString("baseUrl", obj.optString("baseUrl", DEFAULT_BASE_URL).trim());
            if (obj.has("chatModel")) ed.putString("chatModel", obj.optString("chatModel", DEFAULT_CHAT_MODEL).trim());
            if (obj.has("ttsModel")) ed.putString("ttsModel", obj.optString("ttsModel", DEFAULT_TTS_MODEL).trim());
            if (obj.has("voiceName")) ed.putString("voiceName", obj.optString("voiceName", DEFAULT_VOICE).trim());
            if (obj.has("useProxy")) ed.putBoolean("useProxy", obj.optBoolean("useProxy", false));
            if (obj.has("proxyHost")) ed.putString("proxyHost", obj.optString("proxyHost", "").trim());
            if (obj.has("proxyPort")) ed.putInt("proxyPort", obj.optInt("proxyPort", 7897));
            if (obj.has("fallbackApiKey")) ed.putString("fallbackApiKey", obj.optString("fallbackApiKey", "").trim());
            if (obj.has("fallbackBaseUrl")) ed.putString("fallbackBaseUrl", obj.optString("fallbackBaseUrl", DEFAULT_FALLBACK_URL).trim());
            if (obj.has("fallbackModel")) ed.putString("fallbackModel", obj.optString("fallbackModel", DEFAULT_FALLBACK_MODEL).trim());
            if (obj.has("preferChinaApi")) ed.putBoolean("preferChinaApi", obj.optBoolean("preferChinaApi", false));
            ed.apply();
            f.delete();
        } catch (Exception ignored) {
        }
    }

    public String getApiKey() {
        return sp.getString("apiKey", "").trim();
    }

    public String getBaseUrl() {
        String u = sp.getString("baseUrl", DEFAULT_BASE_URL).trim();
        if (u.isEmpty()) return DEFAULT_BASE_URL;
        while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
        return u;
    }

    public String getChatModel() {
        String m = sp.getString("chatModel", DEFAULT_CHAT_MODEL).trim();
        return m.isEmpty() ? DEFAULT_CHAT_MODEL : m;
    }

    public String getTtsModel() {
        String m = sp.getString("ttsModel", DEFAULT_TTS_MODEL).trim();
        return m.isEmpty() ? DEFAULT_TTS_MODEL : m;
    }

    public String getVoiceName() {
        String v = sp.getString("voiceName", DEFAULT_VOICE).trim();
        return v.isEmpty() ? DEFAULT_VOICE : v;
    }

    public boolean isUseProxy() {
        return sp.getBoolean("useProxy", false);
    }

    public String getProxyHost() {
        return sp.getString("proxyHost", "").trim();
    }

    public int getProxyPort() {
        return sp.getInt("proxyPort", 7897);
    }

    public boolean isAutoPlay() {
        return sp.getBoolean("autoPlay", true);
    }

    public String getFallbackApiKey() {
        return sp.getString("fallbackApiKey", "").trim();
    }

    public String getFallbackBaseUrl() {
        String u = sp.getString("fallbackBaseUrl", DEFAULT_FALLBACK_URL).trim();
        if (u.isEmpty()) return DEFAULT_FALLBACK_URL;
        while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
        return u;
    }

    public String getFallbackModel() {
        String m = sp.getString("fallbackModel", DEFAULT_FALLBACK_MODEL).trim();
        return m.isEmpty() ? DEFAULT_FALLBACK_MODEL : m;
    }

    public boolean isPreferChinaApi() {
        return sp.getBoolean("preferChinaApi", false);
    }

    public boolean isAutoStopSilence() {
        return sp.getBoolean("autoStopSilence", true);
    }

    public void save(String apiKey, String baseUrl, String chatModel, String ttsModel,
                     String voiceName, boolean useProxy, String proxyHost, int proxyPort, boolean autoPlay,
                     String fallbackApiKey, String fallbackBaseUrl, String fallbackModel, boolean preferChinaApi,
                     boolean autoStopSilence) {
        sp.edit()
            .putString("apiKey", apiKey == null ? "" : apiKey.trim())
            .putString("baseUrl", (baseUrl == null || baseUrl.trim().isEmpty()) ? DEFAULT_BASE_URL : baseUrl.trim())
            .putString("chatModel", (chatModel == null || chatModel.trim().isEmpty()) ? DEFAULT_CHAT_MODEL : chatModel.trim())
            .putString("ttsModel", (ttsModel == null || ttsModel.trim().isEmpty()) ? DEFAULT_TTS_MODEL : ttsModel.trim())
            .putString("voiceName", (voiceName == null || voiceName.trim().isEmpty()) ? DEFAULT_VOICE : voiceName.trim())
            .putBoolean("useProxy", useProxy)
            .putString("proxyHost", proxyHost == null ? "" : proxyHost.trim())
            .putInt("proxyPort", proxyPort <= 0 ? 7897 : proxyPort)
            .putBoolean("autoPlay", autoPlay)
            .putString("fallbackApiKey", fallbackApiKey == null ? "" : fallbackApiKey.trim())
            .putString("fallbackBaseUrl", (fallbackBaseUrl == null || fallbackBaseUrl.trim().isEmpty()) ? DEFAULT_FALLBACK_URL : fallbackBaseUrl.trim())
            .putString("fallbackModel", (fallbackModel == null || fallbackModel.trim().isEmpty()) ? DEFAULT_FALLBACK_MODEL : fallbackModel.trim())
            .putBoolean("preferChinaApi", preferChinaApi)
            .putBoolean("autoStopSilence", autoStopSilence)
            .apply();
    }
}
