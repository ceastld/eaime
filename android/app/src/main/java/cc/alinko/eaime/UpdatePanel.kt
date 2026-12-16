package cc.alinko.eaime

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.FileProvider
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class UpdateFiles : FileProvider()

private class Release(val version: String, val bytes: Long, val sha256: String, val url: String)

/** Runs only from the setup activity after a user tap. No Alinko client or credentials. */
internal class UpdatePanel(private val host: Activity, saved: Bundle?) {
    private val installed = host.packageManager.getPackageInfo(host.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
    private val version = installed.versionName.orEmpty()
    private val http = OkHttpClient.Builder().followSslRedirects(false)
        .callTimeout(5,TimeUnit.MINUTES).readTimeout(35,TimeUnit.SECONDS).build()
    private val worker = Executors.newSingleThreadExecutor()
    private val file = File(host.cacheDir,"updates/EaIme.apk")
    private var pending = saved?.getString("update")?.let { json.fromJson(it,Release::class.java) }
    private var alert: AlertDialog? = null
    private var active = false
    private var closed = false
    val button = host.key("检查更新",soft,14) { checkLatest() }

    private fun ui(block: () -> Unit) = host.runOnUiThread {
        if (!closed && !host.isFinishing && !host.isDestroyed) block()
    }

    private fun run(label: String, task: () -> () -> Unit) {
        if (active) return
        active = true
        button.text = label
        button.isEnabled = false
        worker.execute {
            val result = runCatching(task)
            ui {
                active = false
                button.text = "检查更新"
                button.isEnabled = true
                result.onSuccess { it() }.onFailure {
                    message("更新未完成", if (it is java.io.IOException) "网络连接失败或空间不足，请稍后重试。"
                        else "版本或安装包校验失败，未安装。")
                }
            }
        }
    }

    private fun message(title: String, detail: String) {
        alert = AlertDialog.Builder(host).setTitle(title).setMessage(detail)
            .setPositiveButton("知道了", null).show()
    }

    private fun checkLatest() {
        if (host.packageName != "cc.alinko.eaime") {
            message("实验版 $version","应用内升级仅供正式签名版使用。")
            return
        }
        run("检查中…") {
            val request = Request.Builder().url("https://api.github.com/repos/ceastld/eaime/releases/latest")
                .header("Accept","application/vnd.github+json").build()
            val raw = http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw java.io.IOException()
                val source = checkNotNull(response.body).source()
                require(!source.request(1024L * 1024 + 1))
                source.readUtf8()
            }
            val update = json.fromJson(checkNotNull(Native.checkUpdate(raw,version)), Release::class.java)
            return@run {
                if (update == null) {
                    file.delete()
                    message("已是最新版本","当前版本 $version")
                } else {
                    val size = "%.1f".format(update.bytes / 1048576.0)
                    alert = AlertDialog.Builder(host).setTitle("更新到 " + update.version)
                        .setMessage("当前版本 $version\n从 GitHub 下载 $size MB，校验后由系统确认安装。请保持页面开启。")
                        .setNegativeButton("稍后",null).setPositiveButton("下载更新") { _, _ -> prepare(update) }.show()
                }
            }
        }
    }

    private fun verify(update: Release): Boolean = runCatching {
        require(file.length() == update.bytes)
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(65536)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
            }
        }
        require(digest.digest().joinToString("") { "%02x".format(it) } == update.sha256)
        val apk = checkNotNull(host.packageManager.getPackageArchiveInfo(file.absolutePath,
            PackageManager.GET_SIGNING_CERTIFICATES))
        require(apk.packageName == installed.packageName && apk.versionName == update.version &&
            apk.longVersionCode > installed.longVersionCode)
        val signer = checkNotNull(installed.signingInfo).apkContentsSigners.single()
        checkNotNull(apk.signingInfo).apkContentsSigners.single() == signer
    }.getOrDefault(false)

    private fun prepare(update: Release) = run("校验中…") {
        if (!verify(update)) {
            file.parentFile!!.mkdirs()
            val partial = File.createTempFile("eaime-", ".part", host.cacheDir)
            try {
                val request = Request.Builder().url(update.url).build()
                http.newCall(request).execute().use { response ->
                    if (response.code != 200) throw java.io.IOException()
                    val input = checkNotNull(response.body).byteStream()
                    partial.outputStream().use { out ->
                        val buffer = ByteArray(65536)
                        var count = 0L
                        var last = -1
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            count += n
                            require(count <= update.bytes)
                            out.write(buffer, 0, n)
                            val percent = (count * 100 / update.bytes).toInt()
                            if (percent != last) ui { button.text = "下载 $percent%" }
                            last = percent
                        }
                        require(count == update.bytes)
                    }
                }
                check(partial.renameTo(file))
                if (!verify(update)) { file.delete(); error("Bad package") }
            } finally { partial.delete() }
        }
        return@run { install(update) }
    }

    private fun install(update: Release) {
        if (!host.packageManager.canRequestPackageInstalls()) {
            alert = AlertDialog.Builder(host).setTitle("允许安装更新")
                .setMessage("请在系统设置中允许 Ea 输入法安装应用。返回后将显示系统安装确认页。")
                .setNegativeButton("取消",null).setPositiveButton("去设置") { _, _ ->
                    pending = update
                    runCatching { host.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + host.packageName))) }.onFailure {
                        pending = null
                        message("无法打开设置","请在系统设置中允许安装应用后重试。")
                    }
                }.show()
            return
        }
        runCatching {
            val uri = FileProvider.getUriForFile(host,host.packageName + ".updates",file)
            host.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        }.onFailure { message("无法安装","请检查系统安装权限后重试。") }
    }

    fun save(state: Bundle) { pending?.let { state.putString("update",json.toJson(it)) } }
    fun resume() {
        val update = pending ?: return
        pending = null
        if (host.packageManager.canRequestPackageInstalls()) prepare(update)
        else Toast.makeText(host,"未允许安装，更新已暂停",Toast.LENGTH_SHORT).show()
    }
    fun close() {
        closed = true
        alert?.dismiss()
        http.dispatcher.cancelAll()
        worker.shutdownNow()
    }
}
