package top.yogiczy.mytv.core.data.managers

import androidx.compose.ui.unit.Constraints
import top.yogiczy.mytv.core.data.entities.channel.Channel
import top.yogiczy.mytv.core.data.entities.epg.EpgProgramme
import top.yogiczy.mytv.core.data.utils.Constants
import top.yogiczy.mytv.core.data.utils.Logger

/**
 * 虚拟节目单管理器
 * 负责管理直播回看的虚拟48小时节目单
 */
class VirtualEpgProgrammeManager {
    companion object {
        // 虚拟节目单标识前缀
        private const val VIRTUAL_PROGRAMME_TITLE_PREFIX = "直播回看"
        
        private val log = Logger.create("VirtualEpgProgrammeManager")
        
        /**
         * 创建虚拟48小时节目单
         * @param channel 频道信息
         * @param endTime 结束时间，默认为当前时间
         * @return 虚拟节目单对象
         */
        fun createVirtualProgramme(
            channel: Channel,
            endTime: Long = System.currentTimeMillis(),
            currentEpgProgramme: EpgProgramme? = null,
        ): EpgProgramme {
            val startTime = endTime - Constants.LIVE_SEEKTO_MAX_REWIND_TIME
            val programme =
                if(currentEpgProgramme != null)
                    currentEpgProgramme.copy(isVirtual = true)
                else
                    EpgProgramme(
                        startAt = startTime,
                        endAt = endTime,
                        title = "$VIRTUAL_PROGRAMME_TITLE_PREFIX-${channel.name}",
                        description = "虚拟节目单，支持回看过去48小时的内容",
                        isVirtual = true,
                    )
            
            log.d("创建虚拟节目单: ${channel.name}, 时间范围: $startTime - $endTime")
            return programme
        }
        
        /**
         * 检查是否为虚拟节目单
         * @param programme 节目单对象
         * @return 是否为虚拟节目单
         */
        fun isVirtualProgramme(programme: EpgProgramme?): Boolean = programme?.isVirtual == true
        
        /**
         * 更新虚拟节目单的结束时间到当前时间
         * @param programme 原虚拟节目单
         * @return 更新后的虚拟节目单，如果不是虚拟节目单则返回原对象
         */
        fun updateVirtualProgrammeToNow(programme: EpgProgramme): EpgProgramme {
            if (!isVirtualProgramme(programme)) {
                return programme
            }
            
            val now = System.currentTimeMillis()
            val newStartTime = now - Constants.LIVE_SEEKTO_MAX_REWIND_TIME
            
            return programme.copy(
                startAt = newStartTime,
                endAt = now
            ).also {
                log.d("更新虚拟节目单: ${programme.title}, 新时间范围: $newStartTime - $now")
            }
        }
        
        /**
         * 检查虚拟节目单是否需要清理
         * @param programme 节目单对象
         * @param shouldClearWhenNoPlayback 当没有回放时是否应该清理
         * @return 是否需要清理
         */
        fun shouldClearVirtualProgramme(
            programme: EpgProgramme?,
            shouldClearWhenNoPlayback: Boolean = true
        ): Boolean {
            return isVirtualProgramme(programme) && shouldClearWhenNoPlayback
        }
    }
}
