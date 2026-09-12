# Realtime Vulkan enhancement runtime 0.1.0

Gitee release tag:

```text
realtime-enhancement-v0.1.0
```

Upload these eight assets to that release. The application has no runtime manifest; the URLs and
SHA-256 values are compiled into `RealtimeVulkanEnhancementRuntimeManager.kt`.

| Runtime | ABI | Asset | SHA-256 |
|---|---|---|---|
| RIFE Vulkan | armeabi-v7a | `rife-vulkan-0.1.0-armeabi-v7a.tar.bz2` | `9b9c186567915e8eec21e8e75fc529cc1f2d93417fe0c10cf630e710746b6bc9` |
| RIFE Vulkan | arm64-v8a | `rife-vulkan-0.1.0-arm64-v8a.tar.bz2` | `d734d1b645339a70ba50dc2ecd0caff55501a8ad905f5fdd5f3794ae2c8ed169` |
| RIFE Vulkan | x86 | `rife-vulkan-0.1.0-x86.tar.bz2` | `5d2ad6a16aef8bd2680dfc8afa417adb6f7b22c0f3a28eb15508476b0107e4b5` |
| RIFE Vulkan | x86_64 | `rife-vulkan-0.1.0-x86_64.tar.bz2` | `71478ea2c96a24d3641200952d53495131012dc7aaf11bb8bdd95a16f94b56e1` |
| Real-ESRGAN Vulkan | armeabi-v7a | `real-esrgan-vulkan-0.1.0-armeabi-v7a.tar.bz2` | `9e7bbaa1225fa05cb28137a4c5fdb8ea7f944034a17bde49ffca64b0b76cc651` |
| Real-ESRGAN Vulkan | arm64-v8a | `real-esrgan-vulkan-0.1.0-arm64-v8a.tar.bz2` | `e061237af1902cf196756957de04b45bb73316064a8bd093d781fad9ae0e9dda` |
| Real-ESRGAN Vulkan | x86 | `real-esrgan-vulkan-0.1.0-x86.tar.bz2` | `34decce306073539375363bd6b1758e67165d22c11bcd40644e83ed5675b9570` |
| Real-ESRGAN Vulkan | x86_64 | `real-esrgan-vulkan-0.1.0-x86_64.tar.bz2` | `ccc79d446545ad05c0b48e6f06e0bb751628cf9a34aa3f7666bcce994e99ad2c` |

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
