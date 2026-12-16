package cc.alinko.eaime

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors

internal class CloudState(
    val name: String? = null,
    val view: ShelfView? = null,
    val busy: Boolean = false,
    val signingIn: Boolean = false,
    val expired: Boolean = false,
    val message: String = "",
    val syncedAt: Long = 0,
    val loading: Boolean = false
) {
    val pending get() = view?.pending ?: 0
    val signedIn get() = name != null
    fun pendingLabel() = if (pending == 0) "账号收藏" else "待同步 $pending 条"
}

/** UI and IME share one session. Only the network worker ever handles credentials. */
internal class Alinko(context: Context, private val apiFactory: () -> CloudApi = { CloudApi() },
                      private val vault: Vault = Vault(context)) {
    companion object {
        @Volatile private var instance: Alinko? = null
        fun from(context: Context): Alinko = instance ?: synchronized(this) {
            instance ?: Alinko(context.applicationContext).also { instance = it }
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private val network = Executors.newSingleThreadExecutor()
    private val storage = Executors.newSingleThreadExecutor()
    private val listeners = mutableSetOf<() -> Unit>()
    private var account: Account? = null // network thread
    private var api = apiFactory()
    private var attempt: LoginAttempt? = null
    private var shelf: Shelf? = null
    @Volatile private var epoch = 0L
    private val gate = Any()
    private var refreshAgain = false
    private var retryDelay = 10000L
    private val retry = Runnable { refresh() }
    var state = CloudState(loading = true)
        private set(value) { field = value; listeners.toList().forEach { it() } }

    fun observe(callback: () -> Unit) { listeners.add(callback); callback() }
    fun remove(callback: () -> Unit) { listeners.remove(callback) }

    private fun checkSession(ticket: Long) = check(ticket == epoch)

    private fun openShelf(current: Account, ticket: Long): Shelf {
        val subject = current.subject
        val cached = vault.restore(subject)
        return Shelf(cached, { value ->
            synchronized(gate) {
                checkSession(ticket)
                vault.save(subject, value)
            }
        }, { item ->
            synchronized(gate) {
                checkSession(ticket)
                vault.photo(subject, item.id)
            }
        }) {
            main.post {
                if (ticket == epoch) state = updated()
            }
        }
    }

    init {
        network.execute {
            val loaded = runCatching {
                val current = vault.restore() ?: return@runCatching null
                val mirror = openShelf(current, 0)
                account = current
                current.name to mirror
            }
            main.post {
                if (epoch != 0L) return@post
                val result = loaded.getOrNull()
                shelf = result?.second
                state = CloudState(result?.first, shelf?.view,
                    message = if (loaded.isFailure) "本机账号缓存读取失败，请重新登录" else "")
                if (state.pending > 0 || listeners.isNotEmpty()) refresh()
            }
        }
    }

    private fun updated(busy: Boolean = state.busy, message: String = state.message,
                        expired: Boolean = state.expired, synced: Long = state.syncedAt) =
        CloudState(state.name, shelf?.view, busy = busy, message = message, expired = expired, syncedAt = synced)

    fun login(open: (String) -> Unit) {
        if (state.loading || state.busy || state.signingIn || (state.signedIn && !state.expired)) return
        val ticket = epoch
        val client = api
        val old = state
        state = CloudState(old.name, old.view, signingIn = true, expired = old.expired)
        network.execute {
            val result = runCatching {
                LoginAttempt().use { request ->
                    main.post {
                        if (ticket != epoch || !state.signingIn) request.close()
                        else {
                            attempt = request
                            runCatching { open(request.url.toString()) }.onFailure { request.close() }
                        }
                    }
                    val code = request.waitForCode()
                    checkSession(ticket)
                    val fresh = client.exchange(request, code)
                    val previous = account
                    if (previous != null && fresh.subject != previous.subject) throw DifferentAccount()
                    checkSession(ticket)
                    if (previous == null) vault.clear()
                    val mirror = if (previous == null) openShelf(fresh, ticket) else null
                    vault.remember(fresh)
                    account = fresh
                    fresh.name to mirror
                }
            }
            main.post {
                if (ticket != epoch) return@post
                attempt = null
                result.onSuccess { (name, newShelf) ->
                    if (newShelf != null) shelf = newShelf
                    state = CloudState(name, shelf?.view)
                    refresh()
                }.onFailure {
                    state = CloudState(old.name, shelf?.view, expired = old.expired,
                        message = if (it is DifferentAccount) "请先退出原账号，再登录其他账号" else "登录未完成，请重试")
                }
            }
        }
    }

    private class DifferentAccount : Exception()

    fun cancelLogin() {
        // Cancel the open browser callback, not the previously restored account.
        attempt?.close()
    }

    fun logout() {
        if (state.loading || state.signingIn || !state.signedIn) return
        ++epoch
        main.removeCallbacks(retry)
        refreshAgain = false
        val previousApi = api
        previousApi.cancel()
        api = apiFactory()
        shelf = null
        state = CloudState(loading = true)
        network.execute {
            val old = account
            account = null
            val cleared = runCatching { synchronized(gate) { vault.clear() } }
            main.post { state = CloudState(message = if (cleared.isFailure) "本机登出失败，请清除应用数据" else "") }
            if (old != null) runCatching { apiFactory().revoke(old) }
        }
    }

    // Called from explicit star or confirmed migration only. Never from onPrimaryClipChanged.
    fun save(items: () -> List<Addition>, done: (Boolean) -> Unit) {
        val target = shelf
        if (target == null || state.signingIn) { done(false); return }
        val ticket = epoch
        storage.execute {
            val ok = runCatching { checkSession(ticket); target.enqueue(items()) }.isSuccess
            main.post {
                if (ticket != epoch) { done(false); return@post }
                done(ok)
                if (ok) {
                    if (state.busy) refreshAgain = true else refresh()
                } else state = updated(message = "未能保存收藏，请检查本机空间或收藏数量")
            }
        }
    }

    private fun authorized(ticket: Long, client: CloudApi, force: Boolean): Account {
        checkSession(ticket)
        val current = account ?: throw SignInRequired()
        if (!force && current.expires > nowSeconds() + 60) return current
        val renewed = client.exchange(previous = current)
        checkSession(ticket)
        vault.remember(renewed)
        account = renewed
        return renewed
    }

    fun discardPendingPhoto(id: String) {
        val target = shelf ?: return
        if (state.busy || state.signingIn || id !in target.view.waiting) return
        val ticket = epoch
        state = updated(busy = true)
        storage.execute {
            val result = runCatching { checkSession(ticket); target.removePendingPhoto(id) }
            main.post {
                if (ticket != epoch) return@post
                state = updated(false, if (result.isSuccess) "" else "移除待传图片失败")
                if (result.isSuccess) refresh()
            }
        }
    }

    fun editorLaunch(done: (String?) -> Unit) {
        if (!state.signedIn || state.expired || state.signingIn || state.pending > 0) {
            done(null)
            return
        }
        val ticket = epoch
        val client = api
        network.execute {
            val secret = runCatching {
                client.editorLaunch(authorized(ticket, client, false))
            }.getOrNull()
            main.post { done(if (ticket == epoch) secret else null) }
        }
    }

    fun photo(id: String, meta: Photo, done: (ByteArray?) -> Unit) {
        val ticket = epoch
        val client = api
        val queued = state.view?.waiting?.contains(id) == true
        network.execute {
            val bytes = runCatching {
                checkSession(ticket)
                val owner = checkNotNull(account)
                if (queued) vault.photo(owner.subject, id).also(meta::validate)
                else client.download(authorized(ticket, client, false), meta)
            }.getOrNull()
            main.post { if (ticket == epoch) done(bytes) }
        }
    }

    fun refresh(readAll: Boolean = false) {
        val target = shelf ?: return
        if (state.busy || state.signingIn || state.expired) return
        main.removeCallbacks(retry)
        val ticket = epoch
        val client = api
        state = updated(true, "")
        network.execute {
            val result = runCatching {
                try {
                    target.sync(client, authorized(ticket, client, false), readAll)
                } catch (e: HttpFailure) {
                    if (e.status !in listOf(401,403)) throw e
                    target.sync(client, authorized(ticket, client, true), readAll)
                }
            }
            main.post {
                if (ticket != epoch) return@post
                val error = result.exceptionOrNull()
                val expired = error is SignInRequired || (error is HttpFailure && error.status in listOf(401,403))
                val message = when {
                    error == null -> ""
                    expired -> "登录过期，请在 Ea 输入法重新登录"
                    error is HttpFailure && error.status in listOf(413,507) -> "云端收藏空间已满，请整理后重试"
                    error is HttpFailure && error.status == 409 -> "其他设备正在修改收藏，请重试"
                    error is InvalidSnapshot -> "收藏数据无法读取，已保留原内容"
                    else -> "暂时无法同步，已保留本机内容"
                }
                state = updated(false, message, expired,
                    if (error == null) System.currentTimeMillis() else state.syncedAt)
                if (error == null) retryDelay = 10000L
                if (!expired && state.pending > 0) {
                    main.postDelayed(retry, if (refreshAgain) 0 else retryDelay)
                    retryDelay = (retryDelay * 2).coerceAtMost(300000L)
                }
                refreshAgain = false
            }
        }
    }
}
