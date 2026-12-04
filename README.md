# Philot Online（独立联机模块）

一个面向 Phigros 的**非官方、非商用**联机模块：房间码、MCTier 虚拟局域网、选曲池、
准备/确认、结算与灵动岛悬浮窗。

> 本项目与鸽游（Pigeon Games）无关联。不包含任何游戏 APK、游戏资源或改包。

## 许可

- 本项目**禁止商用**。
- 使用、修改、分发本项目（或其衍生作品）必须**公开源代码**，并以**相同许可**发布。
- 建议许可证：**CC BY-NC-SA 4.0**（SPDX: `CC-BY-NC-SA-4.0`），详见 `LICENSE.md`。
- 这不是 OSI 定义的开源许可证；它是“源码公开 + 非商用 + 相同方式共享”。

第三方组件遵循各自许可证，见 `NOTICE.md`。其中 NPatch 为 GPLv3，不能对其附加非商用限制；
本项目只在自己的代码上适用非商用条款。

## 目录

- `module/online.cpp` —— 联机模块主实现（TCP 房间、协议、UI、MCTier 邀请）
- `module/build_native.ps1` —— NDK 构建脚本
- `injector/` —— 免 root 注入器（Java + 打包脚本 + Manifest 补丁）
- `docs/PROTOCOL.md` —— 房间协议
- `docs/KNOWN-ISSUES.md` —— 已知问题（含深色切换后免root入口消失）

## 依赖说明

`module/online.cpp` 不是独立可编译工程：它依赖宿主框架的 `mod.h`、`unity.h`、IL2CPP/JNI
辅助层（`il2cpp_*`、`jni_lite`）。本仓库不包含这些宿主头文件，请把它当作**模块源码/补丁参考**，
集成到你自己的宿主工程中。所需宿主接口在源码中有清晰调用点。

## 构建

需要：

- JDK 17/21、Android SDK build-tools（apksigner/zipalign）
- Android NDK r27c
- 可选：smali/baksmali 2.5.2、NPatch CLI

联机模块：

```powershell
powershell -ExecutionPolicy Bypass -File module/build_native.ps1 `
  -Src <模块 cpp 目录> -Ndk <NDK> -Out <输出目录>
```

注入器：

```powershell
python injector/build.py
```

`build.py` 默认读取本地原始 Philot APK 与证书；公开仓库不包含这些文件，请自行准备并修改路径。

## 使用边界

- 仅限自行修改、私下小范围使用，风险自担。
- 禁止发布或分发任何改包；禁止在官方账号、群聊、频道提及。
- 改包与重签名可能导致云存档、排行榜无法识别，并可能违反用户协议。
