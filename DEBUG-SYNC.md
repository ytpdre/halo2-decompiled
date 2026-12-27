# Halo 2 Android — 移植增强同步说明（debug 分支）

本分支**不承载源码**，只存放可审计的移植补丁与同步记录。

- 源码真源（构建实际拉取）：`gitcode.com/aztcd/halo2-android-debug` 与 `atomgit.com/aztcd/halo2-android-debug` 的 `main`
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
| `port/android/app/java/DeveloperPanel.java` | 悬浮开发者面板：可拖动、可滚动、可 Hide/Close 收回 |
| `port/android/app/res/values-zh/strings.xml` | 面板与触控编辑中文文案 |

修改文件（10）
| 文件 | 说明 |
| --- | --- |
| `port/compat/not_x86/app.c` / `app.h` / `app_internal.h` | session 内共享作弊掩码，导出 `port_cheat_set` / `port_cheat_state` |
| `port/graphics/graphics_present.c` | 每帧调用 `port_cheat_tick()` |
| `port/android/app/bridge.c` | JNI 实现作弊命令与状态查询 |
| `port/android/app/java/Bridge.java` | Java 侧桥接方法 |
| `port/android/app/java/Play.java` | Actions：`editTouch` / `resetTouchLayout` / `fireSide` / `rememberPanel` |
| `port/android/app/java/Overlay.java` | 触控层：编辑模式拖动、重置布局、开火键左右手切换 |
| `port/android/app/java/Touch.java` | 触控布局持久化（内部类 `Layout`，SharedPreferences `touch`） |
| `port/android/app/res/values/strings.xml` | 开发者面板与触控编辑英文文案 |

## 功能要点

1. 游戏自带开发者菜单全部启用并集中到悬浮面板，默认展开，可拖动、可滚动，可 Hide 收起或 Close 关闭，展开状态记忆到 SharedPreferences。
2. 面板内置 16 个原生命令与 8 个作弊开关（God / Shield / Ammo / 1-Hit / Noclip / Kill all / Skip level / All），走统一位掩码。
3. 触控层新增开火按钮，支持左手/右手侧切换；按键位置可进入编辑模式自由拖动，可一键恢复默认布局。
4. 作弊纯叠加在 `port/` 层，未改动 `src/` 反编译代码。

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
| Actions Run | `52110897971`（Android build #19） |
| Release tag | `android-19` |
| APK | `halo2.apk`，14,250,653 字节 |
| SHA-256 | `c6322b76f32b541f3438f0ed28d7acece11dee2b9d1ee0e6c31042f316c80fd3` |
| 下载 | `https://github.com/zay448345045/halo2-decompiled/releases/download/android-19/halo2.apk` |

APK 内已核验：`classes.dex` 含 `DeveloperPanel` / `Developer` / `Overlay` / `Touch` / `Layout` / `fireSide` / `resetLayout` / `dragPlace` / `toggleCheat` / `cheatState`；`resources.arsc` 含全部新增 `dev_*` 文案键；`lib/arm64-v8a/libgame.so` 含 `port_cheat_apply` / `port_cheat_tick` / `port_cheat_set`。

## 更新记录

- 2026-12-27：重建完整补丁，补齐开发者面板 UI、触控布局编辑、开火键切换与中英文案（原补丁仅含 11 个早期文件）。对应构建 #19。