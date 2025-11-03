let ___startTime = Date.now();
let webviewPlayer = null;
let __enableIntervalId = null;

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
    document.body.style.cssText = 'width: 100vw; height: 100vh; margin: 0; min-width: 0; background: rgba(${(backgroundArgb >> 16) & 0xff}, ${(backgroundArgb >> 8) & 0xff}, ${backgroundArgb & 0xff}, 1); padding: 0!important;';
    Android.changeVideoResolution(1920, 1080);
    if (__enableIntervalId) clearInterval(__enableIntervalId);
    __enableIntervalId = setInterval(() => enableVideo(), 100); // 2秒后再看一下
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
        Android.updatePlaceholderVisible(true,'加载失败');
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