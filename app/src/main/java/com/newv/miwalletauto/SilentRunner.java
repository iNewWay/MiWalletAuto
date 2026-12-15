package com.newv.miwalletauto;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.WebSettings;
import android.webkit.WebView;

/**
 * 静默执行器：在小米钱包进程里创建一个「不显示」的 WebView，
 * 后台加载「玩家视界」活动页并跑 agent.js。
 * 目标：锁屏 / 不打扰用户的情况下完成任务。
 *
 * 触发方式：本模块 App 发广播 ACTION_START_RUN（钱包进程已被拉起后即可收到）。
 */
public class SilentRunner {

    public static final String ACTION_START_RUN = "com.newv.miwalletauto.START_RUN";

    public static final String URL =
            "https://m.jr.airstarfinance.net/mp/activity/videoActivity"
                    + "?from=mipay_indexcard_TVcard&_noDarkMode=true&_transparentNaviBar=true&_statusBarHeight=127"
                    + "&mwaSilent=1";

    static volatile WebView sWv = null;
    private static volatile boolean sInited = false;
    private static volatile long sLastStart = 0L;
    private static volatile boolean sRunning = false;
    private static volatile long sRunStart = 0L;
    /** 上一次拉起预热活动页的时间，用于避免重复拉起 */
    static volatile long sWarmAt = 0L;

    /** 真实钱包 WebView 抓到的 UA，隐藏 WebView 拿它对齐，避免被判成异常环境 */
    static volatile String sWalletUa = null;

    /** 真实钱包 WebView 注册过的原生接口（名字 -> 对象），隐藏 WebView 全部补上 */
    static final java.util.LinkedHashMap<String, Object> sIfaces = new java.util.LinkedHashMap<>();

    /** 由 Application.onCreate 之后调用，只在主进程。只注册触发广播，不自动跑。 */
    public static void ensureInit(Context ctx) {
        if (ctx == null || sInited) return;
        sInited = true;
        // 由钱包进程挂「每天 08:00」的闹钟，命中率比 App 自己挂高得多
        WalletScheduler.scheduleNext(ctx);
        BroadcastReceiver r = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent i) {
                boolean force = i != null && i.getBooleanExtra("force", false);
                HookEntry.log("got START_RUN broadcast force=" + force);
                trigger(c == null ? HookEntry.appContext() : c, force ? "manual" : "auto", force);
            }
        };
        IntentFilter f = new IntentFilter(ACTION_START_RUN);
        try {
            ctx.registerReceiver(r, f, Context.RECEIVER_EXPORTED);
            HookEntry.log("START_RUN receiver registered");
        } catch (Throwable t) {
            try {
                ctx.registerReceiver(r, f);
                HookEntry.log("START_RUN receiver registered (legacy)");
            } catch (Throwable t2) {
                HookEntry.log("registerReceiver fail: " + t2);
            }
        }
    }

    /** 拉起/复用隐藏 WebView 去跑任务。 */
    public static void trigger(Context ctx, String reason, boolean force) {
        if (ctx == null) return;
        long now = System.currentTimeMillis();

        // 自动跑：总开关关掉时什么都不做（手动「现在领一次」不受影响）
        if (!force && !HookEntry.autoRunOn()) {
            HookEntry.log("silent skip, auto-run switch is off (" + reason + ")");
            return;
        }
        // 自动跑：今天已经跑过就跳过（多次广播也只跑一次）
        if (!force && isDoneToday(ctx)) {
            HookEntry.log("silent skip, already done today (" + reason + ")");
            RunState.reportProgress("今天已经领过了");
            return;
        }
        // 同一轮触发里只跑一次（补发广播会持续一分钟）
        if (now - sLastStart < 150_000L) {
            HookEntry.log("silent skip, already run recently (" + reason + ")");
            RunState.reportProgress("刚刚跑过了");
            return;
        }
        if (sRunning && now - sRunStart < 180_000L) {
            HookEntry.log("silent skip, already running (" + reason + ")");
            RunState.reportProgress("正在跑");
            return;
        }
        sRunning = true;
        sRunStart = now;
        sLastStart = now;
        new Handler(Looper.getMainLooper()).post(() -> {
            // 隐藏 WebView 没有钱包自己的登录态，任务接口会全部 401，所以改由真实活动页来跑：
            // 活动页由 App 侧 root 拉起（熄屏时不亮屏），这里只等页面加载后由注入循环推进。
            HookEntry.log("run armed, waiting for real activity webview (" + reason + ")");
        });
    }

    /** 拉起活动页容器预热（App 内有 mwa_warm 标记，会被挂成不亮屏、跑完自动关）。 */
    static void launchWarmActivity(Context ctx) {
        sWarmAt = System.currentTimeMillis();
        try {
            Intent it = new Intent();
            it.setClassName("com.mipay.wallet", "com.xiaomi.jr.scaffold.LinkableActivity");
            it.putExtra("url", "https://m.jr.airstarfinance.net/mp/activity/videoActivity"
                    + "?from=mipay_indexcard_TVcard&_noDarkMode=true&_transparentNaviBar=true");
            it.putExtra("page_type", 1);
            it.putExtra("__mifi_deeplink_target_type", "ACTIVITY");
            it.putExtra("mwa_warm", true);
            it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION
                    | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
            ctx.startActivity(it);
            HookEntry.log("warm activity launched");
        } catch (Throwable t) {
            HookEntry.log("warm launch fail: " + t);
        }
    }

    /** 把预热用的活动页关掉。 */
    static void finishWarmActivity() {
        finishActivityLike("LinkableActivity");
    }

    /** 关掉类名包含 key 的 Activity（钱包首页 / 活动页容器）。 */
    static void finishActivityLike(String key) {
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object cur = at.getMethod("currentActivityThread").invoke(null);
            java.lang.reflect.Field f = at.getDeclaredField("mActivities");
            f.setAccessible(true);
            java.util.Map<?, ?> m = (java.util.Map<?, ?>) f.get(cur);
            if (m == null) return;
            for (Object r : m.values()) {
                java.lang.reflect.Field af = r.getClass().getDeclaredField("activity");
                af.setAccessible(true);
                Object a = af.get(r);
                if (a instanceof android.app.Activity
                        && ((android.app.Activity) a).getClass().getName().contains(key)) {
                    ((android.app.Activity) a).finish();
                    HookEntry.log("activity finished: " + key);
                }
            }
        } catch (Throwable t) {
            HookEntry.log("finish warm fail: " + t);
        }
    }

    private static void doTrigger(Context ctx, String reason) {
        try {
                WebView w = sWv;
                // 每轮都重建：保证用上最新捕获的真实 UA 和原生接口
                if (w != null) {
                    try {
                        WindowManager wm0 = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
                        if (wm0 != null) wm0.removeView(w);
                    } catch (Throwable ignored) {
                    }
                    try {
                        w.destroy();
                    } catch (Throwable ignored) {
                    }
                    sWv = null;
                    w = null;
                }
                if (w == null) {
                    w = new WebView(ctx);
                    WebSettings s = w.getSettings();
                    s.setJavaScriptEnabled(true);
                    s.setDomStorageEnabled(true);
                    s.setDatabaseEnabled(true);
                    s.setJavaScriptCanOpenWindowsAutomatically(true);
                    s.setMediaPlaybackRequiresUserGesture(false);
                    s.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
                    s.setCacheMode(WebSettings.LOAD_DEFAULT);
                    CookieManager cm = CookieManager.getInstance();
                    cm.setAcceptCookie(true);
                    cm.setAcceptThirdPartyCookies(w, true);
                    sWv = w;
                    w.addJavascriptInterface(new JsBridge(), "mwAuto");
                    ensureIfaces(ctx, w);
                    // 把真实钱包注册的原生接口原样补上（MiFiJsBridge / MiWebViewDetector / OneTrack…）
                    try {
                        synchronized (sIfaces) {
                            StringBuilder sb = new StringBuilder();
                            for (java.util.Map.Entry<String, Object> e : sIfaces.entrySet()) {
                                try {
                                    w.addJavascriptInterface(e.getValue(), e.getKey());
                                    sb.append(e.getKey()).append(' ');
                                } catch (Throwable ignored) {
                                }
                            }
                            HookEntry.log("ifaces copied: " + (sb.length() == 0 ? "(none)" : sb.toString()));
                        }
                    } catch (Throwable ignored) {
                    }
                    // UA 与真实钱包对齐（真实页面的 UA 在打开过活动页时已被记录）
                    try {
                        if (sWalletUa == null) {
                            sWalletUa = ctx.getSharedPreferences("mwa_module", 0).getString("ua", null);
                        }
                        if (sWalletUa != null) {
                            s.setUserAgentString(sWalletUa);
                            HookEntry.log("ua aligned to wallet: " + sWalletUa);
                        } else {
                            HookEntry.log("ua default: " + s.getUserAgentString());
                        }
                    } catch (Throwable ignored) {
                    }
                    sWv = w;
                    attachToWindow(ctx, w);
                    HookEntry.log("silent webview created (" + reason + ")");
                }
                HookEntry.log("silent loadUrl (" + reason + ")");
                w.loadUrl(URL);
                RunState.reportProgress("已开始后台执行");
            } catch (Throwable t) {
                HookEntry.log("silent trigger fail: " + t);
            }
    }

    /** 钱包进程内记录的「今天是否已跑过」。 */
    private static boolean isDoneToday(Context c) {
        try {
            String d = c.getSharedPreferences("mwa_module", Context.MODE_PRIVATE).getString("last_day", "");
            String today = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.CHINA)
                    .format(new java.util.Date());
            return today.equals(d);
        } catch (Throwable t) {
            return false;
        }
    }

    /** 冷启动时真实页面还没打开过，接口为空：尝试用反射把这三个桥对象自己造出来。 */
    private static void ensureIfaces(Context ctx, WebView w) {
        if (sIfaces.containsKey("MiFiJsBridge")) return;
        String[][] defs = {
                {"MiFiJsBridge", "com.xiaomi.jr.hybrid.q"},
                {"OneTrack_APP_H5_Bridge", "com.xiaomi.onetrack.AppWebViewInterface"},
                {"MiWebViewDetector", "s.c"},
        };
        for (String[] d : defs) {
            try {
                Class<?> cl = Class.forName(d[1], false, ctx.getClassLoader());
                StringBuilder sig = new StringBuilder();
                Object made = null;
                java.lang.reflect.Constructor<?>[] cs = cl.getDeclaredConstructors();
                for (java.lang.reflect.Constructor<?> c : cs) {
                    Class<?>[] pt = c.getParameterTypes();
                    sig.append('(');
                    for (Class<?> p : pt) sig.append(p.getSimpleName()).append(',');
                    sig.append(')');
                    Object[] args = new Object[pt.length];
                    boolean ok = true;
                    for (int i = 0; i < pt.length; i++) {
                        if (Context.class.isAssignableFrom(pt[i])) args[i] = ctx;
                        else if (WebView.class.isAssignableFrom(pt[i])) args[i] = w;
                        else { ok = false; break; }
                    }
                    if (!ok) continue;
                    try {
                        c.setAccessible(true);
                        made = c.newInstance(args);
                        break;
                    } catch (Throwable ignored) {
                    }
                }
                HookEntry.log("reflect " + d[0] + " ctors=" + sig + " made=" + (made != null));
                if (made != null) {
                    synchronized (sIfaces) {
                        sIfaces.put(d[0], made);
                    }
                }
            } catch (Throwable t) {
                HookEntry.log("reflect " + d[0] + " fail: " + t);
            }
        }
    }

    /** 把 WebView 挂到一个真实尺寸的窗口上（近透明、不挡触摸），
     *  让它有正常的可见性/尺寸特征，降低被活动页风控判成异常环境的概率。 */
    private static void attachToWindow(Context ctx, WebView w) {
        try {
            WindowManager wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
            if (wm == null) throw new IllegalStateException("no wm");
            int sw = ctx.getResources().getDisplayMetrics().widthPixels;
            int sh = ctx.getResources().getDisplayMetrics().heightPixels;
            int h = (int) (sh * 0.82f);
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    sw, h,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP | Gravity.START;
            lp.x = 0;
            lp.y = 0;
            lp.alpha = 0.01f;
            wm.addView(w, lp);
            HookEntry.log("webview attached " + sw + "x" + h + " alpha=0.01");
        } catch (Throwable t) {
            HookEntry.log("attach window fail: " + t + " (fallback to fixed size)");
            try {
                int sw = ctx.getResources().getDisplayMetrics().widthPixels;
                int sh = ctx.getResources().getDisplayMetrics().heightPixels;
                w.measure(android.view.View.MeasureSpec.makeMeasureSpec(sw, android.view.View.MeasureSpec.EXACTLY),
                        android.view.View.MeasureSpec.makeMeasureSpec(sh, android.view.View.MeasureSpec.EXACTLY));
                w.layout(0, 0, sw, sh);
            } catch (Throwable ignored) {
            }
        }
    }

    /** 用真实触摸事件去点页面坐标（CSS px）。
     *  合成的 JS click 是 isTrusted=false，广告/激励视频这类会直接忽略，
     *  所以这里走 WebView.dispatchTouchEvent，页面看到的就是一次真手指点击。 */
    public static void tapAt(final float xCss, final float yCss) {
        new Handler(Looper.getMainLooper()).post(() -> {
            final WebView w = sWv != null ? sWv : HookEntry.lastRealWebView();
            if (w == null) { HookEntry.log("native tap: no webview"); return; }
            try {
                float d = w.getResources().getDisplayMetrics().density;
                final float x = xCss * d, y = yCss * d;
                final long t0 = android.os.SystemClock.uptimeMillis();
                android.view.MotionEvent down = android.view.MotionEvent.obtain(
                        t0, t0, android.view.MotionEvent.ACTION_DOWN, x, y, 0);
                down.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
                w.dispatchTouchEvent(down);
                down.recycle();
                HookEntry.log("native tap down " + Math.round(x) + "," + Math.round(y));
                new Handler(Looper.getMainLooper()).postDelayed(() -> {
                    try {
                        android.view.MotionEvent up = android.view.MotionEvent.obtain(
                                t0, t0 + 80, android.view.MotionEvent.ACTION_UP, x, y, 0);
                        up.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
                        w.dispatchTouchEvent(up);
                        up.recycle();
                        HookEntry.log("native tap up");
                    } catch (Throwable t) {
                        HookEntry.log("native tap up fail: " + t);
                    }
                }, 80L);
            } catch (Throwable t) {
                HookEntry.log("native tap fail: " + t);
            }
        });
    }

    /** 把要点的位置换算成屏幕坐标，交给 App 侧用 root 的 input tap 真点一下。
     *  活动页的领会员按钮只认系统输入管线派发的真触摸，dispatchTouchEvent 造的假事件会被忽略。 */
    public static void requestSystemTap(final float xCss, final float yCss) {
        new Handler(Looper.getMainLooper()).post(() -> {
            final WebView w = sWv != null ? sWv : HookEntry.lastRealWebView();
            if (w == null) { HookEntry.log("sys tap: no webview"); return; }
            try {
                int[] loc = new int[2];
                w.getLocationOnScreen(loc);
                float d = w.getResources().getDisplayMetrics().density;
                int sx = Math.round(loc[0] + xCss * d);
                int sy = Math.round(loc[1] + yCss * d);
                java.io.File f = new java.io.File(HookEntry.appContext().getFilesDir(), "mwa_tap.txt");
                java.io.FileOutputStream o = new java.io.FileOutputStream(f, false);
                o.write((System.currentTimeMillis() + " " + sx + " " + sy).getBytes("UTF-8"));
                o.getFD().sync();
                o.close();
                HookEntry.log("sys tap request " + sx + "," + sy);
            } catch (Throwable t) {
                HookEntry.log("sys tap write fail: " + t);
            }
        });
    }

    /** 一次任务结束：关掉页面，释放资源。 */
    public static void onRunFinished() {
        sRunning = false;
        // 跑完顺手把明天的闹钟挂上，形成闭环
        try {
            WalletScheduler.scheduleNext(HookEntry.appContext());
        } catch (Throwable ignored) {
        }
        try {
            Context c = HookEntry.appContext();
            if (c != null) {
                String day = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.CHINA)
                        .format(new java.util.Date());
                c.getSharedPreferences("mwa_module", Context.MODE_PRIVATE)
                        .edit().putString("last_day", day).putLong("last_run", System.currentTimeMillis()).commit();
            }
        } catch (Throwable ignored) {
        }
        new Handler(Looper.getMainLooper()).post(() -> {
            try {
                if (sWv != null) {
                    sWv.loadUrl("about:blank");
                    try {
                        Context ctx = HookEntry.appContext();
                        WindowManager wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
                        if (wm != null) wm.removeView(sWv);
                    } catch (Throwable ignored) {
                    }
                    HookEntry.log("run finished, webview reset");
                }
            } catch (Throwable ignored) {
            }
            // 冷启动预热用的活动页，跑完关掉，不留在用户桌面上
            new Handler(Looper.getMainLooper()).postDelayed(SilentRunner::finishWarmActivity, 1200L);
        });
    }
}
