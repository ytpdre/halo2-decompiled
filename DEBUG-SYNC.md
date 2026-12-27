# Halo 2 Android — 移植增强同步说明（debug 分支）

本分支**不承载源码**，只存放可审计的移植补丁与同步记录。

- 源码真源（构建实际拉取）：`atomgit.com/aztcd/halo2-android-debug` 与 `gitcode.com/aztcd/halo2-android-debug` 的 `main`
- 构建仓库：`zay448345045/halo2-decompiled`，`.github/workflows/android.yml` 从 AtomGit `main` clone 后构建 `halo2.apk`
- 本仓库 `main` 不随移植改动

## 补丁清单

`PORT-CHEATS.patch` — 纯叠加补丁，不改 `src/`，覆盖 16 个文件：

新增文件（6）
| 文件 | 说明 |
| --- | --- |
| `port/cheats/cheat.h` | 作弊位掩码与接口声明 |
| `port/cheats/cheat.c` | 作弊状态存取与 JNI 桥接 |
| `port/cheats/cheat_effects.cpp` | 每帧生效逻辑：无敌/护盾/弹药/一击必杀/穿墙/全灭/跳关 |
| `port/android/app/java/Developer.java` | 开发者入口，记忆面板展开状态 |
| `port/android/app/java/DeveloperPanel.java` | 悬浮开发者面板 + 同文件内 `DeveloperWindow` 独立 Dialog 窗口承载、可拖动、可滚动、可折叠为 DEV 圆点 |
| `port/android/app/res/values-zh/strings.xml` | 面板与触控编辑中文文案 |

修改文件（10）
| 文件 | 说明 |
| --- | --- |
| `port/compat/not_x86/app.c` / `app.h` / `app_internal.h` | session 内共享作弊掩码，导出 `port_cheat_set` / `port_cheat_state` |
| `port/graphics/graphics_present.c` | 每帧调用 `port_cheat_tick()` |
| `port/android/app/bridge.c` | JNI 实现作弊命令与状态查询 |
| `port/android/app/java/Bridge.java` | Java 侧桥接方法 |
| `port/android/app/java/Play.java` | Actions：`editTouch` / `resetTouchLayout` / `fireSide` / `rememberPanel`；持有 `DeveloperWindow` 并在 `onCreate` 显示、`onDestroy` 关闭 |
| `port/android/app/java/Overlay.java` | 触控层：编辑模式拖动、重置布局、开火键左右手切换 |
| `port/android/app/java/Touch.java` | 触控布局持久化（内部类 `Layout`，SharedPreferences `touch`） |
| `port/android/app/res/values/strings.xml` | 开发者面板与触控编辑英文文案 |

## 功能要点

1. 游戏自带开发者菜单全部启用并集中到面板，默认展开，可拖动、可滚动，可折叠为圆形 `DEV` 按钮再看回，展开状态记忆到 SharedPreferences。
2. **面板浮层机制**：面板不再作为 `FrameLayout` 内普通 View 与 `SurfaceView` 同级，而是放进独立 `Dialog` 窗口（`Theme_Translucent_NoTitleBar`，`FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCH_MODAL | FLAG_LAYOUT_IN_SCREEN | FLAG_FULLSCREEN`），窗口 Z 序高于 Activity 主窗口，避免被 C++ `ANativeWindow` 画面合成覆盖。此为参考 `ctr-native-android` 的 `AlertDialog` 独立窗口方案。
3. 拖动改为移动 Dialog 窗口：`startDrag()` 读取 `getLocationOnScreen` 后把窗口 gravity 切到 `TOP|LEFT` 并更新 `WindowManager.LayoutParams.x/y`；未移动的抬手仍按点击处理，保留展开/折叠语义。
4. 面板内置 16 个原生命令与 8 个作弊开关（God / Shield / Ammo / 1-Hit / Noclip / Kill all / Skip level / All），走统一位掩码。
5. 触控层新增开火按钮，支持左手/右手侧切换；按键位置可进入编辑模式自由拖动，可一键恢复默认布局。
6. 作弊与面板纯叠加在 `port/` 层，未改动 `src/` 反编译代码。

## 应用方式

```bash
git clone https://atomgit.com/aztcd/halo2-android-debug -b main
cd halo2-android-debug
git apply -p1 PORT-CHEATS.patch
```

补丁基于 AtomGit/GitCode `main` 提交 `96e4fe1984` 生成，上游若有新提交需先 rebase 源码再应用。

## 构建验证

| 项 | 值 |
| --- | --- |
| Actions Run | `52128750878`（Android build #21） |
| Release tag | `android-21` |
| APK | `halo2.apk`，14,267,037 字节 |
| SHA-256 | `cfe8b46b0dd5b62469f1d8be230a5625e0ad7faa23a068aaf573f41c6c62ed7b` |
| 下载 | `https://github.com/zay448345045/halo2-decompiled/releases/download/android-21/halo2.apk` |

APK 内已核验：ZIP 结构完整（10 项），`classes.dex` 含 `DeveloperWindow` / `DeveloperPanel` / `Mover` / `setMover` / `startDrag` / `endDrag` / `fit` / `dismiss` / `rememberPanel` / `toggleCheat` / `cheatState` / `fireSide` / `resetLayout` / `dragPlace`；`resources.arsc` 含 23 个 `dev_*` 文案键；`lib/arm64-v8a/libgame.so` 含 `port_cheat_apply` / `port_cheat_tick` / `port_cheat_set` / `port_cheat_state`。

## 更新记录

- 2026-12-27：重建完整补丁，补齐开发者面板 UI、触控布局编辑、开火键切换与中英文案（原补丁仅含 11 个早期文件）。对应构建 #19。
- 2026-12-27：面板改为 `Dialog` 独立窗口（`DeveloperWindow` 合并进 `DeveloperPanel.java`），修复实机上 DEV 菜单被 C++ 画面覆盖不显示的问题；同步重建补丁与说明。对应构建 #21。
