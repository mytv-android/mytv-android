package top.yogiczy.mytv.tv.ui.screen.dashboard.components

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.ElevatedSuggestionChip
import androidx.compose.material3.Text
import kotlinx.coroutines.delay
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import java.text.SimpleDateFormat
import java.util.Locale

@Composable
fun DashboardTime(modifier: Modifier = Modifier) {
    // SimpleDateFormat 用 remember 缓存，避免每秒重组都重新构造（含 Locale 查询）。
    val timeFormat = remember { SimpleDateFormat("MM/dd EEE HH:mm:ss", Locale.getDefault()) }
    // 用 produceState 替代 `var timestamp + while(true)`：作用域绑定到 Composable 生命周期，
    // 离开页面自动取消；只在格式化后的字符串变化（每秒）时驱动 label 子树重组，不再写两次（先 timestamp 后 format）。
    val formatted by produceState(timeFormat.format(System.currentTimeMillis())) {
        while (true) {
            delay(1000)
            value = timeFormat.format(System.currentTimeMillis())
        }
    }

    ElevatedSuggestionChip(
        onClick = { /* Handle click */ },
        modifier = modifier.focusable(false),
        label = {
            Text(
                text = formatted,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                style = androidx.compose.material3.MaterialTheme.typography.titleMedium.copy(
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                )
            )
        }
    )
}

@Preview
@Composable
private fun DashboardTimePreview() {
    MyTvTheme {
        DashboardTime()
    }
}