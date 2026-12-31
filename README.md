# ScreenLens AI — Trợ lý AI nổi OCR-First (Android & PC Desktop)

Ứng dụng đa nền tảng **Android + PC (Windows / macOS / Linux)** triển khai trợ lý AI dạng **pop-up/bong bóng nổi**, ưu tiên **OCR cục bộ trên thiết bị (0 token)** và chuỗi **model miễn phí / siêu rẻ** (`Gemini 3.5 Flash-Lite`, `Gemini 3.8 Flash`, `Gemini 4 Hydrogen`, `OpenRouter Free`, `Groq Qwen3`).

---

## 1. Kiến trúc đa module (Gradle Multi-Module)

```text
ScreenLensAI/
├── shared/          # Kotlin JVM thuần — dùng chung giữa Android & PC
│   └── src/main/java/com/screenlens/ai/
│       ├── domain/  # ModelConfig, AppSettings, OcrTextCleaner, Similarity,
│       │            # ThumbnailDiffDetector, RoutingPolicy, PromptBuilder, AiFallbackExecutor
│       └── data/remote/  # Retrofit + OkHttp + MultiProviderAiClient (Gemini & OpenAI-Compatible)
│
├── app/             # Ứng dụng Android (Kotlin + Jetpack Compose + ML Kit OCR v2 + MediaProjection)
│
└── desktop/         # Ứng dụng PC (Compose for Desktop — Windows / macOS / Linux)
    └── src/main/kotlin/com/screenlens/desktop/
        ├── Main.kt                  # NavigationRail, System Tray, phím tắt, kết nối overlay
        ├── data/
        │   ├── DesktopSettingsRepository.kt  # Lưu cấu hình/API key/quota/lịch sử JSON cục bộ
        │   ├── DesktopImageProcessor.kt      # Thumbnail 32x32, resize & nén JPEG (fix ARGB->RGB)
        │   └── DesktopOcrEngine.kt           # Tesseract OCR cục bộ (parse TSV + fallback Vision)
        ├── service/
        │   ├── DesktopScreenCapture.kt       # Chụp đa màn hình, vùng chọn, clipboard, file ảnh
        │   ├── GlobalHotkeyManager.kt        # JNativeHook (Ctrl+Shift+S / X / B, tự hạ cấp an toàn)
        │   └── DesktopAssistantController.kt # Luồng OCR-First dùng chung :shared
        └── ui/
            ├── theme/DesktopTheme.kt         # Material 3 Light/Dark đồng bộ với Android
            ├── components/DesktopComponents.kt
            ├── overlay/
            │   ├── FloatingBubbleWindow.kt   # Bong bóng nổi Always-On-Top kéo thả
            │   └── RegionPickerWindow.kt     # Đóng băng màn hình để kéo chuột khoanh vùng
            └── screens/
                ├── DashboardScreen.kt        # Bố cục 2 cột rộng cho PC, quota, trạng thái OCR/hotkey
                ├── ModelsScreen.kt           # Quản lý Model Registry, Fallback order, Tesseract path
                └── HistoryScreen.kt          # Lịch sử tìm kiếm & lọc theo luồng
```

---

## 2. Chạy & đóng gói trên PC (Windows / macOS / Linux)

### Yêu cầu môi trường
- **JDK 17+** (khuyên dùng Temurin / OpenJDK 17 hoặc 21)
- **Gradle 8.8+** (hoặc mở trực tiếp thư mục bằng **IntelliJ IDEA / Android Studio**)
- *(Tùy chọn, khuyến nghị để quét OCR 0 token)* **Tesseract OCR**:
  - **Windows:** Cài bản UB-Mannheim Tesseract-OCR (`winget install UB-Mannheim.TesseractOCR`), tích chọn gói ngôn ngữ **Vietnamese (`vie`)**.
  - **macOS:** `brew install tesseract tesseract-lang`
  - **Linux (Ubuntu/Debian):** `sudo apt install tesseract-ocr tesseract-ocr-vie tesseract-ocr-eng`
  - *(Nếu chưa cài Tesseract, ứng dụng vẫn chạy bình thường và tự dùng **Vision Fallback**.)*

### Lệnh chạy nhanh trên PC
```bash
# Chạy ứng dụng Desktop trực tiếp
gradle :desktop:run

# Chạy toàn bộ Unit Test cho cả shared & desktop
gradle :shared:test :desktop:test

# Đóng gói bộ cài đặt gốc cho OS hiện tại (EXE/MSI trên Windows, DMG trên macOS, DEB/AppImage trên Linux)
gradle :desktop:packageDistributionForCurrentOS
```
*(Nếu dùng Gradle Wrapper, thay `gradle` bằng `./gradlew` hoặc `gradlew.bat`.)*

### Phím tắt trên PC
| Phím tắt | Chức năng |
|---|---|
| `Ctrl + Shift + S` | Quét toàn bộ màn hình đang chọn (OCR-First) |
| `Ctrl + Shift + X` | Đóng băng màn hình & kéo chuột khoanh vùng câu hỏi |
| `Ctrl + Shift + B` | Ẩn / Hiện bong bóng nổi Always-On-Top |
| `Ctrl + Shift + V` | Quét ảnh đang có trong Clipboard (khi cửa sổ chính đang mở) |

### Nơi lưu cấu hình & API Key cục bộ trên PC
- **Windows:** `%APPDATA%\ScreenLensAI\config.json`
- **macOS:** `~/Library/Application Support/ScreenLensAI/config.json`
- **Linux:** `~/.config/screenlens-ai/config.json`

---

## 3. Luồng xử lý OCR-First & Tiết kiệm Quota

1. **Tạm ẩn overlay** → đợi compositor cập nhật (`110–120ms`) → chụp ảnh → **hiện lại ngay**.
2. **Auto-scan an toàn (nếu bật):** Tính sai khác trung bình trên ảnh xám **32×32** *trước khi* chạy OCR; nếu màn hình không đổi (`diff < 4%`) thì bỏ qua ngay.
3. **Bước 1 — OCR cục bộ (0 token):**
   - **Android:** ML Kit Text Recognition v2 (Latin/VI offline + CJK/Devanagari tùy chọn).
   - **PC:** Tesseract OCR CLI (đọc TSV để tính confidence & density, hỗ trợ `vie+eng`, `chi_sim`, `jpn`, `kor`, `hin`).
   - Băm **SHA-256** văn bản chuẩn hóa + tính độ tương đồng Dice-Sørensen/Token. Nếu trùng lần trước **≥ 90%**, **không gọi API** và tăng bộ đếm **Chặn trùng**.
4. **Bước 2 — Smart Routing:**
   - **Luồng A (`OCR + Text`):** Khi chữ rõ ràng (`>= 25` ký tự mặc định, độ tự tin và tỷ lệ ký tự chữ/số đạt ngưỡng) → chỉ gửi text thuần đã làm sạch rác lên model text ưu tiên #1.
   - **Luồng B (`Vision Fallback`):** Chỉ resize cạnh dài `960–1080px` và nén JPEG `65–75%` gửi lên model Vision khi OCR yếu/thiếu chữ (đồ thị, hình vẽ, công thức toán dạng ảnh) hoặc khi người dùng bấm nút **Gửi ảnh**.
5. **Fallback Chain:** Khi model #1 gặp `429 Rate Limit`, `Timeout`, `5xx` hoặc lỗi key (`401/403`), hệ thống tự đưa model bị `429` vào cooldown (mặc định 60s hoặc theo header `Retry-After`) và nhảy sang model dự phòng tiếp theo.

---

## 4. Preset Model miễn phí / siêu rẻ được cấu hình sẵn

| Thứ tự mặc định | Model | Provider | Model ID | Ghi chú |
|---|---|---|---|---|
| #1 | Gemini 3.5 Flash-Lite | `GEMINI` | `gemini-3.5-flash-lite` | Free tier, nhanh & rẻ nhất |
| #2 | Gemini 3.8 Flash | `GEMINI` | `gemini-3.8-flash` | Free tier, cân bằng độ chính xác |
| #3 | Gemini 4 Hydrogen | `GEMINI` | `gemini-4-hydrogen` | Suy luận mạnh (tắt mặc định để tiết kiệm quota) |
| #4 | OpenRouter Gemma 4 31B (Free) | `OPENAI_COMPATIBLE` | `google/gemma-4-31b-it:free` | Free Vision + Text dự phòng |
| #5 | Groq Qwen3 32B (LPU) | `OPENAI_COMPATIBLE` | `qwen/qwen3-32b` | Free tier text siêu tốc |

---

## 5. Hướng dẫn build & chạy trên Android Studio

### Yêu cầu môi trường
- **Android Studio** Ladybug / Meerkat / Narwhal / Otter trở lên
- **JDK 17+**
- **Android SDK 35** (`compileSdk = 35`, `targetSdk = 35`, `minSdk = 26`)

### Lệnh Gradle CLI (Android)
```bash
# Chạy Unit Test (phần logic dùng chung trong :shared)
gradle :shared:test

# Build APK Debug
gradle :app:assembleDebug
```
