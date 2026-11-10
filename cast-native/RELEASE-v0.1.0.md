# Cast AirPlay native runtime 0.1.0

Gitee release tag:

```text
cast-airplay-v0.1.0
```

Upload these four assets to that release (已汇总在 `dist/cast-airplay-v0.1.0/` 目录，整目录直接上传即可).
The application has no runtime manifest; the URLs and SHA-256 values are compiled into
`CastAirPlayRuntimeManager.kt`, which downloads `libcastairplay-<abi>.so` directly (bare `.so`, no
archive) into `filesDir/cast-airplay/<abi>/`.

最低 Android 7.0（API 24）：libcrypto 3.5.5 以 `__ANDROID_API__=24` 档静态链入（复用
php_wrapper 的 OpenSSL 前缀），libcastairplay.so 运行期 NEEDED 仅系统库（libc/libm/libdl/liblog），
构建期已按白名单校验；静态库符号经 `-Wl,--exclude-libs,ALL` 本地化（同 php_wrapper），
.dynsym 仅导出 libplay/JNI/dnssd 自身符号（约 280 个），不与同进程 VLC/IJK/PHP 组件的
TLS 栈符号串味。

| ABI | Asset | Size | SHA-256 |
|---|---|---|---|
| armeabi-v7a | `libcastairplay-armeabi-v7a.so` | 3,373,684 B (3.2 MB) | `57860f32e18e97604c95b58970795660d595c4280bd7c378734e46758e39e08e` |
| arm64-v8a | `libcastairplay-arm64-v8a.so` | 5,122,544 B (4.9 MB) | `1a860ee84bcae72ab1eda95bd7f7a75847a26856508d628ba4a32da7833aae1a` |
| x86 | `libcastairplay-x86.so` | 4,686,204 B (4.5 MB) | `6c0dbc3c7e18f6462b901f4fda8d6bc3c06da03963f10a4efc0636a89f964ec0` |
| x86_64 | `libcastairplay-x86_64.so` | 5,506,272 B (5.2 MB) | `2019e355d5fd34c68c21ea9312737bc334676fe9ace753c5cbc89fa65bcc37d5` |

## 上传指引（GitHub mytv-lib）

1. 本机构建：`bash cast-native/build.sh`（四 ABI 全量，结尾打印与上表一致的 SHA-256）。
2. 在 `mytv-android/mytv-lib` 仓库创建 tag `cast-airplay-v0.1.0` 并发布 release
   （旧 tag 保持唯一；后续版本 tag 为 `cast-airplay-v0.1.1` 等，需同步改
   `CastAirPlayRuntimeManager.VERSION` 与 `SHA256_BY_ABI`）。
3. 上传 `cast-native/dist/<abi>/libcastairplay-<abi>.so` 四个文件，保持文件名不变。
4. 验证：应用内「设置 → 组件下载 → AirPlay 投屏组件」下载安装后，重开投屏接收开关，
   logcat 出现 `AirPlayNative: loaded castairplay from component dir`。

## 源码构成

- `cast-native/libplay`：UxPlay `lib/` 快照（LGPL-2.1），vendor 于 a003f6a1；
  dnssd.c 的 avahi/Bonjour 注册由 `cast-native/dnssd_stub.c` 替代，mDNS 由 Kotlin 侧
  NsdManager 通告。
- `cast-native/libplay/llhttp` 9.3.0（MIT，随 libplay vendor）。
- `cast-native/libplay/playfair`：FairPlay 镜像解密（随 libplay vendor）。
- `cast-native/third_party/libplist`：master 快照
  `fe3dc34dc3484006e12b403f7ceb06f0ad40b6f4`（含 libcnary），PACKAGE_VERSION 2.8.0-master。
- OpenSSL 3.5.5 静态 libcrypto（`no-shared`，`__ANDROID_API__=24`，php_wrapper 前缀缓存；
  缺失时 `cast-native/build-openssl.sh` 按相同 Configure 参数补编）。
- 构建环境：NDK 29.0.14206865（Clang 21）、SDK cmake 3.22.1 + Ninja、`ANDROID_STL=c++_static`、
  `-Wl,-z,max-page-size=16384`（Android 15+ 16KB 页对齐）、`-Wl,--exclude-libs,ALL`、dist 产物已 strip。
