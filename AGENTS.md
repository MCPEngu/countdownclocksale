# AGENTS.md — timing (Đồng hồ săn sale)

Hướng dẫn cho AI agents (và người mới) làm việc trong repo này.

## App là gì

Android app "Đồng hồ săn sale" — đồng hồ mili-giây chính xác cao để săn sale:
- NTP sync (Cloudflare/Google/Pool, chọn server, benchmark) — KHÔNG dùng HTTP time API
- Đồng hồ tap để xoay vòng độ chính xác: giây `18:15:39` → phần mười `18:15:46.9`
  → mili-giây `18:15:55.731` (phần lẻ chữ nhỏ hơn ×0.6, cùng màu giờ)
- KHÔNG có popup chọn giây / anchor hẹn giờ (đã bỏ theo yêu cầu user)
- Thanh quét N…0 chạy trong N giây cuối mỗi phút (N cấu hình 1–10)
- Nháy khi về 0 (switch `flashAtZero`, Cài đặt → Đếm ngược, mặc định bật; chỉ
  khi bật thanh đếm ngược): đúng :00 NTP, nền thẻ đồng hồ sáng màu nháy
  (`flashColor`, Cài đặt → Màu → "Màu nháy"; 0 = theo màu thanh đếm
  `countdownBarColor`, mặc định `countdown_green`) 60% alpha NGAY frame đầu
  tiên hiện :00 (không ramp lên — ramp là trễ) rồi tắt dần 300ms —
  `anim/CardFlash.kt`. Lớp nháy nằm TRONG background
  (LayerDrawable, trả lại background gốc khi xong), KHÔNG ở overlay của thẻ:
  RoundedLinearLayout vẽ mặt nạ góc SAU con (drawOverEdge) nên overlay đè lên
  mặt nạ (góc vuông) và lên chữ. Morph đọc màu thẻ từ `background as
  ColorDrawable` → `cardFlash.cancel()` trước mọi morph; đang morph thì bỏ
  nháy. Tắt animation (hệ thống) → không nháy. Nháy bắt đầu trong CÙNG frame
  với chữ :00 (xem "Luồng giây"); hiện trễ > 150ms thì bỏ. Cue thuần ở
  `CountdownCues` (TICK trong cửa sổ, FINAL ở :00 — plan 1 dùng lại).
- PiP "thu nhỏ đồng hồ": CHỈ vào PiP khi bấm nút thu nhỏ — bấm Home/Gần đây
  thì rời app bình thường (KHÔNG override `onUserLeaveHint`, KHÔNG
  `setAutoEnterEnabled`). Thẻ ngang ratio 2.39:1, chỉ clock + countdown bar
  (bar cũng chỉ hiện trong N giây cuối như màn chính, ngoài cửa sổ thì INVISIBLE)
- Máy gập / cửa sổ rộng-hẹp (Galaxy Z Fold): cỡ chữ clock tự co giãn theo bề
  rộng thẻ (`fitClockText()`): 44sp trên điện thoại, to dần trên màn trong (tối
  đa ×2, và chỉ khi còn dư chiều cao — thẻ + nút phải vừa màn: màn ngoài nằm
  ngang, chia trên/dưới), co lại — KHÔNG xuống dòng giữa số — khi chia
  đôi/pop-up hẹp. Cửa sổ thấp < 220dp (pop-up bị kéo nhỏ) → thẻ gọn kiểu PiP. Nút
  "Thu nhỏ" rộng tối đa `main_button_width` (400dp), căn giữa.
- Samsung Flex mode (mở hờ, `FoldingFeature` HALF_OPENED — theo hướng dẫn
  Flex mode của Samsung: nội dung một nửa, điều khiển nửa kia, không gì sát
  nếp gấp, có hiệu ứng chuyển): thẻ còn clock + dòng "thanh chạy ở đây" +
  thanh đếm (GIỮ dòng này — user yêu cầu), dòng "Chạm vào đây để đổi đơn vị"
  CHUYỂN sang cạnh nút "Thu nhỏ", thu gọn tiêu đề. Tabletop fill chữ theo
  chiều cao thẻ trừ mọi con đang hiện (trừ clock). Tabletop (bản lề ngang): thẻ trọn nửa trên, điều khiển
  giữa nửa dưới. Book (bản lề dọc — Fold mở hờ cầm dọc): 2 trang, thẻ ở trang
  rộng hơn (nav rail làm hẹp trang kia), điều khiển trang còn lại; trang < 200dp
  (rail mở) → cả cụm dồn sang trang rộng. Cách bản lề 24dp. Vào/ra Flex mode
  có hiệu ứng chuyển kiểu container transform (`morphPosture()` →
  `anim/LayoutMorph.kt`): thẻ đồng hồ biến hình từ chỗ/cỡ cũ sang mới (nội
  dung cũ mờ đi, nội dung live hiện dần, scale đều — không méo chữ), nút + dòng
  gợi ý trượt + co giãn sang chỗ mới, app bar crossfade. Gập/mở (màn ngoài ↔
  màn trong) cũng có morph: thẻ + nút lớn dần (mở) / nhỏ lại (gập) từ cỡ ở màn
  kia (`morphFromOtherScreen()`). "Continue apps on cover screen" (One UI
  8: Always / Swipe up to continue app / Never — 1 lựa chọn chung, không có
  danh sách từng app) chỉ áp cho task resizeable → manifest khai báo
  `resizeableActivity="true"` (FoldingPolicy: `appContinuityMode=APPLIED`).
  MainActivity CÓ meta-data `com.samsung.android.foldable.keep_screen_when_folding`
  = true (user yêu cầu): gập luôn giữ app ở màn ngoài kể cả khi chọn Swipe
  up/Never (đọc ở activity, `ActivityRecord.mKeepScreenWhenFolding`; không áp
  khi màn khóa đang hiện). Màn Cài đặt/Thông tin giữ nguyên (Samsung:
  màn danh sách không cần đổi).
- Drawer (NavDrawerLayout) chỉ là menu icon đơn giản kiểu Sudoku: CHỈ 2 dòng
  — "Lịch sử đồng bộ" → `SyncHistoryActivity` (user yêu cầu đưa ra drawer,
  KHÔNG nằm trong Cài đặt) và "Cài đặt" → mở `SettingsActivity` fullscreen (ToolbarLayout + nút back,
  các thẻ bo tròn `RoundedLinearLayout` + style `SettingsCard`). KHÔNG có dòng
  "Thông tin ứng dụng" / nút ⓘ ở header drawer (user yêu cầu chuyển vào Cài
  đặt): mục "Thông tin ứng dụng" cuối nhóm "Hỗ trợ" trong Cài đặt →
  `AboutActivity` (OneUI `AppInfoLayout`: tên, phiên bản, mô tả, nút "Giấy phép
  nguồn mở"; không có kiểm tra cập nhật → `updateStatus = NotUpdatable`). Phần Giao diện
  là design picker kiểu Sudoku: 2 ô xem trước Sáng/Tối (radio + label cam) và
  switch "Nền: theo hệ thống" override 2 radio (bật → radio mờ đi).
  KHÔNG nhét tùy chỉnh vào drawer, KHÔNG có menu 3 chấm.
- Đa ngôn ngữ: ~80 ngôn ngữ (bộ locale của AOSP) + mục "Ngôn ngữ" trong Cài đặt
  (nhóm "Chung", ngay dưới Thiết kế — như Sudoku) với lựa chọn "Ngôn ngữ hệ thống" (mặc định). Cũng đổi được ở Cài đặt hệ thống →
  Ứng dụng → Ngôn ngữ (Android 13+).

- Dòng độ chính xác dưới đồng hồ (`syncBadge`, 12sp): `±52 ms · 30 giây trước`
  (sai số của offset đang dùng + tuổi lần sync thành công gần nhất, đo bằng
  đồng hồ đơn điệu). Logic thuần ở `time/SyncBadge.kt`: resync định kỳ đang
  chạy vẫn hiện số cũ (không nháy "Đang đồng bộ…" mỗi phút); ≥ 3 phút hoặc
  sync lỗi còn offset cũ → cam (`badge_warn`); chưa từng sync → đỏ
  (`badge_error`); tắt NTP → "Giờ hệ thống". Đơn vị/thời gian tương đối do ICU
  định dạng (`LocalizedUnits`: MeasureFormat/RelativeDateTimeFormatter theo
  locale của activity) → không cần chuỗi số nhiều. Ẩn trong PiP/`compactUi`
  và khi tắt switch `showAccuracy` (Cài đặt → Thời gian); Flex mode vẫn ở trong
  thẻ. Cập nhật mỗi giây (từ `renderClock()`) + ngay khi TimeRepository báo.
- Lịch sử đồng bộ (dòng "Lịch sử đồng bộ" trong drawer/nav rail →
  `SyncHistoryActivity`, phóng từ dòng như Cài đặt, dùng widget SESL/OneUI:
  `CardItemView`, `Separator`, SESL `NestedScrollView`, `AppBarAwareYTranslator`):
  tổng quan (lệch hiện tại, tốc độ trôi ms/giờ, số lần, khoảng thời gian, sai
  số TB), biểu đồ offset theo thời gian (`view/OffsetChartView`, Canvas, dải
  ±sai số, vạch đứt đúng mốc giờ máy bị chỉnh, chạm/kéo xem chi tiết từng mẫu,
  SESL `TabLayout` `seslTabStyle="Sub"` 1 giờ / 24 giờ / Tất cả), máy chủ (trung
  vị độ trễ + số lần), nút xóa (xác nhận nút đỏ OneUI). Ghi lại MỌI sync thành công (không ghi
  benchmark) qua `TimeRepository.onSample`, cài ở `SaleClockApp` (Application)
  để màn nào kích sync cũng ghi; file `filesDir/sync_history.tsv` (append, giữ
  5000 mẫu / 30 ngày). `ACTION_TIME_CHANGED` (giờ máy bị đặt lại) → ghi mốc
  `#break` + resync ngay (offset cũ hết đúng).

- Animation kiểu Sudoku (port từ Common-Utils, `anim/ActivityTransitions.kt`):
  splash icon động (theme `AppTheme.Starting` + `installSplashScreen()`, xem
  mục Icon app bên dưới), dòng drawer "phóng" thành màn mới
  (MaterialContainerTransform shared element), predictive back thu nhỏ + bo góc
  màn Settings/About, drawer back animation.
- Icon app (artwork gốc: `tools/icon/source.webp` — đồng hồ báo thức + tag % +
  tiền + 2 xu trên squircle cam→hồng):
  - Launcher: adaptive icon, foreground = raster của CHÍNH ảnh gốc
    (`mipmap-*/ic_launcher_foreground.webp`: squircle gốc = 72dp bên trong, phần
    ngoài nối tiếp gradient) + `ic_launcher_monochrome` (themed icon 13+).
  - Splash = artwork vẽ lại bằng vector. Theme splash dùng icon TĨNH
    `ic_splash` (mọi API) — KHÔNG đổi sang AVD: One UI Home mở app qua
    "preloaded SplashScreenView" (Active launch), đường này không vẽ icon động →
    splash trơn không icon (mở bằng `monkey`/`am start` thì AVD vẫn chạy nên dễ
    tưởng là ổn — test bằng cách BẤM icon trên launcher). Animation do app tự
    phát: `configureSplashScreen` đặt `ic_splash_animated` (1000ms: đồng hồ nảy
    + rung chuông, kim phút/giây quay vòng, tag đung đưa, tờ tiền lắc, 2 xu bật
    nảy) vào `iconView` (ImageView, 12+ vẽ icon = 1.5× view) rồi mới thoát.
    `windowSplashScreenBehavior=icon_preferred` để luôn có icon. Squircle dùng
    đúng mask One UI để khớp icon launcher Samsung lúc chuyển cảnh.
  - Chỉ cold start mới có splash: app hay nằm ở PiP/nền → bấm icon chỉ đưa app
    về (không splash). Muốn xem: đóng PiP / vuốt bỏ khỏi Gần đây rồi mở lại.
  - Các file trên là GENERATED — sửa `tools/icon/icon.py` (hình) /
    `build.py` (timeline `ANIMS`) rồi chạy `python3 tools/icon/build.py
    [--preview DIR]`; raster launcher: `python3 tools/icon/launcher.py`
    (cần pycairo, Pillow, numpy). KHÔNG sửa tay XML sinh ra.
  - Quy ước AVD: mọi animator BẮT ĐẦU và KẾT THÚC đúng artwork (= `ic_splash`)
    — frame đầu thay bitmap tĩnh của hệ thống nên lệch là thấy giật; `build.py`
    assert điều này. Tổng ~1000ms (fallback thoát sau `SPLASH_ICON_TIMEOUT_MS`).

## Lệnh build

```bash
export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64
export ANDROID_HOME=$HOME/android-sdk
./gradlew --console=plain --no-configuration-cache -x lint :app:assembleDebug
```
- APK out: `app/build/outputs/apk/debug/app-debug.apk`
- Unit test (JVM, JUnit 4, không Robolectric): `./gradlew ... :app:testDebugUnitTest`
  — `NTP_LIVE=1` để chạy thêm test gọi NTP server thật.
- AGP 9.3.2 dùng **built-in Kotlin 2.4** — KHÔNG áp plugin `org.jetbrains.kotlin.android`
  (AGP sẽ báo lỗi "no longer required"). Muốn thêm Kotlin plugin nào thì dùng version
  `kotlin = "2.4.10"` để kéo đúng KGP.
- `compileSdk = 37` + `compileSdkMinor = 1` (oneui-design yêu cầu minCompileSdk 37.1)
- KHÔNG dùng `com.google.android.material.button.MaterialButton` — theme `OneUITheme`
  không phải Theme.MaterialComponents → crash lúc inflate. Dùng `AppCompatButton` +
  style `OneUI.ButtonStyleOutline`. Nút màu chính (nền xanh): `style="@style/OneUI.ContainedButton"`
  + `android:theme="@style/OneUI.ContainedPrimaryColorButtonTheme"` — KHÔNG dùng
  `OneUI.ButtonStyleColored`: nó đặt `colorButtonNormal` (thuộc tính theme) trong style
  nên AppCompat bỏ qua → nền xám, chữ trắng.
- Device: `adb connect localhost:58391` (rdb bridge; port có thể đổi — xem `adb devices`,
  lần gần nhất là `localhost:38922`, SM-S947U Android 16). Screencap ~250ms/ảnh ở màn
  chính → chụp burst quanh mốc giây để kiểm tra thanh đếm ngược.
- MCP `mobile-mcp` (khai báo ở `.mcp.json`, `npx @mobilenext/mobile-mcp@latest`, dùng
  adb sẵn có): điều khiển máy bằng tool `mobile_*` (tap/swipe/type, launch app, list
  elements, screenshot). Gọi `mobile_list_available_devices` trước rồi truyền device id
  mọi lần. Màn chính tick liên tục nên `mobile_list_elements_on_screen` (uiautomator)
  có thể fail → dùng `mobile_take_screenshot`. Máy gập 2 màn: test màn cụ thể/ghi hình
  vẫn dùng `adb ... -d <display id>` như dưới. Quy trình test chi tiết: mục "Test
  trên máy bằng mobile-mcp" bên dưới.
- Máy gập test: SM-F966U (Z Fold7, Android 16; lần gần nhất `localhost:39387`).
  Màn ngoài 1080×2520 (411dp), màn trong 1968×2184 (750×832dp, sw≥600 →
  NavDrawerLayout thành nav rail). Có 2 màn nên `screencap` PHẢI có `-d`:
  ngoài `-d 4630946872173396372`, trong `-d 4630946449689556883` (xem
  `adb shell dumpsys SurfaceFlinger --display-id`; SM-F976U: ngoài
  `4630946379103915412`, trong `4630946722019192211`); màn trong ~3s/ảnh.
  Gập/mở không cần chạm máy: `adb shell cmd device_state state 0` (CLOSED),
  `3` (OPENED), `2` (HALF_OPENED — màn trong dọc = book, ngang (`wm
  user-rotation lock 1`) = tabletop), `state reset` để bỏ override. Kiểm tra
  hiệu ứng chuyển: `screenrecord --display-id <id>` rồi giải mã bằng GStreamer
  (python `gi`) ra từng frame. Samsung "Flex mode panel" (Labs,
  `settings get global flex_mode_panel_enabled`) chỉ là phương án cho app
  không tự hỗ trợ; không có cờ manifest khai báo hỗ trợ — kiểm tra
  `dumpsys window | grep mFlexPanelMode` (= off → app tự nhận bản lề). Cửa sổ hẹp: `am start
  --windowingMode 5 -n vn.timing.saleclock/.MainActivity` rồi `am task resize
  <taskId> l t r b` (taskId từ `dumpsys activity activities`; pop-up tối thiểu
  220×108dp do `<layout>` trong manifest). `input tap` không `-d` đi vào màn
  đang bật. Chia đôi màn thật: `adb shell dumpsys activity service
  SystemUIService WMShell splitscreen moveToSideStage <taskId> 1` (thoát:
  `... splitscreen exitSplitScreen <taskId>`).
  Mở app khi test PHẢI dùng intent launcher: `am start -a
  android.intent.action.MAIN -c android.intent.category.LAUNCHER -n
  vn.timing.saleclock/.MainActivity` — `am start -n` trơn không khớp root intent
  nên CHỒNG thêm 1 MainActivity lên task, vào PiP thì ra 2 bản (1 PiP + 1 toàn
  màn). Xoay: máy hay để `wm user-rotation` = `free` (theo cảm biến) →
  `settings put system user_rotation` bị bỏ qua; dùng `wm user-rotation lock 0|1`
  rồi trả về `free`. Kích thước PiP: `dumpsys activity service SystemUIService
  WMShell | grep -E "mBounds=|mMinSize=|mMaxSize=|mOverrideMinSize"` (mBounds chỉ
  đúng khi đang ở PiP — ngoài PiP là giá trị cũ).

## Test trên máy bằng mobile-mcp

Đã dùng thật 2026-10-28 trên SM-F976U (Remote Test Lab, `localhost:53252`).

**Bắt đầu**
1. `mobile_list_available_devices` → lấy `id`, truyền vào MỌI lệnh.
2. Build xong: `mobile_install_app` với
   `app/build/outputs/apk/debug/app-debug.apk` (cài đè, giữ dữ liệu app).
3. `mobile_launch_app` `vn.timing.saleclock` mở được từ launcher, NHƯNG không
   kéo app ra khỏi PiP → khi đang PiP dùng intent launcher qua adb (mục Lệnh
   build).
4. `mobile_get_screen_size` sau mỗi lần gập/mở: màn ngoài 1080×2520, màn trong
   2256×2504. Ảnh chụp nhỏ hơn màn — kết quả `mobile_take_screenshot` ghi hệ số
   nhân (vd ×2.46) để đổi tọa độ ảnh → tọa độ chạm. `maxSize` 600–800 là đủ đọc.

**Đọc màn hình**
- Màn của app: `mobile_list_elements_on_screen` không dùng được (đồng hồ tick
  liên tục) → chụp ảnh rồi chạm theo tọa độ. Màn Cài đặt hệ thống thì list
  elements chạy tốt (có ref + tọa độ).
- Ảnh chụp ngay sau khi mở màn hay dính giữa animation (container transform
  400ms: màn mới đang thu nhỏ/mờ) → chụp lại trước khi đọc tọa độ.

**Chạm**
- `mobile_batch_commands` chạy các bước liền nhau, KHÔNG chờ animation: chạm
  hamburger rồi chạm dòng drawer trong cùng batch → dòng chưa trượt ra, chạm
  trượt. Bước nào mở màn/drawer thì tách lệnh riêng (hoặc chụp ảnh xen giữa).
  Batch chỉ dùng cho chuỗi trên CÙNG một màn (gõ số, tắt/bật switch + BACK).
- BACK từ Cài đặt/Lịch sử đồng bộ về drawer còn mở (để màn thu về dòng) → BACK
  lần nữa để đóng drawer.
- Tọa độ quen (SM-F976U, chưa cuộn): màn ngoài — hamburger (108, 876), dòng
  drawer "Lịch sử đồng bộ" (360, 386), "Cài đặt" (360, 540), đồng hồ (540, 1200),
  nút Thu nhỏ (540, 2085); màn trong (nav rail) — Lịch sử (108, 398), Cài đặt
  (108, 553). Switch trong Cài đặt đổi chỗ theo độ cuộn → luôn chụp trước.
- Màn trong lần đầu có thể bật tip One UI "Show multiple apps together" che
  giữa màn → chạm X.

**Chờ**
- Harness chặn `sleep` dài ở foreground → `sleep N` với `run_in_background:
  true`, đợi thông báo xong rồi làm tiếp. Chờ lâu (~1 phút) màn có thể tắt/về
  launcher: app vẫn sống (`dumpsys activity activities`) → mở lại bằng intent
  launcher.
- Bắt cửa sổ đếm ngược (:57–:59): `s=$(date +%-S); sleep $(( (54 - s + 60) %
  60 ))` rồi `mobile_take_screenshot` (trễ ~3s → rơi vào ~:57).

**Gập/mở, giao diện**
- `mobile_fold_device` CHỈ chạy trên emulator → dùng `adb shell cmd
  device_state state 0|2|3`, xong `state reset`.
- Tối/sáng: `adb shell cmd uimode night yes|no`. Ngôn ngữ app: `adb shell cmd
  locale set-app-locales vn.timing.saleclock --locales ar` (RTL), trả lại bằng
  `--locales ""`.

**Dữ liệu thử cho Lịch sử đồng bộ** (KHÔNG `adb push`, KHÔNG `sh -c` — xem
"Đã biết lỗi môi trường")
- File `files/sync_history.tsv`, mỗi dòng
  `wallMillis\toffsetMs\terrorBoundMs\tdelayMs\tserver` (mốc chỉnh giờ: server
  `#break`, các số 0).
- Sinh trên máy bằng một lệnh `awk 'BEGIN{…printf…}' > /data/local/tmp/h.tsv`
  (truyền `now` = `adb shell date +%s%3N`), rồi `adb shell run-as
  vn.timing.saleclock cp /data/local/tmp/h.tsv files/sync_history.tsv`. Mở lại
  màn Lịch sử để nạp. Kiểm tra: tốc độ trôi tính ra ≈ độ dốc đã sinh, vạch đứt
  ở chỗ `#break`, 3 khoảng 1 giờ / 24 giờ / Tất cả. Xóa bằng nút "Xóa lịch sử".

**Đổi giờ máy (test ACTION_TIME_CHANGED)** — chỉ qua UI, KHÔNG
`cmd time_detector`
1. `mobile_launch_app` `com.android.settings` → cột trái cuộn xuống "General
   management" → "Date and time" (list elements có ref).
2. Tắt "Automatic date and time" → "Set time" → chạm ô giờ (hiện bàn phím số)
   → Next → gõ phút (vài phút sau giờ thật) → Done (bàn phím) → Done (hộp thoại).
3. Mở app bằng intent launcher: thanh trạng thái chỉ giờ máy (sai), app vẫn giờ
   thật + badge "now" (resync ngay). Lịch sử: "Device clock is …ms ahead", 1 vạch
   đứt, 1 điểm ở −(độ lệch).
4. Bật lại "Automatic date and time" → vạch đứt thứ 2, offset về vài ms. Kiểm
   tra `adb shell settings get global auto_time` = 1 trước khi kết thúc.

**Checklist khi đổi giao diện màn chính / Lịch sử**
Badge (now → "N giây trước", cam khi máy chủ không tới được, đỏ khi chưa từng
sync, "Giờ hệ thống" khi tắt NTP, ẩn khi tắt "Hiện độ chính xác"); đếm ngược
:57–:59; PiP (chỉ đồng hồ); màn ngoài + drawer; màn trong + nav rail; book và
tabletop (`state 2`, tabletop thêm `wm user-rotation lock 1`); pop-up < 220dp
(thẻ gọn, không badge); tối; `ar`. Trả máy về trạng thái cũ sau test (server
NTP "Tự động", NTP bật, `uimode night no`, locale trống, `device_state state
reset`, `wm user-rotation free`).

## Kiến trúc

```
app/src/main/java/vn/timing/saleclock/
├── MainActivity.kt        # màn chính + drawer menu + renderClock() + PiP/Flex mode state
├── SettingsActivity.kt    # màn cài đặt fullscreen: NTP, đếm ngược, màu, dark mode
├── AboutActivity.kt       # màn thông tin ứng dụng (AppInfoLayout)
├── SyncHistoryActivity.kt # lịch sử đồng bộ: tổng quan, biểu đồ, máy chủ
├── SaleClockApp.kt        # Application: cài SyncHistory (ghi mẫu + nghe đổi giờ máy)
├── LocalizedUnits.kt      # ICU: "12 ms", "30 giây trước", "2 giờ, 5 phút" theo locale app
├── history/
│   ├── SyncHistoryStore.kt # file TSV append-only, trim 5000/30 ngày, có unit test
│   ├── DriftAnalysis.kt    # tách đoạn ở bước nhảy giờ máy, slope WLS (1/sai số²), thống kê
│   └── SyncHistory.kt      # singleton store + onSample + receiver ACTION_TIME_CHANGED
├── anim/ActivityTransitions.kt  # container transform, predictive back, splash exit
├── anim/LayoutMorph.kt    # morphLayout()/morphFrom(): hiệu ứng Flex mode ↔ phẳng, gập ↔ mở
├── anim/CardFlash.kt      # nháy nền thẻ đồng hồ lúc :00
├── settings/SettingsRepository.kt   # SharedPreferences: màu, cửa sổ đếm ngược, dark mode, server
├── time/
│   ├── NtpClient.kt       # SNTP UDP/123, mỗi sync 3 mẫu/server, giữ sai số NHỎ NHẤT
│   │                      # (delay/2 + root dispersion, KHÔNG chỉ min-delay: đo trên máy
│   │                      # pool.ntp.org 18ms nhưng ±61ms; mẫu đầu hay chậm do Wi-Fi ngủ);
│   │                      # server không trả lời → bỏ các mẫu còn lại (đỡ chờ timeout);
│   │                      # buildRequest/parseResponse thuần (validate KoD/leap/origin, era 2036)
│   ├── TimeRepository.kt  # offset = ntp - system; nowMillis() áp offset; syncNowBlocking()
│   ├── CountdownWindow.kt # logic cửa sổ đếm ngược thuần (inWindow + fraction), có unit test
│   ├── SecondBoundary.kt  # giây trong phút theo epoch
│   ├── CountdownCues.kt   # cue theo giây: TICK trong cửa sổ, FINAL ở :00
│   ├── FramePacing.kt     # vẽ theo giờ NTP lúc frame LÊN MÀN, bước 50ms, có unit test
│   ├── ClockFormat.kt     # độ chính xác hiển thị (0/1/3 chữ số lẻ), next(), fraction()
│   └── SyncBadge.kt       # trạng thái dòng độ chính xác (kind + level), có unit test
├── view/CountdownBarView.kt  # custom view: track + tick + fill xanh + nhãn 3 2 1 0
└── view/OffsetChartView.kt   # biểu đồ offset (không thư viện chart; không lật theo RTL)
```

- Luồng giây: đồng hồ vẽ giờ NTP tại lúc frame HIỆN LÊN MÀN, không phải lúc
  render (pipeline ~16ms + chờ vsync — cách cũ "ticker 50ms canh giờ máy"
  đo được chữ giây lên màn trễ 36–38ms so với giây NTP). `ticker` (Handler)
  thức ~1 frame trước mỗi bước 50ms NTP (`FramePacing.wakeDelay`) →
  `Choreographer.postVsyncCallback` (13+) → `onClockFrame()`: lấy
  `expectedPresentationTimeNanos` của frame, quy ra giờ NTP; chưa tới bước
  thì chờ vsync sau (vsync không vẽ rẻ), tới rồi thì `renderClock(present)`.
  → giây mới hiện ở frame ĐẦU TIÊN lên màn ≥ mốc, trễ ≤ 1 frame, KHÔNG BAO
  GIỜ sớm (làm tròn xuống). Dưới 13: `postFrameCallback`, coi present = lúc
  render. Cửa sổ đếm ngược + 300ms đầu phút: `clockText.requestedFrameRate =
  CATEGORY_HIGH` (15+) để màn chạy 120Hz (frame 8ms thay vì 17ms), ngoài
  đó để mặc định (pin). Xin từ 1 GIÂY TRƯỚC cửa sổ: frame đổi tần số quét
  bị hiện trễ (+20.7ms đo được ở :57 màn ngoài) — để nó rơi vào giây không
  quan trọng. Đo (2026-10-28, SM-F976U Android 16 + 17): so `expectedPresent` với
  thời điểm hiện thật `dumpsys SurfaceFlinger --latency <VRI-…layer>` —
  SurfaceFlinger hiện trễ thêm 0–12.5ms so với dự kiến (panel VRR; 20.7ms ở
  frame đổi tần số), sớm hơn tối đa 0.07ms (jitter, < độ phân giải 1ms). Đo lại: `adb shell setprop log.tag.ClockLatency DEBUG` (tắt
  mặc định, không cần build riêng) → logcat `ClockLatency`, mỗi giây 1 dòng
  `flip s=… render=…ms present=+…ms expectedPresent=<ns>`; khớp
  `expectedPresent` với dòng có `frameReady` sớm hơn nó 3–22ms (gần 12ms
  nhất — lúc :00 hiệu ứng nháy vẽ 120 frame/s nên ±25ms trùng nhiều dòng) của `dumpsys SurfaceFlinger
  --latency '<VRI-vn.timing…#id>'` (tên layer: `dumpsys SurfaceFlinger
  --list`; `$` trong tên phải escape `\$` vì shell trên máy) — SurfaceFlinger
  chỉ giữ 128 frame (~6s) nên dump mỗi 3–5s. Mọi logic thời gian đọc qua `TimeRepository.nowMillis()` —
  KHÔNG gọi `System.currentTimeMillis()` trực tiếp trong render.
- NTP offset tính bằng công thức 4 mốc; cả 4 mốc local PHẢI cùng timeline
  (`System.currentTimeMillis()`, không trộn `nanoTime()`).
- Re-sync mỗi phút khi app mở, canh đúng 1 giây NTP do user chọn (Cài đặt →
  Thời gian → "Đồng bộ lúc giây", SeekBar 0–59, nhãn `:40`, lưu
  `resyncSecond` → `TimeRepository.resyncSecond`; mặc định
  `DEFAULT_RESYNC_SECOND` = 40): offset mới ngay trước cửa sổ đếm ngược (tối
  đa 10 giây → từ :50) và mốc :00, còn dư 1 lần timeout server (5s) — offset
  mới giữa lúc đếm ngược làm đồng hồ nhảy. Chọn giây mà sync chậm 5s có thể
  rơi vào cửa sổ (`resyncHitsCountdown()`) → summary đổi thành cảnh báo màu
  `badge_warn`. Đổi giây khi đồng hồ đang chạy → MainActivity hẹn lại lần
  sync kế. Hai lần sync định kỳ cách nhau ≥ 30s (`MIN_RESYNC_GAP_MS`:
  mở app lúc :20 → lần sau ở :40 phút kế tiếp); quay lại app sau > 60s →
  sync ngay. Logic thuần trong `TimeRepository.millisUntilResync()` /
  `millisToResyncSecond()`, có unit test. Kiểm tra trên máy: cột 1 của
  `files/sync_history.tsv` = lúc sync XONG (~:40.5, hoặc ~:45.5 khi 1 server
  timeout).

## Quy tắc quan trọng (đã từng crash vì mấy cái này)

1. **PiP**: `binding.toolbar` là ROOT view (ToolbarLayout) — tuyệt đối không set
   `visibility = GONE` trên nó trong PiP → cả cửa sổ trắng. Chỉ ẩn
   `settingsSection`, `tapToAdjust`, `countdownBarHelper`; app bar ẩn qua
   `binding.toolbar.appBarLayout.visibility`.
2. **PiP recreate**: MainActivity khai báo `configChanges="screenSize|
   smallestScreenSize|screenLayout|orientation|density"` CHỈ để gập/mở không
   reload (quy tắc 13); `onConfigurationChanged` vẫn `relaunch()` (=
   `recreate()`) khi vào/ra PiP, xoay, đổi size class/density — như hệ thống
   làm trước đây; resize thường (kéo thanh chia màn) thì không làm gì. Vào PiP
   vẫn recreate activity. `applyPipUiState()` phải được gọi ở cả `onCreate` lẫn
   `onPictureInPictureModeChanged` (dùng `isInPictureInPictureMode`).
   `recreate()` tự gọi là xếp hàng (khác relaunch của hệ thống): instance cũ
   còn nhận 1 lượt layout ở cỡ mới → check cửa sổ thấp phải bỏ qua khi
   `recreating`, không thì ra PiP recreate 2 lần. Kiểm tra số lần tạo:
   `adb logcat -b events | grep wm_on_create_called`.
3. **PiP aspect ratio**: chỉ nhận 0.418–2.39. Đang dùng `Rational(239, 100)`.
   Cửa sổ PiP chỉ ~258×108dp (ghim bằng `<layout android:minWidth="220dp"
   android:minHeight="108dp">` của MainActivity: PiP lấy kích thước tối thiểu
   này — chỉnh theo tỉ lệ 2.39 — làm mặc định và mức nhỏ nhất; KHÔNG có thì
   One UI tính theo màn: 259×108dp màn ngoài nhưng 430×180dp, min 359×150dp
   màn trong) → thẻ clock phải lấp đầy: bỏ padding 20dp/margin
   16dp, card `MATCH_PARENT` + `CENTER_VERTICAL`, và tắt khung của ToolbarLayout
   (`mainRoundedCorners = NONE`, `setEdgeInsetHorizontal(0f)` — tham số là dp,
   mặc định 10f). Không thì viền đen/trắng quanh thẻ và nhãn thanh đếm bị cắt.
   Cỡ chữ clock trong PiP tự fit theo khung (`fitClockText()`), đừng set cứng.
4. **Dark mode**: `setDefaultNightMode` là trạng thái process — phải re-apply
   trong `onCreate` từ `SettingsRepository.loadDarkMode()` mỗi lần launch.
5. **Time color / second color**: `0` (`COLOR_DEFAULT`) = mặc định. Màu giờ/phút/giây
   (`hourColor`/`minuteColor`/`secondsColor`) đè màu thời gian cho từng cặp số
   (dấu `:` giữ màu thời gian), 0 = theo màu thời gian. `renderClock`
   vẽ bằng `SpannableString` — phần lẻ `RelativeSizeSpan(0.6)`, màu `fractionColor`
   (0 = theo màu giờ); giây
   trong cửa sổ đếm ngược dùng `countdownSecondColor` (fallback `R.color.countdown_green`).
6. **Countdown**: cửa sổ = N giây cuối phút (57..59 khi N=3). Mọi logic nằm trong
   `CountdownWindow.compute()` — đừng viết lại inline trong `renderClock`.
7. **Nguồn giờ**: `TimeRepository.timeSource` mặc định `SOURCE_NTP`, switch `useNtp`
   trong Cài đặt. Sync lỗi thì GIỮ offset cũ (`SyncState.Failed(keptOffset)`).
   Server đã chọn phải restore bằng `TimeRepository.setPreferredServer(loadPreferredServer())`
   trong `onCreate` trước lần sync đầu (sau `setCustomServer(loadCustomServer())`).
   Máy chủ tùy chỉnh: lựa chọn lưu là `SERVER_CUSTOM`, host lưu riêng
   (`custom_ntp_server`, chuẩn hóa qua `NtpClient.normalizeHost`); host này
   cũng nằm trong `TimeRepository.candidates` (auto + benchmark). Nút
   "Chọn máy chủ nhanh nhất" = benchmark rồi GHIM máy chủ thắng (`selectServer`).
   Thắng = sai số nhỏ nhất (delay/2 + root dispersion), hòa thì delay nhỏ hơn —
   tức máy chủ nhanh nhất trừ khi đồng hồ của nó kém (pool.ntp.org 16ms ±49ms
   xếp sau cloudflare 10ms ±6ms); auto mỗi lần sync cũng chọn như vậy.
8. **ColorPickerPreference** phải `android:persistent="false"`: nó persist giá trị
   đang hiển thị lúc attach → ghi đè marker `0` (mặc định). `SettingsRepository`
   là nơi duy nhất ghi màu; fragment chỉ hiển thị.
9. **SeekBarPreferencePro**: nút +/− chỉ gọi `callChangeListener` (onProgressChanged
   nhận `fromUser = false`) → nghe bằng `onNewValueUnsafe<Int>`, không dùng
   `setSeekBarChangeListeners`. `MainActivity.onStart` reload settings cho chắc.
   Dùng `app:seekBarMode="level_bar"` — `standard` + tick mark (mặc định bật)
   vẽ cả track xanh đè chấm xám, trông như lỗi.
10. **Độ chính xác**: lưu `clockFractionDigits` (0/1/3), migrate từ boolean cũ
   `show_milliseconds`. PiP dùng đúng độ chính xác user chọn.

11. **Ngôn ngữ**: `values/strings.xml` (không qualifier) là **tiếng Anh**
   (`res/resources.properties`: `unqualifiedResLocale=en`, cần cho
   `generateLocaleConfig`; KHÔNG có `values-en`), tiếng Việt ở
   `values-vi/strings.xml`. Bản dịch ở `values-<locale>/strings.xml` — thêm/sửa
   chuỗi user-facing thì phải thêm vào TẤT CẢ thư mục đó (chuỗi kỹ thuật thì
   `translatable="false"`, CHỈ ở `values/`). Không ghép chuỗi cứng trong code — dùng
   format string. Ngôn ngữ app do `AppCompatDelegate.setApplicationLocales` giữ
   (LocaleManager trên 13+, `AppLocalesMetadataHolderService` autoStoreLocales
   dưới 13) — KHÔNG lưu vào SharedPreferences; dropdown `appLanguage` là
   `persistent="false"` và được gán lại trong `onResume` (`renderLanguage()`),
   không thì nó khôi phục giá trị cũ từ saved state khi đổi ngôn ngữ từ hệ thống.
   Thêm ngôn ngữ mới = thêm thư mục `values-xx` + tag BCP 47 vào
   `R.array.app_locale_tags`. Mã cũ của Android: `iw`=he, `in`=id, `tl`=fil,
   `b+sr+Latn`=sr-Latn. Thử nhanh: `adb shell cmd locale set-app-locales
   vn.timing.saleclock --locales ar` (RTL).

12. **Animation/transition**: màn mở từ drawer gọi `prepareActivityTransformationTo()`
   TRƯỚC `super.onCreate` và `setCustomBackAnimation(binding.root)` sau
   `setContentView`; mở bằng `transformToActivity(view, intent)` (không
   `startActivity` trực tiếp). Settings vừa là đích vừa mở About (dòng "Thông
   tin ứng dụng" phóng thành màn mới, view dòng lấy qua `PreferencePositionCallback`
   + `findViewHolderForAdapterPosition`) → gọi `prepareActivityTransformationFrom()`
   TRƯỚC `...To()` (`...To` gọi `findViewById` = cài decor, `requestFeature` sau đó
   crash). Transition name theo màn đích (`<tên>.<class>`) để không trùng tên
   content của màn trung gian. `setCustomBackAnimation` làm cửa sổ translucent →
   MainActivity chỉ bị PAUSE (không stop) khi Settings/About mở, nên reload
   settings nằm ở `onResume`, đừng chuyển về `onStart`. `iconAnimationStartMillis`
   của splash là epoch millis → so với `System.currentTimeMillis()` (dùng
   `uptimeMillis` sẽ kẹt splash vĩnh viễn).

13. **Máy gập**: gập/mở KHÔNG recreate (user yêu cầu không reload): đổi màn
   (cạnh ngắn của `computeMaximumWindowMetrics` khác `boundScreen`, hoặc qua
   ngưỡng sw600 của nav rail) → `rebindForNewScreen()` inflate lại view tại
   chỗ (`bindViews()`) vì NavDrawerLayout chỉ chọn drawer/nav rail lúc inflate
   (`inflateDefaultView`). Nav rail inflate mới mặc định MỞ (launch thường thì
   restore state đóng nó) → đóng không animation. Đóng drawer cũ trước khi
   bỏ: back callback của ToolbarLayout cũ không tự hủy khi detach. Xoay vẫn
   recreate. Gập lúc màn đã khóa (Swipe up/Never, hoặc tắt màn trước): đổi
   config bị giữ tới khi app hiện lại (`onConfigurationChanged` trước
   `onStart`) → chỉ inflate lại, KHÔNG morph (lifecycle < STARTED). Policy gập
   của Samsung (FoldDisplayController/FoldingPolicy, log `buildFoldingPolicyInfo`)
   chỉ chạy khi base state đổi (bản lề thật) — `cmd device_state state` là
   override nên không test được Swipe up/Never bằng adb. Đổi tư thế (mở hờ ↔ mở phẳng) thì KHÔNG — Flex mode theo dõi live bằng
   `WindowInfoTracker` (`androidx.window`, cùng bản 1.2.0 mà sesl
   slidingpanelayout đã kéo vào). `fitClockText()` chỉ "lấp đầy" thẻ (theo cả
   cao) khi chiều cao thẻ cố định (PiP `MATCH_PARENT`, tabletop px) — với
   `WRAP_CONTENT` mỗi lượt layout sẽ co chữ thêm 5% đến tí hon. Vị trí bản lề
   so với nội dung phụ thuộc app bar/nav rail → `layoutFlex()` chạy trong
   `OnGlobalLayoutListener`, chỉ set khi giá trị đổi (không lặp). Đổi tư thế
   cần vài lượt layout (`layoutFlex()`, `fitClockText()` post sau khi thẻ đổi
   cỡ) → `morphPosture()` áp tư thế rồi `settleLayout()` chạy các lượt đó
   NGAY (measure/layout decor view thủ công) trước frame đầu, để morph bắt đầu
   từ vị trí cuối cùng và không lộ frame dở dang. KHÔNG dùng
   `TransitionManager`/`MaterialContainerTransform` cho việc này: chúng chụp
   vị trí cuối ở preDraw đầu tiên = layout chưa ổn định. Morph vẽ thẻ trong
   overlay của root (thẻ thật alpha 0, con của thẻ vẽ live bằng
   `child.draw()` nên đồng hồ vẫn chạy); nút/dòng gợi ý trượt bằng
   translation + scale, `clipChildren` của cha (tới scroll view) tắt tạm thời
   — không thì nút bị cắt bởi trang hẹp của book. Đo vị trí bằng
   `contentOrigin()` (scroll view + left/top), KHÔNG `getLocationInWindow()`
   của content/con của nó: cái đó tính cả transform đang animate. Dòng gợi ý chuyển
   cha (thẻ ↔ `settingsSection`) bằng `placePrecisionHint()`; book đổi
   `content` sang HORIZONTAL + đảo thứ tự con (`setContentPanes()`), RTL dùng
   start/end. Nav rail (bấm hamburger ở màn trong) resize `content` MỖI frame khi
   trượt → listener global layout `settleLayout()` ngay (không trễ 1 frame —
   trễ là thẻ rung/bị cắt). Book: 2 trang ↔ 1 trang quyết theo trạng thái
   rail SẼ tới ngay từ frame đầu (`watchNavRail()` — nghe thẳng
   `SlidingPaneLayout.addPanelSlideListener`; `setDrawerStateListener` của
   NavDrawerLayout KHÔNG báo nav rail) và morph (`morphRelayout()`, trước đó
   layout lại kiểu cũ ở bề rộng hiện tại bằng `forcedSplit` để điểm bắt
   đầu đúng). Đóng rail: trang đầu có sẵn bề rộng cuối (`closedStartPage`),
   `content` gravity END nên rail chỉ "mở màn" che nó. Pane của rail lúc
   ĐÓNG hẹp hơn ~36px so với lúc trượt/mở → trang của thẻ giữ bề rộng lúc
   đóng (`closedEndPage`, dư dồn sang mép xa bản lề), không thì mô tả xuống
   dòng khác ngay khi rail nhúc nhích. Mover (nút, dòng gợi ý) vẽ trong
   overlay (`MoverMorphDrawable`, view thật alpha 0): nền (pill) co giãn
   theo bounds nội suy, chữ KHÔNG scale — chỉ crossfade khi xuống dòng khác
   (crossfade chữ giống hệt làm chữ mờ giữa chừng); vị trí đích đọc live mỗi
   frame (layout còn chạy theo rail); morph của rail clip theo `scroll`
   nhưng mép rail ĐẨY mover theo chứ không cắt (pill bị cắt vuông trông
   như lỗi). Nút (có nền) vẽ TRÊN thẻ, chữ trần (dòng gợi ý) vẽ DƯỚI thẻ
   (trên thì đè lên chữ của thẻ). Lượt `forcedSplit` giữ nguyên bề rộng
   trang đầu (`keptStart`) — hẹp lại 1 frame là dòng gợi ý xuống dòng ngay
   frame đầu của morph. Tiêu đề toolbar cũng tránh bản lề (`placeTitle()`): rail mở (thẻ
   một mình ở trang cuối) hoặc tiêu đề cắt ngang bản lề → `titleMarginStart`
   đẩy sang trang cuối, thẳng mép thẻ; morph của rail coi nó là mover
   (viewport = `railPane`, cả app bar). Mover ẩn bằng `INVISIBLE`, KHÔNG
   alpha: CollapsingToolbarLayout đặt lại alpha tiêu đề
   (`seslSetTitleAlpha`) mỗi lượt layout → ra 2 tiêu đề. Thẻ đổi cỡ < 10% → chỉ vẽ nội dung live (ảnh
   chụp cũ làm đồng hồ đứng hình). Flex mode tắt `isExpandable` của app bar; bật lại thì app bar tự
   bung ra kể cả màn ngang → phải `setExpanded(!landscape, false)` như
   `ToolbarLayout.refreshLayout`. `onStop` giữa lúc morph → `end()` (nhảy về
   frame cuối).
   Morph gập/mở: `screenState()` (bounds thẻ/nút + cạnh ngắn màn hình) +
   ảnh nội dung thẻ cũ chụp trước khi inflate lại → `morphFromOtherScreen()`
   → `morphFrom()` ở preDraw đầu tiên (sau `settleLayout()`): cỡ dp giữ
   nguyên (tối đa bằng cửa sổ), tâm theo tỉ lệ cửa sổ. Nếu hệ thống vẫn
   relaunch (gập kèm thay đổi manifest không khai báo) thì
   `onSaveInstanceState` lưu `screenState()` và `onCreate` morph từ đó
   (không có ảnh cũ → nội dung live suốt). Mở qua tư thế mở hờ: báo cáo tư thế đầu tiên có
   thể tới giữa morph → `morphPosture()` nối tiếp. Test: animation 400ms còn
   screenrecord màn trong chỉ bắt đầu được sau khi màn bật → tạm `settings put
   global animator_duration_scale 5` (nhớ `settings delete` sau đó; scale
   này làm chậm cả hiệu ứng mờ của hệ thống).
   Ở nav rail (màn trong) OneUI KHÔNG thêm lề thích ứng cho nội dung như ở
   drawer mode — đừng giả định nội dung đã được giới hạn bề rộng.
   Ngoài book (phẳng dọc/ngang, tabletop), bấm hamburger: rail bóp `content`
   từng frame → thẻ co dần, chữ mô tả xuống dòng giữa chừng, clock fit trễ 1
   frame (giật). Nên `followNavRail()` ngay frame đầu của slide GHIM
   `content` ở bề rộng CUỐI (`pinContentWidth()`, gravity END → rail chỉ
   trượt che/mở phần dư) rồi morph thẻ + nút tới đó (`morphRailContent()`);
   rail dừng → `unpinContentWidth()` trả MATCH_PARENT. Morph này KHÔNG chạy
   theo đồng hồ 400ms mà theo offset của rail (`railMorph`, animator
   `driven` không start, `setCurrentFraction` mỗi `onPanelSlide`): giữ tay
   kéo chậm thì thẻ đi cùng rail (bản theo giờ tới đích từ lâu, rồi giật lần
   nữa lúc dừng), kéo ngược thì morph chạy lùi (không mở morph mới). Thả về
   chỗ cũ → `endRailMorph()` ghim lại bề rộng lúc bắt đầu + `settleLayout()`
   rồi mới `end()` (frame cuối = layout cũ, không giật). Thử kéo chậm:
   `adb shell "input motionevent DOWN 120 1500; sleep 0.1; input motionevent
   MOVE 140 1500; …; input motionevent UP …"` trong MỘT lệnh adb shell (mỗi
   lệnh adb qua bridge ~4s). Bề rộng mở/đóng đo lúc
   nghỉ (`railOpenWidth`/`railClosedWidth`) — KHÔNG bằng đúng `±
   getNavRailSlideRange()` (lệch 73–108px), lần đầu đoán → lúc dừng morph
   nhẹ phần lệch. Callback slide chạy GIỮA lúc vẽ (`computeScroll()` của
   SlidingPaneLayout) → morph phải vẽ ở overlay của chính SlidingPaneLayout
   (cha `railPane`): overlay của drawerLayout đã ghi xong frame đó → frame
   đầu thẻ/nút biến mất. Thẻ morph chạm mép rail thì bị ÉP (giữ góc bo),
   không cắt vuông. Morph của rail (cả book) KHÔNG crossfade ảnh chụp nội
   dung thẻ (user: trông như "refresh" mỗi lần bấm hamburger) — truyền
   `anchor = clockText`: chỉ vẽ nội dung live, đồng hồ giữ đúng chỗ/cỡ cũ ở
   frame đầu rồi nội suy sang mới; con khác không scale (chữ nhỏ phóng to
   trông lạ), bám theo đồng hồ, chỉ thu nhỏ khi rộng hơn thẻ đang bay.
   Clock to theo bề rộng nhưng giới hạn theo chiều cao dư: đo bằng
   `scroll.height` (viewport khi app bar thu gọn) vì `fillViewport` kéo
   `content` cao bằng màn; nghe cả đổi chiều cao của `scroll` (kéo thanh chia).
   PiP (One UI dùng PiP2, đã decompile SystemUI): mở màn khi đang PiP thì hệ
   thống giữ tỉ lệ so với kích thước PiP tối đa (`mBoundsScale` = rộng/max,
   tính lại mỗi `setBounds`; `PipController.updateBoundsOnDisplayChange` =
   max mới × tỉ lệ). Max = cạnh ngắn màn trừ inset → 258dp ≈ 0.8 max màn
   ngoài → ~560×234dp màn trong (SM-F976U). Đang ở PiP thì app KHÔNG
   sửa được: không có API set bounds, đổi aspect ratio giữ tỉ lệ
   (`getSizeForAspectRatio`), và activity PiP KHÔNG được `startActivity`
   (BAL chặn: `callingUidHasVisibleNotPinnedActivity: false`, chỉ lọt trong
   ~10s grace sau khi mở app) → user chụm tay thu nhỏ.
   PiP2 còn NHỚ tỉ lệ cho lần vào PiP sau (`PipReentryState`, lưu mỗi lần
   thoát PiP; xóa khi app khác vào PiP hoặc khi task vừa ở PiP bị XÓA —
   `onTaskRemoved` lúc state exited-pip). Nên nút "Thu nhỏ" trên màn lớn hơn
   màn đã VÀO PiP lần trước (`pipScreen`, set ở `onCreate` khi đang PiP — đổi
   màn lúc đang PiP không cập nhật) → `restartIntoPip()`: mở task mới (intent
   launcher + `MULTIPLE_TASK`, splash trơn) rồi `finishAndRemoveTask()`;
   instance mới chờ instance cũ `onDestroy` + 150ms (SystemUI nhận
   task-removed) rồi mới vào PiP — vào sớm (onResume/focus) thì vẫn ra cỡ
   nhớ. Đo: `dumpsys ... WMShell | grep -E "PipReentryState|mLastPipComponentName"`.
   `<layout minHeight=108dp>` cũng cho pop-up/chia màn thấp tới 108dp → cửa sổ
   < `SHORT_WINDOW_DP` (220) dùng thẻ gọn như PiP (`compactUi`). Quyết định ở
   `onCreate` theo `WindowMetricsCalculator` (cả cửa sổ) và `recreate()` khi
   resize vượt ngưỡng — ẩn app bar lúc runtime để lại khung cũ (GONE giữ
   bottom/measuredHeight) nên behavior cuộn vẫn chừa 1 dải trống 56dp.

## Kế hoạch tính năng

Spec + kế hoạch cho các tính năng sắp làm ở `docs/plans/` (bắt đầu từ
`README.md`: thứ tự làm, checklist chung). Làm xong tính năng nào thì cập
nhật mô tả ở đầu file này và xóa/đánh dấu plan tương ứng.

## Dependencies (mavenLocal!)

`oneui-design` + các module `sesl.*` KHÔNG có trên Maven Central — được build
từ source vào `~/.m2/repository` (mavenLocal):

- Nguồn tại `/home/kali/libs/`: `sesl-androidx` (branch sesl-androidx-sesl8),
  `sesl-material-components-android` (sesl8/master), `oneui-design` (main)
- Version pin trong `gradle/libs.versions.toml` phải khớp artifact đã publish:
  appcompat `1.8.0+1.0.21-sesl8+rev3`, core `1.19.0+1.0.7-sesl8+rev1`,
  material `1.12.0+1.0.32-sesl8+rev3`, oneui-design `0.9.20+oneui8`
- `sesl.androidx.*` thay thế `androidx.core` cùng package — KHÔNG thêm
  `androidx.appcompat`/`androidx.core` thường sẽ gây duplicate class.
- Nếu build thiếu: xem `/home/kali/libs/build-sesl2.sh`, `build-material.sh`,
  `build-pickers.sh`, `build-oneui.sh`.

## Widget OneUI hay dùng

- `dev.oneuiproject.oneui.layout.ToolbarLayout` / `DrawerLayout` (root layout;
  drawer content = child với `app:layout_location="drawer_panel"`)
- `dev.oneuiproject.oneui.widget.RoundedLinearLayout` (`app:roundedCorners="all"`)
- `androidx.appcompat.widget.SeslSwitchBar` → `addOnSwitchChangeListener(...)`,
  `setChecked(...)` (KHÔNG có property `isChecked` setter kiểu Kotlin)
- `androidx.appcompat.widget.SeslSeekBar` → `setOnSeekBarChangeListener(SeslSeekBar.OnSeekBarChangeListener)`
- `androidx.appcompat.widget.SeslProgressBar`, `SeslSpinner` (không có — dùng AppCompatSpinner)
- Color picker: `androidx.picker3.app.SeslColorPickerDialog(context, OnColorSetListener, initial, recentColors, alphaSlider)`

## Style code

- Kotlin, ViewBinding (`buildFeatures.viewBinding = true`), không Compose
- User-facing string: tiếng Anh ở `res/values/strings.xml`, tiếng Việt ở
  `res/values-vi/strings.xml` (+ các bản dịch khác)
- Màn chính giữ tối giản: clock card + minimize button; mọi setting vào drawer
- Log debug gắn `Log.d("Tag", ...)` kiểu `PiPDebug` — xóa trước khi release

## Đã biết lỗi môi trường

- `~/.gradle/.m2` PHẢI là symlink → `~/.m2` (Gradle 9 tra mavenLocal tại đó)
- Bridge rdb hay rớt giữa install — `adb kill-server && adb connect localhost:58391`
  rồi cài lại; `install` treo >2 phút thì kill, push `/data/local/tmp` không nhanh hơn
- Bridge rdb đóng phiên (`error: closed`, sau đó offline vài phút → `adb
  kill-server` + `adb connect` lặp lại) khi lệnh gọi `sh`: `sh -c '…'`,
  `sh file.sh`, `run-as <pkg> sh -c '…'`, cả `svc …` (là script sh — vd `svc power
  stayon`, 2026-10-28) (đã thử 2026-10-27; `$(…)`,
  `$((…))`, `printf`, redirect thì không sao). Cũng hay rớt với `adb push` /
  gửi dữ liệu qua stdin. Ghi file vào app: tạo bằng `awk … > /data/local/tmp/x`
  rồi `run-as <pkg> cp /data/local/tmp/x files/x` (không `sh -c`). Máy test
  là máy Samsung Remote Test Lab (thông báo "Remote Test Lab"/"RTLAssistant").
  Đổi giờ máy qua adb (`cmd time_detector suggest_manual_time`): phiên bị cắt,
  máy offline cả giờ và về thì app đã bị gỡ (2 lần, 2026-10-27) — đừng dùng.
  Đổi bằng UI Cài đặt (mobile-mcp: Cài đặt → Quản lý chung → Ngày và giờ → tắt
  tự động → Đặt giờ, chạm số để gõ) thì KHÔNG sao (2026-10-28); xong nhớ bật lại
  "Ngày và giờ tự động". Logic ACTION_TIME_CHANGED cũng có test JVM
  (`ClockChangeTest` → `SyncHistory.onClockChanged`).
- `uiautomator dump` fail khi app tick liên tục (không idle) — chụp `screencap`
  + đọc ảnh thay thế
- Máy test hay tự xoay ngang/dọc giữa các lần mở app. Quay splash bằng
  `screenrecord` lúc đang xoay sẽ ra ẢNH CHỤP xoay (RotationLayer) → icon trông
  như "đứng hình" dù AVD chạy bình thường; quay lại vài lần, lấy lần không xoay.
  Máy không có ffmpeg — giải mã mp4 bằng GStreamer qua python `gi`.
