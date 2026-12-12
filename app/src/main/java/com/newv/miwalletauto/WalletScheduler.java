package com.newv.miwalletauto;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;

import java.util.Calendar;

/**
 * 由「小米钱包」这个进程来挂每天的闹钟，指向本模块 App 的 AlarmReceiver。
 * 原因：HyperOS 会延后普通 App 的精确闹钟，而钱包属于系统白名单应用，
 * 它挂的闹钟能准时送达；送达后再由 App 去唤起钱包执行任务。
 */
public class WalletScheduler {

    private static final int REQ = 2001;

    public static void scheduleNext(Context walletCtx) {
        try {
            if (walletCtx == null) return;
            String pkg = HookEntry.MODULE_PKG;

            Intent i = new Intent();
            i.setComponent(new ComponentName(pkg, pkg + ".AlarmReceiver"));
            PendingIntent pi = PendingIntent.getBroadcast(walletCtx, REQ, i,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

            AlarmManager am = (AlarmManager) walletCtx.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;

            // 总开关关掉时，连闹钟都不该留着
            if (!HookEntry.autoRunOn()) {
                am.cancel(pi);
                HookEntry.log("wallet alarm cancelled (switch off)");
                return;
            }

            Calendar cal = Calendar.getInstance();
            cal.set(Calendar.HOUR_OF_DAY, HookEntry.autoHour());
            cal.set(Calendar.MINUTE, HookEntry.autoMinute());
            cal.set(Calendar.SECOND, 0);
            cal.set(Calendar.MILLISECOND, 0);
            if (cal.getTimeInMillis() <= System.currentTimeMillis() + 60_000L) {
                cal.add(Calendar.DAY_OF_YEAR, 1);
            }

            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cal.getTimeInMillis(), pi);
            HookEntry.log("wallet alarm set for " + cal.getTime());
        } catch (Throwable t) {
            HookEntry.log("wallet alarm fail: " + t);
        }
    }
}