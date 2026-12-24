package com.chank.tvsafevolume;

import android.content.Context;

/**
 * 唯一的「執行入口」，所有會寫系統設定嘅地方都經過呢度。
 *
 * 安全機制：
 *  - 守護未啟用 / 已暫停 → 完全唔動作；
 *  - 冇權限 → 直接返回，唔會無意義重試；
 *  - 核心二鍵已經正確 → 唔重寫，只補一次輔助 csd；
 *  - 連續失敗 3 次 → 自動暫停並記低原因（v3.1 寫入 Prefs，UI 讀得到）。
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
            Prefs.setLastCheck(c, System.currentTimeMillis());
            if (Keeper.isApplied(c)) {
                Prefs.resetFail(c);
                Prefs.setLastOk(c, System.currentTimeMillis());
                if (!Keeper.isFullyApplied(c)) {
                    Keeper.ensureCsd(c); // 輔助值，失敗唔算故障
                }
                return true;
            }

            if (!Keeper.isApplied(c)) {
                // v3.5：寫之前先確認本機真係有呢個功能。三鍵全無 = 系統冇載入，
                // 寫入只會建立死值，回讀成功但實際冇效果（假成功）。
                // 呢個情況直接標記並停排程，唔再叫醒電視。
                int cap = Keeper.probe(c);
                if (cap == Keeper.CAP_ABSENT && !Prefs.isForced(c)) {
                    markUnsupported(c);
                    return false;
                }
                if (cap != Keeper.CAP_ABSENT) {
                    Prefs.setUnsupported(c, false);
                }
            }

            boolean ok = Keeper.apply(c);
            if (ok) {
                Prefs.resetFail(c);
                Prefs.setPaused(c, false);
                Prefs.setLastOk(c, System.currentTimeMillis());
            } else {
                // v3.1：暫停前先把真實原因寫入 Prefs —— Keeper 的錯誤碼會被下一次
                // 調用重置成 ERR_NONE，UI 讀它就會誤報「系統限制」。
                Prefs.setPauseReason(c, Keeper.errCode(), Keeper.errDetail());
                if (Prefs.recordFailure(c, MAX_FAIL)) {
                    // v3.3：fail 計數與暫停狀態一次寫入，避免中間態
                    // 暫停後唔再需要叫醒系統，取消排程避免無意義的 6 小時 wakeup
                    Scheduler.cancel(c);
                }
            }
            return ok;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 用戶按「立即套用」 */
    public static boolean enable(Context c) {
        return enable(c, false);
    }

    /**
     * v3.5：加入 force。
     *
     * force=false：本機三鍵全無就拒絕套用並停排程（避免假成功 + 無意義喚醒）。
     * force=true ：用戶明知本機可能冇呢個功能，仍要寫入（少數 ROM 會延後建立 key）。
     */
    public static synchronized boolean enable(Context c, boolean force) {
        if (c == null || !Keeper.hasPermission(c)) {
            return false;
        }
        if (force) {
            Prefs.setForced(c, true);
        }
        int cap = Keeper.probe(c);
        if (cap == Keeper.CAP_ABSENT && !force) {
            Keeper.setError(Keeper.ERR_UNSUPPORTED, "");
            markUnsupported(c);
            return false;
        }
        boolean ok = Keeper.apply(c);
        if (ok) {
            Prefs.setUnsupported(c, false);
            Prefs.setEnabled(c, true);
            Prefs.setPaused(c, false);
            Prefs.resetFail(c);
            Prefs.setPauseReason(c, Keeper.ERR_NONE, "");
            Prefs.setLastOk(c, System.currentTimeMillis());
            Prefs.setInited(c);
            Scheduler.schedule(c);
        } else {
            Prefs.setPauseReason(c, Keeper.errCode(), Keeper.errDetail());
        }
        return ok;
    }

    /**
     * v3.5：本機冇實作安全音量 → 停止一切動作。
     *
     * 這樣做同時解決低階機（1 GB RAM 的 Google TV）兩個問題：
     *  1. 唔會再無意義地寫死 key（避免「假成功」誤導用戶）；
     *  2. 排程全部取消，唔會每 6 小時 + 每日叫醒電視。
     */
    private static void markUnsupported(Context c) {
        Prefs.setUnsupported(c, true);
        Prefs.setEnabled(c, false);
        Prefs.setPaused(c, false);
        Prefs.resetFail(c);
        Prefs.setPauseReason(c, Keeper.ERR_UNSUPPORTED, "");
        Scheduler.cancel(c);
    }

    /**
     * 用戶按「停用並還原」。
     *
     * v3.3：加上 synchronized —— 舊版只鎖 run()，若 6 小時 job 正在 run() 內寫入，
     * 用戶同時按「停用並還原」，兩邊的寫入會交錯，可能出現「已還原但 enabled 又被寫回 0」。
     */
    public static synchronized boolean disable(Context c) {
        if (c == null) {
            return false;
        }
        Prefs.setEnabled(c, false);
        Prefs.setPaused(c, false);
        Prefs.resetFail(c);
        Prefs.setPauseReason(c, Keeper.ERR_NONE, "");
        // v3.5：還原等於回到「未表態」，清掉強制標記，下次由探測結果重新決定
        Prefs.setForced(c, false);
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
     *
     * v3.1：唔再由主執行緒呼叫（Settings 讀取 + 排程都會阻塞 UI）。
     */
    public static synchronized boolean adoptIfAlreadyApplied(Context c) {
        if (c == null || Prefs.isInited(c)) {
            return false;
        }
        try {
            if (!Keeper.hasPermission(c)) {
                return false;
            }
            Prefs.setInited(c);
            if (!Keeper.isApplied(c)) {
                // v3.5：首次啟動就發現本機冇呢個功能 → 即刻標記，唔會排任何 job
                if (Keeper.probe(c) == Keeper.CAP_ABSENT) {
                    markUnsupported(c);
                }
                return false;
            }
            Prefs.setEnabled(c, true);
            Prefs.setPaused(c, false);
            Prefs.resetFail(c);
            Prefs.setPauseReason(c, Keeper.ERR_NONE, "");
            Prefs.setLastOk(c, System.currentTimeMillis());
            Scheduler.schedule(c);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }
}
