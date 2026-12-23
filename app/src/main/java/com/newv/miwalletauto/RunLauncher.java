package com.newv.miwalletauto;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

/**
 * 唤起小米钱包进程，并让它开始后台静默执行。
 *
 * 优先「静默唤醒」：访问钱包对外公开的资源入口（content://com.mipay.wallet.petres/），
 * 系统会把钱包进程拉起来，但不会显示任何界面，锁屏状态下同样有效（已实测：
 * force-stop 之后、锁屏状态下也能拉起）。
 * 只有彻底没反应时才退回到「打开钱包界面」这条老路。
 */
public class RunLauncher {

    public static final String WALLET_PKG = "com.mipay.wallet";
    /** 钱包公开的资源入口，访问一下即可拉起进程。 */
    private static final String WAKE_URI = "content://com.mipay.wallet.petres/";

    public static void launch(Context c, boolean force) {
        final Context app = c.getApplicationContext() == null ? c : c.getApplicationContext();
        final String tag = force ? "手动运行：" : "定时运行：";

        // 全程后台：先让 root 把钱包进程悄悄叫起来（不显示任何界面），
        // 进程就绪后连发几轮执行指令。这里不依赖任何延时存活，线程一开就跑。
        new Thread(() -> {
            String pid = rootWake(app, tag);
            if (pid == null || pid.isEmpty()) {
                HookLog.log(app, tag + "root 没能叫起钱包，本轮结束（不打开界面）");
                return;
            }
            HookLog.log(app, tag + "钱包进程已就绪 pid=" + pid);
            for (int k = 0; k < 4; k++) {
                try {
                    Thread.sleep(k == 0 ? 800L : 3000L);
                } catch (InterruptedException ignored) {
                }
                sendStart(app, force);
                HookLog.log(app, tag + "已发执行指令 #" + (k + 1));
            }
        }, "mwa-launch").start();
    }

    /** 用 root 拉起钱包进程（不显示界面），并顺手把这个进程设成不易被回收。返回 pid，失败返回空串。 */
    private static String rootWake(Context c, String tag) {
        try {
            // 文件名带时间戳：两次拉起撞在一起时，共用一个文件名会互相踩掉
            java.io.File sh = new java.io.File(c.getCacheDir(), "mwa_wake_" + System.nanoTime() + ".sh");
            String script =
                    // 半夜手机在深度休眠：先把自己和钱包临时拉出休眠名单，否则 CPU 被冻、网络被断
                    "cmd deviceidle tempwhitelist -d 600000 com.newv.miwalletauto >/dev/null 2>&1\n"
                            + "cmd deviceidle tempwhitelist -d 600000 com.mipay.wallet >/dev/null 2>&1\n"
                            + "am set-standby-bucket com.newv.miwalletauto active >/dev/null 2>&1\n"
                            + "am set-standby-bucket com.mipay.wallet active >/dev/null 2>&1\n"
                            + "content query --uri content://com.mipay.wallet.petres/ >/dev/null 2>&1\n"
                            + "sleep 1\n"
                            + "P=$(pidof com.mipay.wallet)\n"
                            + "if [ -z \"$P\" ]; then\n"
                            + "  content query --uri content://com.mipay.wallet.sls_provider/ >/dev/null 2>&1\n"
                            + "  sleep 1\n"
                            + "  P=$(pidof com.mipay.wallet)\n"
                            + "fi\n"
                            + "if [ -n \"$P\" ]; then\n"
                            + "  echo -1000 > /proc/$P/oom_score_adj 2>/dev/null\n"
                            + "fi\n"
                            // 熄屏时锁屏会把活动页挡在后台，页面根本跑不起来：
                            // 先记下原来是不是熄屏，是就点亮+上滑解锁（没有密码时直接进桌面），跑完再熄回去
                            + "DARK=$(dumpsys power | grep -m1 mWakefulness)\n"
                            + "case \"$DARK\" in *Awake*) echo awake > /data/data/com.newv.miwalletauto/files/was_dark 2>/dev/null;; *) echo dark > /data/data/com.newv.miwalletauto/files/was_dark 2>/dev/null;; esac\n"
                            + "chmod 644 /data/data/com.newv.miwalletauto/files/was_dark 2>/dev/null\n"
                            + "if dumpsys window | grep -m1 isKeyguardShowing | grep -q true; then\n"
                            + "  input keyevent 224 2>/dev/null\n"
                            + "  sleep 1\n"
                            + "  input swipe 540 2200 540 700 300 2>/dev/null\n"
                            + "  sleep 1\n"
                            + "  input keyevent 82 2>/dev/null\n"
                            + "  sleep 1\n"
                            + "fi\n"
                            // 关键：把活动页用 root 直接打开，并带 mwa_warm 让它挂到锁屏之上
                            // （--ez 才是布尔 extra；用 -e 传的是字符串，读出来是 false，就白搭）
                            // 屏幕已解锁的时刻先走上面的上滑；没解开也靠 mwa_warm 显示在锁屏之上
                            + "am start -n com.mipay.wallet/com.xiaomi.jr.scaffold.LinkableActivity"
                            + " -e url 'https://m.jr.airstarfinance.net/mp/activity/videoActivity"
                            + "?from=mipay_indexcard_TVcard&_noDarkMode=true&_transparentNaviBar=true&mwaSilent=1'"
                            + " -e page_type 1 -e __mifi_deeplink_target_type ACTIVITY"
                            + " --ez mwa_warm true --activity-no-animation >/dev/null 2>&1\n"
                            + "echo \"pid=$P\"\n";
            java.io.FileOutputStream fo = new java.io.FileOutputStream(sh);
            fo.write(script.getBytes("UTF-8"));
            fo.close();
            try {
                sh.setReadable(true, false);
            } catch (Throwable ignored) {
            }
            Process p = Runtime.getRuntime().exec(
                    new String[]{"/system/bin/su", "-c", "sh " + sh.getAbsolutePath()});
            java.io.BufferedReader br = new java.io.BufferedReader(
                    new java.io.InputStreamReader(p.getInputStream()));
            String line;
            String pid = "";
            while ((line = br.readLine()) != null) {
                if (line.startsWith("pid=")) pid = line.substring(4).trim();
            }
            br.close();
            p.waitFor();
            return pid;
        } catch (Throwable t) {
            HookLog.log(c, tag + "root 拉起异常：" + t.getClass().getSimpleName());
            return "";
        }
    }

    /** 兜底：先用 root 拉起隐藏的活动页（放子线程，不卡界面）；没有 root 才打开首页。 */
    public static void openWalletUi(Context c) {
        final Context app = c.getApplicationContext() == null ? c : c.getApplicationContext();
        new Thread(() -> {
            if (launchViaRoot(app)) return;
            new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> openHomeUi(app));
        }).start();
    }

    /** 打开钱包首页（会亮屏、会被看到）。 */
    private static void openHomeUi(Context c) {
        Intent i = c.getPackageManager().getLaunchIntentForPackage(WALLET_PKG);
        if (i == null) {
            HookLog.log(c, "启动失败：没有找到小米钱包");
            return;
        }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try {
            c.startActivity(i);
            HookLog.log(c, "已打开小米钱包界面");
        } catch (Throwable t) {
            HookLog.log(c, "打开界面失败：" + t + "（请检查是否允许「后台弹出界面」）");
        }
    }

    /** 用 root 起活动页。本方法会阻塞，必须放子线程调用。 */
    private static boolean launchViaRoot(Context c) {
        try {
            final String cmd = "am start -n com.mipay.wallet/com.xiaomi.jr.scaffold.LinkableActivity"
                    + " -e url 'https://m.jr.airstarfinance.net/mp/activity/videoActivity"
                    + "?from=mipay_indexcard_TVcard&_noDarkMode=true&_transparentNaviBar=true'"
                    + " -e page_type 1 -e __mifi_deeplink_target_type ACTIVITY"
                    + " --ez mwa_warm true --activity-no-animation";
            Process p = Runtime.getRuntime().exec(new String[]{"/system/bin/su", "-c", cmd});
            int code = p.waitFor();
            if (code == 0) {
                HookLog.log(c, "已用 root 拉起活动页容器（隐藏模式，不亮屏）");
                return true;
            }
            HookLog.log(c, "root 拉起返回 " + code + "，改用打开首页");
        } catch (Throwable t) {
            HookLog.log(c, "root 不可用（" + t.getClass().getSimpleName() + "），改用打开首页");
        }
        return false;
    }

    /** 通知点进来：可见地打开活动页，并落到「兑换会员」区。 */
    public static void openExchangeVisible(Context c) {
        final Context app = c.getApplicationContext() == null ? c : c.getApplicationContext();
        new Thread(() -> {
            try {
                String cmd = "am start -n com.mipay.wallet/com.xiaomi.jr.scaffold.LinkableActivity"
                        + " -e url 'https://m.jr.airstarfinance.net/mp/activity/videoActivity"
                        + "?from=mipay_indexcard_TVcard&_noDarkMode=true&_transparentNaviBar=true&mwaExchange=1'"
                        + " -e page_type 1 -e __mifi_deeplink_target_type ACTIVITY --activity-no-animation";
                Process p = Runtime.getRuntime().exec(new String[]{"/system/bin/su", "-c", cmd});
                int code = p.waitFor();
                if (code == 0) {
                    HookLog.log(app, "已打开活动页（兑换会员）");
                    return;
                }
                HookLog.log(app, "打开兑换页返回 " + code);
            } catch (Throwable t) {
                HookLog.log(app, "打开兑换页失败：" + t.getClass().getSimpleName());
            }
            new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> openHomeUi(app));
        }).start();
    }

    /** 有 root 的时候，顺手把「不被系统掐掉」的几项设置好，等同于手动去权限管理里开。 */
    public static void hardenWithRoot(Context c) {
        final Context app = c.getApplicationContext() == null ? c : c.getApplicationContext();
        new Thread(() -> {
            try {
                String cmd = "dumpsys deviceidle whitelist +com.newv.miwalletauto;"
                        + "dumpsys deviceidle whitelist +com.mipay.wallet;"
                        + "am set-standby-bucket com.newv.miwalletauto active;"
                        + "appops set com.newv.miwalletauto 10008 allow;"
                        + "appops set com.newv.miwalletauto 10021 allow;"
                        + "appops set com.newv.miwalletauto SYSTEM_ALERT_WINDOW allow;"
                        + "appops set com.newv.miwalletauto RUN_ANY_IN_BACKGROUND allow";
                Process p = Runtime.getRuntime().exec(new String[]{"/system/bin/su", "-c", cmd});
                int code = p.waitFor();
                HookLog.log(app, "root 强化设置完成 code=" + code);
            } catch (Throwable t) {
                HookLog.log(app, "root 强化没成功：" + t.getClass().getSimpleName());
            }
        }).start();
    }

    private static void sendStart(Context c, boolean force) {
        try {
            Intent i = new Intent(SilentRunner.ACTION_START_RUN);
            i.setPackage(WALLET_PKG);
            i.putExtra("force", force);
            c.sendBroadcast(i);
        } catch (Throwable t) {
            HookLog.log(c, "发送触发广播失败：" + t);
        }
    }
}