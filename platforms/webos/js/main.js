/*
 * Volume Guard - webOS TV 版
 *
 * 誠實說明：LG 對第三方 App 只開放相對音量（volumeUp / volumeDown）與靜音，
 * 沒有 setVolume(絕對值)、也沒有 getVolume(讀取)。所以此 App 不做「假裝鎖上限」的事，
 * 只提供快速步進與「一鍵降到安全水平」。
 * 需要真正的上限壓制 → platforms/webos-ssap 的 Node 守衛（走 SSAP，能力完整）。
 */
(function () {
    'use strict';

    var $ = function (id) { return document.getElementById(id); };
    var busy = false;

    function status(text) {
        $('status').textContent = text;
    }

    function step(method, times, doneText) {
        if (busy) { return; }
        busy = true;
        var left = times;

        function next() {
            if (left <= 0) {
                busy = false;
                status(doneText);
                return;
            }
            left -= 1;
            Luna.call(method, {}, function () {
                setTimeout(next, 70);   // 太快會被 audio 服務丟掉
            }, function (err) {
                busy = false;
                status('失敗：' + (err && err.errorText ? err.errorText : 'unknown'));
            });
        }
        next();
    }

    function mute() {
        if (busy) { return; }
        busy = true;
        // 沒有 getMuted，只能用 setMuted(true) 後再讓使用者按一次取消
        mute.muted = !mute.muted;
        Luna.call('setMuted', { muted: mute.muted }, function () {
            busy = false;
            status(mute.muted ? '已靜音' : '已取消靜音');
        }, function (err) {
            busy = false;
            status('失敗：' + (err && err.errorText ? err.errorText : 'unknown'));
        });
    }
    mute.muted = false;

    function bind() {
        $('btnUp').addEventListener('click', function () { step('volumeUp', 1, '音量 +1'); });
        $('btnDown').addEventListener('click', function () { step('volumeDown', 1, '音量 -1'); });
        $('btnMute').addEventListener('click', mute);
        $('btnQuiet').addEventListener('click', function () { step('volumeDown', 15, '已降低 15 級'); });
        $('btnHalf').addEventListener('click', function () { step('volumeDown', 25, '已降低 25 級'); });
        $('btnExit').addEventListener('click', function () {
            try { webOS.platformBack(); } catch (e) { window.close(); }
        });
    }

    window.addEventListener('load', function () {
        bind();
        $('btnUp').focus();
        status('就緒。方向鍵選擇，Enter 執行，Return 離開。');
    });

    document.addEventListener('keydown', function (ev) {
        if (ev.keyCode === 461 || ev.keyCode === 27) {   // webOS 的 Back
            try { webOS.platformBack(); } catch (e) { window.close(); }
        }
    });
})();
