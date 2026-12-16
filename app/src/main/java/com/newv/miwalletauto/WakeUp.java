package com.newv.miwalletauto;

import android.content.Context;

/**
 * 页面被别的东西挡住时的自救。
 *
 * 半夜定时跑最常见的情况是：闹钟到点了，但手机还停在锁屏上，活动页虽然被拉起来了，
 * 却被锁屏压在后台，WebView 一直认为自己不可见，整套流程就干等着。
 * 这里用 root 把屏幕点亮、上滑一下、按一下菜单键，再把活动页重新放回前台。
 *
 * 注意：不要写成 sh 脚本文件再执行。脚本放在 App 私有目录里时，
 * root 子进程读得到文件、读得到 dumpsys，但 input 注入会被 SELinux 拦下来，
 * 而且错误被吞掉，表现就是「日志一切正常，屏幕就是不亮」。
 * 改成把命令串直接交给 su 执行，并把每一步的返回码都打进日志。
 */
public class WakeUp {

    private static final String URL = "https://m.jr.airstarfinance.net/mp/activity/videoActivity"
            + "?from=mipay_indexcard_TVcard&_noDarkMode=true&_transparentNaviBar=true"
            + "&_statusBarHeight=127&mwaSilent=1";

    /** 亮屏 + 尝试解除锁屏 + 把活动页拉回前台。hard=true 时无论如何都重新打开活动页。 */
    public static void regrab(Context c, final boolean hard) {
        final Context app = c.getApplicationContext() == null ? c : c.getApplicationContext();
        new Thread(() -> {
            try {
                StringBuilder cmd = new StringBuilder();
                cmd.append("dumpsys window | grep -m1 isKeyguardShowing")
                   .append(" && { ")
                   .append("input keyevent 224; echo k1=$?; sleep 1; ")
                   .append("input swipe 540 2200 540 700 300; echo s1=$?; sleep 1; ")
                   .append("input keyevent 82; echo k2=$?; sleep 1; ")
                   .append("}; ")
                   .append("dumpsys power | grep -m1 mWakefulness; ")
                   .append("dumpsys window | grep -m1 isKeyguardShowing; ");
                if (hard) {
                    // 复用已有页面实例，别新建一个把状态全丢掉
                    cmd.append("am start -n com.mipay.wallet/com.xiaomi.jr.scaffold.LinkableActivity")
                       .append(" -d '").append(URL).append("'")
                       .append(" -f 0x20200000 >/dev/null 2>&1; ");
                }
                cmd.append("dumpsys activity activities | grep -m1 ResumedActivity");

                Process p = Runtime.getRuntime().exec(
                        new String[]{"/system/bin/su", "-c", cmd.toString()});
                java.io.BufferedReader br = new java.io.BufferedReader(
                        new java.io.InputStreamReader(p.getInputStream()));
                StringBuilder out = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) {
                    String t = line.trim();
                    if (t.isEmpty() || t.contains("Broken pipe")) continue;
                    if (out.length() > 0) out.append(" | ");
                    out.append(t);
                }
                br.close();
                p.waitFor();
                HookLog.log(app, "抢回前台 hard=" + hard + " 结果：" + out);
            } catch (Throwable t) {
                HookLog.log(app, "抢回前台失败：" + t.getClass().getSimpleName() + " " + t.getMessage());
            }
        }, "mwa-regrab").start();
    }
}