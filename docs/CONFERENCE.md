# PhiMC Conference — 大会版（1.21.1 试验版）

这是第三种独立发行形式 `phimcconference`，不需要安装完整版或打歌版，也不能与其中任何一个同时安装。
大会版复用原来的打歌引擎、谱面库、在线 Phira 检索以及资源包。它不注册原完整版的生存物品、商店或战利品，也不发放生存奖励。

## 安装

- Minecraft Java Edition 1.21.1、Java 21、Fabric Loader + 对应 Fabric API。
- **服务端及所有要参赛、控制或观看大会的客户端** 都装 `phimcconference-1.21.1.jar`。
- 删除同实例中的 `phimc-*.jar` 与 `phimcplayer-*.jar`（三个版本互斥）。
- 首发只支持 1.21.1；原来的两个版本仍保留多版本构建。旧 Windows 安装器仍只负责旧两个版本，建议手动把大会 JAR 放入 mods。
- 曲库继续位于 `config/phimc/songs/`。参赛者提前准备同一谱面包。

## 搭建会场

在创造栏的「PhiMC 大会设施」获取：

- **大会 LED 屏幕**（`/give @s phimcstage:screen`）：按统一朝向拼成无缺口矩形，范围 1×1 到 16×9。一次绑定整个连通矩形。画面按 16:9 等比例缩放，长宽不符时留黑边。
- **舞台空间音响**（`/give @s phimcstage:speaker`）：朝向观众放置，可放多台、可独立调节增益。衰减范围 64 格，并有前后方向性、双声道声像、多音响叠加、墙体射线衰减。它是游戏近似，不模拟真实房间反射、低频驻波、传播延迟或 HRTF。

示例：裁判先执行 `/phimcstage create hall-a`，然后站在屏幕前 6 格以内，对准其中一个屏幕方块执行 `/phimcstage bind hall-a`。
同样的方法将每台音响绑到 `hall-a`。对准音响执行 `/phimcstage gain 1.2` 调节音量（0~2）。

`F8` 打开场馆控制台。管理员可点「导演台」，完成频道创建、绑定、指定选手、轮次和增益控制；所有操作仍由服务器执行权限检查。
移动、拆除或更改拼接屏布局后需重新绑定；过往绑定不会自动重新划分。

## 直播

1. 裁判执行 `/phimcstage source hall-a PlayerName`。
2. 选手在 F8 控制台主动开启「直播共享」。默认关闭，断开服务器后自动回到关闭。
3. 选手按 V 打开曲库、开始游玩。只有进入 PhiMC 的 PlayScreen 时才会传输画面，离开或关闭共享后清屏；游玩中按 F9 随时断流。
4. 观众靠近大屏幕即观看，进入音响范围才有声音；F8 可自行静音。

画面是实际打歌界面帧缓冲（480×270、有损 JPEG，自适应压缩，上限 10 FPS 和 27 KB/帧）；没有在服务器重新解析谱面，也不会上传整个谱包。
音乐由当前会话解码后的 PCM 读取（24 kHz 单声道），观众客户端混音成空间立体声。音乐通过服务器转发，所以观众不需要下载该谱面。首版不包含资源包打击音的实时混音；观众听到的是歌曲音乐，不是整台电脑的录音。图像和音频采用有界缓冲并在会话结束时丢弃，不写媒体录像。场馆属于公开舞台，未经允许不得直播他人的作品。

## 赛事

- `/phimcstage create hall-b` 可创建另一独立场馆；最多 16 个场馆，每个场馆最多 32 名报名玩家。
- `/phimcstage join hall-a` 或 F8 选择场馆报名。
- 先在曲库打开放置好的比赛谱面。控制台「复制当前谱面 ID」复制最近或当前游玩谱面的精确 ID。
- `/phimcstage round hall-a <谱面ID>` 设定比赛谱面。
- `/phimcstage start hall-a` 开启由服务器 tick 驱动的 10 秒倒计时，结束后向报名且已连接的选手发开始指令。缺少本地谱面、忙于其他曲目或加载失败的玩家不开始，并收到提示。
- 完成谱面后成绩上报同一频道同一轮次；结果仅可提交一次，自动游玩不计入。本轮排行榜显示在 F8。
- `/phimcstage board hall-a` 显示本轮完整成绩；`/phimcstage end hall-a` 结束轮次，`/phimcstage history hall-a` 查看最近 12 轮已结束成绩。频道、方块绑定、已结束历史写入世界存档，在线源、进行中的轮次和报名为运行时状态。
- 不同裁判可同时管理不同场馆；所有管理命令当前要求 OP 权限，尚无细粒度裁判角色/场馆 ACL。

**公平性限制**：这不是正式防作弊赛事系统。排行榜为客户端上报成绩，服务端检查来源、轮次、谱面 ID、重复提交和基础数值范围，但没有验证操作回放、谱面内容哈希或成绩签名。各客户端加载谱面/音乐的时间不同，不能保证共享判定线时钟达到毫秒级同步。建议正式比赛使用裁判确认与原始录像核验。

## 构建与测试

按仓库原有 JDK 25 / Gradle 9.8.2 / Stonecutter 方式构建，目标为 Java 21：

```sh
cd mod
gradle :1.21.1:conferenceDist
# mod/dist/phimcconference-1.21.1.jar
gradle :1.21.1:build
# 同时保留完整版、打歌版和独立大会版
gradle :1.21.1:conferenceGameTestJar
# 单独测试包，仅供 Fabric GameTest；不与生产大会 jar 一起安装
```

独立测试：`tools/conference/StageMathTest.java`、`ConferenceAudioTest.java`、`StageWireTest.java`。
测试服使用 Fabric 官方 GameTest 入口和 `-Dfabric-api.gametest`，检验矩形拼接、NBT 持久化、音响绑定、L 形拒绝和场馆隔离。
本次 1.21.1 测试结果：
- `:1.21.1:build` 成功，三种 JAR 均产出。
- 独立数学、PCM 音频抽取、JPEG/数据包边界测试通过。
- 在实际 Minecraft 1.21.1 Fabric GameTest 测试服运行三个测试：**3/3 通过**。
- 测试需要单独安装 Fabric GameTest API v1（Gradle 的 Fabric API 开发依赖已包含该模块；普通发行 Fabric API JAR 未必内嵌）。

客户端真实画面、实际听感、不同电脑上的多玩家同步和压力仍需真机验证。
