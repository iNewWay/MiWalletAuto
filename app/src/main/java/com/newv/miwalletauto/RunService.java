package com.newv.miwalletauto;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

/**
 * 定时任务的「保活壳」。
 *
 * HyperOS 会把刚被闹钟叫起来的 App 很快回收，原来在广播里等 8 秒再动手，
 * 结果进程早就没了。改成：广播一进来就起这个前台服务，
 * 由它去拉起钱包、发执行指令，本身一直活到任务结束（或 3 分钟后自己退场）。
 */
public class RunService extends Service {

    private static final String CH_ID = "mwa_run";
    private static final int NOTI_ID = 2101;
    private static final long MAX_ALIVE = 720_000L;

    static Context sCtx = null;

    private BroadcastReceiver mDone;
    private BroadcastReceiver mRegrab;
    private android.os.PowerManager.WakeLock mWake;
    private final Handler mPoll = new Handler(Looper.getMainLooper());
    private long mStartAt = 0L;
    private boolean mPolling = false;

    /** 钱包进程把结果写在它自己的 files 里；后台广播常被系统丢掉，
     *  所以这里用 root 每 3 秒去读一次，读到就收工。 */
    private final Runnable mPollTask = new Runnable() {
        @Override
        public void run() {
            if (!mPolling) return;
            new Thread(() -> {
                String txt = rootCat("/data/data/com.mipay.wallet/files/mwa_result.txt");
                boolean handled = false;
                if (txt != null && !txt.isEmpty()) {
                    String[] lines = txt.trim().split("\n");
                    if (lines.length >= 3) {
                        try {
                            long at = Long.parseLong(lines[0].trim());
                            int result = Integer.parseInt(lines[1].trim());
                            String detail = new String(android.util.Base64.decode(lines[2].trim(),
                                    android.util.Base64.NO_WRAP), "UTF-8");
                            if (at >= mStartAt - 5000L) {
                                Prefs.markRun(RunService.this, result, detail);
                                if (result == 1) Prefs.markSuccess(RunService.this, detail);
                                HookLog.log(RunService.this, "取到结果 result=" + result);
                                rootCat("rm -f /data/data/com.mipay.wallet/files/mwa_result.txt");
                                handled = true;
                            }
                        } catch (Throwable ignored) {
                        }
                    }
                }
                boolean h = handled;
                mPoll.post(() -> {
                    if (h) {
                        HookLog.log(RunService.this, "任务已结束，保活服务退出");
                        stopSelf();
                    } else if (mPolling) {
                        mPoll.postDelayed(mPollTask, 3000L);
                    }
                });
            }).start();
        }
    };

    private static String rootCat(String path) {
        // 直接 su -c cat 在这台机器上会被拦成空串，改由 root 写文件再本读
        if (path.startsWith("/data/data/com.mipay.wallet/files/mwa_result.txt")) {
            try {
                return SuCopy.pull(RunService.sCtx, path, "svc_last_result.txt");
            } catch (Throwable t) {
                return null;
            }
        }
        try {
            Process p = Runtime.getRuntime().exec(new String[]{"/system/bin/su", "-c", "cat " + path});
            java.io.BufferedReader br = new java.io.BufferedReader(
                    new java.io.InputStreamReader(p.getInputStream()));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line).append('\n');
            br.close();
            p.waitFor();
            return sb.length() == 0 ? null : sb.toString();
        } catch (Throwable t) {
            return null;
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        sCtx = getApplicationContext();
        createChannel();
        try {
            startForeground(NOTI_ID, buildNotification());
        } catch (Throwable t) {
            HookLog.log(this, "前台服务启动失败：" + t);
        }
        // 半夜手机在休眠：必须自己把 CPU 按住，否则线程会被冻住好几分钟
        try {
            android.os.PowerManager pm = (android.os.PowerManager) getSystemService(POWER_SERVICE);
            if (pm != null) {
                mWake = pm.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "mwa:run");
                mWake.setReferenceCounted(false);
                mWake.acquire(MAX_ALIVE + 60_000L);
                HookLog.log(this, "已持 CPU 唤醒锁");
            }
        } catch (Throwable t) {
            HookLog.log(this, "唤醒锁没拿到：" + t);
        }
        mDone = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent i) {
                HookLog.log(RunService.this, "任务已结束，保活服务退出");
                stopSelf();
            }
        };
        // 页面被锁屏挡住时，钱包进程会发这条广播过来，由我们（有 root）负责亮屏解锁
        mRegrab = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent i) {
                boolean hard = i != null && i.getBooleanExtra("hard", false);
                HookLog.log(RunService.this, "收到抢回前台请求 hard=" + hard);
                WakeUp.regrab(RunService.this, hard);
            }
        };
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(mDone, new IntentFilter(RunState.ACTION_DONE), Context.RECEIVER_EXPORTED);
                registerReceiver(mRegrab, new IntentFilter("com.newv.miwalletauto.ACTION_REGRAB"),
                        Context.RECEIVER_EXPORTED);
            } else {
                registerReceiver(mDone, new IntentFilter(RunState.ACTION_DONE));
                registerReceiver(mRegrab, new IntentFilter("com.newv.miwalletauto.ACTION_REGRAB"));
            }
        } catch (Throwable ignored) {
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        boolean force = intent != null && intent.getBooleanExtra("force", false);
        HookLog.log(this, "保活服务启动 force=" + force);
        // 系统规定：每次 startForegroundService() 之后都必须跟一次 startForeground()，
        // 否则 5 秒后直接抛 ForegroundServiceDidNotStartInTimeException 把进程干掉。
        // 服务已经在跑的时候 onCreate 不会再来一遍，只能在这里补一次。
        try {
            startForeground(NOTI_ID, buildNotification());
        } catch (Throwable t) {
            HookLog.log(this, "前台服务补启动失败：" + t);
        }
        // 同一次触发别重复叠加；但也别因为白天领过一次就把后面的机会全放掉
        // （页面一天可能给两轮，早上领完下午还有入口），交给页面自己判断有没有得领。
        if (!force && Prefs.lastRunAt(this) > 0
                && System.currentTimeMillis() - Prefs.lastRunAt(this) < 10 * 60 * 1000L) {
            HookLog.log(this, "十分钟内已经跑过一轮，这次不重复触发");
            stopSelf();
            return START_NOT_STICKY;
        }
        mStartAt = System.currentTimeMillis();
        TapRelay.start(this);
        RunLauncher.launch(this, force);
        if (!mPolling) {
            mPolling = true;
            mPoll.postDelayed(mPollTask, 8000L);
        }
        new Handler(Looper.getMainLooper()).postDelayed(this::stopSelf, MAX_ALIVE);
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        mPolling = false;
        TapRelay.stop();
        try {
            mPoll.removeCallbacksAndMessages(null);
        } catch (Throwable ignored) {
        }
        try {
            if (mDone != null) unregisterReceiver(mDone);
        } catch (Throwable ignored) {
        }
        try {
            if (mWake != null && mWake.isHeld()) mWake.release();
        } catch (Throwable ignored) {
        }
        // 半夜跑完把屏幕熄回去（启动前记过原本是不是熄屏）
        try {
            java.io.File f = new java.io.File(getFilesDir(), "was_dark");
            if (f.exists()) {
                StringBuilder sb = new StringBuilder();
                java.io.BufferedReader br = new java.io.BufferedReader(new java.io.InputStreamReader(
                        new java.io.FileInputStream(f), "UTF-8"));
                String l;
                while ((l = br.readLine()) != null) sb.append(l);
                br.close();
                if (sb.toString().contains("dark")) {
                    java.io.File sh = new java.io.File(getCacheDir(), "mwa_sleep.sh");
                    java.io.FileOutputStream fo = new java.io.FileOutputStream(sh);
                    fo.write("#!/system/bin/sh\n/system/bin/input keyevent 26\n".getBytes("UTF-8"));
                    fo.close();
                    sh.setReadable(true, false);
                    Process p = Runtime.getRuntime().exec(
                            new String[]{"/system/bin/su", "-M", "-c", "sh " + sh.getAbsolutePath()});
                    p.waitFor();
                    HookLog.log(this, "跑完把屏幕熄回去");
                }
                f.delete();
            }
        } catch (Throwable t) {
            HookLog.log(this, "熄屏恢复失败：" + t);
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm == null) return;
        NotificationChannel ch = new NotificationChannel(CH_ID, "后台自动领取", NotificationManager.IMPORTANCE_MIN);
        ch.setShowBadge(false);
        ch.enableVibration(false);
        ch.setSound(null, null);
        nm.createNotificationChannel(ch);
    }

    private Notification buildNotification() {
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CH_ID)
                : new Notification.Builder(this);
        b.setContentTitle("正在后台领取会员时长")
                .setContentText("不用管它，跑完会自动消失")
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setOngoing(true)
                .setPriority(Notification.PRIORITY_MIN);
        return b.build();
    }
}