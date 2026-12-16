package cc.alinko.eaime

import java.time.Instant
import java.util.UUID

internal interface FavoritesRemote {
    fun read(account: Account): String
    fun version(account: Account): Long
    fun commit(account: Account, operation: String): Long
}

internal class Addition(val text: String, val id: String = UUID.randomUUID().toString().replace("-", ""),
    val created: String = Instant.now().toString())

internal class Replica(val base: String? = null, val pending: List<Addition> = emptyList()) {
    fun plan(): Plan {
        val source = base ?: """{"version":0,"roots":[],"entries":{}}"""
        val result = Native.plan(source, json.toJson(pending)) ?: throw InvalidSnapshot()
        return json.fromJson(result, Plan::class.java)
    }
}
internal class InvalidSnapshot : Exception()
internal class Plan(val baseVersion: Long, val view: String, val commit: String?)
internal class ShelfView(val source: String, val pending: Int)

/**
 * One shelf per authenticated session. A single network worker exchanges only explicit new rows.
 * Additions on the storage worker are durable immediately, even during an outstanding fetch.
 */
internal class Shelf(initial: Replica, private val persist: (Replica) -> Unit,
                     private val changed: () -> Unit = {}) {
    private var replica = initial
    private var plan = replica.plan()
    @Volatile var view = ShelfView(plan.view, initial.pending.size)
        private set

    @Synchronized private fun install(next: Replica) {
        val nextPlan = next.plan()
        persist(next)
        replica = next
        plan = nextPlan
        view = ShelfView(nextPlan.view, next.pending.size)
        changed()
    }

    @Synchronized fun add(text: String) = enqueue(listOf(Addition(text)))

    @Synchronized fun enqueue(items: List<Addition>) {
        val staged = Replica(replica.base, (replica.pending + items).distinctBy { it.id })
        install(if (staged.plan().commit == null) Replica(replica.base) else staged)
    }

    @Synchronized private fun pulled(raw: String) {
        // Keep pending rows if the network was slow. Only acknowledge IDs already present.
        val compact = Replica(raw).plan().view
        val latest = Replica(compact, replica.pending)
        install(if (latest.plan().commit == null) Replica(compact) else latest)
    }

    @Synchronized private fun accepted(outgoing: Plan, sent: List<Addition>) {
        val acceptedIds = sent.map { it.id }.toSet()
        install(Replica(outgoing.view, replica.pending.filterNot { it.id in acceptedIds }))
    }

    fun sync(remote: FavoritesRemote, account: Account) {
        var checkedHead = false
        if (synchronized(this) { replica.base == null }) {
            pulled(remote.read(account))
            checkedHead = true
        }
        // Replaying the same base and additions generates the same receipt. A conflict
        // must reload the entire authoritative tree before rebuilding the tiny upsert.
        var conflicts = 0
        while (true) {
            val (outgoing, sent) = synchronized(this) { plan to replica.pending }
            val operation = outgoing.commit
            if (operation == null) {
                if (!checkedHead && remote.version(account) != outgoing.baseVersion) {
                    pulled(remote.read(account))
                }
                return
            }
            val version = try {
                remote.commit(account, operation)
            } catch (e: HttpFailure) {
                if (e.status != 409 || ++conflicts > 3) throw e
                pulled(remote.read(account))
                checkedHead = true
                continue
            }
            if (version != outgoing.baseVersion + 1) throw InvalidSnapshot()
            accepted(outgoing, sent)
            // A replayed receipt may refer to an older server version.
            checkedHead = false
        }
    }
}
