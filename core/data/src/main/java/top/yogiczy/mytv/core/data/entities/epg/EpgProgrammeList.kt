package top.yogiczy.mytv.core.data.entities.epg

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

/**
 * 频道节目列表
 */
@Serializable
@Immutable
data class EpgProgrammeList(
    val value: List<EpgProgramme> = emptyList(),
) : List<EpgProgramme> by value {
    companion object {
        operator fun invoke(programmes: List<EpgProgramme>): EpgProgrammeList {
            return EpgProgrammeList(programmes.sortedBy { it.startAt })
        }
    }
}
