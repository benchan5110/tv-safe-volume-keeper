package com.chank.tvsafevolume;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 守護狀態持久化。
 *
 * v2.1：把「啟用 / 自動暫停 / 未初始化 / 上次成功時間」分開記錄。
 * v3.1：連「暫停原因」一齊記低。之前 UI 讀 Keeper 的當前錯誤碼，
 *       但該錯誤碼會被下一次調用重置成 ERR_NONE，於是自動暫停後重整畫面
 *       會顯示「系統限制」——明明是寫入被拒，卻報成未知原因。
 */
public final class Prefs {

    private static final String NAME = "guard";
    private static final String K_ON = "enabled";
    private static final String K_PAUSED = "paused";
    private static final String K_FAIL = "failCount";
    private static final String K_INIT = "inited";
    private static final String K_LAST_OK = "lastOk";
    private static final String K_LAST_CHECK = "lastCheck";
    private static final String K_PAUSE_CODE = "pauseErrCode";
    private static final String K_PAUSE_DETAIL = "pauseErrDetail";
    private static final String K_LAST_SCHEDULE = "lastSchedule";
    /** v3.5：本機冇實作安全音量（三鍵全無）。記住它，避免每次開 App 再探測再嘗試寫死 key */
    private static final String K_UNSUPPORTED = "unsupported";
    /** v3.5：用戶明知風險仍按「強制套用」，之後唔再由程式自動判定為不支援 */
    private static final String K_FORCED = "forced";

    private Prefs() {
    }

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    public static boolean isEnabled(Context c) {
        try {
            return sp(c).getBoolean(K_ON, false);
        } catch (Throwable t) {
            return false;
        }
    }

    public static void setEnabled(Context c, boolean v) {
        try {
            sp(c).edit().putBoolean(K_ON, v).apply();
        } catch (Throwable ignored) {
        }
    }

    /** 因連續失敗被自動暫停 */
    public static boolean isPaused(Context c) {
        try {
            return sp(c).getBoolean(K_PAUSED, false);
        } catch (Throwable t) {
            return false;
        }
    }

    public static void setPaused(Context c, boolean v) {
        try {
            sp(c).edit().putBoolean(K_PAUSED, v).apply();
        } catch (Throwable ignored) {
        }
    }

    public static int failCount(Context c) {
        try {
            return sp(c).getInt(K_FAIL, 0);
        } catch (Throwable t) {
            return 0;
        }
    }

    /**
     * v3.3：失敗計數與暫停標記寫在同一次 commit 內。
     * 舊版分兩次 apply（bumpFail 再 setPaused），程序在這兩次之間被 ROM 殺掉，
     * 就會留下「fail=3 但 paused=false」的中間態，之後每 6 小時再白白試三次。
     *
     * @return true 表示已達上限並已標記暫停
     */
    public static boolean recordFailure(Context c, int limit) {
        try {
            SharedPreferences p = sp(c);
            int n = p.getInt(K_FAIL, 0) + 1;
            SharedPreferences.Editor e = p.edit().putInt(K_FAIL, n);
            boolean pause = n >= limit;
            if (pause) {
                e.putBoolean(K_PAUSED, true).putBoolean(K_ON, false);
            }
            e.apply();
            return pause;
        } catch (Throwable t) {
            return false;
        }
    }

    public static void resetFail(Context c) {
        try {
            sp(c).edit().putInt(K_FAIL, 0).apply();
        } catch (Throwable ignored) {
        }
    }

    /** 是否已經做過第一次初始化（決定要不要自動接管已生效的設定） */
    public static boolean isInited(Context c) {
        try {
            return sp(c).getBoolean(K_INIT, false);
        } catch (Throwable t) {
            return false;
        }
    }

    public static void setInited(Context c) {
        try {
            sp(c).edit().putBoolean(K_INIT, true).apply();
        } catch (Throwable ignored) {
        }
    }

    public static long lastOk(Context c) {
        try {
            return sp(c).getLong(K_LAST_OK, 0L);
        } catch (Throwable t) {
            return 0L;
        }
    }

    public static void setLastOk(Context c, long v) {
        try {
            sp(c).edit().putLong(K_LAST_OK, v).apply();
        } catch (Throwable ignored) {
        }
    }

    /**
     * v3.4：上次「真正檢查過」的時間。
     * 與 lastOk 不同 —— 值本來就正確時唔會寫入，但一樣算檢查過。
     * 這個時間會動，代表排程仍然有在跑；用戶一眼就知守護有冇斷。
     */
    public static long lastCheck(Context c) {
        try {
            return sp(c).getLong(K_LAST_CHECK, 0L);
        } catch (Throwable t) {
            return 0L;
        }
    }

    public static void setLastCheck(Context c, long v) {
        try {
            sp(c).edit().putLong(K_LAST_CHECK, v).apply();
        } catch (Throwable ignored) {
        }
    }

    /** 暫停原因：錯誤碼（對應 Keeper.ERR_*） */
    public static void setPauseReason(Context c, int code, String detail) {
        try {
            sp(c).edit()
                    .putInt(K_PAUSE_CODE, code)
                    .putString(K_PAUSE_DETAIL, detail == null ? "" : detail)
                    .apply();
        } catch (Throwable ignored) {
        }
    }

    public static int pauseReasonCode(Context c) {
        try {
            return sp(c).getInt(K_PAUSE_CODE, Keeper.ERR_NONE);
        } catch (Throwable t) {
            return Keeper.ERR_NONE;
        }
    }

    public static String pauseReasonDetail(Context c) {
        try {
            String s = sp(c).getString(K_PAUSE_DETAIL, "");
            return s == null ? "" : s;
        } catch (Throwable t) {
            return "";
        }
    }

    /** 上次排程時間，用於 API 21–23 判斷「排程可能已被 ROM 清掉」 */
    public static long lastSchedule(Context c) {
        try {
            return sp(c).getLong(K_LAST_SCHEDULE, 0L);
        } catch (Throwable t) {
            return 0L;
        }
    }

    public static void setLastSchedule(Context c, long v) {
        try {
            sp(c).edit().putLong(K_LAST_SCHEDULE, v).apply();
        } catch (Throwable ignored) {
        }
    }

    /** v3.5：本機冇實作安全音量 */
    public static boolean isUnsupported(Context c) {
        try {
            return sp(c).getBoolean(K_UNSUPPORTED, false);
        } catch (Throwable t) {
            return false;
        }
    }

    public static void setUnsupported(Context c, boolean v) {
        try {
            sp(c).edit().putBoolean(K_UNSUPPORTED, v).apply();
        } catch (Throwable ignored) {
        }
    }

    /** v3.5：用戶要求強制套用（明知本機可能無此功能） */
    public static boolean isForced(Context c) {
        try {
            return sp(c).getBoolean(K_FORCED, false);
        } catch (Throwable t) {
            return false;
        }
    }

    public static void setForced(Context c, boolean v) {
        try {
            sp(c).edit().putBoolean(K_FORCED, v).apply();
        } catch (Throwable ignored) {
        }
    }
}
