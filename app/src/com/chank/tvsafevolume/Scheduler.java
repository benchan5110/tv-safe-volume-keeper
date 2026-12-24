package com.chank.tvsafevolume;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/**
 * 低頻檢查排程。
 *
 * 設計原則：正常情況只用 JobScheduler（由系統統一合併喚醒，最省電）；
 * 只有在 JobScheduler 不可用時才退回 AlarmManager 自我續期。
 *
 * v3.1：開機唔即刻寫設定，改排 45 秒後的一次性 job。
 * v3.2：開機補回後要續期；停用時要 cancel；排程時間戳要清。
 * v3.4（改善弱點）：新增「每日看門狗」。
 *
 *   原本最大的洞：國產 ROM 的清理／省電會把 periodic job 直接 cancel 掉，
 *   而 job 被 cancel 之後系統**唔會**再叫它，App 又唔在跑，於是守護靜靜死亡，
 *   只有用戶下次開 App 才會被 ensure() 發現。若用戶幾日唔開 App，就一直冇守護。
 *
 *   現在無論走 job 定 alarm，都額外掛一個 24 小時的看門狗鬧鐘（非精確、allow-while-idle）：
 *   醒來 → 檢查守護仍啟用 → 重排 job 並補一次。代價是一日一次喚醒，
 *   換來「最壞情況 24 小時內自癒」。
 */
public final class Scheduler {

    static final int JOB_ID = 1001;
    static final int BOOT_JOB_ID = 1003;

    static final String EXTRA_BOOT = "boot";
    static final String EXTRA_WD = "watchdog";

    private static final int REQ = 1002;      // 6 小時週期鬧鐘（JobScheduler 不可用時）
    private static final int REQ_BOOT = 1004; // 開機補回（JobScheduler 不可用時）
    private static final int REQ_WD = 1005;   // 每日看門狗

    private static final long PERIOD = 6L * 60L * 60L * 1000L;
    private static final long BOOT_DELAY = 45L * 1000L;
    private static final long WATCHDOG = 24L * 60L * 60L * 1000L;
    private static final long STALE = 12L * 60L * 60L * 1000L;

    private Scheduler() {
    }

    public static void schedule(Context c) {
        long now = System.currentTimeMillis();
        Prefs.setLastSchedule(c, now);
        if (scheduleJob(c)) {
            cancelAlarm(c, REQ);
            scheduleWatchdog(c, now);
            return;
        }
        // job 排唔到：改用 6 小時鬧鐘自我續期，看門狗就唔需要（鬧鐘本身已經會叫醒）
        cancelAlarm(c, REQ_WD);
        setAlarm(c, REQ, now + PERIOD, false);
    }

    public static void cancel(Context c) {
        cancelJob(c, JOB_ID);
        cancelJob(c, BOOT_JOB_ID);
        cancelAlarm(c, REQ);
        cancelAlarm(c, REQ_BOOT);
        cancelAlarm(c, REQ_WD);
        // v3.2：清掉時間戳，否則 API 21–23 的 ensure() 會以為「仍然有排程」而不再重排
        Prefs.setLastSchedule(c, 0L);
    }

    /**
     * 確認排程仍然存在；被 ROM 清掉就重排。呼叫前應已確認「守護是啟用中」。
     */
    public static void ensure(Context c) {
        if (c == null) {
            return;
        }
        try {
            if (jobPending(c)) {
                // job 仲在，但看門狗可能已被清（部分 ROM 會清鬧鐘），補掛返
                ensureWatchdog(c);
                return;
            }
            if (Build.VERSION.SDK_INT < 24) {
                long last = Prefs.lastSchedule(c);
                if (last > 0 && System.currentTimeMillis() - last < STALE) {
                    return;
                }
            }
            schedule(c);
        } catch (Throwable ignored) {
        }
    }

    /** 開機 / 更新後：延後 45 秒的一次性 job，唔會在開機最脆弱的時間點寫系統設定。 */
    public static void scheduleBootApply(Context c) {
        if (c == null) {
            return;
        }
        try {
            JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js != null) {
                JobInfo.Builder b = new JobInfo.Builder(BOOT_JOB_ID,
                        new ComponentName(c.getApplicationContext(), KeepJobService.class));
                b.setMinimumLatency(BOOT_DELAY);
                b.setOverrideDeadline(BOOT_DELAY + 30L * 1000L);
                // v3.2：改成持久 job —— 若電視在 45 秒窗口內被拔電／重啟，補回唔會漏掉
                b.setPersisted(true);
                if (js.schedule(b.build()) == JobScheduler.RESULT_SUCCESS) {
                    return;
                }
            }
        } catch (Throwable ignored) {
        }
        setAlarm(c, REQ_BOOT, System.currentTimeMillis() + BOOT_DELAY, true);
    }

    /** 診斷用：6 小時 job 是否仍在（API 24 以下無法查詢，一律回 false） */
    public static boolean jobPending(Context c) {
        if (c == null || Build.VERSION.SDK_INT < 24) {
            return false;
        }
        try {
            JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            return js != null && js.getPendingJob(JOB_ID) != null;
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean watchdogPending(Context c) {
        return alarmPending(c, REQ_WD);
    }

    public static boolean periodicAlarmPending(Context c) {
        return alarmPending(c, REQ);
    }

    private static boolean scheduleJob(Context c) {
        try {
            JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js == null) {
                return false;
            }
            JobInfo.Builder b = new JobInfo.Builder(JOB_ID,
                    new ComponentName(c.getApplicationContext(), KeepJobService.class));
            b.setPersisted(true);
            b.setPeriodic(PERIOD);
            b.setRequiresDeviceIdle(false);
            b.setRequiresCharging(false);
            return js.schedule(b.build()) == JobScheduler.RESULT_SUCCESS;
        } catch (Throwable t) {
            return false;
        }
    }

    private static void scheduleWatchdog(Context c, long now) {
        setAlarm(c, REQ_WD, now + WATCHDOG, false);
    }

    private static void ensureWatchdog(Context c) {
        if (!alarmPending(c, REQ_WD)) {
            scheduleWatchdog(c, System.currentTimeMillis());
        }
    }

    private static void cancelJob(Context c, int id) {
        try {
            JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js != null) {
                js.cancel(id);
            }
        } catch (Throwable ignored) {
        }
    }

    private static void setAlarm(Context c, int req, long at, boolean boot) {
        try {
            AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            if (am == null) {
                return;
            }
            PendingIntent pi = alarmIntent(c, req, boot, req == REQ_WD);
            if (pi == null) {
                return;
            }
            if (Build.VERSION.SDK_INT >= 23) {
                // 非精確 + allow-while-idle：唔需要 SCHEDULE_EXACT_ALARM 權限
                am.setAndAllowWhileIdle(AlarmManager.RTC, at, pi);
            } else {
                am.set(AlarmManager.RTC, at, pi);
            }
        } catch (Throwable ignored) {
        }
    }

    private static void cancelAlarm(Context c, int req) {
        try {
            AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            PendingIntent pi = alarmIntentExists(c, req);
            if (am != null && pi != null) {
                am.cancel(pi);
                pi.cancel();
            }
        } catch (Throwable ignored) {
        }
    }

    private static boolean alarmPending(Context c, int req) {
        try {
            return alarmIntentExists(c, req) != null;
        } catch (Throwable t) {
            return false;
        }
    }

    private static PendingIntent alarmIntent(Context c, int req, boolean boot, boolean wd) {
        try {
            Intent i = new Intent(c, KeepAlarmReceiver.class);
            i.putExtra(EXTRA_BOOT, boot);
            i.putExtra(EXTRA_WD, wd);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) {
                flags |= PendingIntent.FLAG_IMMUTABLE;
            }
            return PendingIntent.getBroadcast(c, req, i, flags);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 只查詢、不建立：FLAG_NO_CREATE 找唔到就返回 null。 */
    private static PendingIntent alarmIntentExists(Context c, int req) {
        try {
            Intent i = new Intent(c, KeepAlarmReceiver.class);
            int flags = PendingIntent.FLAG_NO_CREATE;
            if (Build.VERSION.SDK_INT >= 23) {
                flags |= PendingIntent.FLAG_IMMUTABLE;
            }
            return PendingIntent.getBroadcast(c, req, i, flags);
        } catch (Throwable t) {
            return null;
        }
    }
}
