package com.chank.tvsafevolume;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 守護狀態持久化。
 *
 * v2.1 改動：把「啟用 / 自動暫停 / 未初始化 / 上次成功時間」分開記錄，
 * 因為 v2.0 用 enabled=false 表示「自動暫停」時，UI 分唔清「用戶自己停用」同「失敗自動停用」。
 */
public final class Prefs {

    private static final String NAME = "guard";
    private static final String K_ON = "enabled";
    private static final String K_PAUSED = "paused";
    private static final String K_FAIL = "failCount";
    private static final String K_INIT = "inited";
    private static final String K_LAST_OK = "lastOk";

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

    public static int bumpFail(Context c) {
        try {
            int n = failCount(c) + 1;
            sp(c).edit().putInt(K_FAIL, n).apply();
            return n;
        } catch (Throwable t) {
            return 0;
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
}
