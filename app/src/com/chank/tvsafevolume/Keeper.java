package com.chank.tvsafevolume;

import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.PackageManager;
import android.provider.Settings;

/**
 * 讀寫 Android「安全音量」三項 global 設定。
 *
 * 跨 ROM 兼容策略（AOSP / Google TV / TCL / 創維 / 小米 / 海信 / 康佳 等）：
 *
 *  1) 核心判定只看 safe_media_volume_enabled == 0。
 *     這一項在所有 AOSP 衍生 ROM 都存在，且直接決定「會不會夾音量 / 彈警告」。
 *  2) audio_safe_volume_state 只做 best-effort。
 *     部分 ROM 的取值區間是 0..2、部分 1..3，寫 3 會被改回；
 *     這種情況記為 soft error（UI 顯示提示），但唔算失敗、唔會觸發自動暫停。
 *  3) audio_safe_csd_next_warning 亦係 best-effort。
 *     必須用 putLong 寫合法整數 —— 舊版寫 "999999.0" 小數，會被 getLong() 解析失敗。
 *  4) 寫入後一定回讀驗證：被 ROM 改回就報 ERR_MISMATCH，唔會假裝成功。
 *
 * v3.1 修正：
 *  - ensureCsd() 加上回讀驗證（原本寫完唔理，寫唔入都當成功）。
 *  - restore() 對「delete 被拒 / 靜默無效」加 fallback（改寫 null）與回讀驗證，
 *    唔會再出現「按了還原但實際仍然關住安全音量」。
 */
public final class Keeper {

    public static final String PERM = "android.permission.WRITE_SECURE_SETTINGS";

    public static final String K_STATE = "audio_safe_volume_state";
    public static final String K_ENABLED = "safe_media_volume_enabled";
    public static final String K_CSD = "audio_safe_csd_next_warning";

    public static final int V_STATE = 3;
    public static final int V_ENABLED = 0;
    public static final long V_CSD = 4102444800L;

    public static final int ERR_NONE = 0;
    public static final int ERR_NO_PERM = 1;
    public static final int ERR_WRITE = 2;
    public static final int ERR_MISMATCH = 3;
    /** v3.5：本機根本冇實作安全音量（三鍵從未存在） */
    public static final int ERR_UNSUPPORTED = 4;

    /** v3.5 能力探測結果 */
    public static final int CAP_UNKNOWN = 0;  // 未探測
    public static final int CAP_PRESENT = 1;  // 核心鍵存在，功能真的在跑
    public static final int CAP_ABSENT = 2;   // 三鍵全無 → 系統冇載入呢個功能
    public static final int CAP_PARTIAL = 3;  // 只有輔助鍵有值（半實作，仍可寫）

    public static final int SOFT_NONE = 0;
    public static final int SOFT_STATE = 1;
    public static final int SOFT_CSD = 2;

    /** UI 用：每個 key 的狀態 */
    public static final int KEY_OK = 0;
    public static final int KEY_MISSING = 1;
    public static final int KEY_DIFF = 2;

    private static volatile int errCode = ERR_NONE;
    private static volatile String errDetail = "";
    private static volatile int softCode = SOFT_NONE;
    private static volatile String softDetail = "";

    private Keeper() {
    }

    public static int errCode() {
        return errCode;
    }

    public static String errDetail() {
        return errDetail == null ? "" : errDetail;
    }

    /** 由 Guard 設定「能力不足」等非寫入類錯誤 */
    static void setError(int code, String detail) {
        errCode = code;
        errDetail = detail == null ? "" : detail;
    }

    public static int softCode() {
        return softCode;
    }

    public static String softDetail() {
        return softDetail == null ? "" : softDetail;
    }

    public static boolean hasPermission(Context c) {
        if (c == null) {
            return false;
        }
        try {
            return c.checkCallingOrSelfPermission(PERM) == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    private static Integer getIntOrNull(ContentResolver r, String key) {
        try {
            String v = Settings.Global.getString(r, key);
            if (v == null) {
                return null;
            }
            return Integer.valueOf(v.trim());
        } catch (Throwable t) {
            return null;
        }
    }

    private static int getInt(ContentResolver r, String key, int def) {
        Integer v = getIntOrNull(r, key);
        return v == null ? def : v.intValue();
    }

    private static long getLong(ContentResolver r, String key, long def) {
        try {
            return Settings.Global.getLong(r, key, def);
        } catch (Throwable t) {
            return def;
        }
    }

    public static String get(Context c, String key) {
        try {
            String v = Settings.Global.getString(c.getContentResolver(), key);
            return v == null ? "" : v;
        } catch (Throwable t) {
            return "";
        }
    }

    /**
     * v3.5：探測本機到底有冇實作「安全音量」。
     *
     * 為什麼要探測：Android TV / Google TV 多數**冇**開啟
     * `config_safe_media_volume_enabled`（TV 用 HDMI／光纖出聲，冇耳機音量場景），
     * 於是 AudioService 由頭到尾冇建立過呢三條 key。
     * 舊版照寫 enabled=0，回讀又真的讀到 0，於是顯示「已生效」——
     * 但系統根本冇載入呢個 flag，等於寫了一個死 key，純粹假成功。
     *
     * 判斷依據：有實作的機型，開機時 AudioService 一定會寫
     * `safe_media_volume_enabled`（1 或 0）。三條 key 全無 = 功能不存在。
     */
    public static int probe(Context c) {
        if (c == null) {
            return CAP_UNKNOWN;
        }
        try {
            boolean hasEnabled = get(c, K_ENABLED).length() > 0;
            boolean hasState = get(c, K_STATE).length() > 0;
            boolean hasCsd = get(c, K_CSD).length() > 0;
            if (!hasEnabled && !hasState && !hasCsd) {
                return CAP_ABSENT;
            }
            return hasEnabled ? CAP_PRESENT : CAP_PARTIAL;
        } catch (Throwable t) {
            return CAP_UNKNOWN;
        }
    }

    /** 核心判定：只有 enabled==0 才算真正關掉了安全音量 */
    public static boolean isApplied(Context c) {
        if (c == null) {
            return false;
        }
        return getInt(c.getContentResolver(), K_ENABLED, 1) == V_ENABLED;
    }

    /** 三項都達標（用於顯示，非守護判斷依據） */
    public static boolean isFullyApplied(Context c) {
        if (c == null) {
            return false;
        }
        ContentResolver r = c.getContentResolver();
        return getInt(r, K_ENABLED, 1) == V_ENABLED
                && getInt(r, K_STATE, -1) == V_STATE
                && getLong(r, K_CSD, -1L) == V_CSD;
    }

    /** 單個 key 對照期望值的狀態 */
    public static int keyState(Context c, String key) {
        String v = get(c, key);
        if (v == null || v.length() == 0) {
            return KEY_MISSING;
        }
        String expect;
        if (K_ENABLED.equals(key)) {
            expect = String.valueOf(V_ENABLED);
        } else if (K_STATE.equals(key)) {
            expect = String.valueOf(V_STATE);
        } else {
            expect = String.valueOf(V_CSD);
        }
        return v.trim().equals(expect) ? KEY_OK : KEY_DIFF;
    }

    /**
     * 寫入。核心鍵失敗 → false；輔助鍵失敗 → true + soft error。
     */
    public static boolean apply(Context c) {
        if (!hasPermission(c)) {
            errCode = ERR_NO_PERM;
            errDetail = "";
            return false;
        }
        ContentResolver r = c.getContentResolver();

        // ---- 核心鍵：enabled = 0 ----
        try {
            if (getInt(r, K_ENABLED, 1) != V_ENABLED) {
                Settings.Global.putInt(r, K_ENABLED, V_ENABLED);
            }
        } catch (Throwable t) {
            errCode = ERR_WRITE;
            errDetail = t.getClass().getSimpleName();
            return false;
        }
        int after = getInt(r, K_ENABLED, 1);
        if (after != V_ENABLED) {
            errCode = ERR_MISMATCH;
            errDetail = K_ENABLED + "=" + after;
            return false;
        }
        errCode = ERR_NONE;
        errDetail = "";
        softCode = SOFT_NONE;
        softDetail = "";

        // ---- 輔助鍵 1：state（值域各 ROM 不同，寫唔到唔算失敗）----
        try {
            if (getInt(r, K_STATE, -1) != V_STATE) {
                Settings.Global.putInt(r, K_STATE, V_STATE);
            }
            int s = getInt(r, K_STATE, -1);
            if (s != V_STATE) {
                softCode = SOFT_STATE;
                softDetail = String.valueOf(s);
            }
        } catch (Throwable t) {
            softCode = SOFT_STATE;
            softDetail = t.getClass().getSimpleName();
        }

        // ---- 輔助鍵 2：csd（必須 long）----
        ensureCsd(c);
        return true;
    }

    /** csd 屬可選加固；用 putLong 寫合法整數，順便修好舊版留下的 "999999.0"。 */
    public static void ensureCsd(Context c) {
        if (c == null || !hasPermission(c)) {
            return;
        }
        ContentResolver r = c.getContentResolver();
        try {
            if (getLong(r, K_CSD, -1L) != V_CSD) {
                Settings.Global.putLong(r, K_CSD, V_CSD);
            }
        } catch (Throwable t) {
            if (softCode == SOFT_NONE) {
                softCode = SOFT_CSD;
                softDetail = t.getClass().getSimpleName();
            }
            return;
        }
        // v3.1：回讀驗證，寫唔入（ROM 改回 / 拒絕）就記為 soft error，唔會靜默失敗
        long after = getLong(r, K_CSD, -1L);
        if (after != V_CSD) {
            if (softCode == SOFT_NONE) {
                softCode = SOFT_CSD;
                softDetail = String.valueOf(after);
            }
        } else if (softCode == SOFT_CSD) {
            softCode = SOFT_NONE;
            softDetail = "";
        }
    }

    /**
     * 還原成出廠預設：三鍵全部刪除，交由系統用出廠值。
     *
     * v3.1：部分 ROM 對 ContentResolver.delete 直接拋 SecurityException 或靜默無效，
     * 所以 delete 之後再寫 null（SettingsProvider 視 null 為刪除），最後回讀驗證。
     *
     * v3.3 修正兩個假失敗：
     *  - `delete()` 回傳「刪了幾行」，key 本來唔存在時係 0，舊寫法當成失敗，
     *    再去 putString(null)，部分 ROM 對 null 拋 IllegalArgumentException，
     *    結果明明已還原都報「還原失敗」。現在一律以「回讀係 null」為成功標準。
     *  - 舊版只驗證 enabled 一鍵，state / csd 刪唔掉會靜靜留低（等於半還原）。
     *    現在三鍵逐一回讀。
     */
    public static boolean restore(Context c) {
        if (!hasPermission(c)) {
            errCode = ERR_NO_PERM;
            errDetail = "";
            return false;
        }
        ContentResolver r = c.getContentResolver();
        errCode = ERR_NONE;
        errDetail = "";
        softCode = SOFT_NONE;
        softDetail = "";

        String[] keys = new String[]{K_ENABLED, K_STATE, K_CSD};
        String left = "";
        for (String key : keys) {
            if (deleteKey(r, key) == null) {
                continue;
            }
            // 第一次刪唔走，再寫 null 試一次，仍然存在就記下
            putNull(r, key);
            if (deleteKey(r, key) != null && left.length() == 0) {
                left = key;
            }
        }

        // 回讀驗證：核心鍵絶對不能仍然是 0，否則等於「假裝還原」
        int after = getInt(r, K_ENABLED, 1);
        if (after == V_ENABLED) {
            errCode = ERR_MISMATCH;
            errDetail = K_ENABLED + "=" + after;
            return false;
        }
        if (left.length() > 0) {
            errCode = ERR_WRITE;
            errDetail = "left:" + left;
            return false;
        }
        return true;
    }

    /** @return null 表示該 key 已不存在（已還原到出廠值） */
    private static String deleteKey(ContentResolver r, String key) {
        try {
            r.delete(Settings.Global.getUriFor(key), null, null);
        } catch (Throwable ignored) {
        }
        try {
            return Settings.Global.getString(r, key);
        } catch (Throwable t) {
            return null;
        }
    }

    private static void putNull(ContentResolver r, String key) {
        try {
            Settings.Global.putString(r, key, null);
        } catch (Throwable ignored) {
        }
    }
}
