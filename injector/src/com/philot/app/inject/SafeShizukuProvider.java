package com.philot.app.inject;

import rikka.shizuku.ShizukuProvider;

/**
 * Shizuku 的 Provider 会在应用启动时被系统实例化；原实现里的 Sui.init 走隐藏 API，
 * 部分机型可能抛出未被捕获的异常。这里兜一层，绝不让 Shizuku 拖垮 Philot。
 */
public class SafeShizukuProvider extends ShizukuProvider {

    @Override
    public boolean onCreate() {
        try {
            return super.onCreate();
        } catch (Throwable ignored) {
            return true;
        }
    }
}
