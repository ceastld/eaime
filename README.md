# EaIme · 收藏即常用语

[![CI](https://github.com/ceastld/eaime/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/ceastld/eaime/actions/workflows/ci.yml)

**[手机下载 EaIme.apk](https://github.com/ceastld/eaime/releases/latest/download/EaIme.apk)** · [版本说明和校验值](https://github.com/ceastld/eaime/releases/latest)

EaIme 是一款使用 Rust 核心的 Android 拼音输入法。在电脑上用 [BetterClip](https://github.com/ceastld/eaclip) 整理收藏，在手机键盘里点按常用语就能直接输入。手机上主动收藏的文字也能同步回电脑。

<p>
  <img src="docs/screens/home.png" width="30%" alt="图文收藏卡片">
  <img src="docs/screens/compact.png" width="30%" alt="紧凑列表">
  <img src="docs/screens/gallery.png" width="30%" alt="图片网格">
</p>

上图来自 Android 模拟器，内容均为测试数据。Android 端提供签名 APK，Windows 端提供独立的 TSF 插入实验。参见[开源输入法调研](docs/ime-research.md)和[收藏同步设计](docs/alinko-favorites.md)。

## 我的收藏

- 打开应用直接进入收藏。可同时按关键词、收藏夹和类型筛选。点分类栏右侧的图标切换卡片或紧凑列表。图片页可在网格和列表间切换。
- 文字右侧的复制图标会保留换行和空格。点正文可以选择文本。网页链接可在详情里用浏览器打开。底部「新建文字」可以创建文字或链接收藏，未登录时保存在本机。
- 图片仅在需要显示时取回。点开后可以双击放大、双指缩放、拖动查看或保存原图到系统相册。缩略图缓存在内存，离线时部分图片可能无法显示。
- 登录后点右上角「整理」，可以在应用内使用 [Alinko 云端收藏](https://alinko.cc/favorites)的移动、重命名、删除等功能。先同步待传内容，在线编辑完成后返回列表自动刷新。右上角云朵可手动刷新。
- 齿轮进入[设置](docs/screens/setup.png)，可管理账号、导入本机收藏、启用输入法和检查更新。

## 手机截图发到电脑

1. 电脑打开 BetterClip，登录 Alinko 并开启「云端收藏」。手机打开 Ea 输入法，登录同一账号。传图可以跳过启用输入法和剪贴板监听。
2. 截图后点系统「分享」，选「发到电脑 · Ea 收藏」，核对[预览](docs/screens/share.png)和账号，点「收藏并发到电脑」。也可以在 [APK 首页](docs/screens/home.png)点「发截图到电脑」选一张图。
3. 手机显示「已同步到 Alinko 收藏」后，在电脑的 BetterClip「收藏」中看原图。上传会保留一条云端收藏。电脑离线时等下次同步即可，手机端的成功提示表示云端已确认。

支持单张 PNG、JPEG、WebP，单张最多 16 MiB，需有足够的云端收藏空间。原图和文件内已有的拍摄信息会一起上传。应用只读你选中的图片。待传副本在手机上加密保存，收到同步确认后清除。传输失败时可在「我的收藏」查看待传项，点右上角的同步图标重试，或点开待传图片取消。

0.3.0 和 0.4.0 需要手动覆盖安装一次。在 0.4.1 的首页或 0.5.0 的设置页点「检查更新」。确认下载后，应用从 GitHub 获取新版，检查 SHA-256、包名、版本和签名，再交给 Android 确认安装。首次可能需要在系统设置里允许此来源安装应用。检查和下载需要可以连接 GitHub。

## 在 Android 上试用

从 [GitHub Releases](https://github.com/ceastld/eaime/releases) 下载安装 `EaIme.apk`，适用于 Android 10 及以上的 ARM64 手机和 x86_64 模拟器。公开版包名为 `cc.alinko.eaime`，可与 `.lab` 调试版并存。本机数据分别保存。只体验本机收藏时可以跳过登录。

1. 电脑在 BetterClip 首页登录 Alinko，开启「云端收藏」并完成首次同步。
2. 手机打开「Ea 输入法」，点「登录 Alinko」。浏览器会打开 [Alinko 账号中心](https://alinko.cc/account)的输入法授权页。使用电脑上的同一账号，点「登录并授权 Ea 输入法」。看到「已收到授权」后返回应用查看同步结果。点齿轮，按[设置页](docs/screens/setup.png)上的两步启用并选为当前键盘。
3. 在普通输入框点「常用语」。点任意文本条目直接上屏，不改写系统剪贴板。「全部」包含账号内所有收藏。根目录有名为「常用语」的文件夹时，它的子目录显示为标签，否则显示顶层目录。打开面板时会核对版本，停留期间每 15 秒再检查一次。应用中可以点「立即同步」。
4. 手机要从剪贴板收藏，先打开默认关闭的「记录新复制的文字」。复制文字后，在键盘的「剪贴板」里点「收藏」。新增项在「全部」和电脑的根目录中，后续可在电脑上整理。无需配对电脑或开启跨设备剪贴板同步。
5. 未登录也能使用本机收藏。登录后若需要迁移，点「将本机收藏加入账号」并确认。本机原件保留，同 ID 的现有云端条目优先。示例和导入的 JSON 不会上传。

## 试试新键盘

- [全键拼音](docs/screens/pinyin.png)输入 `nh`、`nih` 或 `nihao`，按空格可输入「你好」。误按成 `nihoa` 也会提示「你好」。按回车可直接输入原始字母。
- 点左上角「九键」切到[九键拼音](docs/screens/nine.png)。按 `64426` 再选「你好」。点「全键」切回，键盘会记住选择。
- 候选栏左右滑动翻词，点右边的箭头展开。选中单字后可继续选择剩余拼音。长按整串候选在本机置顶，再次长按取消。
- 在空格键上左右滑动移动光标。按住退格连续删除，上滑或长按字母输入键帽上方的符号。点「符」或「123」打开符号页或数字键盘。点「中」切英文，双击上档键锁定大写。

## 数据与边界

- 只监听开启后的新复制，不主动读取开启前的剪贴板。最多暂存 20 条、每条至多 16,384 个 UTF-16 单元，只处理第一项的文字。历史只在进程内，用户主动点「收藏」才持久化。相同文本在历史里合并展示，收藏则各有独立 ID。
- 密码及禁止个性化学习的输入框禁用两个面板。锁屏时不采集，跳过复制方标为敏感的数据。没有标记的秘密仍可能被收录。普通剪贴板历史和键入内容不会上传。登录后主动收藏的内容会写入该账号。账号凭据、收藏缓存和待提交项用 Android Keystore 保护。未登录的本机收藏和导入数据仍在应用私有首选项中，未另行加密。
- [示例快照](fixtures/favorites.json) 展示 BetterClip 收藏 v1 的读取字段。最多 10,000 项，导入文件和本机新增收藏各限制 1 MiB。以原始 ID 和目录关系投影，保留同文的不同收藏。支持文本、链接以及带纯文本的 HTML 和 QQ 富文本。图片、文件和动作显示占位。读取视图不回写原文档。
- 手机端支持新增文字和图片，首页「我的收藏」可复制文字和看图。电脑上修改、移动或删除后会按下次同步刷新。网络中断时先把新收藏保存到账号的本机待提交队列。进程存活时会重试，进程重启后从缓存恢复。退出将删除本机账号缓存及未提交项，有待同步时先等待完成。键盘内暂未接入图片上屏和搜索。
- 拼音使用 [Inputx](https://docs.rs/inputx-pinyin/1.4.0/inputx_pinyin/) 精简词典，构建时生成简拼、前缀和九键索引，并补充[日常用语](crates/eaime/conversation.txt)。每次最多 30 个按键。联想与纠错离线运行，长句和九键重码的排序仍有限。长按置顶的拼音与候选保存在本机应用私有首选项中，不参与收藏同步。没有接入语音输入或云端学习。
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

## 双向同步与键盘验证

完整的跨端联调是可选项，需要同级目录的 [eaclip](https://github.com/ceastld/eaclip) 源码、Node.js 22 和另行提供的 Alinko 收藏服务测试环境。收藏服务源码不随本项目分发。具备环境后，用 `pwsh ./android/verify-sync.ps1 -FavoritesDir <收藏服务目录>` 执行。附加 `-Serial emulator-5590` 可在下述专属模拟器上复测账号和键盘。详情见[同步设计和验证记录](docs/alinko-favorites.md)。

## 初版键盘验证记录

- Rust 通过 5 组兼容测试、格式检查和 Clippy。Windows x64 上 TSF 在每次同步编辑回调里插入并比较 UTF-16，确认「你好」和示例数据中的四条正文各成功一次。
- Android 14 API 34 x86_64 独立模拟器上，输入法和测试应用具有不同 UID。复制前后均确认 `mInputShown=false`。在三次复制之间加入一条带敏感标志的文字。最终只显示两条普通记录，第二条能加入收藏并原样上屏。独立应用比较包含换行、emoji、两个末尾空格的完整字符串和最新剪贴板，结果为 `exact=true clipboard=true`。随后验证“工作”分组的多行回复。
- Android 应用 Lint 零问题。APK 签名校验以及 [16 KiB ZIP 和原生库对齐检查](https://developer.android.com/guide/practices/page-sizes)通过。未在 ARM64 真机、16 KiB 系统或厂商后台策略下运行，也未验证服务回收期间的新复制。
- 重跑时用专属、全新的无界面 Pixel 5 模拟器 `eaime_lab34`，API 34、1080×2340、440 dpi、默认手势导航，关闭宿主剪贴板共享。执行 `pwsh ./android/verify-lab.ps1 -Serial emulator-5590`。脚本按该机型坐标操作，临时启用键盘，完成后恢复原输入法并卸载本轮安装的两个包。截图在 `.tmp/evidence/`。

核心词典和数据来源见[随包声明](android/app/src/main/assets/notices/README.txt)。公开包和调试包的构建、验证及发布步骤见[自动化发布](docs/release.md)。
