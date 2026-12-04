# 房间协议（摘要）

传输：TCP，默认端口 `20616`；局域网发现：UDP `27184`。

消息为 UTF-8 行文本，`\t` 分隔。

## 客户端 → 房主

- `HELLO\t<name>\t<rks>\t<pass>` 加入
- `LRDY\t<0|1>` 大厅准备/取消
- `READY` 选曲确认
- `POOL\t<songId>\t<level>` 加入候选池（房主）
- `MAX\t<2..8>` 人数
- `LIVE\t<score>\t<acc>\t<...>` 对局分数
- `FIN\t...` 完成
- `CONFIRM` 结算确认

## 房主 → 客户端

- `WELCOME\t<slot>\t<hostName>\t<rks>\t<max>`
- `JOIN\t<slot>\t<name>\t<rks>\t<ready>`
- `LEFT\t<slot>`
- `EV\t<slot>\t<action>` 动作广播（LRDY/POOL/MAX/...）
- `START\t<picker>` 进入选曲/确认阶段
- `PICK\t<songId>\t<level>` 选定谱面
- `COUNT` 开始倒计时
- `LOBBY` 回大厅
- `BYE` 房主关房
- `FULL` / `BADPASS` / `BUSY` 拒绝

## 房间码

四位数字，建房时生成；MCTier 邀请的 `name=` 使用同一值。
大厅号、房间码、邀请链接必须同源。
