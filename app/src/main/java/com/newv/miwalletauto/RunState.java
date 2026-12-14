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
            // 后台播放在 HyperOS 上经常只送到第一发或直接被丢弃，多补几发提高到达率
            for (int k = 0; k < 3; k++) {
                try {
                    ctx.sendBroadcast(i);
                } catch (Throwable ignoredM) {
                }
                if (k < 2) {
                    try {
                        Thread.sleep(400L);
                    } catch (Throwable ignoredM) {
                    }
                }
            }
        } catch (Throwable t) {
            HookEntry.log("report fail: " + t);
        }
    }

    /** 用 root 把结果写到 App 自己的 files 目录（跨进程不同 UID，普通写不了）。 */
    private static void writeFallback(int result, String detail) throws Exception {
        String b64 = android.util.Base64.encodeToString(
                (detail == null ? "" : detail).getBytes("UTF-8"), android.util.Base64.NO_WRAP);
        StringBuilder sb = new StringBuilder();
        sb.append("cat > /data/data/com.newv.miwalletauto/files/last_result.txt <<'MWAEOF'\n")
                .append(System.currentTimeMillis()).append('\n')
                .append(result).append('\n')
                .append(b64).append('\n')
                .append("MWAEOF\n")
                .append("chmod 660 /data/data/com.newv.miwalletauto/files/last_result.txt\n");
        java.io.File sh = new java.io.File(HookEntry.appContext().getCacheDir(), "mwa_res.sh");
        java.io.FileOutputStream fo = new java.io.FileOutputStream(sh);
        fo.write(sb.toString().getBytes("UTF-8"));
        fo.close();
        Process p = Runtime.getRuntime().exec(
                new String[]{"/system/bin/su", "-c", "sh " + sh.getAbsolutePath()});
        p.waitFor();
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
