package com.newv.miwalletauto;

import android.content.Context;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Properties;

/**
 * 本模块 App 侧的运行状态与设置。
 * 注意：HyperOS 会在 App 退到后台几秒后冻结进程，SharedPreferences 的写入
 * 有丢失风险，这里改成每次读写都直接落盘的文件存储。
 */
public class Prefs {

    private static File file(Context c) {
        return new File(c.getApplicationContext().getFilesDir(), "state.properties");
    }

    private static Properties load(Context c) {
        Properties p = new Properties();
        try (FileInputStream in = new FileInputStream(file(c))) {
            p.load(in);
        } catch (Throwable ignored) {
        }
        return p;
    }

    private static void save(Context c, Properties p) {
        try (FileOutputStream o = new FileOutputStream(file(c))) {
            p.store(o, null);
            o.getFD().sync();
        } catch (Throwable t) {
            // 以前这里静默失败，表现就是「开关点了没反应、Toast 弹了但状态没保存」。
            // 最常见的原因是文件被 root 写过，属主变成 root，App 再也写不进去。
            try {
                HookLog.log(c, "保存设置失败：" + t.getClass().getSimpleName());
            } catch (Throwable ignored) {
            }
        }
    }

    private static String s(Context c, String k, String def) {
        try {
            return load(c).getProperty(k, def);
        } catch (Throwable t) {
            return def;
        }
    }

    private static int i(Context c, String k, int def) {
        try {
            return Integer.parseInt(s(c, k, String.valueOf(def)));
        } catch (Throwable t) {
            return def;
        }
    }

    private static long l(Context c, String k, long def) {
        try {
            return Long.parseLong(s(c, k, String.valueOf(def)));
        } catch (Throwable t) {
            return def;
        }
    }

    private static boolean b(Context c, String k, boolean def) {
        try {
            return Boolean.parseBoolean(s(c, k, String.valueOf(def)));
        } catch (Throwable t) {
            return def;
        }
    }

    private static void put(Context c, String k, String v) {
        Properties p = load(c);
        p.setProperty(k, v);
        save(c, p);
    }

    public static String today() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(new Date());
    }

    public static String lastSuccessDay(Context c) {
        return s(c, "last_success_day", "");
    }

    public static boolean doneToday(Context c) {
        return today().equals(lastSuccessDay(c));
    }

    public static void markSuccess(Context c, String detail) {
        put(c, "last_success_day", today());
        put(c, "last_run_at", String.valueOf(System.currentTimeMillis()));
        put(c, "last_result", "1");
        put(c, "last_detail", detail == null ? "" : detail);
    }

    public static void markRun(Context c, int result, String detail) {
        put(c, "last_run_at", String.valueOf(System.currentTimeMillis()));
        put(c, "last_result", String.valueOf(result));
        put(c, "last_detail", detail == null ? "" : detail);
        if (result == 1) put(c, "last_success_day", today());
    }

    public static long lastRunAt(Context c) {
        return l(c, "last_run_at", 0);
    }

    public static int lastResult(Context c) {
        return i(c, "last_result", 0);
    }

    public static String lastDetail(Context c) {
        return s(c, "last_detail", "");
    }

    /** 功能总开关：开 = 进入玩家视界自动领 + 每天定时领；关 = 什么都不自动做 */
    public static boolean autoRun(Context c) {
        return b(c, "auto_run", true);
    }

    public static void setAutoRun(Context c, boolean v) {
        put(c, "auto_run", String.valueOf(v));
    }

    public static boolean autoEnabled(Context c) {
        return b(c, "auto_enabled", true);
    }

    public static void setAutoEnabled(Context c, boolean v) {
        put(c, "auto_enabled", String.valueOf(v));
    }

    public static int autoHour(Context c) {
        return i(c, "auto_hour", 8);
    }

    public static int autoMinute(Context c) {
        return i(c, "auto_minute", 0);
    }

    public static void setAutoTime(Context c, int h, int m) {
        put(c, "auto_hour", String.valueOf(h));
        put(c, "auto_minute", String.valueOf(m));
    }

    public static String pageUrl(Context c) {
        return s(c, "page_url", "");
    }

    public static void setPageUrl(Context c, String url) {
        put(c, "page_url", url == null ? "" : url);
    }

    public static boolean rootTimer(Context c) {
        return b(c, "root_timer", false);
    }

    public static void setRootTimer(Context c, boolean v) {
        put(c, "root_timer", String.valueOf(v));
    }

    public static boolean manualPending(Context c) {
        return b(c, "manual_pending", false);
    }

    public static void setManualPending(Context c, boolean v) {
        put(c, "manual_pending", String.valueOf(v));
    }

    // ---------------- 余额 / 领取记录 / 目标提醒 ----------------

    /** 最近一次从活动页读到的账户可用时长（天） */
    public static double balance(Context c) {
        try {
            return Double.parseDouble(s(c, "balance_days", "0"));
        } catch (Throwable t) {
            return 0;
        }
    }

    public static void setBalance(Context c, double days) {
        put(c, "balance_days", String.valueOf(days));
        put(c, "balance_at", String.valueOf(System.currentTimeMillis()));
    }

    /** 余额是什么时候读到的 */
    public static long balanceAt(Context c) {
        return l(c, "balance_at", 0);
    }

    /** 本次运行开奖领到的时长（小时） */
    public static double runClaimHours(Context c) {
        try {
            return Double.parseDouble(s(c, "run_claim_h", "0"));
        } catch (Throwable t) {
            return 0;
        }
    }

    public static void setRunClaimHours(Context c, double h) {
        put(c, "run_claim_h", String.valueOf(h));
    }

    /** 近一个月领取记录：JSON 数组 [{"d":"2026-12-13","b":11.39,"c":0.17}] */
    public static String historyJson(Context c) {
        return s(c, "history", "[]");
    }

    public static void setHistoryJson(Context c, String json) {
        put(c, "history", json == null ? "[]" : json);
    }

    /** 目标：账户时长攒到多少天时提醒（0 = 关掉） */
    public static double targetDays(Context c) {
        try {
            return Double.parseDouble(s(c, "target_days", "0"));
        } catch (Throwable t) {
            return 0;
        }
    }

    public static void setTargetDays(Context c, double d) {
        put(c, "target_days", String.valueOf(d));
    }

    /** 避免同一天重复通知 */
    public static String targetNotifiedDay(Context c) {
        return s(c, "target_notified_day", "");
    }

    public static void setTargetNotifiedDay(Context c, String day) {
        put(c, "target_notified_day", day == null ? "" : day);
    }
}