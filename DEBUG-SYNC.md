# 双端同步说明（debug 分支）

本文件与 `PORT-CHEATS.patch` 只存在于 GitHub 的 `debug` 分支，不进入 `main`。

## 分支职责

| 位置 | 角色 |
| --- | --- |
| AtomGit/GitCode `aztcd/halo2-android-debug` `main` | 唯一源码真源，构建从这里拉取 |
| GitHub `zay448345045/halo2-decompiled` `main` | 反编译工程原貌，不直接改动 |
| GitHub `zay448345045/halo2-decompiled` `debug` | 补丁与同步记录，只追加不覆盖 |

## 同步方式

1. 源码改动一律先提交到 AtomGit/GitCode 的 `main`。
2. 需要备份或评审时，在 `debug` 分支追加一份补丁：

   ```bash
   git format-patch -1 <sha> -o . --no-signature
   ```

   把生成的 `*.patch` 提交到本分支。不要改动本分支以外的文件。
3. 取用补丁时，在 AtomGit `main` 的对应基线上应用：

   ```bash
   git apply --check PORT-CHEATS.patch
   git am PORT-CHEATS.patch
   ```

4. GitHub Actions 不读取本分支源码，构建始终从 AtomGit `main` 拉取，因此 `debug` 分支落后于真源是正常状态，不需要双向合并。

## 构建

`.github/workflows/android.yml` 的 `workflow_dispatch` 或手动点击即可重新出包，产物为 `halo2.apk`，挂在 `android-<run_number>` release 上。构建机安装 NDK `27.3.13750724`，编译 `platforms;android-35` 与 `build-tools;35.0.1`，全程不向 GitHub 仓库写回源码。

## 当前补丁内容

`PORT-CHEATS.patch`（提交 `4f4fcfd`）在 port 层新增开发者作弊开关：

| 文件 | 作用 |
| --- | --- |
| `port/cheats/cheat.h` | 作弊位定义（血量、护盾、弹药、一击必杀、noclip、全场秒杀、跳关） |
| `port/cheats/cheat.c` | 开关状态、变更检测、每帧应用入口 |
| `port/graphics/graphics_present.c` | 在游戏呈现路径上每帧调用 `port_cheat_tick()` |
| `port/android/app/bridge.c` | JNI 方法 `cheat` / `cheatState` |
| `port/android/app/java/Bridge.java` | 原生方法声明 |
| `port/android/app/java/DeveloperPanel.java` | 开发者悬浮窗新增 Cheats 按钮组 |
| `port/android/app/java/Play.java` | 面板开关接到 Bridge，并回读原生状态 |

全部为新增叠加，`src/` 未改动，零售字节匹配不受影响。