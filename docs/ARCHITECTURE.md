# 技术文档：Philot Online 联机模块

版本：0.1.16（独立联机模块）
许可：GPL-3.0（代码）；游戏包与游戏内容不在许可范围内

---

## 1. 目标与范围

在 Phigros 内提供一个**非官方、非商用**的多人联机层：

- 四位房间码；房间码 = MCTier 大厅名 = 邀请链接 `name=`
- MCTier（EasyTier）提供虚拟局域网；游戏房间是进程内普通 TCP
- 大厅：成员卡片、人数 2–8、密码、候选谱池（最多 16 首）
- 流程：准备 → 房主开始 → 选曲确认 → 倒计时 → 对局 → 结算 → 回大厅
- 灵动岛：对局/选歌时把联机层收成顶部胶囊，显示房间码与人数

不包含：游戏 APK、游戏资源、改包、账号数据。

---

## 2. 总体架构

```
┌─────────────────────────────┐
│ Philot App（工具外壳）       │
│  - 首页 / 免root安装入口     │
│  - NPatch 注入（本地执行）   │
└──────────────┬──────────────┘
               │ 注入 / 模块安装
┌──────────────▼──────────────┐
│ Phigros 进程                 │
│  - LSPosed/NPatch 载入模块   │
│  - online.cpp（本仓库）      │
│     · IL2CPP hooks           │
│     · TCP 房间 20616         │
│     · UDP 发现 27184         │
│     · Unity UI（大厅/岛）    │
└──────────────┬──────────────┘
               │ Intent / 剪贴板
┌──────────────▼──────────────┐
│ MCTier（EasyTier）           │
│  - 虚拟局域网 / 大厅 / 聊天  │
│  - 仅通过 mctier://join 交互 │
└─────────────────────────────┘
```

### 2.1 组件职责

| 组件 | 职责 |
|---|---|
| `injector/` | 免 root 注入器：选包、NPatch Patch、安装；Manifest 补丁 |
| `module/online.cpp` | 房间、协议、状态机、大厅/岛 UI、MCTier 邀请 |
| MCTier | 提供 `10.x` 虚拟 IP 的局域网；不参与游戏协议 |
| Philot App | 工具外壳、主题、日志；不参与对局网络 |

---

## 3. 运行流程

### 3.1 注入

1. 用户在 Philot「免root安装」选择原厂 Phigros APK。
2. NPatch 在本地把 Philot 作为模块嵌入，生成独立包名副本（如 `.philot`）。
3. 安装后启动游戏，模块在进程内初始化（`onlineInstall`）。

### 3.2 建房（房主）

1. 联机模式 → 创建房间。
2. 生成四位 `g_roomCode`（仅新建房生成；房内重复创建复用）。
3. 绑定 `0.0.0.0:20616`，启动 TCP/UDP 线程。
4. 复制内容：MCTier 邀请 + 本机所有 `IP:端口`。
5. 用 `mctier://join?...name=<code>` 打开 MCTier，加入/创建同名大厅。
6. 大厅显示房间码、人数、密码、候选池。

### 3.3 加入（客户端）

1. 加入房间：可手输 4 位码，或粘贴 `IP:端口`。
2. 4 位码：先在发现列表匹配；找不到则生成同码 MCTier 邀请并打开 MCTier。
3. 连上 TCP 后发送 `HELLO`；房主校验密码/人数，回 `WELCOME`。
4. 客户端收到 `JOIN` 快照（名字、RKS、ready），进入大厅。

### 3.4 准备与开始

- 大厅：`LRDY <0|1>`，幂等；房主本地 apply 后广播。
- 房主开始条件：人数 ≥2、候选池非空、全员 ready。
- 房主广播 `START` → `PICK`；双方进入选曲确认。
- 选曲弹窗显示谱面，双方点「确认」→ `READY`。
- 全员确认：房主广播 `COUNT`，双方同时 5 秒倒计时。
- 对局：`LIVE` 上报分数；`FIN` 完成；结算 `CONFIRM`。

### 3.5 生命周期

| 事件 | 行为 |
|---|---|
| 对局中关闭联机 UI | 收成灵动岛；不强制跳转，玩家自行用游戏暂停返回 |
| 结算关闭 | 回房间页（`LOBBY`） |
| 客户端掉线 | 客户端标记重连，用上次 host/port 自动重试；房主保留 `LOBBY` 等回 |
| 房主关房 | 广播 `BYE`；客户端收起联机层回选歌 |
| 本轮结束 | 回大厅，可重新选曲 |

---

## 4. 网络协议

### 4.1 端口

- TCP `20616`：房间连接与所有游戏消息
- UDP `27184`：局域网发现广播（`255.255.255.255` + 各网卡 `x.x.x.255`）

### 4.2 编码

UTF-8 行文本，`\t` 分隔；每条消息一行。

### 4.3 消息

客户端 → 房主：

```
HELLO\t<name>\t<rks>\t<pass>
LRDY\t<0|1>
READY
POOL\t<songId>\t<level>
MAX\t<2..8>
LIVE\t<score>\t<acc>\t...
FIN\t...
CONFIRM
```

房主 → 客户端：

```
WELCOME\t<slot>\t<hostName>\t<rks>\t<max>
JOIN\t<slot>\t<name>\t<rks>\t<ready>
LEFT\t<slot>
EV\t<slot>\t<action>
START\t<picker>
PICK\t<songId>\t<level>
COUNT
LOBBY
BYE
FULL / BADPASS / BUSY
```

### 4.4 状态机

```
CLOSED → MENU → HOSTING/JOINING → LOBBY
LOBBY → PICK → COUNTDOWN → PLAYING → RESULT → LOBBY
任意 → CLOSED（关房/回选歌）
```

### 4.5 发现包

```
PHILOT1\t<port>\t<hostName>\t<roomCode>
```

客户端按 `roomCode` 匹配；定向广播用于 MCTier 子网。

---

## 5. MCTier 集成

- 邀请格式：
  `mctier://join?v=3&name=<code>&secret=&node=tcp://...&signal=wss://...`
- 房间码写死为大厅名：建房生成后不再变；新建房才换。
- 复制内容 = 邀请链接 + 本机 `IP:端口` 列表。
- 加入方优先选 `10.x`（排除 `10.0.2.*`）的虚拟 IP。
- MCTier 没有公开的“创建/退出/聊天”API；只能通过 Intent 打开邀请，退出需用户手动。

---

## 6. UI

### 6.1 大厅

- 顶部：房间、MULTI ROOM、房间码、密码、人数 `n/max`、增减
- 左：成员列表（槽位、名字、RKS、状态点；自己强调条）
- 右：候选谱池（4 列 × 4 行，最多 16 首）
- 底：准备 / 开始 / 离开

### 6.2 灵动岛

- 顶部居中胶囊：`<code>  n/max` + 强调点
- 对局/选歌收起时显示；点击展开大厅
- 复用宿主 mini 窗口对象，避免重建导致 Unity 崩溃

### 6.3 过渡

- 大厅出现：CanvasGroup 150ms 淡入
- 主题切换（工具外壳）：120ms 淡出 → rebuild → 180ms 淡入

---

## 7. 宿主接口

`online.cpp` 依赖宿主提供：

- `mod.h`：配置、`T()` 翻译、`LOG`、`nativeToast`、UI 颜色
- `unity.h`：`newUI/place/image/mkText/mkButton/onClick/setText`、CanvasGroup
- `il2cpp.h`：`findClass/findMethod/fieldOffset/hookMethod/invokeSafe`
- `jni_lite.h`：`jniEnv/jniActivity/Intent/Uri/剪贴板`

关键 hook：

- `SongSelector.NormalStart`：联机大厅收起时，按游玩 = 加入当前谱面
- `StatsFrameController.Start`：读账号名
- `UnityPlayerActivity.onResume`（可选）：回前台恢复
- `Pause.BackToChapterSelect`：暂停返回（可选）

集成时把 `online.cpp` 放入宿主 cpp 工程，提供上述头文件与构建入口。

---

## 8. 构建

- NDK r27c，C++17
- `module/build_native.ps1 -Src <cpp> -Ndk <NDK> -Out <out>`
- 注入器：JDK 17/21 + Android build-tools + smali 2.5.2 + NPatch CLI
- `injector/build.py` 读取原始 Philot APK 与签名证书；公开仓库不含二者
- 证书通过环境变量：`PHILOT_KEYSTORE`、`PHILOT_KEYSTORE_PASS`、`PHILOT_KEY_ALIAS`

---

## 9. 已知限制

1. MCTier 无退出/聊天 API：无法程序化清理大厅；退出需手动。
2. 自动回选歌依赖游戏内部方法，版本升级可能失效。
3. 发现包可能被虚拟网卡丢弃，需剪贴板 IP 兜底。
4. 代码为 GPL-3.0；官方游戏包/内容不可商用；第三方按各自许可证。
5. 改包/重签名可能影响云存档与排行榜。

---

## 10. 安全与隐私

- 仓库不含账号、token、openid、设备标识、证书、游戏包。
- 密码为局域网内明文比对，仅防误入，不是强安全。
- 仅限自行修改、私下小范围使用；禁止发布改包或在官方社区提及。
