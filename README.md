# 14Widget

Put any transparent PNG straight on your Android home screen — and recolor it without
leaving the launcher.

14Widget is a tiny, dependency-free Android app (framework APIs only, no AndroidX in the
app itself) that shows a picture as a home-screen widget. Its Material-style light/dark UI
(cards, ripples, sliders, switches, rounded dialogs) is hand-built from framework drawables,
and it ships with a proper adaptive launcher icon. The picture is never cropped or
stretched: it scales to the largest size that fits the widget box, keeps its own aspect
ratio, and everything left over stays fully transparent. Tapping the widget does nothing;
it is purely decorative.

## Features

### Widget
- Any image as a resizable home-screen widget: transparent PNG/WebP directly, or JPG and
  other opaque formats made transparent with the editor's Alpha channel section.
- Aspect ratio preserved at every size (`fitCenter`), alpha channel kept intact.
- One private PNG copy per widget instance — survives reboots, source file deletion and
  moved files, with **no storage permissions**.
- Add it from the launcher's widget list, or pin it from the app on Android 8+.

### PNG editor (long-press the widget → **Edit**)
Long-pressing a placed widget and choosing **Edit** opens a full editor page (also
reachable via the app's **Edit** button):

- **Preview** — the picture on a checkerboard so transparency is obvious.
- **Alpha channel** (first section) — turn a JPG or any other opaque image into a
  transparent one: pick **Luminance**, **Invert luminance**, **Red**, **Green** or **Blue**
  as the new alpha channel (white = opaque, black = transparent; inverted for the opposite).
  The visible pixels keep the **Image** colors by default, or become **Luminance** /
  **Invert luminance** grayscale, or a flat color: **Black**, **White**, **Royal green**
  (#136207) or any **Custom** color. Existing transparency is preserved (multiplied in).
- **Adjust colors** — hue rotation (−180°…+180°), saturation (0…200 %) and invert.
  Sliders preview live; **Apply** bakes the change in.
- **Replace a color** — swap one color for another (red → green, black → white, …) with
  an adjustable tolerance. Pick the source color from a color picker or tap directly on
  the image; pick the target color from the HSV picker.
- **Fill** — repaint the whole picture with **one color** or a **linear gradient**
  (two colors + angle). The alpha channel is preserved exactly: transparent areas stay
  transparent, soft edges stay soft.
- **Undo / Reset** — a small undo stack plus reset to the originally loaded picture.
- **Open…** — load any image (PNG, WebP, JPG, GIF, BMP, HEIC, …) into the editor via the
  system file picker.
- **Save to widget** — stores the result as a lossless PNG in the app's private space and
  repaints the widget immediately.
- **Export** — exports the edited picture as **PNG** or **WebP** (both lossless, alpha
  kept) to Downloads:
  - Android 10+: written to `Downloads/14Widget/` via MediaStore (no permissions).
  - Android 5–9: the system "create document" dialog lets you save to Downloads or any
    folder (again, no permissions).

## Requirements

- Android 5.0+ (minSdk 21), targets Android 14 (SDK 34).
- To build: JDK 17, Android SDK (platform 34, build-tools 34.0.0), Gradle 8.7+ (or use
  Android Studio).

## Build

```bash
# point ANDROID_HOME at your SDK (or create local.properties with sdk.dir=...)
export ANDROID_HOME=/path/to/android-sdk

./gradlew assembleDebug          # APK: app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest      # JVM tests (Robolectric): widget + editor behavior
```

Or open the project in Android Studio and press Run. A Gradle wrapper (`./gradlew`) is included,
so a plain JDK 17 + Android SDK install is enough.

## How to use

1. Long-press an empty spot on your home screen and choose **Widgets**.
2. Find **14Widget** and drag it onto the home screen.
3. The gallery opens straight away — pick your transparent PNG.
4. Long-press the widget and drag the handles to resize it.
5. Long-press the widget and tap **Edit** to recolor, fill, replace the picture or export it.

## Project layout

```
app/src/main/java/com/qwen/photowidget/
├── MainActivity.java            # helper screen: pin a widget, list + edit placed widgets
├── PngWidgetProvider.java       # AppWidgetProvider: update/resize/delete callbacks
├── WidgetConfigureActivity.java # first placement: picker; long-press Edit: opens editor
├── EditorActivity.java          # the PNG editor page (preview, adjust, replace, fill, save)
├── PngEditor.java               # pure bitmap ops: hue/sat/invert, color replace, solid/gradient fill
├── ColorPickerDialog.java       # minimal HSV color picker (framework AlertDialog)
├── WidgetRenderer.java          # fits the bitmap into the widget box, builds RemoteViews
├── WidgetStore.java             # one private PNG per widget instance
└── ImageLoader.java             # safe downsampling decode that keeps alpha
```

Tests live in `app/src/test/java/` and run on the JVM with Robolectric (real layouts,
real PNG encode/decode, real bitmap math).

## Privacy

No permissions, no network, no analytics. Images are copied into the app's private
storage; exports go only where you choose (Downloads or a folder you pick).
