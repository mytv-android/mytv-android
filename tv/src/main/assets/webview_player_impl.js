let ___startTime = Date.now();
let webviewPlayer = null;
let __enableIntervalId = null;
let __positionIntervalId = null;

const LOG_DEBUG = 0;
const LOG_INFO = 1;
const LOG_WARN = 2;
const LOG_ERROR = 3;

function getVideoParentShadowRoots() {
    const allElements = document.querySelectorAll('*');
    for (const element of allElements) {
        const shadowRoot = element.shadowRoot;
        if (shadowRoot) return shadowRoot.querySelector('video');
    }
    return null;
}

function reInit() {
    ___startTime = Date.now();
    webviewPlayer = null;
    __enableIntervalId = null;
    __initializetMain();
}

function removeVideoPlayerControl() {
    const selectors = [
        '#control_bar_player',
        '#pic_in_pic_player',
        '.con.poster',
        'xg-controls',
        '.xgplayer-controls',
        '[data-kp-role=bottom-controls]',
        '.prism-controlbar',
        '.vjs-control-bar',
        '.playback-layer',
        '.control-bar',
        '.bitrate-layer',
        '.volume-layer',
        '.dplayer-controller',
        '._tdp_contrl'
    ];
    selectors.forEach(selector => {
        document.querySelectorAll(selector).forEach(element => {
            element.remove();
        });
    });
}

function removeAllDivElements() {
    
    [...document.body.children].forEach((element) => {
        const tagName = element.tagName.toLowerCase()
        if (tagName != 'script' && tagName != 'video'){
            // element.remove();
            element.style.display = 'none';
        } 
    })
}

function addVideoPlayerMask() {
    if (!webviewPlayer) return;
    clearInterval(my_pollingIntervalId);
    document.body.appendChild(webviewPlayer);
    removeAllDivElements();
    webviewPlayer.style.cssText = 'width: 100%; height: 100%; object-fit: fill;';
    // 底色取 App 注入的 webview_background_color（必须用模板字符串：单引号会把 ${} 当字面量，整条 background 声明失效）
    document.body.style.cssText = `width: 100vw; height: 100vh; margin: 0; min-width: 0; background: rgba(${webview_background_color >> 16 & 0xff}, ${webview_background_color >> 8 & 0xff}, ${webview_background_color & 0xff}, 1); padding: 0!important`;
    Android.changeVideoResolution(webviewPlayer.videoWidth, webviewPlayer.videoHeight);
    setupVideoEventListeners();
    if (__enableIntervalId) clearInterval(__enableIntervalId);
    __enableIntervalId = setInterval(() => enableVideo(), 100);
}

function enableVideo() {
    if (!webviewPlayer) return;
    if (webviewPlayer.muted || webviewPlayer.volume !== 1 || webviewPlayer.autoplay === false || webviewPlayer.paused) {
        try {
            if ("muted" in webviewPlayer) webviewPlayer.muted = false;
            if ("autoplay" in webviewPlayer) webviewPlayer.autoplay = true;
            if ("volume" in webviewPlayer) webviewPlayer.volume = 1;
            webviewPlayer.play();
            if (webviewPlayer.videoWidth * webviewPlayer.videoHeight !== 0) addVideoPlayerMask();
        } catch (error) {
            Android.log(`Error pausing video: ${error}`, LOG_ERROR);
        }
    }else{
        if (__enableIntervalId) {
            clearInterval(__enableIntervalId);
            __enableIntervalId = null;
        }
    }
}

function cleanAllStyle() {
    const styles = document.querySelectorAll('style,link[rel="stylesheet"]');
    styles.forEach(style => {
        style.remove();
    });
    const allElements = document.querySelectorAll('*');
    allElements.forEach(element => {
        element.removeAttribute('style');
    });
}

function __initializetMain() {
    webviewPlayer = document.querySelector('video');
    webviewPlayer = webviewPlayer ? webviewPlayer : getVideoParentShadowRoots();
    if (Date.now() - ___startTime > webview_player_timeout) {
        clearInterval(my_pollingIntervalId);
        try {
            webviewPlayer.pause();
        } catch (error) {
            Android.log(`Error pausing video: ${error}`, LOG_ERROR);
        }
        return;
    }
    if (webviewPlayer && webviewPlayer.src) {
        Android.log(`WebView src: ${webviewPlayer.src}`, LOG_INFO);
        webviewPlayer.muted = false;
        webviewPlayer.autoplay = true;
        webviewPlayer.volume = 1;
        webviewPlayer.play();
        if (webviewPlayer.videoWidth * webviewPlayer.videoHeight !== 0) addVideoPlayerMask();
    }
}
const my_pollingIntervalId = setInterval(__initializetMain, 100);

// ============ Video Event Listeners ============
let __eventListenersAttached = false;
let __lastReportedDuration = 0;

function setupVideoEventListeners() {
    if (!webviewPlayer || __eventListenersAttached) return;
    __eventListenersAttached = true;

    webviewPlayer.addEventListener('playing', function() {
        try { Android.onIsPlayingChanged(true); } catch(e) {}
        try { Android.onBuffering(false); } catch(e) {}
    });

    webviewPlayer.addEventListener('pause', function() {
        try { Android.onIsPlayingChanged(false); } catch(e) {}
    });

    webviewPlayer.addEventListener('waiting', function() {
        try { Android.onBuffering(true); } catch(e) {}
    });

    webviewPlayer.addEventListener('canplay', function() {
        try { Android.onBuffering(false); } catch(e) {}
        reportDuration();
    });

    webviewPlayer.addEventListener('ended', function() {
        try { Android.onPlaybackEnded(); } catch(e) {}
    });

    webviewPlayer.addEventListener('error', function() {
        var msg = 'Unknown error';
        if (webviewPlayer.error) {
            msg = 'MediaError code=' + webviewPlayer.error.code + ' ' + (webviewPlayer.error.message || '');
        }
        try { Android.onError(msg, webviewPlayer.error ? webviewPlayer.error.code : -1); } catch(e) {}
    });

    webviewPlayer.addEventListener('durationchange', function() {
        reportDuration();
    });

    webviewPlayer.addEventListener('resize', function() {
        if (webviewPlayer.videoWidth > 0 && webviewPlayer.videoHeight > 0) {
            try { Android.changeVideoResolution(webviewPlayer.videoWidth, webviewPlayer.videoHeight); } catch(e) {}
        }
    });

    webviewPlayer.addEventListener('volumechange', function() {
        try { Android.onVolumeChanged(webviewPlayer.muted ? 0 : webviewPlayer.volume); } catch(e) {}
    });

    webviewPlayer.addEventListener('ratechange', function() {
        try { Android.onSpeedChanged(webviewPlayer.playbackRate); } catch(e) {}
    });

    // Start position reporting
    if (__positionIntervalId) clearInterval(__positionIntervalId);
    __positionIntervalId = setInterval(function() {
        if (webviewPlayer && !webviewPlayer.paused) {
            try { Android.onCurrentPositionChanged(Math.floor(webviewPlayer.currentTime * 1000)); } catch(e) {}
        }
    }, 500);
}

function reportDuration() {
    if (!webviewPlayer) return;
    var dur = webviewPlayer.duration;
    if (dur && isFinite(dur) && dur > 0) {
        var durMs = Math.floor(dur * 1000);
        if (durMs !== __lastReportedDuration) {
            __lastReportedDuration = durMs;
            try { Android.onDurationChanged(durMs); } catch(e) {}
        }
    }
}

// ============ Control Commands (called from Kotlin via evaluateJavascript) ============
window.__wvp_play = function() {
    if (webviewPlayer) { try { webviewPlayer.play(); } catch(e) { Android.log('play error: ' + e, LOG_ERROR); } }
};
window.__wvp_pause = function() {
    if (webviewPlayer) { try { webviewPlayer.pause(); } catch(e) { Android.log('pause error: ' + e, LOG_ERROR); } }
};
window.__wvp_seekTo = function(positionMs) {
    if (webviewPlayer) { webviewPlayer.currentTime = positionMs / 1000.0; }
};
window.__wvp_stop = function() {
    if (__positionIntervalId) clearInterval(__positionIntervalId);
    if (webviewPlayer) {
        try { webviewPlayer.pause(); } catch(e) {}
    }
};
window.__wvp_setVolume = function(vol) {
    if (webviewPlayer) {
        webviewPlayer.volume = Math.max(0, Math.min(1, vol));
        webviewPlayer.muted = (vol <= 0);
    }
};
window.__wvp_getVolume = function() {
    if (webviewPlayer) return webviewPlayer.muted ? 0 : webviewPlayer.volume;
    return 1;
};
window.__wvp_setSpeed = function(rate) {
    if (webviewPlayer) { webviewPlayer.playbackRate = rate; }
};
window.__wvp_getSpeed = function() {
    if (webviewPlayer) return webviewPlayer.playbackRate;
    return 1;
};