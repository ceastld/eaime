# Alinko 收藏同步 · 0.2.0 实验版

登录后，键盘的「常用语」直接显示当前账号的收藏。电脑保持 BetterClip「云端收藏」开启即可。手机上的「记录新复制的文字」与收藏同步独立，关闭监听也能用电脑收藏。

## 同步时机

- 登录、打开应用、打开常用语面板或点「立即同步」时检查版本。常用语面板保持可见时，每 15 秒检查一次。没有变化时只读版本。网络不通时优先显示已缓存的收藏。
- 手机在剪贴板点「收藏」后，新增文字先进入本机账号缓存，再立即提交。内容进入根目录，在键盘「全部」中显示。多行原文和前后空白保留。HTTP(S) 链接可作为链接收藏。修改、移动、删除继续在桌面或网页完成。
- 离线新增会显示待同步数量，进程存活时从 10 秒开始退避重试，最长间隔 5 分钟。应用重新启动后也会恢复。账号过期后需用原账号重新登录。退出账号会清除该账号在手机上的副本和待提交项，退出前应先检查同步状态。
- 未登录时的本机收藏独立保留，可在登录后确认加入当前账号。迁移沿用本机原 ID，排除示例和文件导入。再次手动迁移时，如果此前已从云端彻底删除某个 ID，该条可能被重新加入。

## 接口和数据

[登录](../android/app/src/main/java/cc/alinko/eaime/AlinkoLogin.kt)沿用 BetterClip Android 的公开客户端、外部浏览器授权和随机回环端口，校验 PKCE 相关参数、state、nonce、签名、令牌受众和刷新前后的账号。参见 [RFC 8252](https://www.rfc-editor.org/rfc/rfc8252.html#section-7.3)。[API](../android/app/src/main/java/cc/alinko/eaime/CloudApi.kt)固定使用 Alinko 账号域名的 HTTPS，不跟随重定向。只有带短期收藏授权的请求才读写收藏。账号凭据、收藏缓存和待提交项使用 [Android Keystore](https://developer.android.com/privacy-and-security/keystore) 的 AES-GCM 密钥，缓存绑定账号主体。

[共享 Rust 逻辑](../crates/eaime/src/sync.rs)将完整快照缩减为键盘需要的字段，舍弃旧文档、附件和命令正文。账号缓存只用于读取。提交只发送新增项和最新的根目录顺序，不把缓存覆盖回服务端。相同提交使用稳定的请求 ID。版本冲突后读取新的收藏树，再按 ID 补交，服务端已有的同 ID 内容优先。手机未实现图片下载、图片上屏、文件传输或对旧条目的编辑。

## 本地验证

2026-12-16（北京时间），调试 APK 的 SHA-256 为 `0189D961C44E9A06E6EA34E6A44734255508B34A290C38A72E99288E4AC49772`。复测入口为 [verify-sync.ps1](../android/verify-sync.ps1)。Android 设备测试仅用于专属模拟器。所有数据均为临时生成的测试内容。

| 范围 | 结果 |
| --- | --- |
| Rust | 工作区 7 项通过，覆盖原文、目录、重复引用、拼音和新增操作。Clippy 通过。 |
| JVM | 6 项通过，无跳过。登录测试覆盖回调、状态、签名、nonce 和换号拒绝。同步测试覆盖离线恢复、存储失败、无效快照和下面的双向联调。 |
| Windows ↔ Alinko ↔ 手机逻辑 | [桌面测试程序](../tools/desktop-fixture/src/main.rs)调用 eaclip 的真实导出和应用函数。[集成测试](../android/app/src/test/java/cc/alinko/eaime/SyncTest.kt)通过 Alinko 的 Node 内存服务及 Windows JVM 上的手机 Kotlin/JNI 实现，检查电脑收藏进入手机分组。并发更改触发 409，模拟手机提交回执丢失和进程重启后服务端仅保留一个新增项。电脑写入临时数据库并重新打开核对正文，随后复测删除下行。 |
| Android 14 x86_64 | [设备测试](../android/app/src/androidTest/java/cc/alinko/eaime/DeviceSyncTest.kt)用临时签名和模拟远端响应验证真实回环回调、Keystore、不同账号隔离、JNI 读取、提交回执和退出清理。另一次独立应用测试验证键盘收起时的剪贴板、敏感项跳过、本机收藏和分组上屏。 |
| 打包 | APK v2 签名及 ZIP 16 KiB 对齐校验通过，包含 ARM64 和 x86_64。Android Lint 0 错误，5 项依赖版本提示。外部桌面核心编译时另有已有警告。 |

没有使用生产账号、真实个人收藏或手机硬件。内存服务双向联调与 Android 设备验证是两组独立测试。没有向生产环境发送测试收藏。
