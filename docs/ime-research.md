# 从收藏到常用语 · 开源输入法调研

2026-12-16（北京时间） · Android、Windows · EaIme 为暂用名

## 选型结论

最短的路线是复用已有的收藏数据和现成的中文引擎，自研两端的输入接口及常用语面板。把拼音词典和用户收藏分开。用户在电脑上改一条收藏，键盘拿到下一版收藏后，两处目录里的引用都显示新内容。长句、换行、链接不经过分词、学习或剪贴板中转。

优先做一个可以证伪的实验。在另一款应用中复制，键盘此时收起。再次点输入框，打开剪贴板，收藏那条文字，切换到常用语，点一下直接输入。验证系统剪贴板未被改写、换输入框后不会发到旧窗口。再用两个同文不同 ID 的收藏、一条多处引用的收藏和含环目录测试顺序。

## 读过的实现

以下链接固定到这次检出的修订。许可证是上游声明，采用依赖时还要分别核对数据和附带资源。下列宿主仅用于理解设计，没有移植它们的代码。

| 项目 | 核对位置和实际行为 | 对 EaIme 的选择 |
| --- | --- | --- |
| 水杉 MSIME | [Android 服务](https://github.com/metasequoiaime/msime/blob/da3d60f20dd51343525eed4ea5e68c57a83184b6/platforms/android/java/app/msime/android/core/MSIMEInputService.java#L2237)在服务生命周期注册监听。[采集判定](https://github.com/metasequoiaime/msime/blob/da3d60f20dd51343525eed4ea5e68c57a83184b6/platforms/android/java/app/msime/android/clipboard/ClipboardCapturePolicy.java)区分新复制和打开面板时的补读。[常用语](https://github.com/metasequoiaime/msime/blob/da3d60f20dd51343525eed4ea5e68c57a83184b6/platforms/android/java/app/msime/android/dictionary/CommonPhrasesStore.java)有分组、备注、移动。[Windows 管道](https://github.com/metasequoiaime/msime/blob/da3d60f20dd51343525eed4ea5e68c57a83184b6/platforms/windows/tsf/IPC/Ipc.cpp#L425)有超时和取消。 | 整体结构最接近。宿主 GPL-3.0-only。[引擎单独许可](https://github.com/metasequoiaime/msime/blob/da3d60f20dd51343525eed4ea5e68c57a83184b6/crates/engine/LICENSE)为 MPL-2.0 并附第三方条款。[示例](https://github.com/metasequoiaime/msime/blob/da3d60f20dd51343525eed4ea5e68c57a83184b6/crates/engine/examples/quickstart.rs)要另外准备中英文数据库。默认中文数据含 GPL 词库，不能把引擎许可套到整包上。适合后续评测长句、纠错和双拼。 |
| 同文 Trime | [剪贴板和收藏页](https://github.com/osfans/trime/blob/69cec57f3c88c9b372255d8d638e26a8a47f20a4/app/src/main/java/com/osfans/trime/ime/clipboard/ClipboardPage.kt#L64-L108)可直接收藏和上屏。[菜单](https://github.com/osfans/trime/blob/69cec57f3c88c9b372255d8d638e26a8a47f20a4/app/src/main/java/com/osfans/trime/ime/clipboard/ClipboardAdapter.kt#L109-L115)禁止收藏敏感条目。[存储](https://github.com/osfans/trime/blob/69cec57f3c88c9b372255d8d638e26a8a47f20a4/app/src/main/java/com/osfans/trime/data/clip/FavoriteHelper.kt#L48-L66)按文本查重。 | 最合适的交互参考。保留收藏 ID 和引用，不能沿用按正文去重。GPL-3.0，Kotlin + Rime。 |
| Fcitx5 Android | [监听和去重](https://github.com/fcitx5-android/fcitx5-android/blob/d9b7dc828954723bc448576522c7ba67ae2ebde4/app/src/main/java/org/fcitx/fcitx5/android/data/clipboard/ClipboardManager.kt#L153-L183)先处理重复通知，再更新相同内容的历史时间。[点击上屏](https://github.com/fcitx5-android/fcitx5-android/blob/d9b7dc828954723bc448576522c7ba67ae2ebde4/app/src/main/java/org/fcitx/fcitx5/android/input/clipboard/ClipboardWindow.kt#L127)与快捷短语独立。 | 采用分层判断。事件身份和历史显示去重是两件事。相同文本再次复制仍可能是新事件。仓库根许可 LGPL-2.1。 |
| FlorisBoard | [输入面板](https://github.com/florisboard/florisboard/blob/d92cf48825ef2d751c751b7f1838af9f87603ffb/app/src/main/kotlin/dev/patrickgold/florisboard/ime/clipboard/ClipboardInputLayout.kt#L145)检查锁屏，支持敏感内容遮挡。[管理器](https://github.com/florisboard/florisboard/blob/d92cf48825ef2d751c751b7f1838af9f87603ffb/app/src/main/kotlin/dev/patrickgold/florisboard/ime/clipboard/ClipboardManager.kt#L164)处理文本和 URI、清理和输入。 | 借鉴锁屏和历史控制。首轮直接跳过敏感内容。Apache-2.0，Android 键盘实现值得单独评估。 |
| 新酷音 Windows | [Rust TSF 服务](https://github.com/chewing/windows-chewing-tsf/blob/dbccedfcf650ac6942b9d95ba33b6e97d5632dc3/tip/src/text_service/mod.rs#L159)绑定按键事件，[编辑会话](https://github.com/chewing/windows-chewing-tsf/blob/dbccedfcf650ac6942b9d95ba33b6e97d5632dc3/tip/src/text_service/edit_session.rs#L57-L84)执行选区插入。 | Windows 端优先读这一份。GPL-3.0-or-later，GitHub 提示后续开发已迁至 Codeberg。 |
| 小狼毫 Weasel | [按键处理](https://github.com/rime/weasel/blob/fc26b97b35d44a3bc425119378e4297b37a280ed/WeaselTSF/KeyEventSink.cpp#L76-L114)处理重复试探按键和直接按键。[会话客户端](https://github.com/rime/weasel/blob/fc26b97b35d44a3bc425119378e4297b37a280ed/WeaselIPC/WeaselClientImpl.cpp#L58)转交服务端。 | 作为 Windows 兼容性用例。测试多次试探只能上屏一次、服务退出时放行原键。GPL-3.0，C++。 |
| Inputx | [Rust 拼音模块](https://github.com/goliajp/inputx/tree/461b1b723cbd015053b7f6504f9b1ca3747954fa/core/crates/inputx-pinyin)提供词典、组句和选择接口。[发布包](https://docs.rs/inputx-pinyin/1.4.0/inputx_pinyin/)能关闭额外二元、三元模型。实测 1.4.0 的核心字典文件 4,398,377 字节。 | 优先做可替换的小型原型。仅使用 Rust 库，Android 和 Windows 宿主自建。代码 MIT 或 Apache-2.0。上游另列 Unicode、jieba、pypinyin、Leipzig、SUBTLEX-CH 数据归属，发布前核对。 |

## 和 BetterClip 对接

桌面以 `eaclip/host/crates/cliphost-gpui/src/phrase_snapshot.rs` 的 `default_source / tabs / contents / all` 为行为基准。[账号快照](https://github.com/ceastld/eaclip/blob/main/host/crates/cliphost-core/src/account_favorites.rs)沿用 `version / roots / entries["favor/<id>"]`。每条 `format=1` 的原始内容在 `record`，还有 `document` 与 `resources`。桌面列表的 `summary` 可以截断，不能拿来上屏。

- 默认选根目录下名为“常用语”的收藏夹。没有时使用全部收藏。直属子目录作标签，目录内按 children 深度优先展开，共享引用按 ID 去重，缺失成员和环要安全终止。全部按创建时间、更新时间倒序和 ID 排序。
- 文本和链接插入完整正文，HTML 和 QQ 富文本取可用的纯文本。保留空格、换行和 emoji。图片要等目标编辑器声明支持对应 MIME，并提供临时 URI 权限。路径、命令、动作不自动执行。不可输入的类型要有明确解释，读入键盘视图不应改写原文档。
- EaIme 通过账号收藏接口获取快照，在应用内按账号缓存。键盘从快照中读取条目，排序时保留创建和更新时间，目录关系保留共享引用。详见[同步实现](alinko-favorites.md)。
- 点击历史里的星标是一次显式收藏操作。新增到指定目录时要一起提交新条目和父目录成员关系。遇到版本冲突重新读取，按原 ID 重试。保存成功后从当前收藏快照重建面板。退出账号或换号立即作废旧视图和待插入内容。不要把采集到的每条剪贴板自动上传到收藏。

## 平台约束与验证顺序

1. [Android 10 起的限制](https://developer.android.com/about/versions/10/privacy/changes#clipboard-data)允许默认输入法或当前有焦点的应用读取剪贴板。只启用键盘还不够。监听应随 [InputMethodService](https://developer.android.com/develop/ui/views/touch-and-input/creating-input-method) 存活，不能只挂在可见的键盘视图上。进程回收、锁屏、厂商后台策略仍可能丢事件。补读最多取回当前一条，清空历史后要防止旧内容回来。
2. 监听须由用户开启。锁屏、密码框、[敏感标志](https://developer.android.com/reference/android/content/ClipDescription#EXTRA_IS_SENSITIVE)和隐私模式优先拦截。该标志来自复制方，不能保证识别所有秘密。[同一次复制可能多次回调](https://developer.android.com/reference/android/content/ClipboardManager.OnPrimaryClipChangedListener#onPrimaryClipChanged())。用复制时间和内容区分，测试两次复制相同文字与一次复制多次通知。图片先解决跨应用授权和缓存寿命。
3. [Windows TSF](https://learn.microsoft.com/en-us/windows/win32/tsf/text-services) 进程内只负责按键、组合态、编辑会话。账号、收藏索引和面板放在用户进程，避免让每个目标进程持有整库和凭据。验证候选面板不抢焦点、切换窗口取消、编辑被拒绝不重复插入，再考虑[注册和部署](https://learn.microsoft.com/en-us/windows/win32/tsf/text-service-registration)。
4. 同一份快照在两端断言相同目录、次序、ID、正文。用隔离数据验证网络离线、退出、删除和更新。单独测试 Android 键盘收起后的跨应用复制和 Windows 不同编辑器上屏。仅通过库测试无法推断后台捕获的可靠性。

## 手机键盘交互参考

参考[微信输入法 Android 帮助](https://wxkeyboardcms-1258476243.file.myqcloud.com/page/help_index.android.html)中的空格滑动定位、收起键盘和编辑动作，以及[微信输入法应用说明](https://play.google.com/store/apps/details?hl=zh&id=com.tencent.wetype)中的长按置顶。参考[豆包输入法应用说明](https://play.google.com/store/apps/details?hl=zh&id=com.bytedance.android.doubaoime)中的简拼、纠错和两种拼音布局。

EaIme 0.3.0 保留现有 Android 原生按键和 Inputx 离线词典。每次按字母只更新候选区，键帽间距画在触控范围内。简拼索引从词典的字音生成，纠错仅尝试相邻字母交换、重复字母和同排相邻键。常用语和剪贴板与输入候选分开。没有复制其他输入法的界面资源或接入语音服务。

## Rust 引擎和 Android 系统接口

Android 的[输入法开发文档](https://developer.android.com/develop/ui/views/touch-and-input/creating-input-method)要求应用提供继承 `InputMethodService` 的服务类。Kotlin 是本项目选择的接入语言。对比开源项目时需要分别看 Android 入口、按键处理和共享引擎。

| 项目 | Android 入口 | Rust 处理范围 |
| --- | --- | --- |
| [青简](https://github.com/qingjian-team/qingjian/blob/4c702519d2d39d2106dcf2ef9d1cd34cf2780a2c/apps/android/README.md) | Kotlin 服务和自绘键盘 | 引擎、会话和软键盘操作转换 |
| [清风](https://github.com/huanfeng/WindInputAndroid/blob/7572c0f527adf462bde776832b1e948556ee85a0/README.md) | Kotlin 服务、View 与 Canvas | UniFFI 连接输入引擎、词库和配置 |
| [水杉](https://github.com/metasequoiaime/msime/blob/ec5e7808da07540db2a6243bf6afa2e7b023aabe/platforms/android/README.md) | Java 服务及键盘、剪贴板和账号界面 | 共享输入引擎与客户端逻辑 |

[点墨](https://github.com/yzfly/dianmo)的界面和输入逻辑使用纯 Rust，面向 Windows 触屏设备。

EaIme 在 0.3.0 发布后将编辑规则移入[共享组合状态](../crates/eaime/src/composition.rs)。以输入 `nihao` 为例，Rust 返回每个候选对应的上屏文字和剩余拼音。选「你」时，Android 先向当前输入框提交「你」，成功后再用剩余的 `hao` 刷新候选。退格时，空字符串表示清除最后一个拼音键，缺省值表示把删除操作交给系统编辑器。置顶只作用于词典已有、用完整串按键的候选。Rust 不保留输入记录。
