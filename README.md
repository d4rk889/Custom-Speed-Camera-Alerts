# 自訂語音神盾 (SpeedShield TTS)

一款以 **Kotlin + Jetpack Compose** 打造的 Android 原生測速照相警示 App，具備如同「神盾測速照相」的核心體驗（背景執行、桌面可拖曳懸浮視窗 HUD、行車雙錐角防誤報、超速漸進警示），並**完整解放語音系統，讓你自由切換手機安裝的任何第三方系統 TTS 引擎與自訂播報台詞模板**！

---

## 核心特色

1. **自由切換第三方系統 TTS 引擎與音色**
   - 內建 Android 11+ `TTS_SERVICE` 引擎探索權限，可列出並即時切換手機安裝的所有語音引擎（例如：**MultiTTS**、**TTS-Server-Android**、**Sherpa-ONNX (本地離線 VITS/Piper 模型)**、**Edge TTS Android**、**Google 語音服務**、**Samsung TTS** 等）。
   - 支援選擇音色 (Voice)、調整語速與音調，並具備 **車用導航 Audio Ducking（播報時自動壓低 Spotify / YouTube Music 背景音樂音量，播畢自動恢復）**。
2. **高度自訂播報台詞模板**
   - 支援「初次接近」、「最後倒數」、「超速警告」、「通過測速點」、「無速限科技執法」5 種情境台詞自由編輯與即時試聽。
   - 支援動態變數：`{distance}` (距離公尺)、`{limit}` (速限)、`{speed}` (目前時速)、`{type}` (測速類型)、`{road}` (路段地址)、`{direction}` (拍攝方向)。
3. **警政署開放資料一鍵更新 + 自訂 CSV / JSON / GeoJSON 匯入**
   - 內建台灣預設測速點位，開箱離線可用。
   - 點擊 **「一鍵同步內政部警政署最新固定桿」** 即可線上拉取內政部開放資料平台最新全台固定測速桿（自動解析中文行向如「往南/北向/雙向」並自動防呆校正顛倒經緯度）。
   - 支援匯入與匯出 **CSV / JSON / GeoJSON** 自訂點位檔，或一鍵將目前 GPS 座標新增為自訂測速點。
4. **神盾風桌面懸浮窗 (HUD) + 室內模擬行車測試**
   - 授權懸浮窗後，退至背景開啟 Google Maps / 導航王時，螢幕上方會顯示可自由拖曳的 **台灣紅圈限速標誌 + 即時時速 + 剩餘距離** 膠囊懸浮窗。
   - 內建 **「模擬測試」** 按鈕：免開車出門，在室內即可模擬從 600 公尺外接近測速桿 → 超速閃紅框警告 → 減速倒數 → 通過測速桿解除的完整自訂 TTS 播報流程！

---

## 自訂匯入檔案格式範例

### 1. CSV 格式 (`cameras.csv`)
支援自訂欄位或警政署官方 CSV 標題：
```csv
latitude,longitude,limit,direction,road,type
25.0686,121.5372,70,往南,臺北市中山區建國高架道路民權東路匝道前,固定測速
24.1678,120.6251,80,北向,臺中市西屯區台74線快速道路,區間測速起點
```

### 2. JSON 格式 (`cameras.json`)
```json
[
  {
    "latitude": 25.0686,
    "longitude": 121.5372,
    "speedLimit": 70,
    "directionText": "往南",
    "road": "臺北市建國高架道路南向"
  }
]
```

---

## 如何編譯安裝 APK

### 方法一：使用 Android Studio 本機編譯（推薦）
1. 下載並開啟 **Android Studio (Koala / Ladybug 或更新版本)**。
2. 選擇 **Open** 並開啟 `g:\Speed` 資料夾，等待 Gradle 自動下載依賴。
3. 手機開啟「開發人員選項 -> USB 偵錯」插上電腦，直接點擊上方綠色 ▶ **Run `app`** 即可安裝至手機；或點選選單 **Build -> Build Bundle(s) / APK(s) -> Build APK(s)** 產出 `app-debug.apk`。

### 方法二：免裝開發環境，透過 GitHub Actions 雲端自動打包 APK
專案已內建 `.github/workflows/build-apk.yml`：
1. 將本資料夾推送至你的 GitHub Repository（私人或公開皆可）。
2. 進入 GitHub 網頁的 **Actions** 分頁，等待 `Build Android APK` 執行完成。
3. 直接從 Artifacts 下載 `SpeedShieldTTS-debug-apk` 解壓縮取得 `.apk` 傳到手機安裝即可！
