package com.newv.miwalletauto;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** 每日领取记录：日期、当天结束时账户余额、当天领到的时长（天）。 */
public class History {

    public static class Rec {
        public String date = "";
        public double balance = 0;
        public double claim = 0;
    }

    public static List<Rec> load(Context c) {
        List<Rec> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(Prefs.historyJson(c));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Rec r = new Rec();
                r.date = o.optString("d", "");
                r.balance = o.optDouble("b", 0);
                r.claim = o.optDouble("c", 0);
                if (r.date.length() > 0) out.add(r);
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    private static void save(Context c, List<Rec> list) {
        JSONArray a = new JSONArray();
        for (Rec r : list) {
            try {
                JSONObject o = new JSONObject();
                o.put("d", r.date);
                o.put("b", r.balance);
                o.put("c", r.claim);
                a.put(o);
            } catch (Throwable ignored) {
            }
        }
        Prefs.setHistoryJson(c, a.toString());
    }

    /** 运行结束后记一笔。balance 是账户可用时长（天），claimHours 是本次开奖领到的小时数。 */
    public static void record(Context c, double balance, double claimHours) {
        String today = Prefs.today();
        List<Rec> list = load(c);
        Rec last = list.isEmpty() ? null : list.get(list.size() - 1);
        double claimDays = claimHours / 24.0;

        Rec cur;
        if (last != null && today.equals(last.date)) {
            cur = last;
        } else {
            if (claimDays <= 0) {
                // 今天账户时长没涨（可能领满了、也可能只领到几分之一没读到），不记空行
                if (last != null && balance > last.balance) claimDays = balance - last.balance;
                if (claimDays <= 0) return;
            } else if (last != null && claimDays <= 0) {
                claimDays = balance - last.balance;
            }
            cur = new Rec();
            cur.date = today;
            list.add(cur);
        }
        cur.balance = Math.max(balance, cur.balance);
        if (claimDays > cur.claim) cur.claim = claimDays;

        while (list.size() > 35) list.remove(0);
        save(c, list);
    }

    /** 只要最近 30 天（按日期过滤） */
    public static List<Rec> last30(Context c) {
        Calendar min = Calendar.getInstance();
        min.add(Calendar.DAY_OF_YEAR, -29);
        String from = new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(min.getTime());
        List<Rec> out = new ArrayList<>();
        for (Rec r : load(c)) {
            if (r.date.compareTo(from) >= 0) out.add(r);
        }
        return out;
    }

    public static double sum30Claim(Context c) {
        double sum = 0;
        for (Rec r : last30(c)) sum += Math.max(0, r.claim);
        return sum;
    }

    public static double sum30BalanceDelta(Context c) {
        List<Rec> l = last30(c);
        if (l.size() < 2) return 0;
        return Math.max(0, l.get(l.size() - 1).balance - l.get(0).balance);
    }

    public static String dayLabel(String date) {
        try {
            Date d = new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).parse(date);
            Calendar cal = Calendar.getInstance();
            cal.setTime(d);
            String[] w = {"日", "一", "二", "三", "四", "五", "六"};
            return new SimpleDateFormat("M月d日", Locale.CHINA).format(d) + " 周" + w[cal.get(Calendar.DAY_OF_WEEK) - 1];
        } catch (Throwable t) {
            return date;
        }
    }

    /** 0.17 天 → 「4小时」；1.5 天 → 「1天12小时」 */
    public static String fmtDays(double days) {
        if (days <= 0) return "0";
        double hours = days * 24;
        if (hours < 24) {
            double h = Math.round(hours * 10) / 10.0;
            return (h == Math.floor(h) ? String.valueOf((long) h) : String.valueOf(h)) + "小时";
        }
        long d = (long) Math.floor(days);
        long h = Math.round((days - d) * 24);
        if (h == 24) { d++; h = 0; }
        if (h == 0) return d + "天";
        return d + "天" + h + "小时";
    }
}