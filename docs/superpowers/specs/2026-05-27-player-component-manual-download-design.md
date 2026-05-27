# Player Component Manual Download Design

## Context

The player component management screen currently lets users download and delete VLC/IJK native components. Users reported two problems:

- The player component management UI and delete confirmation dialog lack clear visual hierarchy for a TV interface.
- After deleting a component, playback can still work because native libraries may already be loaded in the process, and missing components are automatically downloaded again when playback initializes.

## Goals

- Make settings the only place where VLC/IJK components can be downloaded.
- Make deletion mean the local component files are removed and the component becomes unavailable until the user manually downloads it again.
- Keep playback from silently downloading missing VLC/IJK components.
- Improve the player component management UI and delete confirmation dialog for TV use.

## Non-goals

- Do not change the selected player core automatically when a component is deleted.
- Do not add automatic downloads from the playback screen.
- Do not change ASR model download behavior.
- Do not change Media3 behavior.

## Behavior

### Settings download only

The settings player component screen remains the only entry point for downloading VLC/IJK components. The download and re-download actions continue to call the native component download flow from settings.

### Playback check only

When playback initializes a VLC/IJK player, it should only check whether the required component is available and load it if present. If files are missing, playback should fail the component readiness check and show the existing not-ready prompt that directs the user to settings.

Playback must not automatically download the missing component.

### Delete behavior

Deleting a component removes the local component files and updates the component state to not downloaded. The selected player core is preserved. If the user later tries to play with that core, the playback screen should show a missing-component prompt instead of downloading the component.

If a native library has already been loaded in the current process, Android cannot unload it. The delete confirmation dialog should explain that the component may require an app restart to become fully inactive if it was already loaded.

## UI Design

### Component management items

Each component entry should clearly show:

- Component name, such as `VLC 播放器组件` or `IJK 播放器组件`.
- A short description explaining that it is required for that playback core and must be downloaded manually before use.
- A visible status label:
  - 未下载
  - 下载中 N%
  - 校验中
  - 解压中
  - 已安装
  - 下载失败
- State-appropriate actions:
  - 未下载: primary `下载` action.
  - 已安装: secondary `重新下载` action and destructive `删除` action.
  - 下载失败: primary `重新下载` action plus the failure reason.
  - 下载中/校验中/解压中: progress display with actions disabled.

The layout should keep TV focus states obvious and use button sizing suitable for remote navigation.

### Delete confirmation dialog

The delete dialog should use stronger visual hierarchy:

- Title: `删除 VLC 播放器组件？` or `删除 IJK 播放器组件？`
- Body:
  - `删除后播放界面不会自动重新下载。`
  - `如需继续使用，请回到设置页手动下载。`
  - `如果当前进程已加载该组件，可能需要重启应用后完全生效。`
- Actions:
  - Cancel as the normal action.
  - Delete as the destructive action with error/danger styling.

The dialog should retain TV key handling and visible focus styling.

### Playback missing-component prompt

The playback screen should keep the simple missing-component prompt and setting navigation entry. The prompt can direct the user to settings, but it must not start a download.

## Implementation Boundaries

Likely affected files:

- `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/subcategories/SettingsVideoPlayerComponentScreen.kt`
  - Improve component status/action presentation.
  - Improve delete confirmation dialog copy and styling.
- `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/NativeLibraryManager.kt`
  - Separate manual download from playback readiness checks.
  - Keep `download(...)` as the manual settings path.
  - Change `ensureLoaded(...)` so it does not download missing component files.
- `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/VLCVideoPlayer.kt`
  - Continue to call the readiness check and report not-ready when it fails.
- `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/IjkVideoPlayer.kt`
  - Continue to call the readiness check and report not-ready when it fails.
- `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/VideoPlayerScreen.kt`
  - Keep the existing not-ready UI path; adjust only if needed to ensure it does not download.

## Error Handling

- Missing component during playback: show the not-ready prompt and direct the user to settings.
- Download failure in settings: show failure state and allow manual retry.
- Delete current selected component: preserve the selected core, but playback becomes unavailable until manual download.
- Already-loaded native library: explain the restart limitation in the delete confirmation dialog.

## Verification

Do not compile locally, per project instructions. After implementation, verify by static review and behavior reasoning:

- Modified files have valid imports, types, and Compose usage.
- New callbacks or parameters are wired between callers and callees.
- Deleting VLC/IJK changes its settings state to `未下载`.
- Restarting the app after deletion does not auto-download the deleted component during playback.
- Playback with a missing VLC/IJK component shows the not-ready prompt only.
- Manual download from settings restores the component for playback.
