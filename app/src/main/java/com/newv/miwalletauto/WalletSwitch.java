package com.newv.miwalletauto;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

/**
 * 把「自动领会员」总开关写给钱包进程看。
 *
 * 为什么绕这么一圈：
 * 1) 钱包进程读不到本 App 的私有目录，只能把开关写进钱包自己的 files 目录；
 * 2) 本 App 处在 per-app mount namespace 里，直接 echo 会写进自己那份视图，必须 nsenter 到 init 的 namespace；
 * 3) 新建的文件是 root 的、SELinux 标签也不对，钱包进程读会报 EACCES，
 *    所以要 chown 成钱包的 uid、再 restorecon 一次。
 */
public class WalletSwitch {

    static final String DIR = "/data/data/com.mipay.wallet/files";
    static final String PATH = DIR + "/mwa_switch";

    public static void write(final Context c, final boolean on) {
        if (c == null) return;
        final Context app = c.getApplicationContext();
        final String time = String.format(java.util.Locale.CHINA, "%02d:%02d",
                Prefs.autoHour(app), Prefs.autoMinute(app));
        new Thread(() -> {
            File sh = null;
            try {
                String script = "P=" + PATH + "\n"
                        + "D=" + DIR + "\n"
                        + "mkdir -p $D\n"
                        + "echo " + (on ? "on" : "off") + " " + time + " > $P\n"
                        + "U=$(stat -c %u $D)\n"
                        + "G=$(stat -c %g $D)\n"
                        + "chown $U:$G $P\n"
                        + "restorecon $P\n"
                        + "chmod 660 $P\n"
                        + "cat $P\n";
                // 临时脚本名带时间戳：广播可能连着来两次，共用同一个文件名会互相把脚本删掉（code=127）
                sh = new File(app.getCacheDir(), "mwa_sw_" + System.nanoTime() + ".sh");
                try (FileOutputStream o = new FileOutputStream(sh)) {
                    o.write(script.getBytes(StandardCharsets.UTF_8));
                    o.getFD().sync();
                }
                String cmd = "nsenter -t 1 -m -- /system/bin/sh " + sh.getAbsolutePath();
                Process p = Runtime.getRuntime().exec(new String[]{"/system/bin/su", "-c", cmd});
                java.io.BufferedReader r = new java.io.BufferedReader(
                        new java.io.InputStreamReader(p.getInputStream()));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = r.readLine()) != null) sb.append(line.trim());
                r.close();
                int code = p.waitFor();
                HookLog.log(app, "switch write " + (on ? "on" : "off") + " code=" + code + " read=" + sb);
            } catch (Throwable t) {
                HookLog.log(app, "switch write fail: " + t);
            } finally {
                try {
                    if (sh != null) sh.delete();
                } catch (Throwable ignored) {
                }
            }
        }).start();
    }
}