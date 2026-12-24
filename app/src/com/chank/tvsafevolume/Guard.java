package com.chank.tvsafevolume;

import android.content.Context;

/**
 * 唯一的「執行入口」，所有會寫系統設定嘅地方都經過呢度。
 *
 * 安全機制：
 *  - 守護未啟用 / 已暫停 → 完全唔動作；
 *  - 冇權限 → 直接返回，唔會無意義重試；
 *  - 核心二鍵已經正確 → 唔重寫，只補一次輔助 csd；
 *  - 連續失敗 3 次 → 自動暫停並記低原因。
 */
public final class Guard {

    public static final int MAX_FAIL = 3;

    private Guard() {
    }

    /** @return true 表示核心設定現在是生效的 */
    public static synchronized boolean run(Context c) {
        if (c == null) {
            return false;
        }
        try {
            if (!Prefs.isEnabled(c) || Prefs.isPaused(c)) {
                return false;
            }
            if (!Keeper.hasPermission(c)) {
                return false;
            }
            if (Keeper.isApplied(c)) {
                Prefs.resetFail(c);
                Prefs.setLastOk(c, System.currentTimeMillis());
                if (!Keeper.isFullyApplied(c)) {
                    Keeper.ensureCsd(c); // 輔助值，失敗唔算故障
                }
                return true;
            }            boolean ok = Keeper.apply(c);
            if (ok) {
                Prefs.resetFail(c);
                Prefs.setPaused(c, false);
                Prefs.setLastOk(c, System.currentTimeMillis());
            } else if (Prefs.bumpFail(c) >= MAX_FAIL) {
                Prefs.setPaused(c, true);
                Prefs.setEnabled(c, false);
            }
            return ok;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 用戶按「立即套用」 */
    public static boolean enable(Context c) {
        if (c == null || !Keeper.hasPermission(c)) {
            return false;
        }
        boolean ok = Keeper.apply(c);
        if (ok) {
            Prefs.setEnabled(c, true);
            Prefs.setPaused(c, false);
            Prefs.resetFail(c);
            Prefs.setLastOk(c, System.currentTimeMillis());
            Prefs.setInited(c);
            Scheduler.schedule(c);
        }
        return ok;
    }

    /** 用戶按「停用並還原」 */
    public static boolean disable(Context c) {
        if (c == null) {
            return false;
        }
        Prefs.setEnabled(c, false);
        Prefs.setPaused(c, false);
        Prefs.resetFail(c);
        Scheduler.cancel(c);
        return Keeper.restore(c);
    }

    /**
     * 首次啟動初始化：重裝或由舊版升級後，SharedPreferences 係空，
     * 即使系統設定仍生效，守護都會靜靜地唔啟動。
     * 偵測到「有權限 + 設定已生效」就直接接管並排程。
     *
     * 注意：冇權限時唔會標記 inited，否則之後用戶用 adb 授權完再開機，
     * 會因為 inited 已 true 而永遠唔會自動接管。
     */
    public static boolean adoptIfAlreadyApplied(Context c) {
        if (c == null || Prefs.isInited(c)) {
            return false;
        }
        if (!Keeper.hasPermission(c)) {
            return false;
        }
        Prefs.setInited(c);
        if (!Keeper.isApplied(c)) {
            return false;
        }
        Prefs.setEnabled(c, true);
        Prefs.setPaused(c, false);
        Prefs.setLastOk(c, System.currentTimeMillis());
        Scheduler.schedule(c);
        return true;
    }
}
