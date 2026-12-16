# Android 构建与发布

[GitHub Actions](https://github.com/ceastld/eaime/actions/workflows/ci.yml) 在拉取请求、推送 main、推送 v 开头的标签和手动运行时执行。普通分支构建不接触签名密钥。Android 与 Windows 两项检查通过后，只有本仓库推送版本标签的运行才会签名并创建 Release。

- Windows 在进程内执行 TSF 插入和回读测试，不注册输入法。
- Linux 检查 Rust 格式、Clippy、工作区测试，构建 JVM 和 Android 两种架构的 JNI 库，运行 Android JVM 测试和 Release Lint，构建 APK 与测试程序。跨仓库服务联调和模拟器测试另行运行，见 [README](../README.md)。
- 标签构建还会核对版本、应用 ID、调试标志、两种架构和 16 KiB 对齐。签名任务使用独立的 runner，只接收构建产物，不检出项目代码。签名后检查证书和 APK，再发布 APK 和 SHA-256 文件。

## 发布下一版

1. 在 [app/build.gradle.kts](../android/app/build.gradle.kts) 中提高 `versionCode` 并更新 `versionName`，例如 `0.2.1`。可在 `release-notes/v0.2.1.md` 添加版本说明。没有对应文件时使用 GitHub 自动生成的说明。
2. 将变更合入 main，等待检查通过。核对目标提交，给它打标签并推送。

   ```sh
   git tag -a v0.2.1 -m "EaIme v0.2.1"
   git push origin refs/tags/v0.2.1
   ```
3. 检查发布任务和 [Releases](https://github.com/ceastld/eaime/releases)。固定下载地址为 `https://github.com/ceastld/eaime/releases/latest/download/EaIme.apk`。标签只接受 `v主版本.次版本.修订号`，数字部分必须与 APK 的版本名相同。失败可在原运行中重试，不覆盖已有 Release。

## 签名和校验

签名密钥保存在 GitHub 的 `android-release` 环境，部署规则仅允许 `v*` 标签。`EAIME_KEYSTORE_BASE64` 为 Base64 编码的单密钥 PKCS#12 文件，`EAIME_KEYSTORE_PASSWORD` 为其密码。保持包名和证书一致，勿将密钥或口令放入仓库。

下载同一版本的两份附件后，可在本地核对。

```sh
sha256sum -c EaIme.apk.sha256
apksigner verify --verbose --print-certs EaIme.apk
```

公开版证书 SHA-256 为 `914ba77d70e292409412ce4b57caf06add7950f18b28f734e7e45a83984006b1`。

核对签名后，可在 README 指定的独立 Android 14 模拟器上运行 `pwsh ./android/verify-lab.ps1 -ReleaseApk ./EaIme.apk`。先运行一次 `pwsh ./android/build.ps1` 生成独立测试应用。脚本会短暂切换测试机的默认输入法，验证剪贴板、拼音和常用语，完成后恢复原输入法并卸载本轮安装的两个应用。
