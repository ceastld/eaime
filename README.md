# EaIme · 收藏即常用语

[![CI](https://github.com/ceastld/eaime/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/ceastld/eaime/actions/workflows/ci.yml)

**[手机下载 EaIme.apk](https://github.com/ceastld/eaime/releases/latest/download/EaIme.apk)** · [版本说明和校验值](https://github.com/ceastld/eaime/releases/latest)

EaIme 是一款使用 Rust 核心的 Android 拼音输入法。在电脑上用 [BetterClip](https://github.com/ceastld/eaclip) 整理收藏，在手机键盘里点按常用语就能直接输入。手机上主动收藏的文字也能同步回电脑。

<p>
  <img src="docs/screens/keys.png" width="30%" alt="拼音键盘">
  <img src="docs/screens/clips.png" width="30%" alt="剪贴板中的文字可一键收藏">
  <img src="docs/screens/phrases.png" width="30%" alt="按收藏夹查看和输入常用语">
</p>

项目处于公开试用阶段。Android 端提供签名 APK，Windows 端提供独立的 TSF 插入实验。参见[开源输入法调研](docs/ime-research.md)和[收藏同步设计](docs/alinko-favorites.md)。

## 在 Android 上试用

从 [GitHub Releases](https://github.com/ceastld/eaime/releases) 下载安装 `EaIme.apk`，适用于 Android 10 及以上的 ARM64 手机和 x86_64 模拟器。公开版包名为 `cc.alinko.eaime`，可与 `.lab` 调试版并存。本机数据分别保存。只体验本机收藏时可以跳过登录。

1. 电脑在 BetterClip 首页登录 Alinko，开启「云端收藏」并完成首次同步。
2. 手机打开「Ea 输入法」，点「登录 Alinko」，用同一账号完成浏览器授权。回到应用，按[设置页](docs/screens/setup.png)上的两步启用并选为当前键盘。
3. 在普通输入框点「常用语」。点任意文本条目直接上屏，不改写系统剪贴板。「全部」包含账号内所有收藏。根目录有名为「常用语」的文件夹时，它的子目录显示为标签，否则显示顶层目录。打开面板时会核对版本，停留期间每 15 秒再检查一次。应用中可以点「立即同步」。
4. 手机要从剪贴板收藏，先打开默认关闭的「记录新复制的文字」。复制文字后，在键盘的「剪贴板」里点「收藏」。新增项在「全部」和电脑的根目录中，后续可在电脑上整理。无需配对电脑或开启跨设备剪贴板同步。
5. 未登录也能使用本机收藏。登录后若需要迁移，点「将本机收藏加入账号」并确认。本机原件保留，同 ID 的现有云端条目优先。示例和导入的 JSON 不会上传。

## 数据与边界

- 只监听开启后的新复制，不主动读取开启前的剪贴板。最多暂存 20 条、每条至多 16,384 个 UTF-16 单元，只处理第一项的文字。历史只在进程内，用户主动点「收藏」才持久化。相同文本在历史里合并展示，收藏则各有独立 ID。
- 密码及禁止个性化学习的输入框禁用两个面板。锁屏时不采集，跳过复制方标为敏感的数据。没有标记的秘密仍可能被收录。普通剪贴板历史和键入内容不会上传。登录后主动收藏的内容会写入该账号。账号凭据、收藏缓存和待提交项用 Android Keystore 保护。未登录的本机收藏和导入数据仍在应用私有首选项中，未另行加密。
- [示例快照](fixtures/favorites.json) 展示 BetterClip 收藏 v1 的读取字段。最多 10,000 项，导入文件和本机新增收藏各限制 1 MiB。以原始 ID 和目录关系投影，保留同文的不同收藏。支持文本、链接以及带纯文本的 HTML 和 QQ 富文本。图片、文件和动作显示占位。读取视图不回写原文档。
- 手机端支持新增与读取，电脑上修改、移动或删除后会按下次同步刷新。网络中断时先把新收藏保存到账号的本机待提交队列。进程存活时会重试，进程重启后从缓存恢复。退出将删除本机账号缓存及未提交项，有待同步时先等待完成。Rust 有过滤接口，键盘内暂未接入搜索。
- 拼音使用 [Inputx](https://docs.rs/inputx-pinyin/1.4.0/inputx_pinyin/) 精简词典及组句，最多 30 个字母，另补了产品术语“常用语”。候选质量、连击、光标跟随、长按和无障碍体验尚未做完整评测。用户收藏和输入内容不会送去训练。
- Windows 的 [TSF 验证程序](crates/windows/src/main.rs) 仅在本进程创建临时文档，插入并回读测试数据，不注册系统输入法。还没有面向其他应用的按键处理、候选窗及安装器。未开展 iOS 工作。

## 从源码验证

在 Windows 上使用 PowerShell 7.4+、Rust stable 1.95 或更高版本、JDK 21、Android SDK 37 和 NDK 27.2.12479018。构建脚本从 `ANDROID_HOME` 或 `ANDROID_SDK_ROOT` 定位 SDK。Gradle Wrapper 9.6.1 位于 android 目录。构建输入法和运行 Rust 工作区测试只需本仓库。

```powershell
rustup target add --toolchain stable aarch64-linux-android x86_64-linux-android
pwsh -File ./android/build.ps1
```

安装包在 `android/app/build/outputs/apk/debug/app-debug.apk`。另一个 `probe-debug.apk` 仅用于隔离验证，模拟不同应用复制和接收输入。

可选的本机测试和 TSF 实验使用以下命令。

```powershell
rustup run stable cargo test --locked --release --workspace
rustup run stable cargo clippy --locked --release --workspace --all-targets -- -D warnings
rustup run stable cargo run --locked --release -p eaime --example probe
rustup run stable cargo run --locked --release -p eaime-windows
rustup run stable cargo build --locked --release -p eaime-android
./android/gradlew.bat -p android :app:testDebugUnitTest
./android/gradlew.bat -p android :app:lintDebug
```

在 Android Studio 中构建前，先执行 `pwsh ./android/build.ps1 -NativeOnly` 更新 JNI 库。上面的 JVM 测试会跳过需要额外服务源码的跨端用例。

## 0.2.0 双向验证

完整的跨端联调是可选项，需要同级目录的 [eaclip](https://github.com/ceastld/eaclip) 源码、Node.js 22 和另行提供的 Alinko 收藏服务测试环境。收藏服务源码不随本项目分发。具备环境后，用 `pwsh ./android/verify-sync.ps1 -FavoritesDir <收藏服务目录>` 执行。附加 `-Serial emulator-5590` 可在下述专属模拟器上复测账号和键盘。详情见[同步设计和验证记录](docs/alinko-favorites.md)。

## 初版键盘验证记录

- Rust 通过 5 组兼容测试、格式检查和 Clippy。Windows x64 上 TSF 在每次同步编辑回调里插入并比较 UTF-16，确认「你好」和示例数据中的四条正文各成功一次。
- Android 14 API 34 x86_64 独立模拟器上，输入法和测试应用具有不同 UID。复制前后均确认 `mInputShown=false`。在三次复制之间加入一条带敏感标志的文字。最终只显示两条普通记录，第二条能加入收藏并原样上屏。独立应用比较包含换行、emoji、两个末尾空格的完整字符串和最新剪贴板，结果为 `exact=true clipboard=true`。随后验证“工作”分组的多行回复。
- Android 应用 Lint 零问题。APK 签名校验以及 [16 KiB ZIP 和原生库对齐检查](https://developer.android.com/guide/practices/page-sizes)通过。未在 ARM64 真机、16 KiB 系统或厂商后台策略下运行，也未验证服务回收期间的新复制。
- 重跑时用专属、全新的无界面 Pixel 5 模拟器 `eaime_lab34`，API 34、1080×2340、440 dpi、默认手势导航，关闭宿主剪贴板共享。执行 `pwsh ./android/verify-lab.ps1 -Serial emulator-5590`。脚本按该机型坐标操作，临时启用键盘，完成后恢复原输入法并卸载本轮安装的两个包。截图在 `.tmp/evidence/`。

核心词典和数据来源见[随包声明](android/app/src/main/assets/notices/README.txt)。公开包和调试包的构建、验证及发布步骤见[自动化发布](docs/release.md)。
