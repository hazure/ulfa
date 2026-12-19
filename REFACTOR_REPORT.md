# ULFA 架构整理进度

## 0 · 建立基线（2026-12-20）

首次建档，无前序报告。起点 `main` 工作区干净，领先 `origin/main` 1 个提交、落后 0；
`c60c89ed5e0ffcf5df411201535a3556a4d15fda`，主题为 `feat(ui): add lifecycle-aware diagonal rhythm background to ULFA`。
按本机签名配置建立 `pre-refactor-baseline`，核对剥离标签、main 和新建 `refactor/arch-v2` 的起点相同。
本步仅增加本报告和只读脚本。后续在该分支逐步验证和提交。

### 构建配置

- `settings.gradle.kts`：ULFA 仅 `:app`，Google、Maven Central，插件另用 Gradle Plugin Portal，禁止模块自设仓库。
- `gradle/wrapper/gradle-wrapper.properties`：Gradle 8.13。根 `build.gradle.kts` 声明、`app/build.gradle.kts` 应用 `com.android.application` 8.13.2、`org.jetbrains.kotlin.android` 和 `org.jetbrains.kotlin.plugin.compose` 均 2.3.0。
- `io.ulfa.launcher` 0.1.0 (1)，compile/min/target SDK 36/24/28；target 28 有应用私有目录 Wine 执行兼容约束。Build Tools 35.0.0，arm64-v8a，JNI legacy packaging，Java/Kotlin JVM 17，Compose 开启。
- 模块声明版本：Miuix 和 miuix-icons 0.8.0、activity-compose 1.12.2、core-ktx 1.13.1、Lifecycle ViewModel/Runtime KTX 2.8.6、Compose UI 1.10.0、Material3 1.4.0、coroutines-android 1.10.2、JUnit 4.13.2。
- `gradle.properties`：AndroidX、非传递 R、daemon、并行、构建缓存、配置缓存（问题作为警告）、VFS watch 和 Kotlin 增量均开启；堆 1536m，元空间上限 512m。

### 目录与入口

```text
app/src/
├── main/                              54 文件
│   ├── AndroidManifest.xml
│   ├── assets/licenses/               1 个图标许可文件
│   ├── res/                           9 XML：drawable、mipmap、values 及限定目录
│   └── java/io/ulfa/launcher/          直属 10 kt：入口、页面、偏好、动效、会话服务
│       ├── controls/                  6 kt：布局、编辑器、虚拟控件
│       ├── data/                      2 kt：Unity 识别、游戏库、存储
│       ├── display/                   6 kt：游戏画面、视口、触控、按键
│       ├── logging/                   1 kt：日志
│       ├── runtime/                   6 kt：安装、归档、进程、启动协议
│       └── ui/background/            12 kt：设置、图标、波形、帧调度
└── test/java/io/ulfa/launcher/         Checks.kt、DragSocket.kt、ui/background/ 下 4 kt
```

- `MainActivity.kt:176` 的 `LauncherRoot` 用 `rememberSaveable` 保存 Page。Home、Games、Preferences 为主页面，Theme 从 Preferences 进入并返回；`MotionTokens.kt` 管理回退，覆盖层参与手势门控。`:343` 走 `EmbeddedEditor`；Manifest 另注册非导出横屏 `ControlLayoutEditorActivity`，不据此判定死代码。
- `Launcher.play` → `ContainerSessionService.start` → `Session.json` / `Engine.launch` → `LaunchGate` → `Launcher.ready` 设置 screen/pending。`MainActivity.kt:64–76` 收集并清空 pending，核对当前 screen 和停止状态后启动 `GameScreen.intent`。`display/GameDisplayActivity.kt` 非导出，singleTask、独立 session affinity、sensorLandscape；核对 sessionId，Surface 与客户端关联，暂停释放按键，screen 失效时退出。
- `MainActivity.kt:264` 按页面选择 Mark，传入偏好和 `pending != null`。pending 是交接信号，不代表整个游戏前台时段。`ui/background/UlfaRhythmBackground.kt` 禁用或交接时提前返回，AndroidView 内 Stage 仅在附着且 RESUMED 时驱动 Choreographer，停止时移除回调并取消监听。默认 IdleAudioFeed；先画可选波形，再画斜向图标。

### 扫描基准

仓库根执行 `python scripts/refactor_scan.py`，仅需 Python 标准库，逐项输出相对 `app/src/main` 的路径和行号。43 个 Kotlin 文件共 6488 物理行，含空行和注释。文件长度覆盖 kt/java/xml/txt；以下代码规则仅扫 kt，屏蔽注释、字符和字符串，引用统计额外计入简单字符串模板。计数是词法筛查，不是编译器诊断；嵌套模板、复杂注解、跨行表达式、隐式调用和同名符号可能造成偏差。

| 规则 | 数量 | 位置与复核 |
| --- | ---: | --- |
| `!!` 出现次数 | 3 | `controls/VirtualControlsOverlay.kt:546` 命中方向键后查 bounds；`ui/background/Home.kt:17,66` 图标缓存 |
| `GlobalScope` 标识符 | 0 | 按词匹配 |
| 含 `var` 的 data class | 0 | 主构造参数或紧跟类体的行首属性候选；不推断深层可变性 |
| `@Composable` 函数 >100 行 | 4 | 从注解到配对结束行，含首尾；表达式体按逻辑行估计。详见下表 |
| 文件 >300 行 | 4 | 详见下表 |
| `Thread` / `thread` 创建点 | 4 | `runtime/Engine.kt:27` stderr；`display/DacDisplayClient.kt:85,110` 渲染、DAC；`display/VKeySocketClient.kt:103` 按键 |
| 流访问后同行无 `.use` / `.useLines` | 5 | 每行最多一次，覆盖常见流构造、流属性、读写器、ZipFile、RandomAccessFile；归属见下文 |
| `when` 无本层 `else ->` | 15 | 跳过嵌套块；其中 2 处按字符串分派，未识别值无默认分支 |
| 死代码候选 | 0 | 匹配的 private 声明名在本文件仅出现一次；未做控制流、跨文件或反射可达性分析 |
| 未用导入候选 | 0 | 显式导入或别名在去导入后未出现；排除通配符和委托 getValue/setValue |

| 文件（相对 launcher） | 行数 | 超长 Composable：范围（行数） |
| --- | ---: | --- |
| `controls/ControlLayoutEditorActivity.kt` | 1144 | ControlLayoutEditorScreen 224–1063（840） |
| `controls/VirtualControlsOverlay.kt` | 608 | ControlItemVisual 175–369（195）；VirtualControlsOverlay 378–608（231） |
| `MainActivity.kt` | 351 | LauncherRoot 175–344（170） |
| `MotionTokens.kt` | 317 | 无 |

流复核：`display/DacDisplayClient.kt:134,135` 借用外层 `LocalSocket().use` 的流，`:137` 是内存流；`runtime/Engine.kt:29` 交给 `logging/AppLogger.kt:21` 的 `stream.use`；`runtime/LocalArchive.kt:194` 用 DataInputStream 包装外层管理的 TAR 输入。5 处均不足以认定泄漏。

分支复核：`runtime/LaunchPhase.kt:28` 的 event 与 `display/DacDisplayClient.kt:155` 的 type 为开放字符串，未知值不进入任何分支，记录为协议兼容观察点。其他 13 处为枚举或类型分派：MainActivity 100/207/244/280、ControlLayoutCodec 149/165、ControlLayoutEditorActivity 277/685/911/924、VirtualControlsOverlay 196/198、MiuixIconPathExtractor 21。缺少 else 本身不证明不穷尽。

### 后续风险边界

- `Launcher.copy/install` → `runtime/LocalArchive.kt` → `RuntimeInstaller.install/recover` 或 `data/Games.kt` 的 Library.install：关注临时文件、归档路径和大小、权限、恢复顺序、Unity 入口识别。启动配置、事件顺序、进程清理分别见 `Session.kt`、`LaunchPhase.kt`、`RuntimeProcessGuard.kt`。保留现有协议和算法。
- `ContainerSessionService.kt:58–145` 涉及通知返回/停止、会话标识、WakeLock 租约、异常清理和 stopSelf；`GameScreen.close` 负责客户端关闭。避免改变释放时序。
- `DisplayViewportMapper`、`TouchMouse`、`VirtualControlsOverlay`、`VKeySocketClient` 贯穿坐标变换、多指状态和按键释放；DAC 帧队列涉及文件描述符所有权。后续高频绘制和触控使用下标与预分配，避免逐帧创建集合。

### 验证记录

- 经 `heavy.cjs wait/claim` 调用 `./gradlew testDebugUnitTest assembleDebug --offline --console=plain`：基线成功，Gradle 3 秒，含脚本约 4.90 秒，43 项均 UP-TO-DATE；产物 `app/build/outputs/apk/debug/app-debug.apk` 约 19 MiB。
- 另经同一队列执行 `./gradlew testDebugUnitTest --rerun assembleDebug --offline --console=plain`：8 秒，含脚本约 11.53 秒，1 项实际执行、42 项最新。解析 `app/build/test-results/testDebugUnitTest/*.xml`：5 套件 14 项，失败/错误/跳过均 0。波形性能与保真 3、斜向传送 5、图标 1、波形控制 3、触发器 2；本次 `WAVE_MEAN_MS=0.0401832916`，仅为 JVM 测试输出。
- 环境提示：VFS 不支持文件监视，platform-tools 未安装，重新配置时报告 aapt2FromMavenOverride 为实验选项。无构建错误。XML 仅覆盖背景；`Checks.kt` 的 main、设备端导入启动、触控和前台通知未由这些 JUnit 测试执行。
- 扫描脚本已在全量源码和内存样例上运行，样例核对嵌套 when、模板引用、通配导入、未用导入、可变数据类、私有声明和长函数识别。

## 1 · Feature-first 包与数据边界

- 保留四个清单入口及单 app，AppContainer 装配进程级 Launcher；应用壳传入服务启动动作，SessionOwner 表达结束动作。
- core 拆出 model、data、util、coroutines，游戏库、运行库、启动器偏好通过接口使用；共用主线程监督作用域工厂，每次创建独立作用域。
- 按 home、games、sessions、settings、background 迁移；共享页面组件归 feature.shared。背景及其测试只替换包名。风险沿用前序记录。
- heavy.cjs wait/claim → `./gradlew testDebugUnitTest assembleDebug --offline --console=plain` 首次通过（65 秒），XML 5 套件 14 项，失败、错误、跳过均 0。主源码包导入图拓扑排序通过；16 个背景源码及测试文件还原包名后与基线一致。
- 服务中旧通知 API 弃用、冗余空判断仅记录。未执行设备端导入启动、触控、通知和 Checks.kt main。

## 2a · 不可变模型、密封结果与结构化 IO

- 复核第 1 步报告及 refactor/arch-v2 干净起点。Launcher 用 AppResult / DomainError 处理操作结果，导入目标和结果、运行库校验、游戏查找、会话状态用密封类型穷尽分派；保留原有提示与停止期间的画面引用。
- AppContainer 持有应用 SupervisorJob 作用域，注入 DispatcherProvider，运行库目录检查移入 IO；保留流和游标的 use 及临时目录 finally。启动器、服务与画面交接重抛取消异常。背景监听绑定生命周期。触控用下标遍历事件，按布局和尺寸复用边界表。
- python scripts/refactor_scan.py：主源码非空断言、GlobalScope、可变数据类均 0。heavy.cjs wait/claim → `./gradlew testDebugUnitTest assembleDebug --offline --console=plain` 首次成功（39 秒），XML 6 套件 16 项，失败、错误、跳过均 0，新增取消传播和错误提示测试。已核查差异及关键 hunk。
- 旧通知 API、冗余空判断、VFS 和 platform-tools 提示沿用前序记录。设备端导入、启动、触控、通知和 Checks.kt main 未执行。

## 2b · 页面 ViewModel 与单向状态流

- 复核 2a 记录及 refactor/arch-v2 干净起点。首页、游戏、设置（含主题子页）通过 ViewModelProvider 注入 DispatcherProvider，私有 MutableStateFlow 用 update/copy 更新，asStateFlow 只读暴露。搜索与排序由 SavedStateHandle 恢复。
- Launcher 保留进程级会话所有权，发布只读 LauncherState。提示和错误、画面导航走 SharedFlow，RESUMED 时核对并消费待交接画面，停止及结束清空请求。日志通过动作关闭。
- heavy.cjs wait/claim → `./gradlew testDebugUnitTest assembleDebug --offline --console=plain` 首次通过（35 秒），XML 6 套件 16 项，失败、错误、跳过均 0。已复核差异统计及状态、交接关键 hunk。
- 沿用旧通知 API、冗余空判断、VFS 和 platform-tools 提示。JUnit 覆盖背景与 AppResult；页面重建、设备端导入启动、画面交接、触控、通知及 Checks.kt main 未实测。

## 3a · 拆分界面与上提副作用

- 复核 2b 报告与 refactor/arch-v2 干净起点。MainActivity 组装页面状态和动作，拆分列表、导航过渡、提示与弹层。编辑器拆出 EditorCanvas、EditorInspector、EditorDialogs，编辑会话集中处理撤销、移动和缩放；嵌入式布局加载、版本读取和系统权限刷新转入 Effect。
- 移除 Material3 直接依赖与引用，应用源码无 material.icons。保留 Miuix 0.8.0、activity-compose 1.12.2，使用 Miuix 和 Foundation 组件，游戏菜单及对话框使用同窗覆盖层，复用灵敏度设置。虚拟控件按类型拆绘制，复用路径、描边、命中表和按键核对缓冲；逆序下标命中，保留方向扇区、滞回和先释放后按下顺序。
- heavy.cjs wait/claim → `./gradlew testDebugUnitTest assembleDebug --offline --console=plain` 首次通过（47 秒），XML 6 套件 16 项，失败、错误、跳过均 0。`python scripts/refactor_scan.py` 超百行 Composable 4 → 0，未用导入 0；private-once 的 List 是 lastHit 扩展接收者误报。复核差异统计、触控分派、编辑器手势、页面和依赖关键 hunk。
- VFS、platform-tools、aapt2 和清单权限移除提示仅记录。JUnit 覆盖背景与 AppResult；真机外观、热区、多指、返回手势、导入启动和通知未实测。

### 3a · 传递依赖复核

- 复核 1f3e1cf 与干净工作区。APK 元数据发现 Miuix 0.8.0 间接引入窗口尺寸模块，检查其 Android classes.jar 无对应包引用后，仅在该依赖上排除该模块。
- heavy.cjs wait/claim → `./gradlew testDebugUnitTest assembleDebug --offline --console=plain` 通过，XML 6 套件 16 项，失败、错误、跳过均 0。重新检查 debug APK 元数据和 DEX，Material3、Material Icons 匹配均为 0。真机验证范围同上。

## 3b · Compose 稳定性与列表复用

- 复核 3a 记录与 refactor/arch-v2 干净起点。HomeState、SettingsState、BackgroundOptions、TouchDragConfig 标注 Immutable，LauncherActions 和 SystemAccess 标注 Stable。含普通 List 或画面引用的状态不声明不可变。
- LazyColumn 全部条目指定 key 和 contentType，游戏复用已校验的 UUID。各页独立保留滚动状态，缓存系统设置回调、游戏标签与启动渐变色表。主题返回遮罩和底色、首页主卡与圆形按钮填色在绘制阶段读动画值。
- heavy.cjs wait/claim → `./gradlew testDebugUnitTest assembleDebug --offline --console=plain` 首次通过（24 秒），XML 6 套件 16 项，失败、错误、跳过均 0。已复核差异统计及关键 hunk。VFS、platform-tools 提示沿用前序记录；真机滚动、动画与重组次数未实测。

## 4 · Part I 前后复核（2026-12-20）

复核 3b 报告，`refactor/arch-v2` 从干净的 `abec81f` 开始。本步仅更新报告。将 `pre-refactor-baseline`（`c60c89e`，与 main 一致）的 `app/src/main` 导出到临时目录，与当前源码分别运行 `python scripts/refactor_scan.py`。脚本自 `b75be2e` 未变，基线复扫与第 0 步一致。

| 同口径指标 | Part I 前 | Part I 后 |
| --- | ---: | ---: |
| 主源码文件 / Kotlin 文件 / Kotlin 物理行 | 54 / 43 / 6488 | 73 / 62 / 7335 |
| `!!` | 3 | 0 |
| `GlobalScope` | 0 | 0 |
| 含 `var` 的 data class | 0 | 0 |
| Composable >100 行 | 4 | 0 |
| 文件 >300 行 | 4 | 5 |
| 线程创建点 | 4 | 4 |
| 流访问同行无 use | 5 | 5 |
| `when` 无本层 else | 15 | 22 |
| private 声明仅出现一次候选 | 0 | 1 |
| 未用导入候选 | 0 | 0 |

### 剩余项与隐患

- 仍超过 300 行：VirtualControlsOverlay 657、MainActivity 455、ControlLayoutEditorActivity 414、EditorCanvas 346、MotionTokens 320。`VirtualControlsOverlay.kt:457` 的 `List` 是扩展接收者误报，`lastHit` 在 476、548、577 行调用。
- 无 else 净增 7 处：MainActivity 增 2，Launcher 增 4，AppResult 增 1，涉及页面、状态及结果分派。仍有两个开放字符串分派：`core/data/LaunchPhase.kt:28` 的 event、`feature/sessions/DacDisplayClient.kt:155` 的 type，未知值沿用原处理。
- 线程仍为 Engine、DAC/渲染和按键 4 处。5 个流候选仍对应 AppLogger 负责关闭的 stderr、外层管理的 TAR 输入、套接字借出的两个流和内存流。保留第 0 步归档路径与大小、安装恢复、进程清理、帧描述符所有权、按键释放及 WakeLock 租约观察项；旧通知 API 和冗余空判断沿用前序记录。

### 依赖与验证边界

- 单 `:app`，core 未检出对 feature 的直接 import。对比基线，无新增声明依赖；Miuix / miuix-icons 0.8.0、activity-compose 1.12.2 保持原版。移除 Material3 并排除 Miuix 传递的 material3-window-size-class。未引入 Media3、blur/glass 库或示例音频，assets、res 无差异；菜单与对话框沿用 3a 同窗覆盖层。
- 两次均经 `heavy.cjs wait/claim`。`./gradlew testDebugUnitTest assembleDebug --offline --console=plain` 成功（2 秒，43 项最新）；另在 testDebugUnitTest 后加 `--rerun` 成功（7 秒，1 项执行、42 项最新）。核对重跑后 XML 时间和用例：基线 5 套件 14 项 → 6 套件 16 项，失败、错误、跳过均 0，新增 AppResult 2 项。完整输出仅见 VFS、platform-tools 与 aapt2 实验选项等环境提示。
- Debug APK ZIP 校验通过，条目名及 13 个 DEX 未检出 Material3、Material Icons、Media3 对应标识。JUnit 覆盖背景及 AppResult；未运行 Checks.kt main，未实测真机 Unity 运行库安装、游戏归档导入与启动、画面交接、触控映射、保活通知、窗口层级及绘制性能。

## 5 · 背景音频契约与原生矢量缓存

- 复核第 4 步及 refactor/arch-v2 干净起点。明确连续 1024 点 PCM（stride 1）整帧复制后递增 waveformSeq，默认 120f BPM；BeatEvent 携带微秒时间及默认 1f 强度。沿用 isPlayingAudio、无重放 SharedFlow，Idle 复用全零数组、序号 0，无工作线程或节拍订阅。
- 按直径复用三条原生 Path，尺寸变化仍更新覆盖范围。沿用几何、底部及 Play 水平 0.42 光学锚点、Apache-2.0 的 0.9.4 Home 回移、原图标色和 +0.02 呼吸。波形深色/浅色 alpha 调至 0.075/0.065。
- heavy.cjs wait/claim → `./gradlew testDebugUnitTest assembleDebug --offline --console=plain` 首次成功（81 秒）。XML 6 套件 17 项，失败、错误、跳过均 0；含 Idle 快照、节拍默认值及三种锚点矩阵误差 <0.01 px。已复核差异统计和关键 hunk。VFS、platform-tools 提示沿用前序记录；未实测真机绘制。

## 6 · 三行交错滚走。过渡结束归位并清空旧图标；补测 500% 与 30/60/120 Hz 实际位移、反转及净推进。

离线 testDebugUnitTest assembleDebug：18/18，9s，Kotlin 警告 0。

## 7 · 原始示波器。明确 BUTT 与 ARGB 透明度，异常帧长度静音回退；保留 511 段缓存与独立平滑路径。

离线 testDebugUnitTest assembleDebug：19/19，10s，Kotlin 警告 0。

## 8 · 启停、前台与生命周期统一控制同一帧回调；复用预分配 Choreographer 回调，退出取消监听。Miuix SmallTitle、内联 TextField 与 IME 避让，幅度只在滑块显示时钳制。

离线 testDebugUnitTest assembleDebug：19/19，12s，Kotlin 警告 0。

## 9 · 终检

新增游戏标识规范校验、仓库回写与 StateFlow 快照测试。

`./gradlew clean testDebugUnitTest assembleDebug --offline`：21/21，零失败、错误和跳过。5000 帧随机噪声 JVM 平均 0.0209333332 ms/帧。APK ZIP CRC 与 DEX 禁用依赖检查通过。

| 指标 | 基线 | Part I | 终检 |
|---|---:|---:|---:|
| !! |3|0|0|
| GlobalScope / 可变数据类 |0/0|0/0|0/0|
| 超百行 Composable |4|0|0|
| Kotlin 编译警告 |0|0|0|
| 单测 |14 (100%)|16 (100%)|21 (100%)|
| 构建耗时 |3s 缓存|2s 缓存|29s clean|

环境提示与 Kotlin 警告分开计数。耗时因缓存条件不同不可直接比较。布局及游戏真机回归、120fps、零分配及休眠 CPU/GPU 未通过设备分析器实测。背景仍为 IdleAudioFeed。主入口及原有 Android 组件保留兼容路径，包级依赖以实际源码为准。

终检源目录（相对 io/ulfa/launcher）：
```text
.
app
controls
core/coroutines
core/data
core/model
core/util
display
feature/background
feature/games
feature/home
feature/sessions
feature/settings
feature/shared
```

同口径扫描（候选解释见第 4 节）：
```text
files=73 kotlin=62 kotlin-lines=7353
!!: 0
GlobalScope: 0
mutable-data: 0
long-composable: 0
long-file: 5
  java/io/ulfa/launcher/MainActivity.kt (455)
  java/io/ulfa/launcher/controls/ControlLayoutEditorActivity.kt (414)
  java/io/ulfa/launcher/controls/EditorCanvas.kt (346)
  java/io/ulfa/launcher/controls/VirtualControlsOverlay.kt (657)
  java/io/ulfa/launcher/feature/shared/MotionTokens.kt (320)
thread: 4
  java/io/ulfa/launcher/core/data/Engine.kt:27
  java/io/ulfa/launcher/feature/sessions/DacDisplayClient.kt:85
  java/io/ulfa/launcher/feature/sessions/DacDisplayClient.kt:110
  java/io/ulfa/launcher/feature/sessions/VKeySocketClient.kt:103
stream-no-use: 5
  java/io/ulfa/launcher/core/data/Engine.kt:29 .errorStream
  java/io/ulfa/launcher/core/data/LocalArchive.kt:194 DataInputStream(
  java/io/ulfa/launcher/feature/sessions/DacDisplayClient.kt:134 .outputStream
  java/io/ulfa/launcher/feature/sessions/DacDisplayClient.kt:135 .inputStream
  java/io/ulfa/launcher/feature/sessions/DacDisplayClient.kt:137 ByteArrayOutputStream(
when-no-else: 22
  java/io/ulfa/launcher/MainActivity.kt:144
  java/io/ulfa/launcher/MainActivity.kt:245
  java/io/ulfa/launcher/MainActivity.kt:275
  java/io/ulfa/launcher/MainActivity.kt:322
  java/io/ulfa/launcher/MainActivity.kt:326
  java/io/ulfa/launcher/MainActivity.kt:367
  java/io/ulfa/launcher/controls/ControlLayoutCodec.kt:149
  java/io/ulfa/launcher/controls/ControlLayoutCodec.kt:165
  java/io/ulfa/launcher/controls/ControlLayoutEditorActivity.kt:212
  java/io/ulfa/launcher/controls/EditorDialogs.kt:37
  java/io/ulfa/launcher/controls/EditorDialogs.kt:50
  java/io/ulfa/launcher/controls/EditorInspector.kt:95
  java/io/ulfa/launcher/controls/VirtualControlsOverlay.kt:192
  java/io/ulfa/launcher/controls/VirtualControlsOverlay.kt:207
  java/io/ulfa/launcher/core/data/LaunchPhase.kt:28
  java/io/ulfa/launcher/core/model/AppResult.kt:12
  java/io/ulfa/launcher/feature/background/MiuixIconPathExtractor.kt:21
  java/io/ulfa/launcher/feature/sessions/DacDisplayClient.kt:155
  java/io/ulfa/launcher/feature/sessions/Launcher.kt:39
  java/io/ulfa/launcher/feature/sessions/Launcher.kt:106
  java/io/ulfa/launcher/feature/sessions/Launcher.kt:207
  java/io/ulfa/launcher/feature/sessions/Launcher.kt:215
private-once: 1
  java/io/ulfa/launcher/controls/VirtualControlsOverlay.kt:457 List
unused-import: 0
```

阶段提交（截至验收代码，报告提交自身不列入）：
```text
b75be2e chore(refactor): record ULFA architecture baseline and reusable source scan
4aabf0c refactor(arch): organize feature-first packages and core data boundaries
707d95c refactor(core): enforce immutable models, sealed results, and structured IO
f34f879 refactor(vm): unify StateFlow UDF and DispatcherProvider across ViewModels
1f3e1cf refactor(ui): decompose large composables and hoist side-effects
22c0cd4 refactor(ui): exclude unused transitive window size classes
abec81f perf(ui): add compose stability annotations and LazyColumn keys
edc3564 refactor(qa): complete baseline-preserving architecture cleanup
ec6a32b refactor(background): define PCM and beat defaults and reuse native icon paths
9b2111d feat(background): add 3-row diagonal marquee icon engine with staggered roll transition
c4ed050 feat(background): add zero-GC native drawLines oscilloscope waveform layer
74e7c37 feat(ulfa): mount dynamic background, zero-overhead game sleep guard, and settings
5b88ffd chore(qa): final zero-warning polish and unit test coverage
```

归档 `/data/data/com.termux/files/home/storage/shared/Documents/ulfa/ulfa-refactor-debug.apk`，10772502 字节，SHA-256 `c4d5883a7698ccb0d29471e3cc183b05a2b8f48dc2c730ae23d8c0c53184fbf8`。

分支 `refactor/arch-v2`：验收代码已推送并核对远端。审阅通过后在干净工作区执行 `git switch main && git merge --ff-only refactor/arch-v2`。
