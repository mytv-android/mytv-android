package top.yogiczy.mytv.tv.ui.screen.settings

import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import top.yogiczy.mytv.core.data.entities.actions.KeyDownAction
import top.yogiczy.mytv.core.data.entities.channel.Channel
import top.yogiczy.mytv.core.data.entities.channel.ChannelList
import top.yogiczy.mytv.core.data.entities.channel.ChannelFavoriteList
import top.yogiczy.mytv.core.data.entities.epg.EpgList
import top.yogiczy.mytv.core.data.entities.epg.EpgProgrammeReserveList
import top.yogiczy.mytv.core.data.entities.epgsource.EpgSource
import top.yogiczy.mytv.core.data.entities.epgsource.EpgSourceList
import top.yogiczy.mytv.core.data.entities.iptvsource.IptvSource
import top.yogiczy.mytv.core.data.entities.iptvsource.IptvSourceList
import top.yogiczy.mytv.core.data.entities.subtitle.VideoPlayerSubtitleStyle
import top.yogiczy.mytv.core.data.utils.Constants
import top.yogiczy.mytv.core.data.utils.Globals
import top.yogiczy.mytv.core.data.utils.SP
import top.yogiczy.mytv.core.util.utils.humanizeBytes
import top.yogiczy.mytv.tv.sync.CloudSyncProvider
import top.yogiczy.mytv.tv.ui.screen.Screens
import top.yogiczy.mytv.tv.ui.screen.components.AppThemeDef
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.VideoPlayerDisplayMode
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.VideoPlayerSeekToMode
import top.yogiczy.mytv.tv.ui.utils.Configs
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class SettingsViewModel : ViewModel() {
    private var _appBootLaunch by mutableStateOf(false)
    var appBootLaunch: Boolean
        get() = _appBootLaunch
        set(value) {
            _appBootLaunch = value
            Configs.appBootLaunch = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _appPipEnable by mutableStateOf(false)
    var appPipEnable: Boolean
        get() = _appPipEnable
        set(value) {
            _appPipEnable = value
            Configs.appPipEnable = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _appBackupEnable by mutableStateOf(true)
    var appBackupEnable: Boolean
        get() = _appBackupEnable
        set(value) {
            _appBackupEnable = value
            Configs.appBackupEnable = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _appLastLatestVersion by mutableStateOf("")
    var appLastLatestVersion: String
        get() = _appLastLatestVersion
        set(value) {
            _appLastLatestVersion = value
            Configs.appLastLatestVersion = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _appAgreementAgreed by mutableStateOf(false)
    var appAgreementAgreed: Boolean
        get() = _appAgreementAgreed
        set(value) {
            _appAgreementAgreed = value
            Configs.appAgreementAgreed = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _appStartupScreen by mutableStateOf(Screens.Dashboard.name)
    var appStartupScreen: String
        get() = _appStartupScreen
        set(value) {
            _appStartupScreen = value
            Configs.appStartupScreen = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _debugDeveloperMode by mutableStateOf(false)
    var debugDeveloperMode: Boolean
        get() = _debugDeveloperMode
        set(value) {
            _debugDeveloperMode = value
            Configs.debugDeveloperMode = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _debugShowFps by mutableStateOf(false)
    var debugShowFps: Boolean
        get() = _debugShowFps
        set(value) {
            _debugShowFps = value
            Configs.debugShowFps = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _debugShowVideoPlayerMetadata by mutableStateOf(false)
    var debugShowVideoPlayerMetadata: Boolean
        get() = _debugShowVideoPlayerMetadata
        set(value) {
            _debugShowVideoPlayerMetadata = value
            Configs.debugShowVideoPlayerMetadata = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _debugShowLayoutGrids by mutableStateOf(false)
    var debugShowLayoutGrids: Boolean
        get() = _debugShowLayoutGrids
        set(value) {
            _debugShowLayoutGrids = value
            Configs.debugShowLayoutGrids = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _iptvSourceCacheTime by mutableLongStateOf(0)
    var iptvSourceCacheTime: Long
        get() = _iptvSourceCacheTime
        set(value) {
            _iptvSourceCacheTime = value
            Configs.iptvSourceCacheTime = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _iptvSourceCurrentIdx by mutableStateOf(0)
    var iptvSourceCurrent: IptvSource
        get() = _iptvSourceList.getOrNull(_iptvSourceCurrentIdx) ?: IptvSource.EMPTY
        set(value) {
            _iptvSourceCurrentIdx = _iptvSourceList.indexOf(value)
            Configs.iptvSourceCurrentIdx = _iptvSourceCurrentIdx
            afterSetWhenCloudSyncAutoPull()
        }

    private var _iptvSourceList by mutableStateOf(Constants.IPTV_SOURCE_LIST)
    var iptvSourceList: IptvSourceList
        get() = if (_iptvSourceList.isEmpty()) {
            Constants.IPTV_SOURCE_LIST
        } else {
            _iptvSourceList
        }
        set(value) {
            val iptvCurrent = _iptvSourceList.getOrNull(_iptvSourceCurrentIdx) ?: IptvSource.EMPTY
            _iptvSourceList = value
            iptvSourceCurrent = iptvCurrent
            Configs.iptvSourceList = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _iptvChannelGroupHiddenList by mutableStateOf(emptySet<String>())
    var iptvChannelGroupHiddenList: Set<String>
        get() = _iptvChannelGroupHiddenList
        set(value) {
            _iptvChannelGroupHiddenList = value
            Configs.iptvChannelGroupHiddenList = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _iptvChannelHiddenList by mutableStateOf(emptySet<String>())
    var iptvChannelHiddenList: Set<String>
        get() = _iptvChannelHiddenList
        set(value) {
            _iptvChannelHiddenList = value
            Configs.iptvChannelHiddenList = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _iptvChannelGroupEncrypted by mutableStateOf(false)
    var iptvChannelGroupEncrypted: Boolean
        get() = _iptvChannelGroupEncrypted
        set(value) {
            _iptvChannelGroupEncrypted = value
            Configs.iptvChannelGroupEncrypted = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _iptvHybridMode by mutableStateOf(Configs.IptvHybridMode.DISABLE)
    var iptvHybridMode: Configs.IptvHybridMode
        get() = _iptvHybridMode
        set(value) {
            _iptvHybridMode = value
            Configs.iptvHybridMode = value
            afterSetWhenCloudSyncAutoPull()
        }
    
    private var _iptvHybridYangshipinCookie by mutableStateOf("")
    var iptvHybridYangshipinCookie: String
        get() = _iptvHybridYangshipinCookie
        set(value) {
            _iptvHybridYangshipinCookie = value
            Configs.iptvHybridYangshipinCookie = value
            afterSetWhenCloudSyncAutoPull()
        }
    private var _iptvSimilarChannelMerge by mutableStateOf(false)
    var iptvSimilarChannelMerge: Boolean
        get() = _iptvSimilarChannelMerge
        set(value) {
            _iptvSimilarChannelMerge = value
            Configs.iptvSimilarChannelMerge = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _iptvChannelLogoProvider by mutableStateOf("")
    var iptvChannelLogoProvider: String
        get() = _iptvChannelLogoProvider
        set(value) {
            _iptvChannelLogoProvider = value
            Configs.iptvChannelLogoProvider = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _iptvChannelLogoOverride by mutableStateOf(false)
    var iptvChannelLogoOverride: Boolean
        get() = _iptvChannelLogoOverride
        set(value) {
            _iptvChannelLogoOverride = value
            Configs.iptvChannelLogoOverride = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _iptvPLTVToTVOD by mutableStateOf(true)
    var iptvPLTVToTVOD: Boolean
        get() = _iptvPLTVToTVOD
        set(value) {
            _iptvPLTVToTVOD = value
            Configs.iptvPLTVToTVOD = value
            afterSetWhenCloudSyncAutoPull()
        }
    
    private var _iptvChannelFavoriteEnable by mutableStateOf(true)
    var iptvChannelFavoriteEnable: Boolean
        get() = _iptvChannelFavoriteEnable
        set(value) {
            _iptvChannelFavoriteEnable = value
            Configs.iptvChannelFavoriteEnable = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _iptvChannelHistoryEnable by mutableStateOf(true)
    var iptvChannelHistoryEnable: Boolean
        get() = _iptvChannelHistoryEnable
        set(value) {
            _iptvChannelHistoryEnable = value
            Configs.iptvChannelHistoryEnable = value
            afterSetWhenCloudSyncAutoPull()
            if(!value) {
                iptvChannelHistoryList = ChannelList()
            }
        }

    private var _iptvChannelFavoriteListVisible by mutableStateOf(false)
    var iptvChannelFavoriteListVisible: Boolean
        get() = _iptvChannelFavoriteListVisible
        set(value) {
            _iptvChannelFavoriteListVisible = value
            Configs.iptvChannelFavoriteListVisible = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _iptvChannelFavoriteList by mutableStateOf(ChannelFavoriteList())
    var iptvChannelFavoriteList: ChannelFavoriteList
        get() = _iptvChannelFavoriteList
        set(value) {
            _iptvChannelFavoriteList = value
            Configs.iptvChannelFavoriteList = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _iptvChannelHistoryList by mutableStateOf(ChannelList())
    var iptvChannelHistoryList: ChannelList
        get() = _iptvChannelHistoryList
        set(value) {
            _iptvChannelHistoryList = value
            Configs.iptvChannelHistoryList = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _iptvChannelLastPlay by mutableStateOf(Channel.EMPTY)
    var iptvChannelLastPlay: Channel
        get() = _iptvChannelLastPlay
        set(value) {
            _iptvChannelLastPlay = value
            if (_iptvChannelHistoryEnable && value != Channel.EMPTY && value != Channel.EXAMPLE) {
                val newList = _iptvChannelHistoryList
                    .filter { it.name != value.name }
                    .toMutableList()
                    .apply {
                        if (size >= Constants.MAX_CHANNEL_HISTORY_SIZE) {
                            removeAt(size - 1)
                        }
                    }
                _iptvChannelHistoryList = ChannelList(listOf(value) + newList)
                Configs.iptvChannelHistoryList = _iptvChannelHistoryList
            }
            Configs.iptvChannelLastPlay = value
            afterSetWhenCloudSyncAutoPull()
        }
    
    private var _iptvChannelLastPlayLineIdx by mutableIntStateOf(0)
    var iptvChannelLastPlayLineIdx: Int
        get() = _iptvChannelLastPlayLineIdx
        set(value) {
            _iptvChannelLastPlayLineIdx = value
            Configs.iptvChannelLastPlayLineIdx = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _iptvChannelLinePlayableHostList by mutableStateOf(emptySet<String>())
    var iptvChannelLinePlayableHostList: Set<String>
        get() = _iptvChannelLinePlayableHostList
        set(value) {
            _iptvChannelLinePlayableHostList = value
            Configs.iptvChannelLinePlayableHostList = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _iptvChannelLinePlayableUrlList by mutableStateOf(emptySet<String>())
    var iptvChannelLinePlayableUrlList: Set<String>
        get() = _iptvChannelLinePlayableUrlList
        set(value) {
            _iptvChannelLinePlayableUrlList = value
            Configs.iptvChannelLinePlayableUrlList = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _iptvChannelNoSelectEnable by mutableStateOf(false)
    var iptvChannelNoSelectEnable: Boolean
        get() = _iptvChannelNoSelectEnable
        set(value) {
            _iptvChannelNoSelectEnable = value
            Configs.iptvChannelNoSelectEnable = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _iptvChannelChangeListLoop by mutableStateOf(false)
    var iptvChannelChangeListLoop: Boolean
        get() = _iptvChannelChangeListLoop
        set(value) {
            _iptvChannelChangeListLoop = value
            Configs.iptvChannelChangeListLoop = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _iptvChannelChangeCrossGroup by mutableStateOf(false)
    var iptvChannelChangeCrossGroup: Boolean
        get() = _iptvChannelChangeCrossGroup
        set(value) {
            _iptvChannelChangeCrossGroup = value
            Configs.iptvChannelChangeCrossGroup = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _iptvChannelChangeShowInfoPanel by mutableStateOf(true)
    var iptvChannelChangeShowInfoPanel: Boolean
        get() = _iptvChannelChangeShowInfoPanel
        set(value) {
            _iptvChannelChangeShowInfoPanel = value
            Configs.iptvChannelChangeShowInfoPanel = value
            afterSetWhenCloudSyncAutoPull()
        }


    private var _epgEnable by mutableStateOf(false)
    var epgEnable: Boolean
        get() = _epgEnable
        set(value) {
            _epgEnable = value
            Configs.epgEnable = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _epgSourceCurrent by mutableStateOf(EpgSource())
    var epgSourceCurrent: EpgSource
        get() = _epgSourceCurrent
        set(value) {
            _epgSourceCurrent = value
            Configs.epgSourceCurrent = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _epgSourceList by mutableStateOf(EpgSourceList())
    var epgSourceList: EpgSourceList
        get() = _epgSourceList
        set(value) {
            _epgSourceList = value
            Configs.epgSourceList = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _epgRefreshTimeThreshold by mutableIntStateOf(0)
    var epgRefreshTimeThreshold: Int
        get() = _epgRefreshTimeThreshold
        set(value) {
            _epgRefreshTimeThreshold = value
            Configs.epgRefreshTimeThreshold = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _epgSourceFollowIptv by mutableStateOf(false)
    var epgSourceFollowIptv: Boolean
        get() = _epgSourceFollowIptv
        set(value) {
            _epgSourceFollowIptv = value
            Configs.epgSourceFollowIptv = value
            afterSetWhenCloudSyncAutoPull()
        }
    
    private var _epgSourceLoadAll by mutableStateOf(false)
    var epgSourceLoadAll: Boolean
        get() = _epgSourceLoadAll
        set(value) {
            _epgSourceLoadAll = value
            Configs.epgSourceLoadAll = value
            afterSetWhenCloudSyncAutoPull()
        }
    
    private var _alwaysShowEPGInClassicChannelScreen by mutableStateOf(false)
    var alwaysShowEPGInClassicChannelScreen: Boolean
        get() = _alwaysShowEPGInClassicChannelScreen
        set(value) {
            _alwaysShowEPGInClassicChannelScreen = value
            Configs.alwaysShowEPGInClassicChannelScreen = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _epgChannelReserveList by mutableStateOf(EpgProgrammeReserveList())
    var epgChannelReserveList: EpgProgrammeReserveList
        get() = _epgChannelReserveList
        set(value) {
            _epgChannelReserveList = value
            Configs.epgChannelReserveList = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _uiShowEpgProgrammeProgress by mutableStateOf(false)
    var uiShowEpgProgrammeProgress: Boolean
        get() = _uiShowEpgProgrammeProgress
        set(value) {
            _uiShowEpgProgrammeProgress = value
            Configs.uiShowEpgProgrammeProgress = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _uiShowEpgProgrammePermanentProgress by mutableStateOf(false)
    var uiShowEpgProgrammePermanentProgress: Boolean
        get() = _uiShowEpgProgrammePermanentProgress
        set(value) {
            _uiShowEpgProgrammePermanentProgress = value
            Configs.uiShowEpgProgrammePermanentProgress = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _uiShowChannelLogo by mutableStateOf(true)
    var uiShowChannelLogo: Boolean
        get() = _uiShowChannelLogo
        set(value) {
            _uiShowChannelLogo = value
            Configs.uiShowChannelLogo = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _uiShowChannelPreview by mutableStateOf(false)
    var uiShowChannelPreview: Boolean
        get() = _uiShowChannelPreview
        set(value) {
            _uiShowChannelPreview = value
            Configs.uiShowChannelPreview = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _uiUseClassicPanelScreen by mutableStateOf(false)
    var uiUseClassicPanelScreen: Boolean
        get() = _uiUseClassicPanelScreen
        set(value) {
            _uiUseClassicPanelScreen = value
            Configs.uiUseClassicPanelScreen = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _uiClassicShowSourceList by mutableStateOf(Configs.uiClassicShowSourceList)
    var uiClassicShowSourceList: Boolean
        get() = _uiClassicShowSourceList
        set(value) {
            _uiClassicShowSourceList = value
            Configs.uiClassicShowSourceList = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _uiClassicShowAllChannels by mutableStateOf(Configs.uiClassicShowAllChannels)
    var uiClassicShowAllChannels: Boolean
        get() = _uiClassicShowAllChannels
        set(value) {
            _uiClassicShowAllChannels = value
            Configs.uiClassicShowAllChannels = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _uiClassicShowChannelInfo by mutableStateOf(Configs.uiClassicShowChannelInfo)
    var uiClassicShowChannelInfo: Boolean
        get() = _uiClassicShowChannelInfo
        set(value) {
            _uiClassicShowChannelInfo = value
            Configs.uiClassicShowChannelInfo = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _uiClassicShowChannelNo by mutableStateOf(Configs.uiClassicShowChannelNo)
    var uiClassicShowChannelNo: Boolean
        get() = _uiClassicShowChannelNo
        set(value) {
            _uiClassicShowChannelNo = value
            Configs.uiClassicShowChannelNo = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _uiDensityScaleRatio by mutableFloatStateOf(0f)
    var uiDensityScaleRatio: Float
        get() = _uiDensityScaleRatio
        set(value) {
            _uiDensityScaleRatio = value
            Configs.uiDensityScaleRatio = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _uiFontScaleRatio by mutableFloatStateOf(1f)
    var uiFontScaleRatio: Float
        get() = _uiFontScaleRatio
        set(value) {
            _uiFontScaleRatio = value
            Configs.uiFontScaleRatio = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _uiVideoPlayerSubtitle by mutableStateOf(VideoPlayerSubtitleStyle())
    var uiVideoPlayerSubtitle: VideoPlayerSubtitleStyle
        get() = _uiVideoPlayerSubtitle
        set(value) {
            _uiVideoPlayerSubtitle = value
            Configs.uiVideoPlayerSubtitle = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _uiTimeShowMode by mutableStateOf(Configs.UiTimeShowMode.HIDDEN)
    var uiTimeShowMode: Configs.UiTimeShowMode
        get() = _uiTimeShowMode
        set(value) {
            _uiTimeShowMode = value
            Configs.uiTimeShowMode = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _uiFocusOptimize by mutableStateOf(false)
    var uiFocusOptimize: Boolean
        get() = _uiFocusOptimize
        set(value) {
            _uiFocusOptimize = value
            Configs.uiFocusOptimize = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _uiScreenAutoCloseDelay by mutableLongStateOf(0)
    var uiScreenAutoCloseDelay: Long
        get() = _uiScreenAutoCloseDelay
        set(value) {
            _uiScreenAutoCloseDelay = value
            Configs.uiScreenAutoCloseDelay = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _updateForceRemind by mutableStateOf(false)
    var updateForceRemind: Boolean
        get() = _updateForceRemind
        set(value) {
            _updateForceRemind = value
            Configs.updateForceRemind = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _updateChannel by mutableStateOf("")
    var updateChannel: String
        get() = _updateChannel
        set(value) {
            _updateChannel = value
            Configs.updateChannel = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _videoPlayerCore by mutableStateOf(Configs.VideoPlayerCore.MEDIA3)
    var videoPlayerCore: Configs.VideoPlayerCore
        get() = _videoPlayerCore
        set(value) {
            _videoPlayerCore = value
            Configs.videoPlayerCore = value
        }
    
    private var _globalVideoPlayerCore by mutableStateOf(Configs.globalVideoPlayerCore)
    var globalVideoPlayerCore: Configs.VideoPlayerCore
        get() = _globalVideoPlayerCore
        set(value) {
            _globalVideoPlayerCore = value
            Configs.globalVideoPlayerCore = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _webViewCore by mutableStateOf(Configs.WebViewCore.SYSTEM)
    var webViewCore: Configs.WebViewCore
        get() = _webViewCore
        set(value) {
            _webViewCore = value
            Configs.webViewCore = value
            afterSetWhenCloudSyncAutoPull()
        }
    
    private var _replaceSystemWebView by mutableStateOf(Configs.replaceSystemWebView)
    var replaceSystemWebView: Boolean
        get() = _replaceSystemWebView
        set(value) {
            _replaceSystemWebView = value
            Configs.replaceSystemWebView = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _videoPlayerRenderMode by mutableStateOf(Configs.VideoPlayerRenderMode.SURFACE_VIEW)
    var videoPlayerRenderMode: Configs.VideoPlayerRenderMode
        get() = _videoPlayerRenderMode
        set(value) {
            _videoPlayerRenderMode = value
            Configs.videoPlayerRenderMode = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _videoPlayerRtspTransport by mutableStateOf(Configs.RtspTransport.TCP)
    var videoPlayerRtspTransport: Configs.RtspTransport
        get() = _videoPlayerRtspTransport
        set(value) {
            _videoPlayerRtspTransport = value
            Configs.videoPlayerRtspTransport = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _videoPlayerUserAgent by mutableStateOf("")
    var videoPlayerUserAgent: String
        get() = _videoPlayerUserAgent
        set(value) {
            _videoPlayerUserAgent = value
            Configs.videoPlayerUserAgent = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _videoPlayerHeaders by mutableStateOf("")
    var videoPlayerHeaders: String
        get() = _videoPlayerHeaders
        set(value) {
            _videoPlayerHeaders = value
            Configs.videoPlayerHeaders = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _videoPlayerLoadTimeout by mutableLongStateOf(10000)
    var videoPlayerLoadTimeout: Long
        get() = _videoPlayerLoadTimeout
        set(value) {
            _videoPlayerLoadTimeout = value
            Configs.videoPlayerLoadTimeout = value
            afterSetWhenCloudSyncAutoPull()
        }
    
    private var _webViewLoadTimeout by mutableLongStateOf(10000)
    var webViewLoadTimeout: Long
        get() = _webViewLoadTimeout
        set(value) {
            _webViewLoadTimeout = value
            Configs.webViewLoadTimeout = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _videoPlayerBufferTime by mutableLongStateOf(0)
    var videoPlayerBufferTime: Long
        get() = _videoPlayerBufferTime
        set(value) {
            _videoPlayerBufferTime = value
            Configs.videoPlayerBufferTime = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _videoPlayerDisplayMode by mutableStateOf(VideoPlayerDisplayMode.ORIGINAL)
    var videoPlayerDisplayMode: VideoPlayerDisplayMode
        get() = _videoPlayerDisplayMode
        set(value) {
            _videoPlayerDisplayMode = value
            Configs.videoPlayerDisplayMode = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _videoPlayerSeekToMode by mutableStateOf(VideoPlayerSeekToMode.RELOAD_URL)
    var videoPlayerSeekToMode: VideoPlayerSeekToMode
        get() = _videoPlayerSeekToMode
        set(value) {
            _videoPlayerSeekToMode = value
            Configs.videoPlayerSeekToMode = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _videoPlayerForceSoftDecode by mutableStateOf(false)
    var videoPlayerForceSoftDecode: Boolean
        get() = _videoPlayerForceSoftDecode
        set(value) {
            _videoPlayerForceSoftDecode = value
            Configs.videoPlayerForceSoftDecode = value
        }

    private var _globalVideoPlayerForceSoftDecode by mutableStateOf(false)
    var globalVideoPlayerForceSoftDecode: Boolean
        get() = _globalVideoPlayerForceSoftDecode
        set(value) {
            _globalVideoPlayerForceSoftDecode = value
            Configs.globalVideoPlayerForceSoftDecode = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _videoPlayerStopPreviousMediaItem by mutableStateOf(false)
    var videoPlayerStopPreviousMediaItem: Boolean
        get() = _videoPlayerStopPreviousMediaItem
        set(value) {
            _videoPlayerStopPreviousMediaItem = value
            Configs.videoPlayerStopPreviousMediaItem = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _videoPlayerSkipMultipleFramesOnSameVSync by mutableStateOf(false)
    var videoPlayerSkipMultipleFramesOnSameVSync: Boolean
        get() = _videoPlayerSkipMultipleFramesOnSameVSync
        set(value) {
            _videoPlayerSkipMultipleFramesOnSameVSync = value
            Configs.videoPlayerSkipMultipleFramesOnSameVSync = value
            afterSetWhenCloudSyncAutoPull()
        }
    
    private var _videoPlayerFitFrameRate by mutableStateOf(false)
    var videoPlayerFitFrameRate: Boolean    
        get() = _videoPlayerFitFrameRate
        set(value) {
            _videoPlayerFitFrameRate = value
            Configs.videoPlayerFitFrameRate = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _videoPlayerApplyBetterDetection by mutableStateOf(true)
    var videoPlayerApplyBetterDetection: Boolean
        get() = _videoPlayerApplyBetterDetection
        set(value) {
            _videoPlayerApplyBetterDetection = value
            Configs.videoPlayerApplyBetterDetection = value
        }
    
    private var _videoPlayerExtractHeaderFromLink by mutableStateOf(false)
    var videoPlayerExtractHeaderFromLink: Boolean
        get() = _videoPlayerExtractHeaderFromLink
        set(value) {
            _videoPlayerExtractHeaderFromLink = value
            Configs.videoPlayerExtractHeaderFromLink = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _videoPlayerRealTimeASR by mutableStateOf(false)
    var videoPlayerRealTimeASR: Boolean
        get() = _videoPlayerRealTimeASR
        set(value) {
            _videoPlayerRealTimeASR = value
            Configs.videoPlayerRealTimeASR = value
        }

    private var _videoPlayerASRModel by mutableStateOf("")
    var videoPlayerASRModel: String
        get() = _videoPlayerASRModel
        set(value) {
            _videoPlayerASRModel = value
            Configs.videoPlayerASRModel = value
        }

    private var _videoPlayerASRMode by mutableStateOf(Configs.ASRMode.RENDERER_ONLY)
    var videoPlayerASRMode: Configs.ASRMode
        get() = _videoPlayerASRMode
        set(value) {
            _videoPlayerASRMode = value
            Configs.videoPlayerASRMode = value
        }

    private var _videoPlayerASRTranslationEngine by mutableStateOf("")
    var videoPlayerASRTranslationEngine: String
        get() = _videoPlayerASRTranslationEngine
        set(value) {
            _videoPlayerASRTranslationEngine = value
            Configs.videoPlayerASRTranslationEngine = value
        }

    private var _videoPlayerASRTranslationTargetLang by mutableStateOf("en")
    var videoPlayerASRTranslationTargetLang: String
        get() = _videoPlayerASRTranslationTargetLang
        set(value) {
            _videoPlayerASRTranslationTargetLang = value
            Configs.videoPlayerASRTranslationTargetLang = value
        }

    private var _videoPlayerASRTranslationTencentSecretId by mutableStateOf("")
    var videoPlayerASRTranslationTencentSecretId: String
        get() = _videoPlayerASRTranslationTencentSecretId
        set(value) {
            _videoPlayerASRTranslationTencentSecretId = value
            Configs.videoPlayerASRTranslationTencentSecretId = value
        }

    private var _videoPlayerASRTranslationTencentSecretKey by mutableStateOf("")
    var videoPlayerASRTranslationTencentSecretKey: String
        get() = _videoPlayerASRTranslationTencentSecretKey
        set(value) {
            _videoPlayerASRTranslationTencentSecretKey = value
            Configs.videoPlayerASRTranslationTencentSecretKey = value
        }

    private var _videoPlayerASRTranslationBaiduAppId by mutableStateOf("")
    var videoPlayerASRTranslationBaiduAppId: String
        get() = _videoPlayerASRTranslationBaiduAppId
        set(value) {
            _videoPlayerASRTranslationBaiduAppId = value
            Configs.videoPlayerASRTranslationBaiduAppId = value
        }

    private var _videoPlayerASRTranslationBaiduSecretKey by mutableStateOf("")
    var videoPlayerASRTranslationBaiduSecretKey: String
        get() = _videoPlayerASRTranslationBaiduSecretKey
        set(value) {
            _videoPlayerASRTranslationBaiduSecretKey = value
            Configs.videoPlayerASRTranslationBaiduSecretKey = value
        }

    private var _videoPlayerVolumeBalanceLevel by mutableStateOf(Configs.AudioBalanceLevel.Off)
    var videoPlayerVolumeBalanceLevel: Configs.AudioBalanceLevel
        get() = _videoPlayerVolumeBalanceLevel
        set(value) {
            _videoPlayerVolumeBalanceLevel = value
            Configs.videoPlayerVolumeBalanceLevel = value
            afterSetWhenCloudSyncAutoPull()
        }
    
    private var _videoPlayerDecoderConfig by mutableIntStateOf(0)
    var videoPlayerDecoderConfig: Int
        get() = _videoPlayerDecoderConfig
        set(value) {
            _videoPlayerDecoderConfig = value
            Configs.videoPlayerDecoderConfig = value
            afterSetWhenCloudSyncAutoPull()
        }
    
    private var _videoPlayerDecoderConfigRegexList by mutableStateOf(Configs.videoPlayerDecoderConfigRegexList)
    var videoPlayerDecoderConfigRegexList: Configs.VideoPlayerDecoderConfigList
        get() = _videoPlayerDecoderConfigRegexList
        set(value) {
            _videoPlayerDecoderConfigRegexList = value
            Configs.videoPlayerDecoderConfigRegexList = value
            afterSetWhenCloudSyncAutoPull()
        }
    
    private var _videoPlayerDecoderConfigDeviceList by mutableStateOf(Configs.videoPlayerDecoderConfigDeviceList)
    var videoPlayerDecoderConfigDeviceList: Configs.VideoPlayerDecoderConfigList
        get() = _videoPlayerDecoderConfigDeviceList
        set(value) {
            _videoPlayerDecoderConfigDeviceList = value
            Configs.videoPlayerDecoderConfigDeviceList = value
        }

    private var _videoPlayerDns by mutableStateOf("")
    var videoPlayerDns: String
        get() = _videoPlayerDns
        set(value) {
            _videoPlayerDns = value
            Configs.videoPlayerDns = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _videoPlayerProxy by mutableStateOf("")
    var videoPlayerProxy: String
        get() = _videoPlayerProxy
        set(value) {
            _videoPlayerProxy = value
            Configs.videoPlayerProxy = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _videoPlayerProxyRuleList by mutableStateOf(Configs.VideoPlayerProxyRuleList())
    var videoPlayerProxyRuleList: Configs.VideoPlayerProxyRuleList
        get() = _videoPlayerProxyRuleList
        set(value) {
            _videoPlayerProxyRuleList = value
            Configs.videoPlayerProxyRuleList = value
            afterSetWhenCloudSyncAutoPull()
        }
    
    private var _networkRetryCount by mutableLongStateOf(Constants.NETWORK_RETRY_COUNT)
    var networkRetryCount: Long
        get() = _networkRetryCount
        set(value) {
            _networkRetryCount = value
            Configs.networkRetryCount = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _networkRetryInterval by mutableLongStateOf(Constants.NETWORK_RETRY_INTERVAL)
    var networkRetryInterval: Long
        get() = _networkRetryInterval
        set(value) {
            _networkRetryInterval = value
            Configs.networkRetryInterval = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _themeAppCurrent by mutableStateOf<AppThemeDef?>(null)
    var themeAppCurrent: AppThemeDef?
        get() {
            val current = _themeAppCurrent
            return current?.copy(
                background = current.background.replace(
                    "{timestamp}",
                    System.currentTimeMillis().toString(),
                ),
                texture = current.texture?.replace(
                    "{timestamp}",
                    System.currentTimeMillis().toString(),
                ),
            )
        }
        set(value) {
            _themeAppCurrent = value
            Configs.themeAppCurrent = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _themeMode by mutableStateOf(2)
    var themeMode: Int
        get() = _themeMode
        set(value) {
            _themeMode = value
            Configs.themeMode = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _themeColorProvider by mutableStateOf(0)
    var themeColorProvider: Int
        get() = _themeColorProvider
        set(value) {
            _themeColorProvider = value
            Configs.themeColorProvider = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _themeColor by mutableStateOf(Color.Blue)
    var themeColor: Color
        get() = _themeColor
        set(value) {
            _themeColor = value
            Configs.themeColor = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _cloudSyncAutoPull by mutableStateOf(false)
    var cloudSyncAutoPull: Boolean
        get() = _cloudSyncAutoPull
        set(value) {
            _cloudSyncAutoPull = value
            Configs.cloudSyncAutoPull = value
        }

    private var _cloudSyncProvider by mutableStateOf(CloudSyncProvider.GITHUB_GIST)
    var cloudSyncProvider: CloudSyncProvider
        get() = _cloudSyncProvider
        set(value) {
            _cloudSyncProvider = value
            Configs.cloudSyncProvider = value
        }

    private var _cloudSyncGithubGistId by mutableStateOf("")
    var cloudSyncGithubGistId: String
        get() = _cloudSyncGithubGistId
        set(value) {
            _cloudSyncGithubGistId = value
            Configs.cloudSyncGithubGistId = value
        }

    private var _cloudSyncGithubGistToken by mutableStateOf("")
    var cloudSyncGithubGistToken: String
        get() = _cloudSyncGithubGistToken
        set(value) {
            _cloudSyncGithubGistToken = value
            Configs.cloudSyncGithubGistToken = value
        }

    private var _cloudSyncGiteeGistId by mutableStateOf("")
    var cloudSyncGiteeGistId: String
        get() = _cloudSyncGiteeGistId
        set(value) {
            _cloudSyncGiteeGistId = value
            Configs.cloudSyncGiteeGistId = value
        }

    private var _cloudSyncGiteeGistToken by mutableStateOf("")
    var cloudSyncGiteeGistToken: String
        get() = _cloudSyncGiteeGistToken
        set(value) {
            _cloudSyncGiteeGistToken = value
            Configs.cloudSyncGiteeGistToken = value
        }

    private var _cloudSyncNetworkUrl by mutableStateOf("")
    var cloudSyncNetworkUrl: String
        get() = _cloudSyncNetworkUrl
        set(value) {
            _cloudSyncNetworkUrl = value
            Configs.cloudSyncNetworkUrl = value
        }

    private var _cloudSyncLocalFilePath by mutableStateOf(Constants.DEFAULT_LOCAL_SYNC_FILE_PATH)
    var cloudSyncLocalFilePath: String
        get() = _cloudSyncLocalFilePath
        set(value) {
            _cloudSyncLocalFilePath = value
            Configs.cloudSyncLocalFilePath = value
        }

    private var _cloudSyncWebDavUrl by mutableStateOf("")
    var cloudSyncWebDavUrl: String
        get() = _cloudSyncWebDavUrl
        set(value) {
            _cloudSyncWebDavUrl = value
            Configs.cloudSyncWebDavUrl = value
        }

    private var _cloudSyncWebDavUsername by mutableStateOf("")
    var cloudSyncWebDavUsername: String
        get() = _cloudSyncWebDavUsername
        set(value) {
            _cloudSyncWebDavUsername = value
            Configs.cloudSyncWebDavUsername = value
        }

    private var _cloudSyncWebDavPassword by mutableStateOf("")
    var cloudSyncWebDavPassword: String
        get() = _cloudSyncWebDavPassword
        set(value) {
            _cloudSyncWebDavPassword = value
            Configs.cloudSyncWebDavPassword = value
        }

    private var _keyDownEventUp by mutableStateOf(KeyDownAction.ChangeCurrentChannelToPrev)
    var keyDownEventUp: KeyDownAction
        get() = _keyDownEventUp
        set(value) {
            _keyDownEventUp = value
            Configs.keyDownEventUp = value
        }

    private var _keyDownEventDown by mutableStateOf(KeyDownAction.ChangeCurrentChannelToNext)
    var keyDownEventDown: KeyDownAction
        get() = _keyDownEventDown
        set(value) {
            _keyDownEventDown = value
            Configs.keyDownEventDown = value
        }

    private var _keyDownEventLeft by mutableStateOf(KeyDownAction.ChangeCurrentChannelLineIdxToPrev)
    var keyDownEventLeft: KeyDownAction
        get() = _keyDownEventLeft
        set(value) {
            _keyDownEventLeft = value
            Configs.keyDownEventLeft = value
        }
    
    private var _keyDownEventRight by mutableStateOf(KeyDownAction.ChangeCurrentChannelLineIdxToNext)
    var keyDownEventRight: KeyDownAction
        get() = _keyDownEventRight
        set(value) {
            _keyDownEventRight = value
            Configs.keyDownEventRight = value
        }

    private var _keyDownEventSelect by mutableStateOf(KeyDownAction.ToChannelScreen)
    var keyDownEventSelect: KeyDownAction
        get() = _keyDownEventSelect
        set(value) {
            _keyDownEventSelect = value
            Configs.keyDownEventSelect = value
        }

    private var _keyDownEventLongUp by mutableStateOf(KeyDownAction.ToIptvSourceScreen)
    var keyDownEventLongUp: KeyDownAction
        get() = _keyDownEventLongUp
        set(value) {
            _keyDownEventLongUp = value
            Configs.keyDownEventLongUp = value
        }
    
    private var _keyDownEventLongDown by mutableStateOf(KeyDownAction.ToVideoPlayerControllerScreen)
    var keyDownEventLongDown: KeyDownAction
        get() = _keyDownEventLongDown
        set(value) {
            _keyDownEventLongDown = value
            Configs.keyDownEventLongDown = value
        }
    
    private var _keyDownEventLongLeft by mutableStateOf(KeyDownAction.ToEpgScreen)
    var keyDownEventLongLeft: KeyDownAction
        get() = _keyDownEventLongLeft
        set(value) {
            _keyDownEventLongLeft = value
            Configs.keyDownEventLongLeft = value
        }
    
    private var _keyDownEventLongRight by mutableStateOf(KeyDownAction.ToChannelLineScreen)
    var keyDownEventLongRight: KeyDownAction
        get() = _keyDownEventLongRight
        set(value) {
            _keyDownEventLongRight = value
            Configs.keyDownEventLongRight = value
        }
    
    private var _keyDownEventLongSelect by mutableStateOf(KeyDownAction.ToQuickOpScreen)
    var keyDownEventLongSelect: KeyDownAction
        get() = _keyDownEventLongSelect
        set(value) {
            _keyDownEventLongSelect = value
            Configs.keyDownEventLongSelect = value
        }

    private fun afterSetWhenCloudSyncAutoPull() {
        // if (_cloudSyncAutoPull) Snackbar.show("云同步：自动拉取已启用")
    }

    private var _lastRemoteRefreshTime = 0L

    init {
        runCatching { refresh() }

        // 删除过期的预约
        _epgChannelReserveList = EpgProgrammeReserveList(
            _epgChannelReserveList.filter {
                System.currentTimeMillis() < it.startAt + 60 * 1000
            }
        )

        _iptvChannelChangeListLoop = Configs.iptvChannelChangeListLoop
        _iptvChannelChangeCrossGroup = Configs.iptvChannelChangeCrossGroup
        _iptvChannelChangeShowInfoPanel = Configs.iptvChannelChangeShowInfoPanel
        _epgEnable = Configs.epgEnable

        // 跨进程 SP 变更时自动刷新 Compose 状态（带防抖）
        SP.setOnRemoteChangeListener {
            val now = System.currentTimeMillis()
            if (now - _lastRemoteRefreshTime > 500) {
                _lastRemoteRefreshTime = now
                refresh()
            }
        }
    }

    fun onThemeColorGenerated(color: Color) {
        themeColor = color
    }

    fun refresh() {
        _appBootLaunch = Configs.appBootLaunch
        _appPipEnable = Configs.appPipEnable
        _appBackupEnable = Configs.appBackupEnable
        _appLastLatestVersion = Configs.appLastLatestVersion
        _appAgreementAgreed = Configs.appAgreementAgreed
        _appStartupScreen = Configs.appStartupScreen
        _debugDeveloperMode = Configs.debugDeveloperMode
        _debugShowFps = Configs.debugShowFps
        _debugShowVideoPlayerMetadata = Configs.debugShowVideoPlayerMetadata
        _debugShowLayoutGrids = Configs.debugShowLayoutGrids
        _iptvSourceCacheTime = Configs.iptvSourceCacheTime
        _iptvSourceCurrentIdx = Configs.iptvSourceCurrentIdx
        _iptvSourceList = Configs.iptvSourceList
        _iptvChannelGroupHiddenList = Configs.iptvChannelGroupHiddenList
        _iptvChannelHiddenList = Configs.iptvChannelHiddenList
        _iptvChannelGroupEncrypted = Configs.iptvChannelGroupEncrypted
        _iptvHybridMode = Configs.iptvHybridMode
        _iptvHybridYangshipinCookie = Configs.iptvHybridYangshipinCookie
        _iptvSimilarChannelMerge = Configs.iptvSimilarChannelMerge
        _iptvChannelLogoProvider = Configs.iptvChannelLogoProvider
        _iptvChannelLogoOverride = Configs.iptvChannelLogoOverride
        _iptvPLTVToTVOD = Configs.iptvPLTVToTVOD
        _iptvChannelFavoriteEnable = Configs.iptvChannelFavoriteEnable
        _iptvChannelHistoryEnable = Configs.iptvChannelHistoryEnable
        _iptvChannelFavoriteListVisible = Configs.iptvChannelFavoriteListVisible
        _iptvChannelFavoriteList = Configs.iptvChannelFavoriteList
        _iptvChannelHistoryList = Configs.iptvChannelHistoryList
        _iptvChannelLastPlay = Configs.iptvChannelLastPlay
        _iptvChannelLastPlayLineIdx = Configs.iptvChannelLastPlayLineIdx
        _iptvChannelLinePlayableHostList = Configs.iptvChannelLinePlayableHostList
        _iptvChannelLinePlayableUrlList = Configs.iptvChannelLinePlayableUrlList
        _iptvChannelNoSelectEnable = Configs.iptvChannelNoSelectEnable
        _epgEnable = Configs.epgEnable
        _epgSourceCurrent = Configs.epgSourceCurrent
        _epgSourceList = Configs.epgSourceList
        _epgRefreshTimeThreshold = Configs.epgRefreshTimeThreshold
        _epgSourceFollowIptv = Configs.epgSourceFollowIptv
        _epgSourceLoadAll = Configs.epgSourceLoadAll
        _alwaysShowEPGInClassicChannelScreen = Configs.alwaysShowEPGInClassicChannelScreen
        _epgChannelReserveList = Configs.epgChannelReserveList
        _uiShowEpgProgrammeProgress = Configs.uiShowEpgProgrammeProgress
        _uiShowEpgProgrammePermanentProgress = Configs.uiShowEpgProgrammePermanentProgress
        _uiShowChannelLogo = Configs.uiShowChannelLogo
        _uiShowChannelPreview = Configs.uiShowChannelPreview
        _uiUseClassicPanelScreen = Configs.uiUseClassicPanelScreen
        _uiClassicShowSourceList = Configs.uiClassicShowSourceList
        _uiClassicShowAllChannels = Configs.uiClassicShowAllChannels
        _uiClassicShowChannelInfo = Configs.uiClassicShowChannelInfo
        _uiClassicShowChannelNo = Configs.uiClassicShowChannelNo
        _uiDensityScaleRatio = Configs.uiDensityScaleRatio
        _uiFontScaleRatio = Configs.uiFontScaleRatio
        _uiVideoPlayerSubtitle = Configs.uiVideoPlayerSubtitle
        _uiTimeShowMode = Configs.uiTimeShowMode
        _uiFocusOptimize = Configs.uiFocusOptimize
        _uiScreenAutoCloseDelay = Configs.uiScreenAutoCloseDelay
        _keyDownEventUp = Configs.keyDownEventUp
        _keyDownEventDown = Configs.keyDownEventDown
        _keyDownEventLeft = Configs.keyDownEventLeft
        _keyDownEventRight = Configs.keyDownEventRight
        _keyDownEventSelect = Configs.keyDownEventSelect
        _keyDownEventLongUp = Configs.keyDownEventLongUp
        _keyDownEventLongDown = Configs.keyDownEventLongDown
        _keyDownEventLongLeft = Configs.keyDownEventLongLeft
        _keyDownEventLongRight = Configs.keyDownEventLongRight
        _keyDownEventLongSelect = Configs.keyDownEventLongSelect
        _updateForceRemind = Configs.updateForceRemind
        _updateChannel = Configs.updateChannel
        _videoPlayerCore = Configs.videoPlayerCore
        _globalVideoPlayerCore = Configs.globalVideoPlayerCore
        _webViewCore = Configs.webViewCore
        _replaceSystemWebView = Configs.replaceSystemWebView
        _videoPlayerRenderMode = Configs.videoPlayerRenderMode
        _videoPlayerRtspTransport = Configs.videoPlayerRtspTransport
        _videoPlayerUserAgent = Configs.videoPlayerUserAgent
        _videoPlayerHeaders = Configs.videoPlayerHeaders
        _videoPlayerLoadTimeout = Configs.videoPlayerLoadTimeout
        _webViewLoadTimeout = Configs.webViewLoadTimeout
        _videoPlayerBufferTime = Configs.videoPlayerBufferTime
        _videoPlayerDisplayMode = Configs.videoPlayerDisplayMode
        _videoPlayerSeekToMode = Configs.videoPlayerSeekToMode
        _videoPlayerForceSoftDecode = Configs.videoPlayerForceSoftDecode
        _globalVideoPlayerForceSoftDecode = Configs.globalVideoPlayerForceSoftDecode
        _videoPlayerStopPreviousMediaItem = Configs.videoPlayerStopPreviousMediaItem
        _videoPlayerSkipMultipleFramesOnSameVSync = Configs.videoPlayerSkipMultipleFramesOnSameVSync
        _videoPlayerFitFrameRate = Configs.videoPlayerFitFrameRate
        _videoPlayerApplyBetterDetection = Configs.videoPlayerApplyBetterDetection
        _videoPlayerExtractHeaderFromLink = Configs.videoPlayerExtractHeaderFromLink
        _videoPlayerRealTimeASR = Configs.videoPlayerRealTimeASR
        _videoPlayerASRModel = Configs.videoPlayerASRModel
        _videoPlayerASRMode = Configs.videoPlayerASRMode
        _videoPlayerASRTranslationEngine = Configs.videoPlayerASRTranslationEngine
        _videoPlayerASRTranslationTargetLang = Configs.videoPlayerASRTranslationTargetLang
        _videoPlayerASRTranslationTencentSecretId = Configs.videoPlayerASRTranslationTencentSecretId
        _videoPlayerASRTranslationTencentSecretKey = Configs.videoPlayerASRTranslationTencentSecretKey
        _videoPlayerASRTranslationBaiduAppId = Configs.videoPlayerASRTranslationBaiduAppId
        _videoPlayerASRTranslationBaiduSecretKey = Configs.videoPlayerASRTranslationBaiduSecretKey
        _networkRetryCount = Configs.networkRetryCount
        _networkRetryInterval = Configs.networkRetryInterval
        _themeAppCurrent = Configs.themeAppCurrent
        _themeMode = Configs.themeMode
        _themeColorProvider = Configs.themeColorProvider
        _themeColor = Configs.themeColor
        _cloudSyncAutoPull = Configs.cloudSyncAutoPull
        _cloudSyncProvider = Configs.cloudSyncProvider
        _cloudSyncGithubGistId = Configs.cloudSyncGithubGistId
        _cloudSyncGithubGistToken = Configs.cloudSyncGithubGistToken
        _cloudSyncGiteeGistId = Configs.cloudSyncGiteeGistId
        _cloudSyncGiteeGistToken = Configs.cloudSyncGiteeGistToken
        _cloudSyncNetworkUrl = Configs.cloudSyncNetworkUrl
        _cloudSyncLocalFilePath = Configs.cloudSyncLocalFilePath
        _cloudSyncWebDavUrl = Configs.cloudSyncWebDavUrl
        _cloudSyncWebDavUsername = Configs.cloudSyncWebDavUsername
        _cloudSyncWebDavPassword = Configs.cloudSyncWebDavPassword
        _videoPlayerVolumeBalanceLevel = Configs.videoPlayerVolumeBalanceLevel
        _videoPlayerDecoderConfig = Configs.videoPlayerDecoderConfig
        _videoPlayerDecoderConfigRegexList = Configs.videoPlayerDecoderConfigRegexList
        _videoPlayerDns = Configs.videoPlayerDns
        _videoPlayerProxy = Configs.videoPlayerProxy
        _videoPlayerProxyRuleList = Configs.videoPlayerProxyRuleList
    }

    fun getIptvFileCacheInfo(source: IptvSource): Pair<Long, Long> {
        val jsonFile = File(Globals.cacheDir, source.cacheFileName("json"))
        val txtFile = File(Globals.cacheDir, source.cacheFileName("txt"))

        val size = (if (jsonFile.exists()) jsonFile.length() else 0L) +
                (if (txtFile.exists()) txtFile.length() else 0L)
        val lastModified = maxOf(
            if (jsonFile.exists()) jsonFile.lastModified() else 0L,
            if (txtFile.exists()) txtFile.lastModified() else 0L
        )
        return size to lastModified
    }

    fun getEpgFileCacheInfo(source: EpgSource): Pair<Long, Long> {
        val jsonFile = File(Globals.cacheDir, source.cacheFileName("json"))
        val xmlFile = File(Globals.cacheDir, source.cacheFileName("xml"))

        val size = (if (jsonFile.exists()) jsonFile.length() else 0L) +
                (if (xmlFile.exists()) xmlFile.length() else 0L)
        val lastModified = maxOf(
            if (jsonFile.exists()) jsonFile.lastModified() else 0L,
            if (xmlFile.exists()) xmlFile.lastModified() else 0L
        )
        return size to lastModified
    }

    companion object {
        var instance: SettingsViewModel? = null
    }
}

val settingsVM: SettingsViewModel
    @Composable get() = SettingsViewModel.instance ?: viewModel<SettingsViewModel>().also {
        SettingsViewModel.instance = it
    }