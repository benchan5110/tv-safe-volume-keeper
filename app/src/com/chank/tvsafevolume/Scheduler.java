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
 * v2.1：部分國產 TV ROM 把 JobScheduler 精簡 / 停用，schedule() 會直接返回失敗，
 * 咁守護就只會在開機時跑一次。現在偵測到排程失敗就 fallback 去「單次鬧鐘自我續期」。
 *
 * v3.1 修正三個真實問題：
 *  1) 開機時唔再即刻寫系統設定。開機階段 SettingsProvider / AudioService 未就緒，
 *     寫入會阻塞；廣播的 goAsync 預算只有約 10 秒，等太久程序會被殺，
 *     寫入可能做到一半。改為排一個 45 秒後的一次性 job，等系統穩定再做。
 *  2) ROM 的「清理 / 省電」會 cancel 掉 job，而 periodic job 被 cancel 後永遠唔會自己回來。
 *     新增 ensure()：開 App、由背景返回、每次檢查後都確認排程仍然存在，缺就重排。
 *  3) API 21–23 冇 getPendingJob()，用「上次排程時間」做粗略判斷，避免每次開 App 都重置週期。
 */
public final class Scheduler {

    static final int JOB_ID = 1001;
    static final int BOOT_JOB_ID = 1003;
    static final String EXTRA_BOOT = "boot";
    private static final int REQ = 1002;
    private static final int REQ_BOOT = 1004;

    private static final long PERIOD = 6L * 60L * 60L * 1000L;
    private static final long BOOT_DELAY = 45L * 1000L;
    private static final long STALE = 12L * 60L * 60L * 1000L;

    private Scheduler() {
    }

    public static void schedule(Context c) {
        Prefs.setLastSchedule(c, System.currentTimeMillis());
        if (scheduleJob(c)) {
            cancelAlarm(c);
            return;
        }
        scheduleAlarm(c);
    }

    public static void cancel(Context c) {
        cancelJob(c);
        cancelAlarm(c);
        cancelJob(c, BOOT_JOB_ID);
        cancelAlarm(c, REQ_BOOT);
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
            if (Build.VERSION.SDK_INT >= 24) {
                JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
                if (js != null && js.getPendingJob(JOB_ID) != null) {
                    return;
                }
            } else {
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
        scheduleBootAlarm(c);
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

    private static void cancelJob(Context c) {
        cancelJob(c, JOB_ID);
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

    /** 單次、非精確鬧鐘；響完由 receiver 再排下一次。 */
    private static void scheduleAlarm(Context c) {
        setAlarm(c, REQ, System.currentTimeMillis() + PERIOD);
    }

    private static void scheduleBootAlarm(Context c) {
        setAlarm(c, REQ_BOOT, System.currentTimeMillis() + BOOT_DELAY);
    }

    private static void setAlarm(Context c, int req, long at) {
        try {
            AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            if (am == null) {
                return;
            }
            PendingIntent pi = alarmIntent(c, req);
            if (pi == null) {
                return;
            }
            if (Build.VERSION.SDK_INT >= 23) {
                // 用牆鐘時間 + allow-while-idle；非 setExact，唔需要 SCHEDULE_EXACT_ALARM 權限
                am.setAndAllowWhileIdle(AlarmManager.RTC, at, pi);
            } else {
                am.set(AlarmManager.RTC, at, pi);
            }
        } catch (Throwable ignored) {
        }
    }

    private static void cancelAlarm(Context c) {
        cancelAlarm(c, REQ);
    }

    private static void cancelAlarm(Context c, int req) {
        try {
            AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            PendingIntent pi = alarmIntent(c, req);
            if (am != null && pi != null) {
                am.cancel(pi);
            }
        } catch (Throwable ignored) {
        }
    }

    private static PendingIntent alarmIntent(Context c, int req) {
        try {
            Intent i = new Intent(c, KeepAlarmReceiver.class);
            i.putExtra(EXTRA_BOOT, req == REQ_BOOT);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) {
                flags |= PendingIntent.FLAG_IMMUTABLE;
            }
            return PendingIntent.getBroadcast(c, req, i, flags);
        } catch (Throwable t) {
            return null;
        }
    }
}
