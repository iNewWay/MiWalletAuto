package com.newv.miwalletauto;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** 接收模块（小米钱包进程内）回报的运行结果、账户余额和本次领取量。 */
public class DoneReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        String act = intent == null ? "" : String.valueOf(intent.getAction());
        try {
            if (RunState.ACTION_BALANCE.equals(act)) {
                double d = intent.getDoubleExtra("days", 0);
                if (d > 0) {
                    Prefs.setBalance(context, d);
                    HookLog.log(context, "余额同步 " + d + " 天");
                }
                return;
            }
            if (RunState.ACTION_CLAIM.equals(act)) {
                double h = intent.getDoubleExtra("hours", 0);
                if (h > 0) Prefs.setRunClaimHours(context, h);
                return;
            }
        } catch (Throwable ignored) {
        }

        int r = intent.getIntExtra("result", 0);
        String d = intent.getStringExtra("detail");
        boolean wasDone = Prefs.doneToday(context);
        Prefs.markRun(context, r, d);
        HookLog.log(context, "模块回报 result=" + r + " detail=" + d);

        try {
            double bal = Prefs.balance(context);
            double claim = Prefs.runClaimHours(context);
            if (r == 1 && bal > 0) {
                History.record(context, bal, claim);
                Prefs.setRunClaimHours(context, 0);
            }
            double target = Prefs.targetDays(context);
            if (target > 0 && bal >= target && !Prefs.today().equals(Prefs.targetNotifiedDay(context))) {
                Notify.targetReached(context, bal, target);
                Prefs.setTargetNotifiedDay(context, Prefs.today());
            }
        } catch (Throwable t) {
            HookLog.log(context, "history/notify fail: " + t);
        }
        if (!wasDone && r == 1) {
            try {
                Intent i = new Intent("com.newv.miwalletauto.RUN_DONE_UI");
                context.sendBroadcast(i);
            } catch (Throwable ignored) {
            }
        }
    }
}