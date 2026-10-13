package com.github.mytv.core.designsystem.theme

import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.github.mytv.core.designsystem.R

/**
 * Google Sans Flex（SIL OFL 1.1，无保留字体名；许可证文本在字体 name 表里）。
 *
 * 取自 google/fonts 仓库 ofl/googlesansflex 的可变字体（Version 5.000;[cedf1e9]，3.9MB），用 fontTools
 * 按它自带的命名实例切成静态字重，每个约 130KB：
 * `fonttools varLib.instancer <可变字体> wght=400 opsz=18 wdth=100 ROND=0 slnt=0 --update-name-table`
 * （500 / 600 / 700 同理）。不直接打包可变字体：API 26 以下不认 variation settings，所有字重都会变成 Regular。
 * 字体只含拉丁、越南文与常用标点，中文仍回退到系统字体。
 */
val GoogleSansFlex = FontFamily(
    Font(R.font.google_sans_flex_regular, FontWeight.Normal),
    Font(R.font.google_sans_flex_medium, FontWeight.Medium),
    Font(R.font.google_sans_flex_semibold, FontWeight.SemiBold),
    Font(R.font.google_sans_flex_bold, FontWeight.Bold),
)
