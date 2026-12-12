package com.newv.miwalletauto;

import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** 抓包落盘：由注入的 JS 通过桥回调写入小米钱包私有目录，并提供导出到「下载」目录。 */
public class Capture {

    private static final Object LOCK = new Object();
    private static final long MAX = 8L * 1024 * 1024;

    public static File localFile(Context ctx) {
        return new File(ctx.getFilesDir(), "mwa_capture.jsonl");
    }

    public static void write(String line) {
        try {
            Context ctx = HookEntry.appContext();
            if (ctx == null) return;
            File f = localFile(ctx);
            if (f.length() > MAX) {
                File old = new File(ctx.getFilesDir(), "mwa_capture.old.jsonl");
                if (old.exists()) old.delete();
                f.renameTo(old);
            }
            synchronized (LOCK) {
                FileOutputStream fos = new FileOutputStream(f, true);
                fos.write((line + "\n").getBytes("UTF-8"));
                fos.close();
            }
        } catch (Throwable ignored) {
        }
    }

    /** 把抓包文件导出到 下载/MiWalletAuto/，方便用户直接查看。 */
    public static String exportToDownloads() {
        try {
            Context ctx = HookEntry.appContext();
            if (ctx == null) return null;
            File f = localFile(ctx);
            if (!f.exists() || f.length() == 0) return null;

            String name = "capture_"
                    + new SimpleDateFormat("MMdd_HHmmss", Locale.CHINA).format(new Date()) + ".jsonl";

            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
                cv.put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream");
                cv.put(MediaStore.MediaColumns.RELATIVE_PATH,
                        Environment.DIRECTORY_DOWNLOADS + "/MiWalletAuto");
                Uri uri = ctx.getContentResolver()
                        .insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                if (uri == null) return null;
                try (OutputStream out = ctx.getContentResolver().openOutputStream(uri);
                     FileInputStream in = new FileInputStream(f)) {
                    if (out == null) return null;
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                }
                return "下载/MiWalletAuto/" + name;
            } else {
                File dir = new File(Environment.getExternalStoragePublicDirectory(
                        Environment.DIRECTORY_DOWNLOADS), "MiWalletAuto");
                if (!dir.exists()) dir.mkdirs();
                File out = new File(dir, name);
                try (FileInputStream in = new FileInputStream(f);
                     FileOutputStream os = new FileOutputStream(out)) {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
                }
                return out.getAbsolutePath();
            }
        } catch (Throwable t) {
            HookEntry.log("export capture fail: " + t);
            return null;
        }
    }
}