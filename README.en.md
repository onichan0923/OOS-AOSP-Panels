<p align="center">
  <img src=".github/shirasagi.svg" width="160" height="160" alt="Shirasagi app icon">
</p>

<h1 align="center">Shirasagi · OPlus AOSP Panels</h1>

<p align="center">
  <a href="README.md">繁體中文</a> · <strong>English</strong> · <a href="README.ja.md">日本語</a>
</p>

**Shirasagi** is an LSPosed module that brings AOSP Quick Settings, the notification shade and status bar components to the global version of ColorOS 17. To use AOSP Quick Settings, select the Classic layout.

[Stable releases (GitHub Releases)](https://github.com/onichan0923/OOS-AOSP-Panels/releases) · [Test builds (GitHub Actions)](https://github.com/onichan0923/OOS-AOSP-Panels/actions/workflows/build-apk.yml)

## Features

| Area | Features |
| --- | --- |
| Lock screen widgets | Swipe left on the lock screen to open the AOSP widget hub. If the system has no widget picker, enabling the launcher scope allows the hub to use the OPlus widget list. Restart SystemUI after changing this setting. |
| App bubbles | Select “Open in a bubble” from the home screen shortcut menu, recent apps or the floating window menu. Requires the launcher and SystemUI scopes and support from the system. |
| Edit home screen widgets | Touch and hold a widget to reopen its settings. Requires the launcher scope and a widget that supports reconfiguration. |
| Quick Settings and status bar | AOSP tiles and brightness slider, media cards, two columns in landscape, optional clock seconds, optional battery time estimates in expanded Quick Settings, clock and date shortcuts to alarms and calendar, a separate Android screen recording tile and the AOSP battery icon |
| Haptics | Choose AOSP or OPlus haptic feedback when you press and hold a notification, tap or long-press a tile, or adjust the brightness. Both options respect the system setting for touch feedback |
| OOS Quick Settings | Replace individual panels for Internet, Bluetooth, media output, Do Not Disturb, torch brightness, user switching and privacy |
| Notifications | With AOSP notification controls enabled, long-press a group summary to expand it or an individual notification to adjust alerts or conversation settings. Android decides which options are available. With COE, the panel matches the corners of the notification you pressed. In Classic mode with AOSP Quick Settings, the History, Clear all and Settings buttons use COE notification colours when available and system colours otherwise |
| Lock screen | Optional AOSP PIN, password and pattern screens. You can enable auto-confirm for PINs of six or more digits. Group extra notification icons in a pill. Use consistent text sizes or solid theme backgrounds for the bottom pills |
| Screenshots | AOSP preview with a picker for full-screen, floating window and split-screen captures. Add a Delete button or show Mind Space, which is hidden by default |
| Clipboard | AOSP preview and an option to hide clipboard access notices for App Services and Link to Windows |
| System | Android permission prompts, an AOSP-style Sharesheet, an “Open” button in App info, Bluetooth device details and the keyboard picker. On supported devices, you can hide suggestions to disconnect the VPN |
| Home screen and icons | Change the shape of home screen icons, including the default OPlus icons if you wish. Icon pack colours can update automatically when your wallpaper colours change or you switch between light and dark modes |
| Module settings | Check feature status in Diagnostics. Back up or restore switches and the home screen icon shape under About |

The module saves your switch settings. You can close the settings app without affecting the module. When upgrading from an earlier version, restart SystemUI if prompted. Shirasagi imports your existing settings the first time it connects.

Choose a home screen icon shape, then turn on “Also apply to system icons” to use it on splash screens that follow the Android icon mask. Restart your phone after first granting System Framework access in LSPosed. Apps that draw their own splash screen may look unchanged. Turn off the option before removing the module or revoking the scope.

## Support Shirasagi

Shirasagi is completely free. If you like the project, you’re welcome to leave a tip. Thank you 🥺

[Leave a tip on Ko-fi](https://ko-fi.com/yurei_oni) · [Open the full-size WeChat code](res/raw/support_wechat.png?raw=true)

<img src="res/raw/support_wechat.png" width="280" alt="WeChat tip code for Shirasagi">

## Licence

The project’s original code is licensed under the [GNU General Public License, version 3 only](LICENSE) (`GPL-3.0-only`). If you distribute a modified APK, you must provide recipients with the complete corresponding source code for that version under GPLv3. For stable builds, download “Source code” from the same GitHub release. For test builds, follow the commit linked from the corresponding Actions run. Third-party components and assets retain their respective licences.

## Project references

| Project | Use |
| --- | --- |
| Android Open Source Project (AOSP) | [Landscape layout](https://android.googlesource.com/platform/frameworks/base/+/refs/tags/android-17.0.0_r1/packages/SystemUI/compose/features/src/com/android/systemui/shade/ui/composable/) · [Do Not Disturb](https://android.googlesource.com/platform/frameworks/base/+/5db0901c639ecae8d034c2b12b67ae26e749aed1/packages/SystemUI/src/com/android/systemui/statusbar/policy/ui/dialog/ModesDialogDelegate.kt) · [Wi-Fi auto-join](https://android.googlesource.com/platform/packages/modules/Wifi/+/refs/heads/android17-release/framework/java/android/net/wifi/WifiManager.java) |
| [AOSP SystemUI](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/packages/SystemUI/res/drawable/) and [Material Icons](https://github.com/google/material-design-icons) | Screenshot, clipboard and recording icons · [Icon sources](resources/META-INF/material-symbols/SOURCES) · [Licence](resources/META-INF/material-symbols/LICENSE) |
| [Material Symbols](https://github.com/google/material-design-icons/tree/10ecc14790612ca8fd164e3f4ffe9c16fc50d5b7) | Settings icons · [Apache License 2.0](resources/META-INF/material-symbols/LICENSE) |
| [Material Components for Android](https://github.com/material-components/material-components-android/releases/tag/1.14.0) | Material 3 Expressive settings UI |
| [libxposed API](https://github.com/libxposed/api/releases/tag/102.0.0) | SystemUI integration |
| [COUI Expressive (COE)](https://t.me/couiexpressive) | System icon mask reference, notification corners and footer colours |

Thanks to **酷安@冰神纪元** for sharing **OplusX** and guidance on media artwork, notification clipping, the lock screen shade, app bubbles and lock screen widgets.

## Version history

<details>
<summary>0.6.43 to 0.6.30</summary>

### 0.6.43

- On the home and lock screens, the battery keeps its normal dimensions with extra space for the charging icon. The landscape notification background uses the portrait theme colour and opacity. Its position follows the top of the list and the space below it. Cards and background share the same rounded clip.

### 0.6.42

- In landscape, the two-column layout puts the time, date and status icons on one line and gives notifications a separate rounded background. The left column handles vertical gestures according to which way it can scroll. Rotation refreshes insets and resets previous scroll offsets and translations. Duplicate OOS signal and battery icons in the top right are hidden in this layout. Battery size adapts to display settings and available space.

### 0.6.41

- The status bar battery uses SystemUI dimensions scaled to fit the OOS icon bounds. The Quick Settings header keeps the system gap between the battery and any visible privacy indicator. In the two-column layout, the notification background follows its own bounds independently of tile expansion. The left column retains system scrolling.

### 0.6.40

- When the entire shade closes from fully expanded Quick Settings, tiles, the header and media cards keep their expanded layout and move off screen with the panel. Normal dragging still moves between the two Quick Settings layouts.

### 0.6.39

- Swiping away the last media card in collapsed Quick Settings recalculates the height and moves notifications such as screen recording up below the tiles. Resumable media stays in the expanded panel, fading and moving with the tiles. Players visible in both panels keep their shared element transition.

### 0.6.38

- When the mobile signal icon sits next to the replacement battery on the status bar or lock screen, Shirasagi adjusts the end padding of the OOS icon container. The `battery spacing` diagnostic shows the adjacent icon, replacement state, original spacing and actual pixels added. Quick Settings, Wi-Fi and the OOS battery retain their own settings.
- Collapsed notification groups use the current summary row height for the background so the rounded bottom corners align with the visible edge.
- Bluetooth navigation in combined Quick Settings also covers the system’s direct Bluetooth detail panel and long-presses on the native Bluetooth tile.

### 0.6.37

- On the status bar and lock screen, spacing depends on the icon next to the battery. Single or dual SIM signal indicators next to the AOSP battery gain about 2 dp. Wi-Fi, other icons and an empty neighbouring slot use the spacing from 0.6.35. The OOS battery retains its original layout.

### 0.6.36

- Restored the full slot width for the AOSP status bar battery and centred the lock screen battery in its original slot. Added about 2 dp before the battery compared with 0.6.35 to match the Quick Settings header.

### 0.6.35

- The “Show network type before signal bars” card uses a four-bar mobile signal icon.

### 0.6.34

- Collapsed notification groups use the same card background as individual notifications. Adjacent corners have a smaller radius, while outer corners retain the full radius. SystemUI handles expansion, dragging and transitions.
- Added “Show network type before signal bars” to the home page, enabled by default. Restart System UI after changing it. This compensates for extra ONextBox padding on single SIM devices and tightens the spacing of stacked dual SIM network labels.

### 0.6.33

- Large network type labels appear before the signal bars. This adjusts horizontal constraints in the OOS single SIM View and swaps the positions in the stacked dual SIM Compose layout. The system still draws icons, data arrows and roaming indicators. ONextBox can still supply network type icons.
- The cog icon next to a Bluetooth device in the combined panel opens device details in OOS Wireless settings. “See all” and a long-press on the Bluetooth tile open the OOS Bluetooth list. Both paths retain SystemUI’s source View, transitions and lock screen handling.
- The header uses the corrected pull-down offset even in its fallback container. Once fully expanded at zero offset, it stops recalculating tile window coordinates. Touch diagnostics are formatted only when the report is read.

### 0.6.32

- Tiles and the header share SystemUI’s offset on the first pull. A normal pull uses AOSP’s short parallax effect. The lock screen and rebound use offsets from the Compose model. The system still controls expansion and opacity for both tile layouts.
- Large tile icons, active switches and corner radii use the current system resources. Touch counters stay in memory, so gestures no longer write diagnostic snapshots. Live reports are available in the app, and panel failures are saved in a consolidated report.

### 0.6.31

- On the lock screen, tapping the Internet or Bluetooth tile label in combined Quick Settings passes the tile’s animation source to SystemUI. Opening and closing details use the same transition controller as on an unlocked device.

### 0.6.30

- Adjusted the lock screen battery’s drawing position directly. Notification app icons and text start at the framework template offsets. On the lock screen, the icon and label of a dual-target tile in combined Quick Settings use the system toggle and detail actions respectively. Internet and Bluetooth details use the system’s own window animations.

</details>

<details>
<summary>0.6.29 to 0.6.0</summary>

### 0.6.29

- Adjacent notifications in the same section have smaller corners where they meet. The corners update when a notification is removed or two cards move apart. Reduced the space before the lock screen battery by 2 dp.

### 0.6.28

- The AOSP battery icon now also appears in the standard lock screen status bar, keeping its original tint and position. Notification rows draw their own card backgrounds. Diagnostics show draw and replacement counts for each pull.

### 0.6.27

- The notification scrim is drawn inside the shade window beneath Quick Settings. The first rendered frame of a gesture starts at the top of the window. Check `firstHost`, `firstAlpha` and `painted` after closing the shade.
- Card styling treats the frame and content separately. Custom templates, conversations and images can use the frame. Standard and expanded text notifications also support spacing adjustments. Notifications with a custom background keep their original colour. Diagnostics list recognised types under `kinds`.

### 0.6.26

- In combined mode the scrim moves from the top of the window to the notification area as you pull down. Standard notifications are identified when their rows attach and draw. Diagnostics for the last pull remain available after closing.

### 0.6.25

- The scrim follows system window coordinates and screen corners. Standard notifications use the loaded template for sizing. Diagnostics count card draws.

### 0.6.24

- AOSP notification cards can be enabled separately in combined mode to change standard notification backgrounds, corners and content spacing.

### 0.6.23

- AOSP combined Quick Settings draws a rounded, dynamically coloured background behind notifications. Its position tracks the system’s clipping bounds for the list.

### 0.6.22

- With the AOSP battery icon enabled, only the AOSP charging bolt appears in the status bar. The extra OOS charging and fast charging icons and their space are hidden.

### 0.6.21

- Using the gaps around the 5G label as a guide, added 2 dp before the Quick Settings battery and removed 2 dp before the battery on the home screen and in apps.
- The status bar battery matches the tint and opacity of the other status icons on each display. The AOSP battery setting now uses the filled Material Symbols Rounded battery glyph.

### 0.6.20

- Restored the 0.6.18 combined header layout. OOS manages Wi-Fi, mobile signal, VPN and other icons and their spacing. The battery uses a smaller AOSP component.
- On the home screen and in apps, the AOSP battery option replaces only the battery itself. It preserves the position, external percentage, charging indicator and visibility settings. Restart System UI after updating.

### 0.6.18

- The combined header battery uses 75% of its original height to match the Wi-Fi and signal icons. The percentage and terminal scale proportionally.

### 0.6.17

- The combined header uses SystemUI Compose’s `BatteryLayout`. The system draws the outline, terminal, digits, charging and power saver indicators. The normal fill colour matches the other status icons in the row.
- Battery height follows the AOSP header text size and system icon scale. Percentage visibility follows OOS settings.

### 0.6.16

- Tapping your profile picture in OOS or AOSP Quick Settings opens the same SystemUI user switcher as the in-app preview. Both the user controller and the factory that creates the window come from the OPlus dependency graph.
- In AOSP Quick Settings, large Modes and adjustable torch tiles have two targets. Tap the icon on the left to switch the feature on or off, or tap the label to open the panel. Small tiles toggle directly.
- Long-pressing to open Settings uses SystemUI’s immediate collapse. Quick Settings follows the shade’s actual travel. Diagnostics now include `QS launch` counters.
- The header keeps SystemUI’s mobile signal subscription and uses AOSP’s `BatteryMeterView` with the system battery palette for the current Quick Settings theme.

### 0.6.15

- The calculator tile can launch Google Calculator installed for the current user in both OOS and AOSP Quick Settings.
- Enable user switching in OOS Quick Settings to open the AOSP user switcher from the avatar. An in-app preview is available.
- Adjusted tile dragging in edit mode, shade collapse when long-pressing to open Settings, the VPN disclosure, the user switcher and the auto-rotate icon in AOSP combined Quick Settings.

### 0.6.14

- The auto-brightness button uses the current tile background and icon colours, following light or dark mode, dynamic colours and toggle state.

### 0.6.13

- On the lock screen, combined Quick Settings follows SystemUI’s drag progress and visibility. It stays hidden at rest and when the display is off. SystemUI handles tile unlock requirements.
- When OOS supplies a play/pause icon with a circular background, AOSP media cards use SystemUI’s animated play/pause icon. The system still draws the button frame and handles playback.

### 0.6.12

- Collapsed and expanded tile heights and inner switch sizes use current SystemUI resources. Phone defaults are 72 dp and 56 dp respectively, with 8 dp above and below the switch.

### 0.6.11

- Both Quick Settings layouts use SystemUI’s shared `MediaCarousel` element. Gestures control player position and size even when reversed midway. Compact landscape mode uses the system height.
- The clock, date and status icons share the Quick Settings Compose `Box`, including opacity, clipping and visibility. The header follows SystemUI’s offset as the shade closes. The large clock remains when fully expanded.

### 0.6.10

- Media playback now uses SystemUI’s Android 17 Compose player. It receives OOS `MediaData` already filtered for the user and uses the system panel position, controls and artwork. The legacy player remains available for compatibility.
- The brightness slider uses SystemUI’s `drawInOverlay`, mirror colours and animations. Shirasagi still handles gestures and restores the background.
- Toggling AOSP Quick Settings on the home page collapses or expands the OOS replacement options. The transition can reverse midway and finishes immediately when system animations are off.

### 0.6.9

- Enabling AOSP Quick Settings hides OOS panel replacements. Notification channels and the keyboard picker remain available. Turning it off restores the previous selections.
- Playback uses the visible system player first. If the combined panel has no player, it reads the current user’s media session and shows artwork, title, playback and output controls in the original position.
- Dragging the brightness slider temporarily hides the combined panel and draws only the active slider. Releasing, cancelling, closing or leaving restores the panel. One native slider handles both touch and brightness changes.
- Reduced the phone tile frame and inner switch from 72/56 dp to 64/48 dp with 8 dp row spacing. Smaller system resource values still take precedence.

### 0.6.8

- The auto-brightness button shares the slider’s Compose `Box` and moves, clips and fades with the panel.
- Removed forced tile heights. Android 17 phone defaults are 72 dp tall with a 56 dp inner switch, an 8 dp start inset and active inner and outer corner radii of 16 and 24 dp. The system selects the actual sizes for the current configuration.
- Checked dimensions against `packages/SystemUI/res/values/shade_dimens.xml` in Android 17.0.0_r1, `frameworks/base` commit `94b4c163b7dfe5ce3607f7bb8456f9573f7de57d`.

### 0.6.7

- Brightness adjusts in place in the combined panel. SystemUI still applies live changes, saves on release and enforces user restrictions. The brightness mirror that changed the background is disabled.
- Added an auto-brightness button when fully expanded. It follows the system setting, appearing as a rounded square when on and a circle when off.
- Tile taps, long-presses and brightness drags use system haptics. Drag feedback depends on distance and time, with no repeated vibration at the same endpoint.
- Reduced space below the expanded header. Wide Internet and Bluetooth tiles use SystemUI’s two-target colours. The icon toggles the setting and the label opens the panel. Small tiles retain one tap target.
- Diagnostics retain a sample from the visible, fully open panel and count how often in-place brightness dragging starts.

### 0.6.6

- Fixed the missing SystemUI broadcast receiver registration in 0.6.5. Kept both Android and OPlus startup paths and moved “Restart System UI” below the home page title.
- Full expansion uses the ROM’s large clock scale and moves the date and status icons down. The auto-brightness button follows the actual slider position and retries when user state is unavailable.
- Fixed the combined Quick Settings controller intercepting tile presses and horizontal gestures while preserving vertical collapse. Offline diagnostics can show the last timestamped report.

### 0.6.5

- There are no device, region, ROM version or build fingerprint allowlists. SystemUI initialisation uses Android’s `Application` entry point.
- Quick Settings factories can be found in parent classes and `SysUIComponent` can be retrieved by type. The rest of the combined panel works even if the ROM lacks the expected header controller.
- Static checks used the global ColorOS 17 ROM. The Chinese version still needs on-device testing.

### 0.6.4

- Integrated SystemUI’s status icon group, battery and active privacy indicators into the combined header.
- With the respective panels enabled, tap an AOSP Internet or Bluetooth tile to open details or long-press to open system settings.
- Fixed gesture start detection for the notification list and Quick Settings while keeping system handling of vertical pulls. Added `QS touch` to diagnostics.

### 0.6.3

- In combined mode, AOSP tiles are 64 dp tall with 8 dp between rows and columns. The header shows time, date and battery level.
- When fully expanded, the A next to the brightness slider toggles system auto-brightness for the current user. It tracks the system setting and slider position.
- The launcher now uses an Android adaptive icon with a monochrome layer for themed icons.

### 0.6.2

- After unlocking, pulling down the combined shade syncs its progress with AOSP Quick Settings expansion. The `QS last open` diagnostic retains the dimensions, visibility conditions and opacity from the last open panel.
- Switched module icons to filled Google Material Symbols Rounded. Local vectors come from `google/material-design-icons` commit `10ecc14790612ca8fd164e3f4ffe9c16fc50d5b7`, FILL=1, 24px. See `resources/META-INF/material-symbols/LICENSE`.

### 0.6.1

- Corrected the SystemUI class package name used by AOSP Quick Settings in combined mode. Diagnostics show the original exception if integration fails.
- After updating from 0.6.0, make sure AOSP Quick Settings is enabled, then tap “Restart System UI”.

### 0.6.0

- Try AOSP Quick Settings in combined mode. Select combined mode in OOS, enable “AOSP Quick Settings” in the module and tap “Restart System UI”. Pull down twice from the status bar to check tiles, brightness and notifications. To restore OOS, turn off the same switch and restart System UI.
- The switch is in the module app, so you can turn it off even when SystemUI is offline. Separate mode keeps OOS. Diagnostics show which Quick Settings implementation the system selected.

</details>

<details>
<summary>0.5.2 to 0.2.0</summary>

### 0.5.2

- Standardised the app name and home page title as “AOSP パネル” in Japanese and “AOSP Panels” in English. Updated the keyboard picker instructions and diagnostics to match.

### 0.5.1

- Changed the English app name to “Stock Android Panels” and updated the keyboard picker instructions and diagnostic messages.
- Changed the Japanese app name to “Android 標準パネル” and the home page title to “標準パネル”.

### 0.5.0

- Added privacy indicators. First tap “Open panel” on the home page to try it, then enable “Replace”. Pull down Quick Settings and tap the camera or microphone indicator to open Android’s privacy panel.
- The ROM supplies access history, user filtering and links to permission settings. A message appears if there are no records. A native source View provides the opening animation when available.
- The Japanese home page hint now reads “パネルの動作を確認してから、置き換えを有効にしてください。”

### 0.4.2

- Added Japanese, Simplified Chinese and English alongside Traditional Chinese. Translations cover the home page, settings, dialogue boxes, accessibility labels, diagnostics and module messages.
- Choose a language under App info → Language. “System default” uses the first supported language in the system list and falls back to English if none match. A list of French, Japanese and English selects Japanese. Chinese variants are identified by script and region.
- System-rendered panels still use the System UI language.
- Diagnostics retain the original exceptions and stack traces for checking ROM behaviour.

### 0.4.1

- Long-pressing a notification to open the channel editor triggers the usual OOS haptic feedback and respects system haptic settings.
- Added the keyboard picker to the home page. “Open picker” shows the current system menu. “Replace” sets the global `ime_switcher_menu_style` value to `1` for the system keyboard switcher.
- If you previously set it to `1` manually, the switch starts on. Turning it off for the first time deletes the key to restore the original `null` value on this device. In other cases, turning it off restores the previous value. This system setting persists, so turn it off before removing the module to restore the original setting.

### 0.4.0

- Notification channels. Enable “Replace”, unlock the phone and long-press an app notification to open Android’s channel editor for that app. Tap “Done” to apply changes or go back to discard them. Expand a group to long-press an individual notification. Group summaries, hidden content and non-blockable notifications retain OOS actions.
- Torch brightness. Tap “Open panel” on the home page to test the slider. With “Replace” enabled, long-press the tile or tap its details to use the same native slider. A single tap still toggles the light. The panel uses Camera2 brightness levels and respects OOS brightness limits and Super Power Saving mode.
- The keyboard picker is a separate system setting.

### 0.3.0

- Added a Do Not Disturb card that opens the ROM’s native Compose Modes panel. The system supplies the mode list and handles activation, duration prompts and the panel lifecycle.
- Enabling replacement on the card redirects the OOS Do Not Disturb tile’s details. OOS still handles a normal tap to toggle and keeps its original lock screen entry.
- The tile’s `Expandable` source enables the native expansion transition. The in-app preview uses the standard window animation.
- The panel’s settings button and individual mode settings links open the main OOS Do Not Disturb settings page. They use `android.settings.ZEN_MODE_SETTINGS` in `com.oplus.notificationmanager`, falling back to the explicit OOS `SettingsActivityPlugin` activity only if the action cannot be resolved. The parameters for opening an individual OOS rule are unknown, so these links open the main page.
- Duration follows system settings. The native duration picker appears only for manual Do Not Disturb when `zen_duration=-1` (ask every time). Shirasagi leaves the user’s schedule, rules and notification policy unchanged.

### 0.2.2

- Fixed the mobile network row using an idle OPlus tracker. The native controller now gets connection, status and signal information from the active `WifiPickerTracker`’s `MergedCarrierEntry`. It retains the system’s mobile data, lock screen and connection checks and calls the system API to pause Wi-Fi auto-join temporarily. Wi-Fi stays on and saved networks keep their auto-join settings. Manually selecting Wi-Fi again lifts the restriction through `WifiEntry.connect`.
- Removed the OOS / ANDROID labels at the top of the home page. Kept the Material 3 Expressive interface.
- Added “Restart System UI”. After confirmation, the app starts an interactive `su` shell and sends a fixed command only after verifying UID 0. It sends `TERM` only to `com.android.systemui` and lets the system restart it. The app avoids both `su -c` and force-stop. If you cancel the authorisation request or it times out, the app neither sends the restart command nor tries again automatically.
- Diagnostics now show the mobile network switch hook status and log requests to pause Wi-Fi auto-join. The log confirms the API call. Check the active connection to verify that the network changed.

### 0.2.1

- “See all” opens OOS Wi-Fi settings.
- Network details open in the OOS `WifiEditor` with the selected `WifiEntry` identifier. The top-level extras are `key_chosen_wifientry_key` and `wifi.details.extra.config=true`. OOS then opens its details page with `key_change_data=false`.
- Preserved the original `ActivityStarter`, source View, lock screen handling and transitions.
- Only links from the module’s native Internet panel change. Other paths to Settings stay the same.

### 0.2.0

- Adopted the stable Material Components 1.14.0 Material 3 Expressive theme and components, with dynamic colours, light and dark themes, grouped cards and a separate diagnostics page.
- The native Internet panel uses its own `WifiPickerTracker` to pass the `WifiEntry` list directly to the native controller. Tracking starts when the panel opens and stops when it closes. The existing OPlus network list is preserved.
- Kept the Quick Settings tile’s `Expandable` source and reconnected the media card’s source View to the native transition controller. A compatible `LaunchableView` provides the expansion animation. Otherwise the platform uses its default pop-up animation. The test app runs in another process, so it uses the default animation.
- Diagnostics record tracker starts, stops and network counts. SSIDs are never logged.

</details>
