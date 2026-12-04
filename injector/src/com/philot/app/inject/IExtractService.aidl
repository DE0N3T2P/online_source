package com.philot.app.inject;

// 由 Shizuku 以 shell 身份启动的提取服务。
// 注意：destroy() 的事务码必须是 16777114（Shizuku 保留）。
interface IExtractService {
    void destroy() = 16777114;

    // 返回 pm path 里的 APK 绝对路径（base + splits）
    String[] listApkPaths(String pkg) = 1;

    // 读取 path 的 [offset, offset+size) 字节；EOF 返回空数组
    byte[] readChunk(String path, long offset, int size) = 2;
}
