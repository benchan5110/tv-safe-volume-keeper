/*
 * Volume Guard - Tizen TV 版
 *
 * 功能：記住音量上限，目前音量超過上限就壓回去。
 * 只用官方 TVAudioControl API（tizen.tvaudiocontrol），不需要 root、不需要 partner 證書。
 *
 * 為什麼是「輪詢」而不是「監聽」：
 *   Tizen 沒有對第三方公開的音量變化事件，App 不在前台也收不到遙控器音量鍵，
 *   所以只能在前台每 1.5 秒讀一次音量。這是平台限制，不是 bug。
 */
(function () {
    'use strict';

    var KEY_CAP = 'vg_cap';
    var KEY_ON = 'vg_on';
    var KEY_LAST = 'vg_last';

    var POLL_MS = 1500;
    var COOLDOWN_MS = 1200;

    var api = null;
    var supported = false;

    var cap = 30;
    var enabled = true;
    var lastClampAt = 0;
    var pollTimer = null;
    var statusText = '已啟動';
    var statusClass = 'ok';

    var $ = function (id) { return document.getElementById(id); };

    function initApi() {
        try {
            if (typeof tizen !== 'undefined' && tizen.tvaudiocontrol) {
                api = tizen.tvaudiocontrol;
                supported = true;
            }
        } catch (e) {
            supported = false;
        }
    }

    function getVolume() {
        if (!supported) { return -1; }
        try {
            var v = api.getVolume();
            return (typeof v === 'number' && v >= 0) ? v : -1;
        } catch (e) {
            return -1;
        }
    }

    function setVolume(v) {
        if (!supported) { return false; }
        v = Math.max(0, Math.min(100, Math.round(v)));
        try {
            api.setVolume(v);
            return true;
        } catch (e) {
            return false;
        }
    }

    function setStatus(text, cls) {
        statusText = text;
        statusClass = cls || '';
    }

    /* ---------- 持久化 ---------- */

    function load() {
        try {
            var c = parseInt(localStorage.getItem(KEY_CAP), 10);
            if (!isNaN(c) && c >= 0 && c <= 100) { cap = c; }
            var on = localStorage.getItem(KEY_ON);
            if (on === '0') { enabled = false; }
        } catch (e) { /* localStorage 不可用時用預設值 */ }
    }

    function save() {
        try {
            localStorage.setItem(KEY_CAP, String(cap));
            localStorage.setItem(KEY_ON, enabled ? '1' : '0');
        } catch (e) { /* ignore */ }
    }

    /* ---------- 核心守衛 ---------- */

    function tick() {
        var cur = getVolume();

        if (cur < 0) {
            setStatus('讀不到音量', 'bad');
            render(cur);
            return;
        }

        if (enabled && cur > cap) {
            var now = Date.now();
            if (now - lastClampAt >= COOLDOWN_MS) {
                lastClampAt = now;
                if (setVolume(cap)) {
                    setStatus('已壓回 ' + cap, 'warn');
                    try { localStorage.setItem(KEY_LAST, String(now)); } catch (e) {}
                    cur = cap;
                } else {
                    setStatus('寫入失敗', 'bad');
                }
            }
        } else if (enabled) {
            setStatus('守護中', 'ok');
        } else {
            setStatus('已暫停', 'warn');
        }

        render(cur);
    }

    function render(cur) {
        $('curVol').textContent = (cur < 0) ? '--' : String(cur);
        $('capVol').textContent = String(cap);
        var st = $('state');
        st.textContent = statusText;
        st.className = statusClass;
        $('btnToggle').textContent = enabled ? '暫停守衛' : '恢復守衛';
    }

    /* ---------- 操作 ---------- */

    function applyCap() {
        save();
        lastClampAt = 0;
        if (getVolume() > cap) { setVolume(cap); }
        setStatus('已套用 ' + cap, 'ok');
        tick();
    }

    function holdCurrent() {
        var v = getVolume();
        if (v < 0) { setStatus('讀不到音量', 'bad'); return; }
        cap = v;
        applyCap();
    }

    function bump(delta) {
        cap = Math.max(0, Math.min(100, cap + delta));
        save();
        $('capVol').textContent = String(cap);
        setStatus('上限 ' + cap, 'ok');
    }

    function toggle() {
        enabled = !enabled;
        save();
        tick();
    }

    function resetAll() {
        try {
            localStorage.removeItem(KEY_CAP);
            localStorage.removeItem(KEY_ON);
            localStorage.removeItem(KEY_LAST);
        } catch (e) {}
        cap = 30;
        enabled = true;
        setStatus('已還原預設', 'ok');
        tick();
    }

    /* ---------- 遙控器 ---------- */

    function bindKeys() {
        document.addEventListener('keydown', function (ev) {
            var k = ev.keyCode;
            if (k === 37) { bump(-1); ev.preventDefault(); }        // LEFT
            else if (k === 39) { bump(1); ev.preventDefault(); }    // RIGHT
            else if (k === 40) { bump(-5); ev.preventDefault(); }   // DOWN
            else if (k === 38) { bump(5); ev.preventDefault(); }    // UP
            else if (k === 13) { applyCap(); ev.preventDefault(); } // ENTER
        });

        // Tizen 的返回鍵
        try {
            window.addEventListener('tizenhwkey', function (ev) {
                if (ev.keyName === 'back') {
                    try { tizen.application.getCurrentApplication().exit(); } catch (e) {}
                }
            });
        } catch (e) {}

        document.addEventListener('keydown', function (ev) {
            if (ev.keyCode === 10009) {  // Return
                try { tizen.application.getCurrentApplication().exit(); } catch (e) {}
            }
        });
    }

    function bindButtons() {
        $('btnApply').addEventListener('click', applyCap);
        $('btnHold').addEventListener('click', holdCurrent);
        $('btnMinus').addEventListener('click', function () { bump(-5); });
        $('btnPlus').addEventListener('click', function () { bump(5); });
        $('btnToggle').addEventListener('click', toggle);
        $('btnReset').addEventListener('click', resetAll);
    }

    function start() {
        initApi();
        load();
        bindButtons();
        bindKeys();

        if (!supported) {
            setStatus('此機型無 TVAudioControl', 'bad');
            $('hint').textContent =
                '這台電視的 model group 沒有開放 TVAudioControl API，無法讀寫音量。' +
                '這是 Samsung 在部分機型上的限制，Android 版不受影響。';
            render(-1);
            return;
        }

        tick();
        pollTimer = setInterval(tick, POLL_MS);
        $('btnApply').focus();
    }

    window.addEventListener('load', start);

    // 離開前景時停掉輪詢，避免無謂耗電
    document.addEventListener('visibilitychange', function () {
        if (document.hidden && pollTimer) {
            clearInterval(pollTimer);
            pollTimer = null;
        } else if (!document.hidden && supported && !pollTimer) {
            pollTimer = setInterval(tick, POLL_MS);
        }
    });
})();
