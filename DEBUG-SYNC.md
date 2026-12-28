
AIGC:
    Label: "1"
    ContentProducer: 001191440300708461136T1XGW3
    ProduceID: 67ecc5f9027937a2f9d24dfa6fa9da42_01e12ac6020c11f292fc5254008d8a86
    ReservedCode1: KNFVkwWCBFWQ5MI8OnXiHKDGgrLobPn0O/RljZZ98JPH1mXJT3rE85Z9BQ4nMaejPMSv5UhFKJs4zHTrH61T6aAegAfvctRhV3aZd1py1S4d7IlYlGKk6UOhSwPAH+EQdJbLCXlmBZdeCKBHzznabFduFztOTXpyilEw7x96ZnI3dQmQ14GF8xl45V8=
    ContentPropagator: 001191440300708461136T1XGW3
    PropagateID: 67ecc5f9027937a2f9d24dfa6fa9da42_01e12ac6020c11f292fc5254008d8a86
    ReservedCode2: KNFVkwWCBFWQ5MI8OnXiHKDGgrLobPn0O/RljZZ98JPH1mXJT3rE85Z9BQ4nMaejPMSv5UhFKJs4zHTrH61T6aAegAfvctRhV3aZd1py1S4d7IlYlGKk6UOhSwPAH+EQdJbLCXlmBZdeCKBHzznabFduFztOTXpyilEw7x96ZnI3dQmQ14GF8xl45V8=
---

# Halo 2 Android — 移植增强同步说明（debug 分支）

本分支**不承载源码**，只存放可审计的移植补丁与同步记录。

- 源码真源（构建实际拉取）：`atomgit.com/aztcd/halo2-android-debug` 与 `gitcode.com/aztcd/halo2-android-debug` 的 `main`
- 构建仓库：`zay448345045/halo2-decompiled`，`.github/workflows/android.yml` 从 AtomGit `main` clone 后构建 `halo2.apk`
- 本仓库 `main` 不随移植改动

## 补丁清单

`PORT-CHEATS.patch` — 纯叠加补丁，不改残留二进制，覆盖 19 个文件（不含本仓库自有 workflow）：

新增文件（7）
| 文件 | 说明 |
| --- | --- |
| `port/cheats/cheat.h` | 作弊位掩码与接口声明 |
| `port/cheats/cheat.c` | 作弊状态存取与 JNI 桥接 |
| `port/cheats/cheat_effects.cpp` | 每帧生效逻辑：无敌/护盾/弹药/一击必杀/穿墙/全灭/跳关，以及自动全解存档 |
| `port/android/app/java/Developer.java` | 开发者偏好：面板开合、触控、FPS、控制台、全解存档 |
| `port/android/app/java/DeveloperPanel.java` | 同窗口开发者面板：可折叠 DEV 圆钮、可滚动面板、作弊开关、存档、触控设置、手感滑块、日志导出 |
| `port/android/app/java/Lang.java` | 中英文案切换 |
| `port/android/app/res/values-zh/strings.xml` | 面板与触控编辑中文文案 |

修改文件（12）
| 文件 | 说明 |
| --- | --- |
| `port/compat/not_x86/app.c` / `app.h` / `app_internal.h` | session 内共享作弊与解锁状态，导出 `port_cheat_set` / `port_cheat_state` / `port_autounlock_set` / `port_autounlock_state` |
| `port/graphics/graphics_present.c` | 每帧调用 `port_cheat_tick()` 与自动解锁检查 |
| `port/android/app/bridge.c` | JNI 实现作弊、自动解锁与状态查询 |
| `port/android/app/java/Bridge.java` | Java 侧桥接方法，含 `nativeReady` 前置判定 |
| `port/android/app/java/Main.java` | 首次启动的开发者模式确认界面 |
| `port/android/app/java/Overlay.java` | 触控层：DEV 圆钮、编辑模式拖动、滑动手感、左侧扳机镜像 |
| `port/android/app/java/Play.java` | 同窗口挂载面板、`nativeReady` 门控、日志导出、打开游戏菜单 |
| `port/android/app/java/Touch.java` | 触控布局保存/恢复、滑动手感系数、左侧开枪与手雷 |
| `port/android/app/res/layout/main.xml` | 挂载 SurfaceView 与触控层的容器 |
| `port/android/app/res/values/strings.xml` | 面板英文文案 |

## 应用方式

```bash
git clone https://atomgit.com/aztcd/halo2-android-debug -b main
cd halo2-android-debug
git apply -p1 PORT-CHEATS.patch
```

补丁基线为 AtomGit `main` 初始同步提交 `abc904b31dc1b08f0bb8e9dbb79c74bd19c849f6`，覆盖至 `android-34` 对应源码状态。上游若有新提交需先 rebase 源码再应用。

## 构建验证

| 项 | 值 |
| --- | --- |
| Actions Run | `52213866992`（Android build #34） |
| Release tag | `android-34` |
| APK | `halo2.apk`，14,267,037 字节 |
| MD5 | `694f62fce4dc31724d48eaed11651427` |
| SHA-256 | `daeb4548263ed35f69071424d7a5fd5810d3aec33a1aaf8c59cb5965218d8ae5` |
| 下载 | `https://github.com/zay448345045/halo2-decompiled/releases/download/android-34/halo2.apk` |

APK 内已核验：`classes.dex` 106,296 字节，含 `grabbedPointer` / `dragPlace` / `nearest` / `developer overlay forced on` / `autoUnlock`；`resources.arsc` 17,888 字节，含 `dev_panel_hint` 中英文案；`lib/arm64-v8a/libbridge.so` 21,744 字节导出 `Java_io_github_kirklandsig_halo2port_Bridge_autoUnlock`、`_autoUnlockState`、`_cheatState`；`libgame.so` 14,094,768 字节 GLOBAL 导出 `port_autounlock_set` / `port_autounlock_state`。

## 更新记录

- 2026-12-27：重建完整补丁，补齐开发者面板 UI、触控布局编辑、开火键切换与中英文案（原补丁仅含 11 个早期文件）。对应构建 #19。
- 2026-12-27：面板改为同窗口 `FrameLayout` 承载（独立 `Dialog` 窗口会被游戏画面覆盖），修复实机 DEV 菜单不显示；同步重建补丁与说明。对应构建 #21。
- 2026-12-28：加回左侧开枪/手雷扳机与滑动手感系数滑块（构建 #22 起）。
- 2026-12-28：自动全解存档（构建 #24-#29），补 `app.h` 默认可见声明解决 `libbridge.so` 未定义符号。
- 2026-12-28：修复移除 `developer.on()` 门控后暴露的加载顺序问题，`Bridge.load()` 成功后才允许 JNI 调用（构建 #31）。
- 2026-12-28：面板首屏改为先显示作弊与存档、帮助文字缩短为一行提示、滚动区高度 42%→56%（构建 #32）。
- 2026-12-28：修复编辑布局时按钮拖不动——拖动按手指 pointer id 跟踪，而不是拿按钮序号当指针 id（构建 #34）。
*（内容由AI生成，仅供参考）*
