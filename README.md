# ULFA · UnityLauncher For Android

ULFA 0.1.0 是 Android ARM64 上的本地 Windows Unity 游戏启动器，包名为 `io.ulfa.launcher`。通过系统文件选择器导入 ULFAlib v0.1.0 和游戏。应用无需联网，容器服务持有游戏会话，切回主页可点状态卡返回游戏。

## 使用

1. 在设置中导入完整运行时包。校验通过后会显示版本。之后可用同一入口选择与基础资产匹配的四文件增量包。
2. 在游戏库导入 ZIP、TAR、TAR.GZ 或 TGZ。支持一层外包装目录。根目录需要有 `UnityPlayer.dll`、`<Name>.exe` 和 `<Name>_Data/`。不支持分卷、ZIP64、软硬链接和特殊文件。解包上限为 24 GiB、100000 个条目，导入时需要暂存压缩包和解包内容。
3. 在游戏卡片的配置中选择主程序、API、分辨率、输入模式、滤波和前缀，编辑虚拟按键。默认使用共享前缀和 1280×720 窗口。自定义宽高须为偶数，范围分别为 256–3840 和 256–2160，竖屏可选 540×960 或 720×1280。检测到 `winhttp.dll` 时可开启 BepInEx / Doorstop。
4. 点击启动。预热期间可在游戏库取消。游戏内返回可结束会话。启动或清理尚未完成时，新的启动和导入会被禁用。

「游戏」支持按当前主程序的显示名称搜索和排序。「设置」中的默认输入和画面滤波只用于新导入的游戏，已有配置不变。

「设置 → 主题设置」提供系统、浅色、深色和 Monet 配色，支持悬浮或停靠底栏、角标和 75%–125% 界面缩放。硬件加速开启时，Android 12 起支持顶底栏背景模糊，Android 13 起支持悬浮底栏折射。旧系统使用半透明材质。系统预测性返回优先于左边缘横移返回。主题缩放与导航手势只在启动器窗口生效。

新游戏默认触控直点，旧配置沿用虚拟按键。单指轻点为左键，长按或直接拖动可按住左键。双指轻点为右键，快速上下滑动可滚动。双指长按后可按住右键拖动，抬起一指可用另一指接着拖，全部抬起才松开右键。黑边不能起手，已经开始的拖动可滑入黑边，光标停在画面边缘。混合模式下从虚拟按键外开始的触点控制鼠标。点击右侧中部手柄可以临时切换输入和滤波，长期偏好在游戏配置中保存。

设置页的「触控长按拖动灵敏度」和局内右侧菜单的「长按拖动灵敏度」共用全局偏好，调节时立即保存，也可恢复默认。默认拖动行程为 1.0 倍，单指和双指长按分别为 85 ms 和 220 ms，起手防抖阈值为系统触控阈值的 1.0 倍。调低防抖阈值可让较小的位移触发拖动。

画面随实时帧居中等比缩放，黑边不响应直点。自动滤波在短边不超过 480 像素时采用最近邻，其余采用双线性。也可手动固定锐利或平滑。

扫描器排除两种 Unity 崩溃处理程序，从 PE 的 Machine 字段识别 x64、x86 和 ARM64。根目录中的 `GameAssembly.dll` 优先标为 IL2CPP，其次检查 MonoBleedingEdge 或 Mono 目录。`app.info` 的前两行用于显示公司、产品与 `AppData/LocalLow/<公司>/<产品>` 存档位置。缺失时用程序名作为标题。

## 文件布局与恢复

下面的路径相对于应用的私有 `files/` 目录。

| 路径 | 用途 |
| --- | --- |
| `ulfalib/` | 核心、`layout.json`、`deps/` 与 `SHA256SUMS.txt` |
| `games/<gameId>/` | 每次成功导入生成独立 UUID |
| `prefixes/shared/`、`prefixes/<gameId>/` | Wine 环境与存档，删除游戏时保留 |
| `game_configs/<gameId>.json` | 可执行文件候选、元数据、选择和启动选项 |
| `vkey_layouts/<gameId>.json` | 按游戏保存的布局，首次加载通用模板 |
| `environment.txt` | 全局环境，每行 `KEY=value`，同名项以游戏配置为准 |
| `ulfa.log`、`ulfa.1.log` | 引擎 stderr，启动时或写入将超过 2 MiB 时轮转 |

`runtime/LocalArchive.kt` 在私有暂存区逐项解包并核对完整包的全部文件摘要。`RuntimeInstaller` 以同一文件系统上的目录重命名切换完整包，保留上一版直到 `verify` 成功。增量包须恰好包含 `libulfa.so` 和 `deps/dac_layer/` 下的 `libulfa_dac.so`、`libVkLayer_ulfa_dac.so`、`VkLayer_ulfa_dac.json`。更新前保存这四项和原清单，逐个原子替换文件，重新计算四项摘要，只改动对应行前 64 个字符。临时清单同步后原子重命名。校验失败会回滚，中断后下次启动优先恢复。仅在 `verify --runtimeDir` 返回成功事件并以 0 退出后允许启动。清单校验只能确认内容一致性，导入的运行时包含可执行程序，请独立核对发行包来源和摘要。

## ULFAlib 会话

`runtime/Session.kt` 校验全局与单游戏环境，拒绝引擎托管的变量。额外参数支持单双引号、空串和空格，按数组逐项传递。自动 API 不附加参数，其他选项分别附加 `-force-d3d11`、`-force-vulkan` 或 `-force-glcore`。开启窗口参数时，窗口尺寸与会话一致。开启加载器会在自定义 DLL 组后追加 `winhttp=n,b`。

`Engine` 用 `ProcessBuilder` 启动 `libulfa.so launch --config -`，写入 UTF-8 JSON 后关闭 stdin。以下为一份示例。

```json
{
  "sessionId": "unity-01",
  "runtimeDir": "/data/user/0/io.ulfa.launcher/files/ulfalib",
  "prefixDir": "/data/user/0/io.ulfa.launcher/files/prefixes/shared",
  "executablePath": "/data/user/0/io.ulfa.launcher/files/games/7c734d7a-2267-481d-9862-1326f41dd475/Demo.exe",
  "displayWidth": 1600,
  "displayHeight": 900,
  "extraArgs": ["-force-vulkan", "-screen-width", "1600", "-screen-height", "900", "-screen-fullscreen", "0", "-popupwindow"],
  "dllOverrides": "winhttp=n,b",
  "env": {"DXVK_HUD": "fps"}
}
```

`LaunchGate` 依次处理 `cold_start_prepare`、仅冷启动使用的 `cold_start_wineboot`、`display_ready`、`game_running`。只在 `display_ready` 后接受同会话的 `display` 事件，核对尺寸并读取两条套接字路径。`display/DacDisplayClient.kt` 订阅 DAC 后按帧检查文件描述符、尺寸、偏移和行跨度，取出宽 × 高 × 4 字节像素并等比绘制。`controls/` 中的覆盖层与编辑器使用同一画幅内的归一化坐标。`Launcher` 按会话 ID 处理窗口退出，等旧任务与同 UID 残留进程清理结束再开放操作。

## 严格离线构建与 ART 测试

使用 Gradle 8.13、AGP 8.13.2、Kotlin 和 Compose 编译插件 2.3.0、Compose UI 1.10.0、JDK 17、SDK 36 和 Build Tools 35.0.0。Miuix 依赖为 `top.yukonga.miuix.kmp:miuix:0.8.0` 与 `top.yukonga.miuix.kmp:miuix-icons:0.8.0`，该版的偏好组件和 ThemeController 由主模块提供。

离线构建需要事先缓存 Gradle 发行包和依赖。Termux 中通过本地 `local.properties` 的 `sdk.dir` 指定 SDK 绝对路径，本机私有 SDK 位于 `.gradle/sdk/`，清理构建缓存时请保留此目录。用户 Gradle 配置指定原生 AAPT2。目标 API 28 用于兼容从私有目录启动运行时。APK 输出在 `app/build/outputs/apk/debug/app-debug.apk`。

```sh
./gradlew assembleDebug --offline
python3 -B scripts/art.py
```

测试脚本使用缓存的 Kotlin 编译器和 D8 仅编译测试代码，在设备 ART 上从调试 APK 加载实际应用类。传入两个包路径可额外测试真实导入、校验、回滚和 Wine 的冷、热启动。测试在临时目录中使用运行时自带的 ARM64 `cmd.exe`，不会调用游戏库里的游戏。

```sh
python3 -B scripts/art.py /path/to/ulfalib-bundle-v0.1.0-arm64.tar.gz /path/to/ulfalib-core-dac-v0.1.0-arm64.tar.gz
```
