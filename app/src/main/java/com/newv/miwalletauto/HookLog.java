package com.newv.miwalletauto;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** App 侧（没有 Xposed 环境时）的日志与记录。 */
public class HookLog {

    public static void log(Context c, String msg) {
        try {
            File f = new File(c.getApplicationContext().getFilesDir(), "run.log");
            if (f.length() > 256 * 1024) {
                File old = new File(f.getParentFile(), "run.old.log");
                if (old.exists()) old.delete();
                f.renameTo(old);
            }
            String line = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.CHINA).format(new Date()) + "  " + msg + "\n";
            FileOutputStream fos = new FileOutputStream(f, true);
            fos.write(line.getBytes("UTF-8"));
            fos.close();
        } catch (Throwable ignored) {
        }
    }
}