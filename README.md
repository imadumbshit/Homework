# ScreenLens AI — Trợ lý AI nổi OCR-First (Android / Kotlin + Jetpack Compose)

Ứng dụng Android hoàn chỉnh triển khai trợ lý AI dạng **pop-up nổi (`TYPE_APPLICATION_OVERLAY`)** ưu tiên **ML Kit OCR v2 chạy cục bộ trên thiết bị (0 token)** và chuỗi **model miễn phí / siêu rẻ** (`Gemini 3.5 Flash-Lite`, `Gemini 3.8 Flash`, `Gemini 4 Hydrogen`, `OpenRouter Free`, `Groq Qwen3`).

---

## 1. Kiến trúc thư mục (MVVM + Clean Architecture)

```text
app/src/main/java/com/screenlens/ai/
├── ScreenLensApp.kt                 # Application + AppContainer (manual DI gọn nhẹ)
├── domain/                          # Kotlin thuần (không phụ thuộc Android SDK)
│   ├── model/
│   │   ├── Models.kt                # AppSettings, ModelConfig, DefaultModelPresets
│   │   └── ScanModels.kt            # OcrResult, RoutingDecision, AiRequest/Response, Quota, History
│   ├── ocr/
│   │   ├── OcrTextProcessing.kt     # OcrTextCleaner, SHA-256 hash & Dice/Token similarity (>90%)
│   │   └── ThumbnailDiffDetector.kt # So sánh thumbnail xám 32x32 trước khi chạy OCR
│   ├── routing/
│   │   └── RoutingPolicy.kt         # Smart Routing: Cache Hit vs OCR+Text vs Vision Fallback
│   ├── ai/
│   │   ├── PromptBuilder.kt         # Prompt tối giản token, đáp án in đậm dòng đầu
│   │   └── AiFallbackExecutor.kt    # Fallback Chain (429 / Timeout / 5xx / Multi-Key + Cooldown)
│   └── repository/
│       └── SettingsRepository.kt
├── data/
│   ├── local/
│   │   └── DataStoreSettingsRepository.kt  # Jetpack DataStore Preferences
│   ├── remote/
│   │   ├── ApiDtos.kt               # DTO cho Gemini v1beta & OpenAI-compatible
│   │   ├── ApiServices.kt           # Retrofit dynamic @Url
│   │   └── MultiProviderAiClient.kt # OkHttp + Retrofit adapter & ánh xạ lỗi HTTP
│   ├── ocr/
│   │   └── MlKitOcrEngine.kt        # Google ML Kit Text Recognition v2 (Latin/VI + CJK/Devanagari)
│   └── image/
│       └── ImageProcessor.kt        # ImageReader -> Bitmap, thumbnail 32x32, JPEG 65-75% / 960-1080px
├── service/
│   ├── ServiceStateHolder.kt        # StateFlow đồng bộ trạng thái giữa Service & UI
│   ├── ScreenCaptureManager.kt      # MediaProjection + VirtualDisplay + ImageReader (Android 14+)
│   ├── OverlayViewController.kt     # WindowManager bubble kéo thả + card kết quả gọn nhẹ
│   └── ScreenAssistantService.kt    # ForegroundService điều phối toàn bộ luồng OCR-First
└── ui/
    ├── MainActivity.kt              # Edge-to-edge, permission launchers, MediaProjection handoff
    ├── theme/Theme.kt               # Material 3 Light/Dark theme
    ├── viewmodel/MainViewModel.kt   # StateFlow cho Dashboard, Models, History
    ├── components/CommonComponents.kt
    └── screens/
        ├── DashboardScreen.kt       # Bật/tắt dịch vụ, quyền, quota hôm nay, quick switches
        ├── ModelsScreen.kt          # Quản lý Model Registry, Fallback order, ngưỡng OCR/JPEG
        └── HistoryScreen.kt         # Lịch sử quét + nút sao chép nhanh
```

> **Ghi chú kỹ thuật:** Pop-up nổi trong `ScreenAssistantService` sử dụng View thuần + `WindowManager` (`TYPE_APPLICATION_OVERLAY`) thay vì `ComposeView` để giảm tiêu thụ RAM, tránh rò rỉ lifecycle khi chạy nền lâu và tối ưu tốc độ ẩn/hiện khi chụp màn hình. Màn hình chính và cài đặt hoàn toàn bằng **Jetpack Compose + Material 3**.

---

## 2. Luồng xử lý OCR-First & Tiết kiệm Quota

1. **Tạm ẩn overlay** → đợi 110ms để compositor cập nhật → chụp `Bitmap` qua `MediaProjection` → **hiện lại ngay**.
2. **Auto-scan an toàn (nếu bật):** Tính sai khác trung bình trên ảnh xám **32×32** *trước khi* chạy OCR; nếu màn hình không đổi (`diff < 4%`) thì bỏ qua ngay.
3. **Bước 1 — ML Kit OCR v2 cục bộ (0 token):**
   - Dùng model Latin bundled (nhận diện tốt dấu tiếng Việt offline ngay cả khi không có Play Services).
   - Hỗ trợ tùy chọn ngôn ngữ `Chinese`, `Japanese`, `Korean`, `Devanagari` (unbundled qua Play Services, tự fallback về Latin nếu chưa tải được).
   - Băm **SHA-256** văn bản chuẩn hóa + tính độ tương đồng Dice-Sørensen/Token. Nếu trùng lần trước **≥ 90%**, **không gọi API** và tăng bộ đếm **Đã chặn trùng**.
4. **Bước 2 — Smart Routing:**
   - **Luồng A (`OCR + Text`):** Khi chữ rõ ràng (`>= 25` ký tự mặc định, độ tự tin và tỷ lệ ký tự chữ/số đạt ngưỡng) → chỉ gửi text thuần đã làm sạch rác lên model text ưu tiên #1.
   - **Luồng B (`Vision Fallback`):** Chỉ resize cạnh dài `960–1080px` và nén JPEG `65–75%` gửi lên model Vision khi OCR yếu/thiếu chữ (đồ thị, hình vẽ, công thức toán dạng ảnh) hoặc khi người dùng bấm nút **Gửi ảnh**.
5. **Fallback Chain:** Khi model #1 gặp `429 Rate Limit`, `Timeout`, `5xx` hoặc lỗi key (`401/403`), hệ thống tự động đưa model bị `429` vào cooldown (mặc định 60s hoặc theo header `Retry-After`) và nhảy sang model dự phòng / API Key thứ 2 ngay lập tức.

---

## 3. Preset Model miễn phí / siêu rẻ được cấu hình sẵn

| Thứ tự mặc định | Model | Provider | Model ID | Ghi chú |
|---|---|---|---|---|
| #1 | Gemini 3.5 Flash-Lite | `GEMINI` | `gemini-3.5-flash-lite` | Free tier, nhanh & rẻ nhất |
| #2 | Gemini 3.8 Flash | `GEMINI` | `gemini-3.8-flash` | Free tier, cân bằng độ chính xác |
| #3 | Gemini 4 Hydrogen | `GEMINI` | `gemini-4-hydrogen` | Suy luận mạnh (tắt mặc định để tiết kiệm quota) |
| #4 | OpenRouter Gemma 4 31B (Free) | `OPENAI_COMPATIBLE` | `google/gemma-4-31b-it:free` | Free Vision + Text dự phòng |
| #5 | Groq Qwen3 32B (LPU) | `OPENAI_COMPATIBLE` | `qwen/qwen3-32b` | Free tier text siêu tốc |

Bạn có thể thêm nhanh **OpenRouter Free Auto** (`openrouter/free`), **Groq Qwen3.8 27B Vision** (`qwen/qwen3.8-27b`) hoặc thêm API Key thứ 2 cho Gemini ngay trong tab **Models**.

---

## 4. Hướng dẫn build & chạy trên Android Studio

### Yêu cầu môi trường
- **Android Studio** Ladybug / Meerkat / Narwhal / Otter trở lên
- **JDK 17+**
- **Android SDK 35** (`compileSdk = 35`, `targetSdk = 35`, `minSdk = 26`)

### Các bước chạy
1. Mở thư mục `ScreenLensAI` bằng **Android Studio** → chờ **Gradle Sync** hoàn tất.
2. Cắm thiết bị Android thật (khuyên dùng Android 10–15) hoặc bật Emulator API 34/35.
3. Nhấn **Run (`Shift + F10`)** để cài đặt ứng dụng.
4. Trên ứng dụng:
   - Vào tab **Models**, bấm biểu tượng sửa (bút) trên `Gemini 3.5 Flash-Lite` (và các model dự phòng bạn muốn dùng) để nhập **API Key** (lấy miễn phí tại Google AI Studio / OpenRouter / Groq). Key chỉ lưu cục bộ bằng DataStore (`allowBackup="false"`).
   - Quay lại tab **Tổng quan** → cấp **Hiển thị trên ứng dụng khác (`SYSTEM_ALERT_WINDOW`)**, **Thông báo (`POST_NOTIFICATIONS`)** → bấm **Bật bong bóng nổi (MediaProjection)** và xác nhận chia sẻ màn hình.
5. Chuyển sang bất kỳ ứng dụng học tập/trắc nghiệm nào và chạm bong bóng nổi để quét!

### Lệnh Gradle CLI
```bash
# Chạy toàn bộ Unit Test
gradle testDebugUnitTest

# Build APK Debug
gradle assembleDebug
```
*(Nếu dùng Gradle Wrapper đã có trong Android Studio, thay `gradle` bằng `./gradlew` hoặc `gradlew.bat`.)*
