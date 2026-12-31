# 离线台标

构建前，在仓库根目录运行 `python tools/import_standby_logos.py /path/to/standby.apk`，从自己已有的待机版 APK 导入有权使用的台标。脚本只读取 APK 的 `assets/standbylogos` 目录，不访问网络，不会覆盖已有目录。

也可以自行准备 `tv/src/main/assets/standbylogos/`。将透明 PNG 命名为 `0.png`、`1.png` 等，另建 UTF-8 的 `index.txt`。每行写入十进制编号、一个制表符和完整台标 URL。匹配前会解码 URL 的百分号转义。请勿将带有账号或令牌的地址打包进 APK。此目录已被 Git 忽略。

没有本地包或 URL 未匹配时继续按现有台标设置加载。命中时，后台线程按索引顺序预加载并计算可见图案边界。原图以统一比例绘制在 120 × 100 的透明区域内，图案宽度不超过 112，高度不超过 68。4 MiB 位图预算用完后仍可读取本地资源。

可在播放器进程的 `OfflineLogos` 日志中检查预加载数量和字节数。修改图包后需要重新构建 APK。
