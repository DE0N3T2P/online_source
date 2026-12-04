package com.philot.app.inject;

import android.content.Context;
import android.os.RemoteException;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.List;

/**
 * Shizuku UserService：由 Shizuku 以 shell 身份加载，负责读取已安装应用的 APK。
 * 类必须实现 AIDL Stub；构造函数要同时保留无参和 Context 版本。
 */
public class ExtractService extends IExtractService.Stub {

    public ExtractService() {
    }

    public ExtractService(Context context) {
    }

    @Override
    public void destroy() {
        // Shizuku 在 v13+ 会调用这个保留事务；结束进程
        System.exit(0);
    }

    @Override
    public String[] listApkPaths(String pkg) throws RemoteException {
        List<String> out = new ArrayList<>();
        try {
            Process p = Runtime.getRuntime().exec(new String[]{"/system/bin/pm", "path", pkg});
            BufferedReader reader = new BufferedReader(new InputStreamReader(p.getInputStream(), "UTF-8"));
            String line;
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (line.startsWith("package:")) {
                    out.add(line.substring("package:".length()));
                }
            }
            p.waitFor();
        } catch (Throwable ignored) {
        }
        return out.toArray(new String[0]);
    }

    @Override
    public byte[] readChunk(String path, long offset, int size) throws RemoteException {
        if (size <= 0 || size > (1 << 20)) size = 256 * 1024;
        try (RandomAccessFile raf = new RandomAccessFile(path, "r")) {
            long len = raf.length();
            if (offset < 0 || offset >= len) return new byte[0];
            int want = (int) Math.min((long) size, len - offset);
            byte[] buf = new byte[want];
            raf.seek(offset);
            int read = 0;
            while (read < want) {
                int n = raf.read(buf, read, want - read);
                if (n < 0) break;
                read += n;
            }
            if (read == want) return buf;
            byte[] trimmed = new byte[read];
            System.arraycopy(buf, 0, trimmed, 0, read);
            return trimmed;
        } catch (Throwable t) {
            return new byte[0];
        }
    }
}
