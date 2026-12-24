package com.chank.tvsafevolume;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * 開機 / App 更新後補回。
 *
 * v3.1 重要改動：**唔再在廣播裡直接寫系統設定**。
 *
 * 原因：開機那一刻 SettingsProvider / AudioService 未就緒，寫入會阻塞；
 * BroadcastReceiver 的 goAsync 預算只有約 10 秒（背景廣播更短），
 * 等太久程序會被系統殺掉，寫入可能做到一半，反而製造「開機卡住 / 冇聲」。
 *
 * 現在只做一件很輕的事：排一個 45 秒後的一次性 job（或鬧鐘），
 * 由它等系統穩定後才 adopt + 補寫。整個 onReceive 幾乎即時返回。
 */
public class BootReceiver extends BroadcastReceiver {

    private static final long MIN_GAP = 60L * 1000L;

    /** 不同廣播分開去重：之前用同一個靜態變數，BOOT_COMPLETED 會把 APP 更新的那次吞掉。 */
    private static volatile long lastBoot = 0L;
    private static volatile long lastUpdate = 0L;

    @Override
    public void onReceive(Context context, Intent intent) {
        final Context app = context == null ? null : context.getApplicationContext();
        if (app == null) {
            return;
        }
        try {
            String action = intent == null ? null : intent.getAction();
            long now = System.currentTimeMillis();

            boolean isUpdate = Intent.ACTION_MY_PACKAGE_REPLACED.equals(action);
            synchronized (BootReceiver.class) {
                if (isUpdate) {
                    if (now - lastUpdate < MIN_GAP) {
                        return;
                    }
                    lastUpdate = now;
                } else {
                    if (now - lastBoot < MIN_GAP) {
                        return;
                    }
                    lastBoot = now;
                }
            }

            // 沒有任何設定時唔需要叫醒系統；已停用（或已自動暫停）亦唔需要
            boolean enabled = Prefs.isEnabled(app);
            if (!enabled && Prefs.isInited(app)) {
                return;
            }

            Scheduler.scheduleBootApply(app);
        } catch (Throwable ignored) {
            // 廣播裡任何異常都唔應該影響開機流程
        }
    }
}
