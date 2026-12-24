/*
 * Volume Guard — LG webOS 外部 SSAP 守衛
 *
 * 為什麼要「外部」：
 *   LG 給第三方 App 的 luna://com.webos.audio 只有 volumeUp / volumeDown / setMuted，
 *   沒有絕對音量讀寫。但電視自己的第二屏協定 SSAP（3000/3001 埠）有
 *   ssap://audio/getVolume 與 ssap://audio/setVolume，能力完整。
 *   代價是：必須有一台常開的機器（PC / 樹莓派 / NAS / Android 盒子）跑這個腳本，
 *   而且第一次要在電視遙控器上按「是」完成配對。
 *
 * 用法：
 *   npm install
 *   node guard.js --host 192.168.1.50 --cap 30
 *   node guard.js --host 192.168.1.50 --cap 30 --dry      # 只看不寫
 *
 * 配對：首次執行電視會彈出「允許此裝置存取嗎？」→ 用遙控器選「是」。
 *       client-key 會存到同目錄 .client-key，之後不用再配對。
 */
'use strict';

const fs = require('fs');
const path = require('path');
const WebSocket = require('ws');

const KEY_FILE = path.join(__dirname, '.client-key');

function parseArgs(argv) {
    const out = { host: '', cap: 30, dry: false, port: 3001, secure: true, interval: 0 };
    for (let i = 2; i < argv.length; i += 1) {
        const a = argv[i];
        if (a === '--host') { out.host = argv[++i]; }
        else if (a === '--cap') { out.cap = parseInt(argv[++i], 10); }
        else if (a === '--dry') { out.dry = true; }
        else if (a === '--port') { out.port = parseInt(argv[++i], 10); }
        else if (a === '--plain') { out.secure = false; }
        else if (a === '--help' || a === '-h') { out.help = true; }
    }
    if (!Number.isFinite(out.cap)) { out.cap = 30; }
    out.cap = Math.max(0, Math.min(100, out.cap));
    return out;
}

const opts = parseArgs(process.argv);

if (opts.help || !opts.host) {
    console.log('用法: node guard.js --host <電視IP> [--cap 30] [--dry] [--plain] [--port 3000]');
    process.exit(opts.help ? 0 : 1);
}

function log(...args) {
    console.log(new Date().toISOString().replace('T', ' ').slice(0, 19), ...args);
}

function loadKey() {
    try { return fs.readFileSync(KEY_FILE, 'utf8').trim(); } catch (e) { return ''; }
}

function saveKey(key) {
    if (!key) { return; }
    try { fs.writeFileSync(KEY_FILE, key, { mode: 0o600 }); log('已保存 client-key'); }
    catch (e) { log('保存 client-key 失敗:', e.message); }
}

const MANIFEST = {
    manifestVersion: 1,
    appVersion: '1.0',
    signed: {},
    permissions: [
        'CONTROL_AUDIO',
        'CONTROL_POWER',
        'READ_INSTALLED_APPS',
        'CONTROL_INPUT_TV'
    ]
};

class SsapClient {
    constructor(cfg) {
        this.cfg = cfg;
        this.ws = null;
        this.seq = 0;
        this.pending = new Map();
        this.onVolume = null;
        this.clientKey = loadKey();
        this.registered = false;
    }

    url() {
        const scheme = this.cfg.secure ? 'wss' : 'ws';
        return `${scheme}://${this.cfg.host}:${this.cfg.port}`;
    }

    connect() {
        log('連線', this.url());
        this.ws = new WebSocket(this.url(), {
            rejectUnauthorized: false,   // 電視用自簽證書
            handshakeTimeout: 8000
        });

        this.ws.on('open', () => this.register());
        this.ws.on('message', (data) => this.handle(data));
        this.ws.on('error', (err) => log('WebSocket 錯誤:', err.message));
        this.ws.on('close', () => {
            this.registered = false;
            log('連線中斷，8 秒後重連');
            setTimeout(() => this.connect(), 8000);
        });
    }

    register() {
        const payload = {
            forcePairing: false,
            pairingType: 'PROMPT',
            manifest: MANIFEST
        };
        if (this.clientKey) { payload['client-key'] = this.clientKey; }
        this.ws.send(JSON.stringify({ id: 'register_0', type: 'register', payload }));
    }

    handle(raw) {
        let msg;
        try { msg = JSON.parse(raw.toString()); } catch (e) { return; }

        if (msg.type === 'registered') {
            this.registered = true;
            const key = msg.payload && msg.payload['client-key'];
            if (key && key !== this.clientKey) {
                this.clientKey = key;
                saveKey(key);
            }
            log('已註冊，開始訂閱音量');
            this.subscribe('ssap://audio/getVolume', (payload) => this.onVolume && this.onVolume(payload));
            return;
        }

        if (msg.type === 'error') {
            log('SSAP 錯誤:', msg.error || JSON.stringify(msg.payload || {}));
            return;
        }

        if (msg.id && this.pending.has(msg.id)) {
            const cb = this.pending.get(msg.id);
            this.pending.delete(msg.id);
            cb(msg.payload || {});
            return;
        }

        if (msg.type === 'response' && this.onVolume) {
            this.onVolume(msg.payload || {});
        }
    }

    request(uri, payload, cb) {
        if (!this.registered) { log('尚未註冊，略過', uri); return; }
        this.seq += 1;
        const id = `req_${this.seq}`;
        if (cb) { this.pending.set(id, cb); }
        this.ws.send(JSON.stringify({ id, type: 'request', uri, payload: payload || {} }));
    }

    subscribe(uri, cb) {
        this.seq += 1;
        const id = `sub_${this.seq}`;
        this.pending.set(id, cb);
        this.ws.send(JSON.stringify({ id, type: 'subscribe', uri, payload: {} }));
    }
}

const client = new SsapClient(opts);
let lastSet = 0;

client.onVolume = (payload) => {
    const vol = (payload.volumeStatus && payload.volumeStatus.volume) !== undefined
        ? payload.volumeStatus.volume
        : payload.volume;

    if (typeof vol !== 'number') { return; }

    if (vol > opts.cap) {
        const now = Date.now();
        if (now - lastSet < 1500) { return; }
        lastSet = now;
        if (opts.dry) {
            log(`[dry] 音量 ${vol} > 上限 ${opts.cap}，本來會壓回`);
            return;
        }
        log(`音量 ${vol} > 上限 ${opts.cap} → 壓回 ${opts.cap}`);
        client.request('ssap://audio/setVolume', { volume: opts.cap }, (res) => {
            if (res.returnValue === false) { log('設定失敗', JSON.stringify(res)); }
        });
    } else {
        log(`音量 ${vol} / 上限 ${opts.cap} 正常`);
    }
};

log(`啟動：主機 ${opts.host}，上限 ${opts.cap}，模式 ${opts.dry ? '只觀察' : '實際壓制'}`);
client.connect();

process.on('SIGINT', () => {
    log('收到中斷，結束');
    try { client.ws.close(); } catch (e) {}
    process.exit(0);
});
