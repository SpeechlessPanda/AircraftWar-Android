# AircraftWar2026


一款用 Java 和 Android Framework 原生 API 实现的竖屏飞机大战。

玩家拖动屏幕底部控制英雄机，自动射击；击毁敌机得分，拾取补给强化火力或回血，撞机即死。三档难度各自独立的敌机强度、成长曲线与补给掉落率，成绩按难度分别记录到排行榜。

## 环境要求

| 项 | 要求 |
|---|---|
| Android Studio | 任意自带 AGP 8.10.1 支持的版本（Ladybug 及以上） |
| Android SDK | compileSdk 35，需安装 Android 15（API 35）平台 |
| 运行设备 | Android 11（API 30）及以上的真机或模拟器 |
| JDK | **不需要单独安装**。Gradle 9.2.1 可以直接跑在 Android Studio 自带的 JBR 上 |

**用 Android Studio 打开本目录即可，不需要改任何 JDK 设置。** Studio 默认的 Gradle JDK 就是它自带的运行时，Gradle 9.2.1 已经支持它。

如果你习惯用命令行：

```bash
./gradlew assembleDebug        # Linux / macOS
gradlew.bat assembleDebug      # Windows cmd / PowerShell
```

**不要**在 `gradle.properties` 里写 `org.gradle.java.home`。那是本机路径，提交上去会让别人构建失败。确实需要指定 JDK 时，写到自己的 `~/.gradle/gradle.properties` 里。

`local.properties`（指向本机 SDK 路径）由 Android Studio 首次打开时自动生成，已在 `.gitignore` 中，**不要提交**。

## 开始

**最快路径**：Android Studio 里 `Open` 本目录 → 等 Gradle 同步完成 → Run `app`。

命令行：

```bash
./gradlew assembleDebug          # 产物：app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest      # 单元测试（71 个用例）
```

装到设备或模拟器（`adb` 在 Android SDK 的 `platform-tools` 目录）：

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n edu.hitsz.aircraftwar/edu.hitsz.MainActivity
```

### 修改 Gradle / AGP 版本时注意

当前组合是 **Gradle 9.2.1 + AGP 8.10.1**。这个组合是刻意选的：它能在 Android Studio 自带的 JBR（目前是 25）上直接跑，所以协作者不需要装 JDK。

改版本前注意两点：

1. `gradle/wrapper/gradle-wrapper.properties` 的发行包地址指向腾讯云镜像（国内直连 `services.gradle.org` 常超时）。改回官方地址时，`distributionSha256Sum` 必须同步更新，否则 wrapper 会拒绝启动。
2. 降回 Gradle 8.x 会让 Studio 的默认 JBR 失效，构建在配置阶段报 `Could not create task` 这类完全看不出原因的错。真要降，必须让每个人自行指定 JDK 17–23。

## 代码结构

```
app/src/main/java/edu/hitsz/
├── MainActivity.java          游戏页 / 排行榜页宿主（Controller）
├── aircraft/                  英雄机、普通敌机、三类精英敌机、Boss
├── application/               游戏引擎与规则
│   ├── Game.java              纯逻辑引擎：tick() 推进一帧，不含任何 Android/UI 代码
│   ├── EasyGame / NormalGame / HardGame   三档难度（模板方法）
│   ├── GameFactory.java       按难度创建（工厂方法）
│   ├── Achievement*.java      成就定义与解锁记录
│   └── GameEvent.java         事件枚举：命中 / 道具 / Boss / 结束，供 View 出声
├── basic/                     飞行对象基类、逻辑世界尺寸 World
├── bullet/                    英雄子弹、敌机子弹
├── dao/                       排行榜记录、SQLite 与文本持久化、DAO 工厂
├── factory/                   敌机与道具工厂
├── music/                     音频实现：MySoundPool（音效）+ MyMediaPlayer（BGM）
├── platform/                  Android 实现：图片解码、用户名存储
├── prop/                      补给道具、炸弹/冻结的观察者
├── render/                    Sprite / SpriteLoader 接缝
├── strategy/                  直射、扇射、环射、不射击（策略模式）
└── ui/                        BaseGame（SurfaceView）、DifficultyActivity（首页）、排行榜页
app/src/main/res/
├── drawable-nodpi/            16 张游戏图
├── raw/                       6 个音频
├── layout/                    activity_difficulty / view_leaderboard / item_leaderboard 等 7 个布局
└── values/                    strings.xml
```

## 改代码前必须知道的四件事

**1. 游戏逻辑必须留在 `application/Game.java` 里，不要下沉到 UI。**

`Game` 不依赖任何 Android 类，因此可以在 JVM 里直接跑单元测试（`app/src/test` 里有 71 个用例覆盖它）。渲染在 `ui/BaseGame`，触摸与每帧节拍经 `BaseGame.Host` 交给 `MainActivity`（Controller），由它调 `Game.tick()` / `moveHeroTo()`；新增玩法逻辑放 `Game`，新增视觉效果放 `BaseGame`。

**2. 逻辑坐标宽度固定 512，高度随屏幕比例伸缩，不要写死屏幕像素。**

`basic/World` 定义逻辑世界尺寸：宽度永远是 `512`，高度由 `World.fitToScreen()` 按屏幕宽高比算出——2:3 的屏幕上仍是 768，20:9 的长屏手机上会变成 1138，画面因此正好填满屏幕、不留黑边。`ui/BaseGame` 在 `surfaceChanged` 里只按宽度计算缩放，绘制时套变换并用 `clipRect` 限制在世界范围内，触摸时反向解算。任何位置、速度、碰撞尺寸都用逻辑坐标，换设备才不会跑偏。

**为什么只让高度变**：宽度决定横向视野，也就是能左右机动、能提前看到多少敌机的范围。宽度随屏幕变化，不同设备上的难度就不一致了；而高度只影响「敌机从顶部落到玩家面前要飞多久」，属于可以随屏幕伸缩的难度旋钮。

两个配套约束：`World.fitToScreen()` 必须在创建 `Game` **之前**调用（英雄机初始位置、敌机出界判定在构造时就用到了高度）；背景按 `World.BACKGROUND_TILE_HEIGHT`（= 768，与背景图实际像素高度一致）平铺，**不要**用世界高度去拉伸背景图，否则长屏上背景会纵向变形。

**3. 图片必须放 `res/drawable-nodpi`，且解码时 `inScaled=false`。**

这些素材是按 512×768 逻辑世界设计的像素图。放进 `drawable` / `drawable-hdpi` 等带密度的目录会被系统按屏幕密度放大（实测 hero 100×83 会变成 263×218），逻辑坐标写死的碰撞盒会整体错位。`WorldTest` 会守住这条，别为了让测试变绿而改断言。

**4. 游戏逻辑跑在绘制线程里，主线程只碰 View。**

`ui/BaseGame` 是 `SurfaceView`，`run()` 里每帧「先 `Game.tick()` 再 `lockCanvas` 绘制」。因此游戏结束回调来自绘制线程，`MainActivity.onGameOver` 必须 `mainHandler.post(...)` 回主线程后再切页。`surfaceDestroyed` 会 `join` 等待线程真正退出——只置标志位不等，退出后仍有线程持有 Surface，再进入会黑屏或闪退。

## 测试

```bash
./gradlew testDebugUnitTest
```

142 个 JUnit 5 用例，覆盖飞行器、射击策略、敌机与道具工厂、观察者效果、DAO、难度模板、难度成长、计分与成就、排行榜行映射、玩家名清洗、引擎的帧契约（`GameTickTest`）与逻辑世界契约（`WorldTest`），以及网络层：分片合并与 Top 100 截断、上传冲突重试、断网降级、特殊挑战次数与种子确定性。

View 层另有一组 instrumentation 用例（`app/src/androidTest/java/edu/hitsz/ui/NetworkUiInstrumentedTest.java`），
跑在真实设备/模拟器上，校验布局 inflate、控件绑定、标签切换与次数文案：

```bash
./gradlew connectedDebugAndroidTest   # 需要已连接的设备
```

这里没用 Robolectric：本工程单测是 JUnit 5，而 Robolectric 4.x 只支持 JUnit 4 runner，
混用会破坏既有用例。`android.useAndroidX=true` 仅为 `androidTestImplementation` 的
`androidx.test.*` 服务；主 APK 里没有任何 AndroidX 类（可用 `unzip -p … classes*.dex | grep -c androidx` 核验）。

**写新测试注意**：Android 单元测试的编译期 bootclasspath 是 `android.jar`，里面**没有** `java.awt` 和 `javax.imageio`。需要读图片尺寸时用 `support/TestAssets`（直接解析 PNG / JPEG 文件结构），不要 `import javax.imageio`，否则编译直接失败。图片表的初始化由 `TestAssetsExtension` 通过 JUnit 5 自动扩展完成，新测试类不必自己调 `ImageManager.init`。

游戏引擎的测试钩子是包内可见的（如 `enemyAircraftsForTest()`），只在 `edu.hitsz.application` 包里的测试能用，不要在业务代码里调用。

## 音频说明

音效走 `SoundPool`，背景音乐走 `MediaPlayer`。任何一次加载或播放失败只写日志、不抛异常——音频不可用不应让游戏崩溃。模拟器以 `-no-audio` 启动或系统静音时听不到声音，属正常现象，不影响游戏逻辑。

**谁调音频**：按课程 PPT 4.3.2，由 `ui/BaseGame` 调用 `music.MySoundPool` / `music.MyMediaPlayer`。Model 不碰音频，只在 `GameEvent` 里记录“这一帧发生了什么”（命中、吃道具、Boss 出场、阵亡），View 每帧取走后翻译成声音——声音属于输出，和画图一样归 View。

## 排行榜存储

排行榜数据存放在应用私有目录 `databases/rank.db`（SQLite），单表 `rank`，列为 `_id / name / score / time / difficulty`。三档难度共用一张表，靠 `difficulty` 列隔离；`(difficulty, score DESC)` 上有索引，排序由 SQL 的 `ORDER BY` 完成，不再把全表读进内存。卸载应用会一并清除。

数据库层三个类：

| 类 | 职责 |
|---|---|
| `dao/RankDbHelper` | `SQLiteOpenHelper` 单例，`onCreate` 建表与索引，`onUpgrade` 重建表 |
| `dao/SqliteScoreRecordDao` | `ScoreRecordDao` 的 SQLite 实现：`insert` / `query` / `delete`，按名次删除用 `1 OFFSET n` 直达目标行 |
| `dao/ScoreRecordDaoFactory` | 存储接缝：界面层 `install(context)` 之后返回 SQLite 实现；未安装时回落到文本文件实现 |

`MainActivity.onCreate` 里调用 `ScoreRecordDaoFactory.install(this)`，因此应用运行时写的是 SQLite；JVM 单测不安装 Context，`Game` 拿到的仍是 `FileScoreRecordDao`——`android.database` 在本地单测里只有抛异常的桩，无法真正执行 SQL。两种实现共用同一个 `ScoreRecordDao` 接口，所以 `Game` 与排行榜页面都不知道自己在用哪种介质。

排行榜页支持两项操作：`ListView` + `BaseAdapter` 展示（第一名金色高亮）、行末 `×` 按名次删除。

**不能手工添加记录**：成绩只能由一局真实对局产生。手工写分会让排行榜失去意义，
也容易被用来刷榜。

设备侧验证方式（本机截图与导出的数据库不入库，已在 `.gitignore` 忽略 `evidence/`）：

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n edu.hitsz.aircraftwar/edu.hitsz.ui.DifficultyActivity
# 选难度 → 阵亡进榜（成绩只来自真实对局）
adb exec-out run-as edu.hitsz.aircraftwar cat databases/rank.db > rank.db
sqlite3 rank.db "select _id,name,score,time,difficulty from rank order by score desc"
```

导出的 `rank.db` 应能查到上述写入的记录；`adb shell am force-stop` 后重新进入排行榜，记录仍在。

## 全服排行榜与特殊挑战

两个功能共用同一套极简网络层，服务端是公开仓库
[`aircraftwar_network`](https://gitee.com/SpeechlessPanda/aircraftwar_network)。

| 包 | 职责 |
|---|---|
| `net/HttpTransport` + `net/UrlConnectionTransport` | 唯一的 HTTP 接缝，测试里可替换成内存实现 |
| `net/LeaderboardService` | 读榜、上传总榜、读写特殊挑战与次数；冲突重试与降级都在这一层 |
| `net/Shard` / `net/GlobalLeaderboard` | 分片模型与「并集再截断」的前 100 名合并 |
| `net/PlayerKey` | 玩家名哈希与分片归属，保证同名玩家落到同一分片 |
| `platform/LocalBestScores` / `platform/ChallengeStore` | 本机成绩与挑战次数，落在 `SharedPreferences` |
| `application/ChallengeRules` | 次数、按钮文案、合并规则；纯函数，单测逐条钉住 |
| `ui/OnlineLeaderboardActivity` / `ui/ChallengeActivity` | 两块页面的 Controller |

**总榜**：`DifficultyActivity` 顶部「全服排行榜」进入，三档难度分标签查看前 100 名，
当前玩家高亮并在顶部显示「你的排名：第 N 名，X 分」。结算页也有「查看全服总榜」，
会直接定位到本局难度。

**用户名与改名**：设置框有「确定」与「返回」，确定才保存，返回等同取消。改名会同步改写
本机三档难度的历史记录，并把云端三模式总榜与各挑战分片里的键和名字一起换掉——一个客户端
只有一个用户，改名后旧名字不应再出现在任何榜上。云端失败只影响同步，本机已改好，下次联网重试。

**特殊挑战**：`DifficultyActivity` 顶部「特殊挑战」进入。挑战**按次发布**，不按天——
同一天可以有好几个，标识是发布时刻的时间戳（`challenges/<id>.json`）。每次发布的
种子、难度（简单/中等/困难）、补给系数都是随机的，同一挑战内所有玩家条件完全一致；
每人每个挑战最多 3 次，取最高分排名。次数用尽后按钮变成「查看挑战榜单」，仍能看
自己的成绩与全服榜。挑战局结束后回到挑战页并在顶部显示「本局得分」，而不是跳到本机
难度榜——玩家刚打完挑战，要看的是这一局在挑战榜上的位置。

**读取为什么不走 raw 地址**：Gitee 的 `raw` 走 CDN，刚提交的文件约一分钟内会返回旧内容，
加查询串也绕不开（不同参数可能命中不同副本）。因此读榜优先走 OpenAPI 的读文件接口
（直读仓库、带 sha），只有没有令牌或被限流时才回落到 raw。这条差异会直接表现为
「刚上传的成绩榜上没有」，排查时先看这里。

**写入令牌**：`app/build.gradle` 从环境变量 `GITEE_TOKEN` 或本机 `local.properties` 的
`gitee.token` 注入到 `BuildConfig`，仓库里没有令牌，只有构建出的 APK 有。未配置时
客户端自动降级为「只能查看榜单」，点上传会提示原因，不会崩溃。`local.properties`
已被 `.gitignore` 忽略，不要把它提交上来。

**注意**：`OnlineLeaderboardActivity` 与 `ChallengeActivity` 会自行补装
`ScoreRecordDaoFactory` 与存储目录。它们正常从 `MainActivity` 进入时这件事已由上游做掉，但被 `adb shell am start` 直接拉起时没有，不补会回落到文件实现并尝试写
进程工作目录而崩溃。

设备侧验证（截图与日志不入库，`evidence/` 已在 `.gitignore`）：

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n edu.hitsz.aircraftwar/edu.hitsz.ui.DifficultyActivity
# → 全服排行榜：三档标签、参与总榜排名、断网提示
# → 特殊挑战：开始挑战三次、用尽后的提示、挑战规则浮层
```
