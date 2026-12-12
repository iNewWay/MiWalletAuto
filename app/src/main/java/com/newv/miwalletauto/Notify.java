package com.newv.miwalletauto;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/** 时长攒够目标时的本地提醒；点通知直接进活动页的兑换会员区。 */
public class Notify {

    private static final String CH = "mwa_target";

    public static void ensureChannel(Context c) {
        if (Build.VERSION.SDK_INT < 26) return;
        try {
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            NotificationChannel ch = new NotificationChannel(CH, "时长攒够提醒", NotificationManager.IMPORTANCE_HIGH);
            ch.setDescription("账户会员时长达到你设定的目标时提醒");
            nm.createNotificationChannel(ch);
        } catch (Throwable ignored) {
        }
    }

    public static void targetReached(Context c, double now, double target) {
        try {
            ensureChannel(c);
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;

            Intent i = new Intent(c, MainActivity.class);
            i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            i.putExtra("openExchange", true);
            PendingIntent pi = PendingIntent.getActivity(c, 2001, i,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

            Notification.Builder b = (Build.VERSION.SDK_INT >= 26)
                    ? new Notification.Builder(c, CH) : new Notification.Builder(c);
            b.setSmallIcon(android.R.drawable.stat_notify_more)
                    .setContentTitle("会员时长攒够了，可以去兑换")
                    .setContentText("现在有 " + History.fmtDays(now) + "，已经超过你设的 "
                            + History.fmtDays(target) + "，点我直接打开兑换")
                    .setStyle(new Notification.BigTextStyle().bigText(
                            "现在有 " + History.fmtDays(now) + "，已经超过你设的 "
                                    + History.fmtDays(target) + "，点我直接打开玩家视界的兑换会员。"))
                    .setAutoCancel(true)
                    .setContentIntent(pi);
            nm.notify(9001, b.build());
            HookLog.log(c, "target notify sent now=" + now + " target=" + target);
        } catch (Throwable t) {
            HookLog.log(c, "notify fail: " + t);
        }
    }
}