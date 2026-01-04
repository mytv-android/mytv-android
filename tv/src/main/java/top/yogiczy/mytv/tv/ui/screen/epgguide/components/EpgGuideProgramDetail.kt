package top.yogiczy.mytv.tv.ui.screen.epgguide.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import top.yogiczy.mytv.core.data.entities.epg.EpgProgramme
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import java.text.SimpleDateFormat
import java.util.Locale

@Composable
fun EpgGuideProgramDetail(
    modifier: Modifier = Modifier,
    program: EpgProgramme?,
) {
    val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())

    androidx.compose.material3.Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 12.dp),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(
            modifier = Modifier.padding(24.dp)
        ) {
            if (program != null) {
                Text(
                    text = program.title,
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                
                Spacer(modifier = Modifier.height(8.dp))
                
                Text(
                    text = "${timeFormat.format(program.startAt)} - ${timeFormat.format(program.endAt)}",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                
                if (program.description != null) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = program.description!!,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                // 占位符或空状态
                Text(
                    text = "Select a program",
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                )
            }
        }
    }
}

@Preview
@Composable
private fun EpgGuideProgramDetailPreview() {
    MyTvTheme {
        EpgGuideProgramDetail(
            program = EpgProgramme(
                title = "Chicago Fire",
                startAt = System.currentTimeMillis(),
                endAt = System.currentTimeMillis() + 3600000,
                description = "As the firefighters, rescue squad and paramedics of Chicago Firehouse 51 run to danger, their choices mean the difference between life and death."
            )
        )
    }
}
