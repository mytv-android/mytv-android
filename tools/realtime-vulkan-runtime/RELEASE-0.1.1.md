# Realtime Vulkan enhancement runtime 0.1.1

Gitee release tag:

```text
realtime-enhancement-v0.1.1
```

Upload these eight assets to that release. The application has no runtime manifest; the URLs and
SHA-256 values are compiled into `NativeLibraryManager.kt`.

0.1.1 仅为适配应用包名迁移（JNI 符号 `Java_top_yogiczy_...` → `Java_com_github_mytv_android_...`），
无功能改动。**旧的 `realtime-enhancement-v0.1.0` release 必须保留**，已安装旧版 APK 的用户仍指向它。

| Runtime | ABI | Asset | SHA-256 |
|---|---|---|---|
| RIFE Vulkan | armeabi-v7a | `rife-vulkan-0.1.1-armeabi-v7a.tar.bz2` | `0bb52c33bd23a49aa7d37b0bf1166e5d8f0548748b0e3df35ec02d7ced356e94` |
| RIFE Vulkan | arm64-v8a | `rife-vulkan-0.1.1-arm64-v8a.tar.bz2` | `59e96ebaf6f0059f9b57cf78340ea6527297ee75276a54b830a270632e80bc68` |
| RIFE Vulkan | x86 | `rife-vulkan-0.1.1-x86.tar.bz2` | `b5a44d5eb7f18eefbee12c0f89f3c80ce484ffa1ccc0f1cc3b1191e3b380c1d7` |
| RIFE Vulkan | x86_64 | `rife-vulkan-0.1.1-x86_64.tar.bz2` | `187f9c247555eeba93d7133975977c01d3e78b6a725b8ff39abdbcd058a5a600` |
| Real-ESRGAN Vulkan | armeabi-v7a | `real-esrgan-vulkan-0.1.1-armeabi-v7a.tar.bz2` | `bd5341008102e6cbe62c04b33a0ae24f2fc4fe001f710bc5483fb5462b4d27cf` |
| Real-ESRGAN Vulkan | arm64-v8a | `real-esrgan-vulkan-0.1.1-arm64-v8a.tar.bz2` | `c0ec5e1e725a3923aef525303bec0e14fe52d412a40864d655332f096fd148df` |
| Real-ESRGAN Vulkan | x86 | `real-esrgan-vulkan-0.1.1-x86.tar.bz2` | `a8e3742d14a3c5e883623a168b64571c6f904b6b5b9202d8ad8fc4ed05a56db6` |
| Real-ESRGAN Vulkan | x86_64 | `real-esrgan-vulkan-0.1.1-x86_64.tar.bz2` | `ba5917cfb3fd08efe8cfba294e7d6857cb7172664230a85e6459d622c10e8c90` |

Each archive contains the ABI-specific `libncnn.so`, `libc++_shared.so`, JNI bridge, and model
files below the archive root:

```text
libc++_shared.so
libncnn.so
libmytv_rife_vulkan.so             # RIFE package
libmytv_real_esrgan_vulkan.so      # Real-ESRGAN package
models/rife/flownet.param
models/rife/flownet.bin
models/real-esrgan/x4.param
models/real-esrgan/x4.bin
```
