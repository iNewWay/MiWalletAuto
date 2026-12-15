package com.newv.miwalletauto;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;

/**
 * 用 root 把别的 App（小米钱包）私有目录里的文件搬到本 App 私有目录。
 * 直接 su -c cat 拿 stdout 在部分机型上会被拦成空串，改成让 root 自己写文件，App 再本读。
 */
class SuCopy {

    static String pull(Context ctx, String srcPath, String dstName) {
        try {
            File dst = new File(ctx.getFilesDir(), dstName);
            File sh = new File(ctx.getCacheDir(), "mwa_pull.sh");
            String script = "/system/bin/cat " + srcPath + " > " + dst.getAbsolutePath() + " 2> "
                    + dst.getAbsolutePath() + ".err\n"
                    + "/system/bin/chmod 644 " + dst.getAbsolutePath() + " 2>/dev/null\n"
                    + "/system/bin/id > " + dst.getAbsolutePath() + ".id 2>&1\n";
            FileOutputStream fo = new FileOutputStream(sh);
            fo.write(script.getBytes("UTF-8"));
            fo.close();
            try {
                sh.setReadable(true, false);
            } catch (Throwable ignored) {
            }
            Process p = Runtime.getRuntime().exec(
                    new String[]{"/system/bin/su", "-M", "-c", "sh " + sh.getAbsolutePath()});
            p.waitFor();
            if (!dst.exists() || dst.length() == 0) {
                // 有的 root 实现不支持 -M，退回普通 way
                Process p2 = Runtime.getRuntime().exec(
                        new String[]{"/system/bin/su", "-c", "sh " + sh.getAbsolutePath()});
                p2.waitFor();
            }
            if (!dst.exists()) return null;
            StringBuilder sb = new StringBuilder();
            BufferedReader br = new BufferedReader(new InputStreamReader(new FileInputStream(dst), "UTF-8"));
            String line;
            boolean first = true;
            while ((line = br.readLine()) != null) {
                if (!first) sb.append('\n');
                sb.append(line);
                first = false;
            }
            br.close();
            return sb.toString();
        } catch (Throwable t) {
            return null;
        }
    }
}