# AGENTS.md — timing (Đồng hồ săn sale)

Hướng dẫn cho AI agents (và người mới) làm việc trong repo này.

## App là gì

Android app "Đồng hồ săn sale" — đồng hồ mili-giây chính xác cao để săn sale:
- NTP sync (Cloudflare/Google/Pool, chọn server, benchmark) — KHÔNG dùng HTTP time API
- Đồng hồ `HH:mm:ss.mmm` (ms màu cam), tap đổi đơn vị hiển thị
- Tap vào đồng hồ → popup chọn giây 00–59 làm "anchor" hẹn giờ
- Thanh quét 3-2-1-0 chạy trong N giây cuối trước anchor (N cấu hình 1–10)
- PiP "thu nhỏ đồng hồ": thẻ ngang ratio 2.39:1, chỉ clock + countdown bar
- Drawer (NavDrawerLayout) chỉ là menu icon đơn giản kiểu Sudoku: một dòng
  "Cài đặt" → mở `SettingsActivity` fullscreen (ToolbarLayout + nút back,
  các thẻ bo tròn `RoundedLinearLayout` + style `SettingsCard`). Phần Giao diện
  là design picker kiểu Sudoku: 2 ô xem trước Sáng/Tối (radio + label cam) và
  switch "Nền: theo hệ thống" override 2 radio (bật → radio mờ đi).
  KHÔNG nhét tùy chỉnh vào drawer, KHÔNG có menu 3 chấm.

## Lệnh build

```bash
export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64
export ANDROID_HOME=$HOME/android-sdk
./gradlew --console=plain --no-configuration-cache -x lint :app:assembleDebug
```
- APK out: `app/build/outputs/apk/debug/app-debug.apk`
- AGP 9.3.2 dùng **built-in Kotlin 2.4** — KHÔNG áp plugin `org.jetbrains.kotlin.android`
  (AGP sẽ báo lỗi "no longer required"). Muốn thêm Kotlin plugin nào thì dùng version
  `kotlin = "2.4.10"` để kéo đúng KGP.
- `compileSdk = 37` + `compileSdkMinor = 1` (oneui-design yêu cầu minCompileSdk 37.1)
- KHÔNG dùng `com.google.android.material.button.MaterialButton` — theme `OneUITheme`
  không phải Theme.MaterialComponents → crash lúc inflate. Dùng `AppCompatButton` +
  style `OneUI.ButtonStyleOutline` / `OneUI.ButtonStyleColored`.
- Device: `adb connect localhost:58391` (rdb bridge). Screencap qua bridge trễ ~5s.

## Kiến trúc

```
app/src/main/java/vn/timing/saleclock/
├── MainActivity.kt        # màn chính + drawer menu + renderClock() + PiP state
├── SettingsActivity.kt    # màn cài đặt fullscreen: NTP, đếm ngược, màu, dark mode
├── settings/SettingsRepository.kt   # SharedPreferences: màu, cửa sổ đếm ngược, dark mode, server
├── time/
│   ├── NtpClient.kt       # SNTP UDP/123, query cả 3 server, giữ sample min-delay
│   └── TimeRepository.kt  # offset = ntp - system; nowMillis() áp offset; syncNowBlocking()
└── view/CountdownBarView.kt  # custom view: track + tick + fill xanh + nhãn 3 2 1 0
```

- Luồng giây: `ticker` chạy mỗi 50ms (canh boundary) → `renderClock()`.
  Mọi logic thời gian đọc qua `TimeRepository.nowMillis()` — KHÔNG gọi
  `System.currentTimeMillis()` trực tiếp trong render.
- NTP offset tính bằng công thức 4 mốc; cả 4 mốc local PHẢI cùng timeline
  (`System.currentTimeMillis()`, không trộn `nanoTime()`).
- Re-sync mỗi 60s khi app mở (đồng hồ VM/thiết bị trôi được vài ms/s).

## Quy tắc quan trọng (đã từng crash vì mấy cái này)

1. **PiP**: `binding.toolbar` là ROOT view (ToolbarLayout) — tuyệt đối không set
   `visibility = GONE` trên nó trong PiP → cả cửa sổ trắng. Chỉ ẩn
   `settingsSection`, `tapToAdjust`, `countdownBarHelper`; app bar ẩn qua
   `binding.toolbar.appBarLayout.visibility`.
2. **PiP recreate**: manifest KHÔNG khai báo `configChanges` → vào PiP sẽ
   recreate activity. `applyPipUiState()` phải được gọi ở cả `onCreate` lẫn
   `onPictureInPictureModeChanged` (dùng `isInPictureInPictureMode`).
3. **PiP aspect ratio**: chỉ nhận 0.418–2.39. Đang dùng `Rational(239, 100)`.
4. **Dark mode**: `setDefaultNightMode` là trạng thái process — phải re-apply
   trong `onCreate` từ `SettingsRepository.loadDarkMode()` mỗi lần launch.
5. **Time color / second color**: `0` (`COLOR_DEFAULT`) = mặc định. `renderClock`
   vẽ bằng `SpannableString` — ms luôn cam (`R.color.ms_accent`), giây trong
   cửa sổ đếm ngược dùng `countdownSecondColor` (fallback `R.color.countdown_green`).
6. **Countdown anchor**: `targetSecond == null` → cửa sổ là 57..59 (cuối phút).
   Có anchor → cửa sổ là N giây **trước** anchor (wrap qua 0 khi cần).
   `windowStart = (anchor - window + 60) % 60`.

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
- Tiếng Việt cho mọi user-facing string (`res/values/strings.xml`)
- Màn chính giữ tối giản: clock card + minimize button; mọi setting vào drawer
- Log debug gắn `Log.d("Tag", ...)` kiểu `PiPDebug` — xóa trước khi release

## Đã biết lỗi môi trường

- `~/.gradle/.m2` PHẢI là symlink → `~/.m2` (Gradle 9 tra mavenLocal tại đó)
- Bridge rdb hay rớt giữa install — `adb kill-server && adb connect localhost:58391`
  rồi cài lại; `install` treo >2 phút thì kill, push `/data/local/tmp` không nhanh hơn
- `uiautomator dump` fail khi app tick liên tục (không idle) — chụp `screencap`
  + đọc ảnh thay thế
