# 英语手记 (Old Tablet English Study Machine)

把吃灰多年的旧安卓平板（比如 2014 款小米平板 1，32 位 ARMv7 + 2GB 内存 + Android 9），改造成一台**开机直达、零广告、零多余软件、拿起来就能开口练口语**的专属英语学习机。

- **极致轻量**：纯原生 Android Java（零第三方依赖），打包后 APK 仅 **57KB**，待机 **0% CPU**，2GB 老平板流畅不发热。
- **设为唯一桌面**：声明为系统 `HOME` Launcher，配合关闭锁屏与停用无关软件，按一下电源键直接亮屏进入学习界面。
- **完整口语闭环**：说中文秒出地道美式英文 + 自动真人朗读 + 自动存手记 + 静音自动停录 + 0.75x 慢速精听 + 跟读发音五星纠错 + 迷你情景对话 + 词句拆解 + 手记本磨耳朵连播 + Markdown 导出。
- **双 AI 引擎自动容灾**：支持 **Google Gemini**（`gemini-3.5-flash-lite` + `gemini-2.5-flash-preview-tts`）与 **阿里云百炼通义千问**（`qwen3.8-omni-flash`，国内免梯子直连）双向自动切换，朗读自带国内直连自然美音兜底。
- **专为老硬件避坑**：单线程非阻塞 PCM WAV 录音（`AudioRecord.READ_NON_BLOCKING`），彻底绕开老硬件 AAC 编码器兼容问题和旧版 Tegra 音频 HAL 死锁。

---

## 实机界面预览（小米平板 1 · LineageOS 16 / Android 9）

| 开机直达主界面 | 说中文秒出地道英文卡片 |
| :---: | :---: |
| <img src="screenshots/01_home.png" width="320" alt="主界面"> | <img src="screenshots/02_card.png" width="320" alt="对话卡片"> |

| 学习手记本与磨耳朵连播 | 双引擎自动容灾设置页 |
| :---: | :---: |
| <img src="screenshots/03_notebook.png" width="320" alt="手记本"> | <img src="screenshots/04_settings.png" width="320" alt="设置页"> |

---

## 快速安装（直接用 Release APK）

1. 在本仓库右侧 [Releases](../../releases) 下载最新的 `english-study-v1.1.apk`（57KB，支持 Android 8.0+ / SDK 26+，兼容 32 位 `armeabi-v7a` 和 64 位设备）。
2. 通过 `adb` 安装并授予权限：
   ```bash
   adb install -r english-study-v1.1.apk
   adb shell pm grant com.home.englishstudy android.permission.RECORD_AUDIO
   adb shell pm grant com.home.englishstudy android.permission.WRITE_EXTERNAL_STORAGE
   ```
3. （可选）设为平板**唯一默认桌面**、关闭锁屏，打造纯粹学习机：
   ```bash
   adb shell cmd package set-home-activity com.home.englishstudy/.MainActivity
   adb shell locksettings set-disabled true
   ```
4. 打开 App 右上角 **⚙ 设置**，填入任意一个 API Key 即可使用：
   - **国内免梯子推荐**：去阿里云百炼（通义千问官方 API 平台）获取 `sk-...` Key，填入“国内免梯子语音 API”并勾选“优先使用国内免梯子 API”（默认模型 `qwen3.8-omni-flash`，实测语音直连 3 秒响应）。
   - **谷歌 Gemini**：填入 Gemini API Key（默认模型 `gemini-3.5-flash-lite` + `gemini-2.5-flash-preview-tts`）。
   - 两个都填即可实现**双向自动容灾切换**。

> 维护提示：右上角 **⚙ 设置** 最底部保留了 **打开系统设置** 和 **切换默认桌面** 按钮，随时可以切回原平板系统，不会锁死设备。

---

## 从源码编译

本项目不依赖 Gradle 或 Android Studio，仅需 **JDK 17** 与 **Android SDK**（`platforms;android-28` + `build-tools;35.0.0`），3 秒即可完成编译签名：

```bash
chmod +x build.sh
./build.sh
```

编译产物会生成在当前目录（`english-study-v1.1.apk`）。可通过环境变量覆盖默认路径：
- `JAVA_HOME`（默认 `~/.local/opt/jdk17/Contents/Home`）
- `ANDROID_SDK_ROOT`（默认 `~/.local/opt/android-sdk`）

---

## 老平板（如小米平板 1 / Android 9）实用调优命令

- **消除类原生安卓 Wi-Fi 图标小叉**：
  ```bash
  adb shell settings put global captive_portal_http_url http://connect.rom.miui.com/generate_204
  adb shell settings put global captive_portal_https_url https://connect.rom.miui.com/generate_204
  ```
- **减少老显卡驱动闪屏（关闭 HW 叠加层）**：
  ```bash
  adb shell service call SurfaceFlinger 1008 i32 1
  ```
- **动画提速**：
  ```bash
  adb shell settings put global window_animation_scale 0.5
  adb shell settings put global transition_animation_scale 0.5
  adb shell settings put global animator_duration_scale 0.5
  ```

---

## 致谢与协议

- 界面中间会呼吸眨眼的绿色小团子灵感来自李笑来开源的 [xiaolai/mochi](https://github.com/xiaolai/mochi)。
- 本项目采用 [MIT License](LICENSE) 开源，欢迎自由修改、自用与分享。
