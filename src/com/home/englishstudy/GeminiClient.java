package com.home.englishstudy;

import android.util.Base64;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

public class GeminiClient {

    public static class StudyResult {
        public String mode;         // "zh2en", "en_fix", "shadow"
        public String userText;     // What user said (transcribed or typed)
        public String englishText;  // Best natural English sentence
        public String altEnglish;   // Alternative expression (optional)
        public String feedback;     // Friendly Chinese explanation / correction
    }

    private final ConfigStore cfg;
    private boolean cancelled;
    private HttpURLConnection connection;

    public void cancel() {
        HttpURLConnection pending;
        synchronized (this) {
            cancelled = true;
            pending = connection;
        }
        // Disconnect off the UI thread because a transport may be blocked in I/O.
        if (pending != null) new Thread(pending::disconnect, "CancelStudyHttp").start();
    }

    private synchronized void checkCancelled() throws java.io.InterruptedIOException {
        if (cancelled) throw new java.io.InterruptedIOException("请求已取消");
    }

    private synchronized void track(HttpURLConnection conn) throws java.io.InterruptedIOException {
        checkCancelled();
        connection = conn;
    }

    private void close(HttpURLConnection conn) {
        synchronized (this) {
            if (connection == conn) connection = null;
        }
        conn.disconnect();
    }


    public GeminiClient(ConfigStore cfg) {
        this.cfg = cfg;
    }

    public String testConnection() throws Exception {
        String key = cfg.getApiKey();
        if (key.isEmpty()) throw new Exception("请先填写 Gemini API Key");
        JSONObject body = new JSONObject();
        JSONArray contents = new JSONArray();
        JSONObject content = new JSONObject();
        JSONArray parts = new JSONArray();
        parts.put(new JSONObject().put("text", "Reply with OK only."));
        content.put("parts", parts);
        contents.put(content);
        body.put("contents", contents);

        String url = cfg.getBaseUrl() + "/v1beta/models/" + cfg.getChatModel() + ":generateContent";
        String resp = postJson(url, body.toString(), 20000);
        String text = extractText(resp);
        return text.isEmpty() ? "连接成功" : ("连接成功：" + text.trim());
    }

    public StudyResult analyzeAudio(File audioFile, String targetEnglishForShadowing) throws Exception {
        return analyzeAudio(audioFile, targetEnglishForShadowing, null);
    }

    public StudyResult analyzeAudio(File audioFile, String targetEnglishForShadowing, String chatHistory) throws Exception {
        byte[] bytes = readAllBytes(audioFile);
        String b64 = Base64.encodeToString(bytes, Base64.NO_WRAP);

        String prompt;
        if (chatHistory != null && !chatHistory.trim().isEmpty()) {
            prompt = "你正在和一位成人学习者进行简短、自然的日常美式英语情景对话。\n" +
                    "之前的对话记录：\n" + chatHistory + "\n\n" +
                    "请仔细听用户刚刚说的语音：\n" +
                    "- 如实转写用户说的话（中文或英文）到 user_text；\n" +
                    "- 在 english_text 用 1-2 句地道、简短、自然的日常美式英语接着聊下去（顺着场景自然回应并引导下一句）；\n" +
                    "- 在 alt_english 写上 english_text 的简洁中文翻译；\n" +
                    "- 在 feedback 用简明温柔的中文：先点评/纠错用户刚才说的英文（如果用户说中文则告诉她刚才那句用英文怎么说更地道），控制在110字以内。\n" +
                    "请只输出严格合法的 JSON：\n" +
                    "{\"mode\":\"chat\",\"user_text\":\"...\",\"english_text\":\"...\",\"alt_english\":\"（这里填english_text的中文意思）\",\"feedback\":\"...\"}";
        } else if (targetEnglishForShadowing != null && !targetEnglishForShadowing.trim().isEmpty()) {
            prompt = "你是一位温柔、专业的美式英语口语私教。用户正在跟读下面这句目标英文：\n" +
                    "目标句：" + targetEnglishForShadowing + "\n\n" +
                    "请仔细听用户的录音，输出严格合法的 JSON（不要输出其他多余文字）：\n" +
                    "{\n" +
                    "  \"mode\": \"shadow\",\n" +
                    "  \"user_text\": \"把你听到的用户实际读出的英文如实转写出来\",\n" +
                    "  \"english_text\": \"" + escapeJson(targetEnglishForShadowing) + "\",\n" +
                    "  \"alt_english\": \"可给一个更自然连读或重音标注意示，例如用大写标重音\",\n" +
                    "  \"feedback\": \"用简明温柔的中文点评：先给星级(如★★★★☆)，再具体指出发音、重音、漏词或语法问题，并给一句鼓励（控制在120字以内）。\"\n" +
                    "}";
        } else {
            prompt = "你是一位温柔、专业的美式英语口语私教，帮一位成人学习者练日常实用英语。\n" +
                    "请仔细听用户的录音：\n" +
                    "1. 如果用户说的是中文（或中英夹杂）：把中文如实转写到 user_text，在 english_text 给出最地道、自然的日常美式英文口语表达，在 alt_english 给 1 个简洁备选说法，在 feedback 用简明中文解释关键短语/为什么这样说（100字以内）。mode 填 \"zh2en\"。\n" +
                    "2. 如果用户直接说的是英文：把听到的英文如实转写到 user_text，检查语法、用词、发音和地道程度；在 english_text 给出修改后最地道的美式英文（如果已经很地道就保留原句），在 alt_english 给 1 个更地道的表达，在 feedback 用简明中文指出哪里有错或可以更自然（120字以内）。mode 填 \"en_fix\"。\n" +
                    "如果听不清或没有说话，user_text 填\"（未听清）\"，feedback 提示再说一次。\n" +
                    "请只输出严格合法的 JSON：\n" +
                    "{\"mode\":\"zh2en|en_fix\",\"user_text\":\"...\",\"english_text\":\"...\",\"alt_english\":\"...\",\"feedback\":\"...\"}";
        }

        JSONArray parts = new JSONArray();
        parts.put(new JSONObject().put("text", prompt));
        parts.put(new JSONObject().put("inlineData", new JSONObject()
                .put("mimeType", "audio/wav")
                .put("data", b64)));

        boolean hasChina = !cfg.getFallbackApiKey().isEmpty();
        boolean preferChina = cfg.isPreferChinaApi() && hasChina;

        if (preferChina) {
            try {
                return callChinaAudioApi(b64, prompt, targetEnglishForShadowing, false);
            } catch (Exception chinaErr) {
                checkCancelled();
                if (!cfg.getApiKey().isEmpty()) {
                    return callStudyModel(parts, targetEnglishForShadowing);
                }
                throw chinaErr;
            }
        } else {
            try {
                return callStudyModel(parts, targetEnglishForShadowing);
            } catch (Exception geminiErr) {
                checkCancelled();
                if (hasChina) {
                    return callChinaAudioApi(b64, prompt, targetEnglishForShadowing, true);
                }
                throw geminiErr;
            }
        }
    }

    public StudyResult analyzeText(String inputText, String targetEnglishForShadowing) throws Exception {
        return analyzeText(inputText, targetEnglishForShadowing, null);
    }

    public StudyResult analyzeText(String inputText, String targetEnglishForShadowing, String chatHistory) throws Exception {
        String prompt;
        if (chatHistory != null && !chatHistory.trim().isEmpty()) {
            prompt = "你正在和一位成人学习者进行简短、自然的日常美式英语情景对话。\n" +
                    "之前的对话记录：\n" + chatHistory + "\n\n" +
                    "用户刚刚输入了：" + inputText + "\n" +
                    "- 在 english_text 用 1-2 句地道、简短、自然的日常美式英语接着聊下去；\n" +
                    "- 在 alt_english 写上 english_text 的简洁中文意思；\n" +
                    "- 在 feedback 用简明中文点评/纠错用户刚才的表达（如果用户说中文则教她怎么用英文说），110字以内。\n" +
                    "请只输出严格合法的 JSON：\n" +
                    "{\"mode\":\"chat\",\"user_text\":\"" + escapeJson(inputText) + "\",\"english_text\":\"...\",\"alt_english\":\"（这里填english_text的中文意思）\",\"feedback\":\"...\"}";
        } else if (targetEnglishForShadowing != null && !targetEnglishForShadowing.trim().isEmpty()) {
            prompt = "你是一位温柔、专业的美式英语私教。参考句：" + targetEnglishForShadowing + "\n" +
                    "用户输入了：" + inputText + "\n" +
                    "请对比参考句帮用户纠错，并只输出严格合法的 JSON：\n" +
                    "{\"mode\":\"shadow\",\"user_text\":\"" + escapeJson(inputText) + "\",\"english_text\":\"" + escapeJson(targetEnglishForShadowing) + "\",\"alt_english\":\"备选地道表达\",\"feedback\":\"简明中文纠错说明（100字内）\"}";
        } else {
            prompt = "你是一位温柔、专业的美式英语私教，帮一位成人学习者练日常实用英语。\n" +
                    "用户输入了：" + inputText + "\n" +
                    "1. 如果输入主要是中文：给出最地道日常美式英文(english_text)、1个备选说法(alt_english)、简明中文解析(feedback，100字内)，mode 填 \"zh2en\"。\n" +
                    "2. 如果输入主要是英文：帮她纠错并润色成地道美式英文(english_text)、1个备选说法(alt_english)、简明中文指出语法或用词问题(feedback，120字内)，mode 填 \"en_fix\"。\n" +
                    "请只输出严格合法的 JSON：\n" +
                    "{\"mode\":\"zh2en|en_fix\",\"user_text\":\"" + escapeJson(inputText) + "\",\"english_text\":\"...\",\"alt_english\":\"...\",\"feedback\":\"...\"}";
        }

        JSONArray parts = new JSONArray();
        parts.put(new JSONObject().put("text", prompt));
        boolean hasChina = !cfg.getFallbackApiKey().isEmpty();
        boolean preferChina = cfg.isPreferChinaApi() && hasChina;
        if (preferChina) {
            try {
                return callOpenAiCompatibleFallback(prompt, targetEnglishForShadowing, false);
            } catch (Exception chinaErr) {
                checkCancelled();
                if (!cfg.getApiKey().isEmpty()) {
                    return callStudyModel(parts, targetEnglishForShadowing);
                }
                throw chinaErr;
            }
        } else {
            try {
                return callStudyModel(parts, targetEnglishForShadowing);
            } catch (Exception primaryErr) {
                checkCancelled();
                if (hasChina) {
                    return callOpenAiCompatibleFallback(prompt, targetEnglishForShadowing, true);
                }
                throw primaryErr;
            }
        }
    }

    public StudyResult startRoleplayTurn(String seedEnglish) throws Exception {
        String prompt = "用户刚刚学了这句英文：\"" + escapeJson(seedEnglish) + "\"。\n" +
                "请你自然扮演对话中的另一方（例如店员、服务员、朋友或同事），直接用 1-2 句简短地道的美式英语自然回应这句话，开启轻松的口语小对话。\n" +
                "请只输出严格合法的 JSON：\n" +
                "{\"mode\":\"chat\",\"user_text\":\"" + escapeJson(seedEnglish) + "\",\"english_text\":\"你的英文自然回应\",\"alt_english\":\"你的回应的简洁中文意思\",\"feedback\":\"小提示：你可以试着用英文回答这个问题，直接点下方按钮开口说就行。\"}";
        JSONArray parts = new JSONArray();
        parts.put(new JSONObject().put("text", prompt));
        boolean hasChina = !cfg.getFallbackApiKey().isEmpty();
        boolean preferChina = cfg.isPreferChinaApi() && hasChina;
        if (preferChina) {
            try {
                return callOpenAiCompatibleFallback(prompt, seedEnglish, false);
            } catch (Exception chinaErr) {
                checkCancelled();
                if (!cfg.getApiKey().isEmpty()) return callStudyModel(parts, seedEnglish);
                throw chinaErr;
            }
        } else {
            try {
                return callStudyModel(parts, seedEnglish);
            } catch (Exception primaryErr) {
                checkCancelled();
                if (hasChina) return callOpenAiCompatibleFallback(prompt, seedEnglish, true);
                throw primaryErr;
            }
        }
    }

    public String breakdownSentence(String englishSentence) throws Exception {
        String prompt = "请用清晰简洁的中文拆解这句英文的重点词汇和地道搭配，方便成人学习者记忆：\n" +
                "句子：" + englishSentence + "\n\n" +
                "请按下面格式输出纯文本（不要用 Markdown 星号，控制在 260 字以内）：\n" +
                "1. 核心词/搭配（2~4个）：词组 [简要读音/重音提示] — 中文意思\n" +
                "2. 举一反三例句（1~2句）：英文 + 中文意思\n" +
                "3. 发音连读小贴士（1句）";

        boolean hasChina = !cfg.getFallbackApiKey().isEmpty();
        boolean preferChina = cfg.isPreferChinaApi() && hasChina;
        if (preferChina) {
            try {
                return callChinaPlainText(prompt);
            } catch (Exception e) {
                checkCancelled();
                if (!cfg.getApiKey().isEmpty()) return callGeminiPlainText(prompt);
                throw e;
            }
        } else {
            try {
                return callGeminiPlainText(prompt);
            } catch (Exception e) {
                checkCancelled();
                if (hasChina) return callChinaPlainText(prompt);
                throw e;
            }
        }
    }

    private String callGeminiPlainText(String prompt) throws Exception {
        if (cfg.getApiKey().isEmpty()) throw new Exception("Gemini API Key 为空");
        JSONObject body = new JSONObject();
        JSONArray contents = new JSONArray();
        JSONArray parts = new JSONArray();
        parts.put(new JSONObject().put("text", prompt));
        contents.put(new JSONObject().put("role", "user").put("parts", parts));
        body.put("contents", contents);
        body.put("generationConfig", new JSONObject().put("temperature", 0.3));
        String url = cfg.getBaseUrl() + "/v1beta/models/" + cfg.getChatModel() + ":generateContent";
        return extractText(postJson(url, body.toString(), 20000)).trim();
    }

    private String callChinaPlainText(String prompt) throws Exception {
        JSONObject body = new JSONObject();
        body.put("model", cfg.getFallbackModel());
        body.put("enable_thinking", false);
        body.put("temperature", 0.3);
        JSONArray msgs = new JSONArray();
        msgs.put(new JSONObject().put("role", "user").put("content", prompt));
        body.put("messages", msgs);
        String base = cfg.getFallbackBaseUrl();
        String urlStr = base.endsWith("/v1") ? (base + "/chat/completions") : (base + "/v1/chat/completions");
        URL url = new URL(urlStr);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        try {
            track(conn);
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(22000);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            conn.setRequestProperty("Authorization", "Bearer " + cfg.getFallbackApiKey());
            try (OutputStream os = conn.getOutputStream()) {
                os.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }
            int code = conn.getResponseCode();
            InputStream is = (code >= 200 && code < 300) ? conn.getInputStream() : conn.getErrorStream();
            String resp = readStream(is);
            if (code < 200 || code >= 300) throw new Exception("HTTP " + code);
            JSONObject root = new JSONObject(resp);
            return root.getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content").trim();
        } finally {
            close(conn);
        }
    }

    private StudyResult callChinaAudioApi(String wavBase64, String prompt, String fallbackEnglish, boolean isFallback) throws Exception {
        JSONObject body = new JSONObject();
        body.put("model", cfg.getFallbackModel());
        body.put("enable_thinking", false);
        body.put("temperature", 0.4);

        JSONArray contentArr = new JSONArray();
        contentArr.put(new JSONObject()
                .put("type", "input_audio")
                .put("input_audio", new JSONObject()
                        .put("data", "data:audio/wav;base64," + wavBase64)
                        .put("format", "wav")));
        contentArr.put(new JSONObject().put("type", "text").put("text", prompt));

        JSONArray msgs = new JSONArray();
        msgs.put(new JSONObject().put("role", "user").put("content", contentArr));
        body.put("messages", msgs);

        return executeOpenAiCompatible(body, fallbackEnglish, isFallback);
    }

    private StudyResult callOpenAiCompatibleFallback(String prompt, String fallbackEnglish, boolean isFallback) throws Exception {
        JSONObject body = new JSONObject();
        body.put("model", cfg.getFallbackModel());
        body.put("enable_thinking", false);
        body.put("temperature", 0.4);
        JSONArray msgs = new JSONArray();
        msgs.put(new JSONObject().put("role", "user").put("content", prompt));
        body.put("messages", msgs);
        return executeOpenAiCompatible(body, fallbackEnglish, isFallback);
    }

    private StudyResult executeOpenAiCompatible(JSONObject body, String fallbackEnglish, boolean isFallback) throws Exception {
        String base = cfg.getFallbackBaseUrl();
        String urlStr = base.endsWith("/v1") ? (base + "/chat/completions") : (base + "/v1/chat/completions");
        URL url = new URL(urlStr);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        try {
            track(conn);
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(25000);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            conn.setRequestProperty("Authorization", "Bearer " + cfg.getFallbackApiKey());
            try (OutputStream os = conn.getOutputStream()) {
                os.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }
            int code = conn.getResponseCode();
            InputStream is = (code >= 200 && code < 300) ? conn.getInputStream() : conn.getErrorStream();
            String resp = readStream(is);
            if (code < 200 || code >= 300) {
                throw new Exception("国内 API 失败 HTTP " + code + ": " + resp);
            }
            JSONObject root = new JSONObject(resp);
            String content = root.getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content");
            JSONObject json = parseJsonObject(content);
            StudyResult res = new StudyResult();
            res.mode = json.optString("mode", "zh2en");
            res.userText = json.optString("user_text", "");
            res.englishText = json.optString("english_text", fallbackEnglish != null ? fallbackEnglish : "");
            res.altEnglish = extractAltEnglish(json);
            String fb = json.optString("feedback", "");
            if (isFallback) {
                res.feedback = fb.isEmpty() ? "（已自动切换至国内 API）" : (fb + "\n（已自动切换至国内 API）");
            } else {
                res.feedback = fb;
            }
            return res;
        } finally {
            close(conn);
        }
    }

    private StudyResult callStudyModel(JSONArray parts, String fallbackEnglish) throws Exception {
        if (cfg.getApiKey().isEmpty()) {
            throw new Exception("请先点击右上角「设置」填写 Gemini API Key");
        }
        JSONObject body = new JSONObject();
        JSONArray contents = new JSONArray();
        contents.put(new JSONObject().put("role", "user").put("parts", parts));
        body.put("contents", contents);
        body.put("generationConfig", new JSONObject()
                .put("temperature", 0.4)
                .put("responseMimeType", "application/json"));

        String url = cfg.getBaseUrl() + "/v1beta/models/" + cfg.getChatModel() + ":generateContent";
        String resp = postJson(url, body.toString(), 22000);
        String rawText = extractText(resp);
        JSONObject json = parseJsonObject(rawText);

        StudyResult res = new StudyResult();
        res.mode = json.optString("mode", "zh2en");
        res.userText = json.optString("user_text", "");
        res.englishText = json.optString("english_text", fallbackEnglish != null ? fallbackEnglish : "");
        res.altEnglish = extractAltEnglish(json);
        res.feedback = json.optString("feedback", "");
        return res;
    }

    private String extractAltEnglish(JSONObject json) {
        Object v = json.opt("alt_english");
        if (v instanceof JSONArray) {
            JSONArray arr = (JSONArray) v;
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < arr.length(); i++) {
                String s = arr.optString(i, "").trim();
                if (!s.isEmpty()) {
                    if (sb.length() > 0) sb.append(" / ");
                    sb.append(s);
                }
            }
            return sb.toString();
        }
        return json.optString("alt_english", "");
    }

    /**
     * Generates natural English audio using Gemini TTS; if Gemini TTS fails or network drops,
     * automatically falls back to direct China-accessible natural US English voice (Youdao TTS).
     */
    public File synthesizeEnglishToWav(String englishText, File outputWav) throws Exception {
        checkCancelled();
        File parent = outputWav.getParentFile();
        if (parent == null || (!parent.isDirectory() && !parent.mkdirs() && !parent.isDirectory())) {
            throw new java.io.IOException("无法创建朗读缓存目录");
        }
        File partial = File.createTempFile("tts_", ".part", parent);
        try {
            if (cfg.isPreferChinaApi() || cfg.getApiKey().isEmpty()) {
                synthesizeViaDirectFallbackTts(englishText, partial);
            } else {
                try {
                    synthesizeViaGeminiTts(englishText, partial);
                } catch (Exception geminiErr) {
                    checkCancelled();
                    synthesizeViaDirectFallbackTts(englishText, partial);
                }
            }
            synchronized (this) {
                checkCancelled();
                if (partial.length() == 0 || !partial.renameTo(outputWav)) {
                    throw new java.io.IOException("无法保存朗读音频");
                }
            }
            return outputWav;
        } finally {
            partial.delete();
        }
    }

    private File synthesizeViaDirectFallbackTts(String englishText, File outputFile) throws Exception {
        String encoded = URLEncoder.encode(englishText.trim(), "UTF-8");
        URL url = new URL("https://dict.youdao.com/dictvoice?audio=" + encoded + "&type=2");
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        try {
            track(conn);
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(20000);
            conn.setRequestProperty("User-Agent", "Mozilla/5.0");
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new Exception("备用朗读失败 HTTP " + code);
            }
            File parent = outputFile.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            try (InputStream is = conn.getInputStream(); FileOutputStream fos = new FileOutputStream(outputFile)) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = is.read(buf)) != -1) {
                    fos.write(buf, 0, n);
                }
            }
            return outputFile;
        } finally {
            close(conn);
        }
    }

    private File synthesizeViaGeminiTts(String englishText, File outputWav) throws Exception {
        if (cfg.getApiKey().isEmpty()) {
            throw new Exception("API Key 为空");
        }
        JSONObject body = new JSONObject();
        JSONArray contents = new JSONArray();
        JSONArray parts = new JSONArray();
        parts.put(new JSONObject().put("text", "Read the following English sentence clearly and naturally at a friendly conversational pace:\n" + englishText));
        contents.put(new JSONObject().put("parts", parts));
        body.put("contents", contents);

        JSONObject prebuilt = new JSONObject().put("voiceName", cfg.getVoiceName());
        JSONObject voiceCfg = new JSONObject().put("prebuiltVoiceConfig", prebuilt);
        JSONObject speechCfg = new JSONObject().put("voiceConfig", voiceCfg);
        JSONArray modalities = new JSONArray().put("AUDIO");
        JSONObject genCfg = new JSONObject()
                .put("responseModalities", modalities)
                .put("speechConfig", speechCfg);
        body.put("generationConfig", genCfg);

        String url = cfg.getBaseUrl() + "/v1beta/models/" + cfg.getTtsModel() + ":generateContent";
        String resp = postJson(url, body.toString(), 18000);

        JSONObject root = new JSONObject(resp);
        JSONArray cands = root.optJSONArray("candidates");
        if (cands == null || cands.length() == 0) throw new Exception("TTS 未返回音频");
        JSONObject c0 = cands.getJSONObject(0);
        JSONObject content = c0.getJSONObject("content");
        JSONArray respParts = content.getJSONArray("parts");
        for (int i = 0; i < respParts.length(); i++) {
            JSONObject p = respParts.getJSONObject(i);
            JSONObject inline = p.optJSONObject("inlineData");
            if (inline != null && inline.has("data")) {
                String mime = inline.optString("mimeType", "audio/L16;codec=pcm;rate=24000");
                byte[] audioBytes = Base64.decode(inline.getString("data"), Base64.DEFAULT);
                File parent = outputWav.getParentFile();
                if (parent != null && !parent.exists()) parent.mkdirs();

                if (mime.toLowerCase().contains("pcm") || mime.toLowerCase().contains("l16")) {
                    int rate = parseSampleRate(mime, 24000);
                    writePcmAsWav(audioBytes, rate, 1, 16, outputWav);
                } else {
                    try (FileOutputStream fos = new FileOutputStream(outputWav)) {
                        fos.write(audioBytes);
                    }
                }
                return outputWav;
            }
        }
        throw new Exception("TTS 响应中未找到音频数据");
    }

    private int parseSampleRate(String mime, int def) {
        try {
            int idx = mime.indexOf("rate=");
            if (idx >= 0) {
                String sub = mime.substring(idx + 5);
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < sub.length(); i++) {
                    char ch = sub.charAt(i);
                    if (Character.isDigit(ch)) sb.append(ch);
                    else break;
                }
                if (sb.length() > 0) return Integer.parseInt(sb.toString());
            }
        } catch (Exception ignored) {
        }
        return def;
    }

    private void writePcmAsWav(byte[] pcm, int sampleRate, int channels, int bitsPerSample, File outFile) throws Exception {
        int byteRate = sampleRate * channels * bitsPerSample / 8;
        int blockAlign = channels * bitsPerSample / 8;
        int dataSize = pcm.length;
        int chunkSize = 36 + dataSize;
        byte[] header = new byte[44];
        header[0] = 'R'; header[1] = 'I'; header[2] = 'F'; header[3] = 'F';
        putIntLE(header, 4, chunkSize);
        header[8] = 'W'; header[9] = 'A'; header[10] = 'V'; header[11] = 'E';
        header[12] = 'f'; header[13] = 'm'; header[14] = 't'; header[15] = ' ';
        putIntLE(header, 16, 16);
        putShortLE(header, 20, 1); // PCM
        putShortLE(header, 22, channels);
        putIntLE(header, 24, sampleRate);
        putIntLE(header, 28, byteRate);
        putShortLE(header, 32, blockAlign);
        putShortLE(header, 34, bitsPerSample);
        header[36] = 'd'; header[37] = 'a'; header[38] = 't'; header[39] = 'a';
        putIntLE(header, 40, dataSize);

        try (FileOutputStream fos = new FileOutputStream(outFile)) {
            fos.write(header);
            fos.write(pcm);
        }
    }

    private void putIntLE(byte[] b, int off, int v) {
        b[off] = (byte) (v & 0xff);
        b[off + 1] = (byte) ((v >> 8) & 0xff);
        b[off + 2] = (byte) ((v >> 16) & 0xff);
        b[off + 3] = (byte) ((v >> 24) & 0xff);
    }

    private void putShortLE(byte[] b, int off, int v) {
        b[off] = (byte) (v & 0xff);
        b[off + 1] = (byte) ((v >> 8) & 0xff);
    }

    private String postJson(String urlStr, String jsonBody, int timeoutMs) throws Exception {
        URL url = new URL(urlStr);
        HttpURLConnection conn;
        if (cfg.isUseProxy() && !cfg.getProxyHost().isEmpty()) {
            Proxy proxy = new Proxy(Proxy.Type.HTTP, new InetSocketAddress(cfg.getProxyHost(), cfg.getProxyPort()));
            conn = (HttpURLConnection) url.openConnection(proxy);
        } else {
            conn = (HttpURLConnection) url.openConnection();
        }
        try {
            track(conn);
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(timeoutMs);
            conn.setReadTimeout(timeoutMs);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            conn.setRequestProperty("x-goog-api-key", cfg.getApiKey());

            byte[] outBytes = jsonBody.getBytes(StandardCharsets.UTF_8);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(outBytes);
            }

            int code = conn.getResponseCode();
            InputStream is = (code >= 200 && code < 300) ? conn.getInputStream() : conn.getErrorStream();
            String resp = readStream(is);

            if (code < 200 || code >= 300) {
                String msg = resp;
                try {
                    JSONObject err = new JSONObject(resp).optJSONObject("error");
                    if (err != null) msg = err.optString("message", resp);
                } catch (Exception ignored) {
                }
                throw new Exception("HTTP " + code + ": " + msg);
            }
            return resp;
        } finally {
            close(conn);
        }
    }

    private String extractText(String resp) throws Exception {
        JSONObject root = new JSONObject(resp);
        JSONArray cands = root.optJSONArray("candidates");
        if (cands == null || cands.length() == 0) throw new Exception("模型未返回内容");
        JSONObject content = cands.getJSONObject(0).optJSONObject("content");
        if (content == null) throw new Exception("模型返回内容为空");
        JSONArray parts = content.optJSONArray("parts");
        if (parts == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.length(); i++) {
            String t = parts.getJSONObject(i).optString("text", "");
            if (!t.isEmpty()) sb.append(t);
        }
        return sb.toString();
    }

    private JSONObject parseJsonObject(String text) throws Exception {
        String s = text == null ? "" : text.trim();
        if (s.startsWith("```")) {
            int firstNl = s.indexOf('\n');
            if (firstNl > 0) s = s.substring(firstNl + 1);
            int lastFence = s.lastIndexOf("```");
            if (lastFence >= 0) s = s.substring(0, lastFence);
            s = s.trim();
        }
        int start = s.indexOf('{');
        int end = s.lastIndexOf('}');
        if (start >= 0 && end > start) {
            s = s.substring(start, end + 1);
        }
        return new JSONObject(s);
    }

    private String readStream(InputStream is) throws Exception {
        if (is == null) return "";
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = is.read(buf)) != -1) {
            baos.write(buf, 0, n);
        }
        is.close();
        return new String(baos.toByteArray(), StandardCharsets.UTF_8);
    }

    private byte[] readAllBytes(File f) throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (FileInputStream fis = new FileInputStream(f)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = fis.read(buf)) != -1) {
                baos.write(buf, 0, n);
            }
        }
        return baos.toByteArray();
    }

    private String escapeJson(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n");
    }
}
