package com.chank.tvsafevolume;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * 開機 / 更新後補回。
 *
 * v2.1：多一個開機 check —— 如果用戶已經授權、設定亦已生效，但 prefs 因為重裝而清空，
 * 這裡會自動接管（adoptIfAlreadyApplied），避免「守護靜靜地消失」。
 * 仍然全部在背景執行緒做，主執行緒即時返回，唔會 ANR。
 */
public class BootReceiver extends BroadcastReceiver {

    private static final long MIN_GAP = 60L * 1000L;
    private static long lastRun = 0L;

    @Override
    public void onReceive(Context context, Intent intent) {
        final PendingResult pr = goAsync();
        final Context app = context.getApplicationContext();

        synchronized (BootReceiver.class) {
            long now = System.currentTimeMillis();
            if (now - lastRun < MIN_GAP) {
                if (pr != null) {
                    pr.finish();
                }
                return;
            }
            lastRun = now;
        }

        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    if (!Prefs.isInited(app)) {
                        Guard.adoptIfAlreadyApplied(app);
                    }
                    if (Prefs.isEnabled(app) && !Prefs.isPaused(app)) {
                        Guard.run(app);
                        Scheduler.schedule(app);
                    }
                } catch (Throwable ignored) {
                } finally {
                    if (pr != null) {
                        try {
                            pr.finish();
                        } catch (Throwable ignored) {
                        }
                    }
                }
            }
        }, "guard-boot");
        t.setDaemon(true);
        t.start();
    }
}
