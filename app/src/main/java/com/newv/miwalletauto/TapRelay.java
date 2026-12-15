package com.newv.miwalletauto;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;

/**
 * 转发「系统级点击」。
 *
 * 活动页的领会员按钮只认系统输入管线派发出来的真触摸；
 * 在钱包进程里用 WebView.dispatchTouchEvent 造的假事件会被页面忽略，点了等于没点。
 * 所以模块（钱包进程内）把要点的屏幕坐标写进钱包私有目录的一个小文件，
 * 本 App 用 root 的 input tap 真正点一下 —— 这是系统注入，页面看到的就是人手点击。
 */
class TapRelay {

    private static final String SRC = "/data/data/com.mipay.wallet/files/mwa_tap.txt";

    private static volatile boolean sRun = false;
    private static long sLastTs = 0;

    static synchronized void start(Context ctx) {
        if (sRun) return;
        sRun = true;
        final Context c = ctx.getApplicationContext();
        Thread t = new Thread(() -> {
            File dst = new File(c.getFilesDir(), "relay_tap.txt");
            File sh = new File(c.getCacheDir(), "mwa_tap.sh");
            try {
                String script = "/system/bin/cat " + SRC + " > " + dst.getAbsolutePath() + " 2> /dev/null\n"
                        + "/system/bin/chmod 644 " + dst.getAbsolutePath() + " 2> /dev/null\n";
                FileOutputStream fo = new FileOutputStream(sh);
                fo.write(script.getBytes("UTF-8"));
                fo.close();
                sh.setReadable(true, false);
            } catch (Throwable ignored) {
            }
            while (sRun) {
                try {
                    dst.delete();
                    Process p = Runtime.getRuntime().exec(
                            new String[]{"/system/bin/su", "-M", "-c", "sh " + sh.getAbsolutePath()});
                    p.waitFor();
                    String s = read(dst);
                    if (s == null || s.trim().length() == 0) {
                        try {
                            Thread.sleep(400L);
                        } catch (InterruptedException e) {
                            break;
                        }
                        continue;
                    }
                    String[] parts = s.trim().split("\\s+");
                    if (parts.length >= 3) {
                        long ts = Long.parseLong(parts[0].trim());
                        if (sLastTs == 0) {
                            // 第一次读到：只记基线，不补点历史请求（避免启动瞬间误点）
                            sLastTs = ts;
                        } else if (ts > sLastTs) {
                            sLastTs = ts;
                            int x = Integer.parseInt(parts[1].trim());
                            int y = Integer.parseInt(parts[2].trim());
                            tap(c, x, y);
                        }
                    }
                } catch (Throwable ignored) {
                }
                try {
                    Thread.sleep(400L);
                } catch (InterruptedException e) {
                    break;
                }
            }
        }, "mwa-tap-relay");
        t.setDaemon(true);
        t.start();
        startGuard(c);
    }

    /** 领会员的广告会把页面甩到别的 App（应用商店、京东、浏览器），还会弹「是否允许打开」。
     *  一挡就把活动页压在后面，任务直接断。发现前台不是钱包就按返回，抢回页面。 */
    private static void startGuard(final Context c) {
        Thread g = new Thread(() -> {
            File raw = new File(c.getFilesDir(), "relay_fg.txt");
            File sh = new File(c.getCacheDir(), "mwa_fg.sh");
            try {
                String script = "/system/bin/dumpsys activity activities | /system/bin/grep -m1 topResumedActivity > "
                        + raw.getAbsolutePath() + " 2> /dev/null\n"
                        + "/system/bin/chmod 644 " + raw.getAbsolutePath() + " 2> /dev/null\n";
                FileOutputStream fo = new FileOutputStream(sh);
                fo.write(script.getBytes("UTF-8"));
                fo.close();
                sh.setReadable(true, false);
            } catch (Throwable ignored) {
                return;
            }
            int hits = 0;
            while (sRun && hits < 8) {
                try {
                    Thread.sleep(1500L);
                    // 只有刚点完的这段时间才管，避免用户自己在用手机时被误按返回
                    if (sLastTs == 0 || System.currentTimeMillis() - sLastTs > 150000L) continue;
                    raw.delete();
                    Process p = Runtime.getRuntime().exec(
                            new String[]{"/system/bin/su", "-M", "-c", "sh " + sh.getAbsolutePath()});
                    p.waitFor();
                    String top = read(raw);
                    if (top == null || top.trim().length() == 0) continue;
                    if (top.contains("com.mipay.wallet")) continue;
                    if (top.contains("com.newv.miwalletauto")) continue;
                    if (top.contains("com.miui.home")) continue;
                    HookLog.log(c, "抢回页面（当前前台：" + top.trim() + "）");
                    back(c);
                    hits++;
                } catch (Throwable ignored) {
                }
            }
        }, "mwa-fg-guard");
        g.setDaemon(true);
        g.start();
    }

    private static void back(Context c) {
        try {
            File sh = new File(c.getCacheDir(), "mwa_back.sh");
            FileOutputStream fo = new FileOutputStream(sh);
            fo.write("#!/system/bin/sh\n/system/bin/input keyevent 4\n".getBytes("UTF-8"));
            fo.close();
            sh.setReadable(true, false);
            Process p = Runtime.getRuntime().exec(
                    new String[]{"/system/bin/su", "-M", "-c", "sh " + sh.getAbsolutePath()});
            p.waitFor();
        } catch (Throwable t) {
            HookLog.log(c, "按返回失败：" + t);
        }
    }

    static void stop() {
        sRun = false;
    }

    private static String read(File f) {
        try {
            if (!f.exists()) return null;
            StringBuilder sb = new StringBuilder();
            BufferedReader br = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"));
            String line;
            while ((line = br.readLine()) != null) sb.append(line).append('\n');
            br.close();
            return sb.toString();
        } catch (Throwable t) {
            return null;
        }
    }

    private static void tap(Context c, int x, int y) {
        try {
            File sh = new File(c.getCacheDir(), "mwa_input.sh");
            FileOutputStream fo = new FileOutputStream(sh);
            fo.write(("#!/system/bin/sh\n/system/bin/input tap " + x + " " + y + "\n").getBytes("UTF-8"));
            fo.close();
            sh.setReadable(true, false);
            Process p = Runtime.getRuntime().exec(
                    new String[]{"/system/bin/su", "-M", "-c", "sh " + sh.getAbsolutePath()});
            p.waitFor();
            HookLog.log(c, "系统点击 " + x + "," + y);
        } catch (Throwable t) {
            HookLog.log(c, "系统点击失败：" + t);
        }
    }
}