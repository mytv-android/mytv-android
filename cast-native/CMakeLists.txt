# libcastairplay.so — AirPlay 原生接收核心（UxPlay libplay + libplist + dnssd stub + JNI 桥）
#
# 交叉编译入口见 build.sh（SDK cmake + NDK 工具链文件，arm64-v8a）。
#   - libplay/       UxPlay lib/ 快照（LGPL-2.1），除 dnssd.c 外全部编入；
#                   dnssd.c 的 avahi/Bonjour/dns_sd 注册被 cast-native/dnssd_stub.c 替代，
#                   mDNS 广播由 Kotlin 侧 NsdManager 负责。
#   - libcrypto      复用 php_wrapper 缓存的静态 OpenSSL（-DLIBCRYPTO_PREFIX 指向其 prefix）。
#   - libplist       third_party/libplist（含 libcnary），master 快照
#                   fe3dc34dc3484006e12b403f7ceb06f0ad40b6f4（2026-10-20 经代理下载
#                   codeload .../libplist/tar.gz/refs/heads/master）。
cmake_minimum_required(VERSION 3.22.1)
project(castairplay LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# php_wrapper 构建的 Android OpenSSL prefix（含 include/openssl 与 lib/libcrypto.a）
set(LIBCRYPTO_PREFIX "" CACHE PATH "php_wrapper openssl prefix (with include/ and lib/libcrypto.a)")

# ---------------- llhttp（libplay 内置 HTTP 解析，MIT） ----------------
add_library(llhttp STATIC
    libplay/llhttp/api.c
    libplay/llhttp/http.c
    libplay/llhttp/llhttp.c
)
target_include_directories(llhttp PUBLIC ${CMAKE_CURRENT_SOURCE_DIR}/libplay/llhttp)

# ---------------- playfair（FairPlay 镜像解密） ----------------
add_library(playfair STATIC
    libplay/playfair/hand_garble.c
    libplay/playfair/modified_md5.c
    libplay/playfair/omg_hax.c
    libplay/playfair/playfair.c
    libplay/playfair/sap_hash.c
)
target_include_directories(playfair PUBLIC ${CMAKE_CURRENT_SOURCE_DIR}/libplay/playfair)

# ---------------- libplist（含 libcnary；master 无 libxml2 依赖，自带 XML writer） ----------------
set(PLIST_DIR ${CMAKE_CURRENT_SOURCE_DIR}/third_party/libplist)
add_library(plist STATIC
    ${PLIST_DIR}/src/plist.c
    ${PLIST_DIR}/src/bplist.c
    ${PLIST_DIR}/src/xplist.c
    ${PLIST_DIR}/src/jplist.c
    ${PLIST_DIR}/src/jsmn.c
    ${PLIST_DIR}/src/oplist.c
    ${PLIST_DIR}/src/out-default.c
    ${PLIST_DIR}/src/out-limd.c
    ${PLIST_DIR}/src/out-plutil.c
    ${PLIST_DIR}/src/base64.c
    ${PLIST_DIR}/src/bytearray.c
    ${PLIST_DIR}/src/common.c
    ${PLIST_DIR}/src/hashtable.c
    ${PLIST_DIR}/src/ptrarray.c
    ${PLIST_DIR}/src/time64.c
    ${PLIST_DIR}/src/Array.cpp
    ${PLIST_DIR}/src/Boolean.cpp
    ${PLIST_DIR}/src/Data.cpp
    ${PLIST_DIR}/src/Date.cpp
    ${PLIST_DIR}/src/Dictionary.cpp
    ${PLIST_DIR}/src/Integer.cpp
    ${PLIST_DIR}/src/Key.cpp
    ${PLIST_DIR}/src/Node.cpp
    ${PLIST_DIR}/src/Real.cpp
    ${PLIST_DIR}/src/String.cpp
    ${PLIST_DIR}/src/Structure.cpp
    ${PLIST_DIR}/src/Uid.cpp
    ${PLIST_DIR}/libcnary/cnary.c
    ${PLIST_DIR}/libcnary/node.c
    ${PLIST_DIR}/libcnary/node_list.c
)
target_include_directories(plist PUBLIC
    ${PLIST_DIR}/include
    ${PLIST_DIR}/src
    ${PLIST_DIR}/libcnary/include
)
# bionic 能力宏：等价于上游 autotools 在 Android 上的 config.h 检测结果
# （jplist.c/oplist.c 的 strndup 本地实现、plist.c 的 memmem 本地实现与 bionic 声明冲突；
#   不定义 HAVE_STRPTIME：避免 xplist.c 自拉 _XOPEN_SOURCE 600 削 bionic 默认可见性，
#   走其内置日期解析回退即可——libplay 只输出 XML plist，不解析）
target_compile_definitions(plist PRIVATE
    HAVE_STRNDUP
    HAVE_MEMMEM
    HAVE_LOCALTIME_R
    HAVE_GMTIME_R
    HAVE_TM_TM_GMTOFF
    HAVE_TM_TM_ZONE
    PACKAGE_VERSION="2.8.0-master"   # vendor 快照版本（NEWS 顶部 2.8.0 开发版）
)
target_compile_options(plist PRIVATE -fexceptions)

# ---------------- libcastairplay.so ----------------
# libplay 全部 .c，排除 dnssd.c（avahi/Bonjour 实现，由 ../dnssd_stub.c 替代）
add_library(castairplay SHARED
    dnssd_stub.c
    jni_bridge.c
    libplay/airplay_video.c
    libplay/byteutils.c
    libplay/compat.c
    libplay/crypto.c
    libplay/fairplay_playfair.c
    libplay/http_request.c
    libplay/http_response.c
    libplay/httpd.c
    libplay/logger.c
    libplay/mirror_buffer.c
    libplay/netutils.c
    libplay/pairing.c
    libplay/raop.c
    libplay/raop_buffer.c
    libplay/raop_ntp.c
    libplay/raop_rtp.c
    libplay/raop_rtp_mirror.c
    libplay/srp.c
    libplay/utils.c
)
target_include_directories(castairplay PRIVATE ${CMAKE_CURRENT_SOURCE_DIR}/libplay)
target_compile_definitions(castairplay PRIVATE
    NOHOLD          # 同上游 lib/CMakeLists.txt：第三个连接到来时挤掉已有连接
    PLIST_210       # vendor 的 libplist master >= 2.1（plist_get_data_ptr 等 API）
    PLIST_230       # vendor 的 libplist master >= 2.3（plist_mem_free 为正式 API）
)
target_link_libraries(castairplay PRIVATE
    playfair
    llhttp
    plist
    ${LIBCRYPTO_PREFIX}/lib/libcrypto.a
    log
)
target_include_directories(castairplay PRIVATE ${LIBCRYPTO_PREFIX}/include)
# Android 15+ 16KB 内存页对齐（同 php_wrapper build.sh）
target_link_options(castairplay PRIVATE -Wl,-z,max-page-size=16384)
# 静态库（libcrypto/libplist/llhttp/playfair）符号全部本地化，不进 .dynsym：
# 否则整个 OpenSSL API（7000+ 符号）全局导出，会与同进程的 VLC/IJK/PHP 组件符号串味
# （同 php_wrapper 的 -Wl,--exclude-libs,ALL）。JNI/dnssd/libplay 自身源文件的导出不受影响。
target_link_options(castairplay PRIVATE -Wl,--exclude-libs,ALL)
