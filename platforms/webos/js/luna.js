/*
 * 極簡 Luna 服務呼叫封裝。
 * 新版 webOS TV 有 webOS.service.request；舊版（webOS 3.x）只有 PalmServiceBridge，
 * 兩者都支援，避免在某些電視上「按了沒反應」。
 */
(function (global) {
    'use strict';

    var SERVICE = 'luna://com.webos.audio';

    function callViaWebOS(method, params, onSuccess, onFailure) {
        webOS.service.request(SERVICE, {
            method: method,
            parameters: params || {},
            onSuccess: onSuccess,
            onFailure: onFailure
        });
    }

    function callViaBridge(method, params, onSuccess, onFailure) {
        var bridge = new PalmServiceBridge();
        bridge.onservicecallback = function (msg) {
            var res;
            try { res = JSON.parse(msg); } catch (e) { res = { returnValue: false, errorText: 'bad json' }; }
            if (res.returnValue === false) { onFailure(res); } else { onSuccess(res); }
        };
        bridge.call(SERVICE + '/' + method, JSON.stringify(params || {}));
    }

    global.Luna = {
        call: function (method, params, onSuccess, onFailure) {
            var ok = onSuccess || function () {};
            var fail = onFailure || function () {};
            try {
                if (global.webOS && webOS.service && webOS.service.request) {
                    callViaWebOS(method, params, ok, fail);
                } else if (typeof PalmServiceBridge !== 'undefined') {
                    callViaBridge(method, params, ok, fail);
                } else {
                    fail({ errorText: 'no luna bridge' });
                }
            } catch (e) {
                fail({ errorText: String(e) });
            }
        }
    };
})(window);
