package com.chank.tvsafevolume;

import android.app.AppOpsManager;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.os.Build;
import android.os.PowerManager;
import android.os.Process;

/**
 * v3.6：Google TV / Android TV 專項「守護會唔會靜靜死亡」檢查。
 *
 * 呢三個問題喺手機上唔明顯，但喺電視上係致命的：
 *
 *  1) 電池優化 / Doze：電視長期待機，job 被丟進 maintenance window 才跑。
 *     已豁免的 App 唔會被 App Standby 降級，6 小時 job 才有機會準時。
 *  2) App Standby bucket：被降到 RESTRICTED 之後，job 一日可能只跑一次，
 *     甚至完全唔跑 —— 排程存在但等於冇。
 *  3) 「如果未使用則暫停應用程式活動」／自動移除權限：Google TV 預設開，
 *     閒置幾個月後會連 pm grant 的 WRITE_SECURE_SETTINGS 一齊撤銷，
 *     排程與開機廣播全部收唔到，watchdog 都救唔返（因為 App 唔再被允許運行）。
 *
 * 這裡只做「量度 + 顯示 + 帶用戶去開關」，唔會偷偷改任何系統設定。
 */
public final class Health {

    public static final int BUCKET_UNKNOWN = -1;

    /** 自動移除權限的 AppOps 名稱（API 30+） */
    private static final String OP_AUTO_REVOKE = "android:auto_revoke_permissions_if_unused";

    /**
     * App Standby bucket 的數值。
     *
     * 不用 UsageStatsManager.STANDBY_BUCKET_* 常數，因為 EXEMPTED / NEVER 在公開 SDK
     * 是 @SystemApi（android.jar 內不存在），照抄會編譯失敗。數值本身在 AOSP 穩定。
     */
    private static final int B_EXEMPTED = 5;
    private static final int B_ACTIVE = 10;
    private static final int B_WORKING_SET = 20;
    private static final int B_FREQUENT = 30;
    private static final int B_RARE = 40;
    private static final int B_RESTRICTED = 45;
    private static final int B_NEVER = 50;

    private Health() {
    }

    /** 係唔係已豁免電池優化（等於 App Standby 白名單） */
    public static boolean batteryExempt(Context c) {
        if (c == null) {
            return false;
        }
        try {
            PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
            return pm != null && pm.isIgnoringBatteryOptimizations(c.getPackageName());
        } catch (Throwable t) {
            return false;
        }
    }

    /** App Standby bucket；API 28 以下或查唔到時回 BUCKET_UNKNOWN */
    public static int standbyBucket(Context c) {
        if (c == null || Build.VERSION.SDK_INT < 28) {
            return BUCKET_UNKNOWN;
        }
        try {
            UsageStatsManager us =
                    (UsageStatsManager) c.getSystemService(Context.USAGE_STATS_SERVICE);
            return us == null ? BUCKET_UNKNOWN : us.getAppStandbyBucket();
        } catch (Throwable t) {
            return BUCKET_UNKNOWN;
        }
    }

    /**
     * 「自動移除未使用應用程式的權限」有冇豁免本 App。
     *
     * @return 1 = 已豁免；0 = 未豁免（閒置數月後權限會被撤銷）；-2 = 查唔到（API &lt; 30）
     */
    public static int autoRevokeExempt(Context c) {
        if (c == null || Build.VERSION.SDK_INT < 30) {
            return -2;
        }
        try {
            AppOpsManager ao = (AppOpsManager) c.getSystemService(Context.APP_OPS_SERVICE);
            if (ao == null) {
                return -2;
            }
            int mode = ao.checkOpNoThrow(OP_AUTO_REVOKE, Process.myUid(), c.getPackageName());
            // AOSP：白名單 = setMode(..., MODE_IGNORED)；受自動撤銷管轄 = MODE_ALLOWED / DEFAULT
            return mode == AppOpsManager.MODE_IGNORED ? 1 : 0;
        } catch (Throwable t) {
            return -2;
        }
    }

    /** bucket → 短名（給 UI 用，唔做本地化以外的判斷） */
    public static int bucketNameRes(int bucket) {
        switch (bucket) {
            case B_EXEMPTED:
                return R.string.bucket_exempt;
            case B_ACTIVE:
                return R.string.bucket_active;
            case B_WORKING_SET:
                return R.string.bucket_working;
            case B_FREQUENT:
                return R.string.bucket_frequent;
            case B_RARE:
                return R.string.bucket_rare;
            case B_RESTRICTED:
                return R.string.bucket_restricted;
            case B_NEVER:
                return R.string.bucket_never;
            default:
                return R.string.bucket_unknown;
        }
    }

    /** 受限 = 守護基本上跑唔動，要警告 */
    public static boolean isRestricted(int bucket) {
        return Build.VERSION.SDK_INT >= 30 && bucket == B_RESTRICTED;
    }
}
