package com.newv.miwalletauto;

import android.content.Context;
import android.content.Intent;

/** 模块侧（小米钱包进程内）向本模块 App 回报运行结果。 */
public class RunState {

    public static final String ACTION_DONE = "com.newv.miwalletauto.RUN_DONE";
    public static final String ACTION_PROGRESS = "com.newv.miwalletauto.RUN_PROGRESS";
    public static final String ACTION_BALANCE = "com.newv.miwalletauto.RUN_BALANCE";
    public static final String ACTION_CLAIM = "com.newv.miwalletauto.RUN_CLAIM";

    private static void send(String action, Intent i) {
        try {
            Context ctx = HookEntry.appContext();
            if (ctx == null) return;
            i.setAction(action);
            i.setPackage("com.newv.miwalletauto");
            ctx.sendBroadcast(i);
        } catch (Throwable ignored) {
        }
    }

    public static void reportBalance(double days) {
        Intent i = new Intent();
        i.putExtra("days", days);
        i.putExtra("time", System.currentTimeMillis());
        send(ACTION_BALANCE, i);
    }

    public static void reportClaim(double hours) {
        Intent i = new Intent();
        i.putExtra("hours", hours);
        i.putExtra("time", System.currentTimeMillis());
        send(ACTION_CLAIM, i);
    }

    public static void reportFromModule(int result, String detail) {
        try {
            Context ctx = HookEntry.appContext();
            if (ctx == null) return;
            Intent i = new Intent(ACTION_DONE);
            i.setPackage("com.newv.miwalletauto");
            i.putExtra("result", result);
            i.putExtra("detail", detail == null ? "" : detail);
            i.putExtra("time", System.currentTimeMillis());
            ctx.sendBroadcast(i);
        } catch (Throwable t) {
            HookEntry.log("report fail: " + t);
        }
    }

    public static void reportProgress(String msg) {
        try {
            Context ctx = HookEntry.appContext();
            if (ctx == null) return;
            Intent i = new Intent(ACTION_PROGRESS);
            i.setPackage("com.newv.miwalletauto");
            i.putExtra("msg", msg == null ? "" : msg);
            ctx.sendBroadcast(i);
        } catch (Throwable ignored) {
        }
    }
}
