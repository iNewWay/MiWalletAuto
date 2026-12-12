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

        // 1. 静默唤醒（放子线程，避免 query 阻塞界面）
        new Thread(() -> wakeQuietly(app, tag)).start();

        final Handler h = new Handler(Looper.getMainLooper());

        // 2. 钱包进程如果还活着（刚用过钱包），这样就能纯后台跑完，完全不弹界面
        for (int k = 0; k < 3; k++) {
            final int idx = k;
            h.postDelayed(() -> sendStart(app, force), 1500L + idx * 3000L);
        }

        // 3. 8 秒内连一句回音都没有，说明进程不在，只能打开界面（会亮屏）
        final boolean[] ack = {false};
        final BroadcastReceiver r = new BroadcastReceiver() {
            @Override
            public void onReceive(Context ctx, Intent it) {
                ack[0] = true;
                try {
                    new java.io.File(app.getFilesDir(), "trigger").delete();
                } catch (Throwable ignored) {
                }
            }
        };
        try {
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                app.registerReceiver(r, new IntentFilter(RunState.ACTION_PROGRESS), Context.RECEIVER_EXPORTED);
            } else {
                app.registerReceiver(r, new IntentFilter(RunState.ACTION_PROGRESS));
            }
        } catch (Throwable ignored) {
        }
        h.postDelayed(() -> {
            try { app.unregisterReceiver(r); } catch (Throwable ignored) {}
            if (!ack[0]) {
                // 钱包进程不在：用 root 直接把隐藏的活动页拉起来
                HookLog.log(app, "钱包进程不在，改用 root 拉起活动页（仍是隐藏模式）");
                openWalletUi(app);
                // 界面起来后再补几发，保证接收器注册好之后能接到
                for (int k = 0; k < 8; k++) {
                    final int idx = k;
                    h.postDelayed(() -> sendStart(app, force), 4000L + idx * 4000L);
                }
            } else {
                HookLog.log(app, "钱包在后台直接接单，全程未打开界面");
            }
        }, 8000L);
    }

    /** 不显示界面的唤醒方式。抛异常也说明进程被拉起了，所以一律当作成功。 */
    private static void wakeQuietly(Context c, String tag) {
        long t0 = System.currentTimeMillis();
        String[] uris = {
                "content://com.mipay.wallet.sls_provider/",
                "content://com.mipay.wallet.petres/",
        };
        for (String u : uris) {
            try {
                Cursor cu = c.getContentResolver().query(Uri.parse(u), null, null, null, null);
                if (cu != null) cu.close();
                HookLog.log(c, tag + "静默唤醒完成 " + (System.currentTimeMillis() - t0) + "ms（" + u + "）");
                return;
            } catch (Throwable t) {
                HookLog.log(c, tag + "唤醒尝试 " + u + " -> " + t.getClass().getSimpleName());
            }
        }
        // 最后一个办法：绑定钱包对外导出的服务，把进程拉起来（不显示任何界面）
        try {
            Intent bi = new Intent("com.xiaomi.action.MIPAY");
            bi.setPackage(WALLET_PKG);
            boolean ok = c.bindService(bi, new android.content.ServiceConnection() {
                @Override
                public void onServiceConnected(android.content.ComponentName name, android.os.IBinder b) {
                    HookLog.log(c, "钱包服务已连上（进程已拉起）");
                }

                @Override
                public void onServiceDisconnected(android.content.ComponentName name) {
                }
            }, Context.BIND_AUTO_CREATE);
            HookLog.log(c, tag + "绑定钱包服务 -> " + ok);
        } catch (Throwable t) {
            HookLog.log(c, tag + "绑定钱包服务失败: " + t.getClass().getSimpleName());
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
                    + " -e mwa_warm true --activity-no-animation";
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