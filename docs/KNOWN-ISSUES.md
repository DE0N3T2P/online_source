# 已知问题

## 1. 切换深色/浅色后，首页「免root安装」入口消失

**现象**

- 打开 Philot，首页动作行有「免root安装」
- 点右上角切换深色/浅色
- 首页重建后，「免root安装」按钮消失，只剩「刷新状态 / 打开 Phigros」

**复现**

1. 启动 Philot，确认首页有「免root安装」
2. 切换深色/浅色主题
3. 返回首页观察

**原因**

- `Entry.attach()` 只在 `MainActivity.onCreate` 时执行一次，运行时把按钮插进首页动作行
- `toggleTheme()` 会调用 `buildUi()` 重建整棵视图树
- 重建后，运行时插入的按钮随之丢失；`Entry.attach()` 不会再次执行

**现状**

- 未修复，按项目要求**不通过新增 hook 规避**
- 临时办法：重启 Philot，`onCreate` 会重新注入入口

**正确修复方向（非 hook）**

- 在 app 层的 `MainActivity.buildUi()` 重建完成后，直接调用一次 `Entry.attach(this)`
- 或在 `HomePage` 构建动作行时，把入口作为页面自身的一部分创建，而不是由外部运行时插入
- 这属于 app 外壳改动，不需要 hook

---

## 2. MCTier 没有退出/聊天 API

- 只能通过 `mctier://join` 打开邀请；无法程序化退出大厅、清理 MCTier
- 全部玩家下线后，MCTier 大厅需要手动退出

## 3. 虚拟局域网发现可能被丢弃

- 部分 MCTier/EasyTier 配置不转发 `255.255.255.255`，已补定向广播 `x.x.x.255`
- 仍失败时用剪贴板里的 `IP:端口` 直连兜底

## 4. 自动返回全部歌曲依赖游戏内部方法

- `Pause.BackToChapterSelect` 等入口可能随游戏版本变化失效
- 当前策略：对局中关闭只收进灵动岛，由玩家自行用游戏暂停返回
