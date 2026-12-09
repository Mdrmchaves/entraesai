package com.softwaremchaves.entraesai.data.sync

import com.softwaremchaves.entraesai.data.sync.crypto.WireRecord
import com.softwaremchaves.entraesai.domain.sync.DeviceRole
import com.softwaremchaves.entraesai.domain.sync.MergeBatch
import com.softwaremchaves.entraesai.domain.sync.SyncRecord
import com.softwaremchaves.entraesai.domain.sync.mergeAll
import java.io.IOException
import java.util.UUID

/** Armazenamento em memória com a mesma semântica do SyncStore (fila de sujos, mesclagem do :domain). */
class FakeStore : LocalSyncStore {
    val records = linkedMapOf<String, SyncRecord>()
    val dirty = linkedSetOf<String>()
    var stored: SyncAccount? = null
    var replaceCalls = 0

    /** Edição local: grava e suja. */
    fun edit(record: SyncRecord) {
        records[record.key] = record
        dirty += record.key
    }

    /** Linha que já veio sincronizada (limpa). */
    fun put(record: SyncRecord) {
        records[record.key] = record
    }

    override suspend fun pending() = dirty.mapNotNull { records[it] }

    override suspend fun markPushed(records: List<SyncRecord>) {
        for (r in records) if (this.records[r.key]?.hlc == r.hlc) dirty -= r.key
    }

    override suspend fun applyRemote(records: List<SyncRecord>, role: DeviceRole, lastSeq: Long): MergeBatch {
        val batch = mergeAll(this.records, records, role)
        for (a in batch.applied) {
            this.records[a.key] = a
            dirty -= a.key
        }
        stored = stored?.copy(lastSeq = lastSeq)
        return batch
    }

    override suspend fun replaceAllWith(records: List<SyncRecord>, account: SyncAccount) {
        replaceCalls++
        if (records.none { it.key == "plan/current/settings" && !it.deleted }) throw EmptyBudgetException()
        this.records.clear()
        dirty.clear()
        records.forEach { this.records[it.key] = it }
        stored = account
    }

    override suspend fun account() = stored
    override suspend fun unreadableAccountError(): String? = null

    override suspend fun saveAccount(account: SyncAccount, markAllDirty: Boolean) {
        stored = account
        if (markAllDirty) dirty += records.keys
    }

    override suspend fun clearAccount() {
        stored = null
    }

    override suspend fun recordResult(syncedAtMillis: Long?, error: String?) {
        stored = stored?.let {
            SyncAccount(it.serverUrl, it.budgetId, it.deviceId, it.deviceName, it.role, it.token, it.budgetKey, it.lastSeq, syncedAtMillis ?: it.lastSyncAtMillis, error)
        }
    }
}

/** Servidor em memória com as mesmas regras do server/src/sync.ts (papéis, stale, kind, clock, seq, páginas). */
class FakeServer(private val pageSize: Int = 500) : SyncApi {
    private class Device(val id: String, val role: String, var revoked: Boolean = false, val name: String)
    private class Stored(val kind: String, val hlc: String, val blob: String, val seq: Long)

    private val tokens = HashMap<String, Device>()
    private val devices = ArrayList<Device>()
    private val stored = LinkedHashMap<String, Stored>()
    private val invites = HashSet<String>()
    private var seq = 0L
    var budgetId = ""
    var verifier = ""
    var failNextSyncWith: IOException? = null
    var failAfterSyncCalls: Int? = null
    var clockRejectKeys = emptySet<String>()
    val syncRequests = mutableListOf<List<WireRecord>>()
    val removed = mutableListOf<String>()

    fun storedKeys() = stored.keys.toSet()
    fun revokeAll() = devices.forEach { it.revoked = true }
    fun inject(key: String, kind: String, hlc: String, blob: String) {
        stored[key] = Stored(kind, hlc, blob, ++seq)
    }

    private fun auth(a: ApiAuth) = tokens[a.token]?.takeIf { !it.revoked } ?: throw UnauthorizedException("Não autorizado.")
    private fun newDevice(role: String, name: String): Pair<Device, String> {
        val d = Device(UUID.randomUUID().toString(), role, name = name)
        val token = "token-" + UUID.randomUUID()
        tokens[token] = d
        devices += d
        return d to token
    }

    override suspend fun createBudget(serverUrl: String, deviceName: String, verifier: String): CreateBudgetResponse {
        budgetId = UUID.randomUUID().toString()
        this.verifier = verifier
        val (d, t) = newDevice("owner", deviceName)
        return CreateBudgetResponse(budgetId, d.id, t)
    }

    override suspend fun createInvite(auth: ApiAuth): InviteResponse {
        require(auth(auth).role == "owner") { "forbidden" }
        val code = "invite" + UUID.randomUUID().toString().take(8)
        invites += code
        return InviteResponse(code, 0)
    }

    override suspend fun join(serverUrl: String, budgetId: String, inviteCode: String, deviceName: String): JoinResponse {
        if (budgetId != this.budgetId || !invites.remove(inviteCode)) throw SyncApiException(404, "not_found", "Não encontrado.")
        val (d, t) = newDevice("member", deviceName)
        return JoinResponse(d.id, t, "member")
    }

    override suspend fun recover(serverUrl: String, budgetId: String, verifier: String, deviceName: String): JoinResponse {
        if (budgetId != this.budgetId || verifier != this.verifier) throw SyncApiException(404, "not_found", "Não encontrado.")
        devices.filter { it.role == "owner" }.forEach { it.revoked = true }
        val (d, t) = newDevice("owner", deviceName)
        return JoinResponse(d.id, t, "owner")
    }

    override suspend fun sync(auth: ApiAuth, since: Long, records: List<WireRecord>): SyncResponse {
        failNextSyncWith?.let { failNextSyncWith = null; throw it }
        failAfterSyncCalls?.let { left ->
            if (left <= 0) throw IOException("rede caiu")
            failAfterSyncCalls = left - 1
        }
        val dev = auth(auth)
        syncRequests += records
        val accepted = ArrayList<String>()
        val rejected = ArrayList<RejectedRecord>()
        for (r in records) {
            val cur = stored[r.key]
            when {
                dev.role == "member" && r.kind == "plan" -> rejected += RejectedRecord(r.key, "forbidden")
                r.key in clockRejectKeys -> rejected += RejectedRecord(r.key, "clock")
                cur != null && cur.kind != r.kind -> rejected += RejectedRecord(r.key, "kind")
                cur != null && cur.hlc >= r.hlc -> rejected += RejectedRecord(r.key, "stale")
                else -> {
                    stored[r.key] = Stored(r.kind, r.hlc, r.blob, ++seq)
                    accepted += r.key
                }
            }
        }
        val rows = stored.entries.filter { it.value.seq > since }.sortedBy { it.value.seq }
        val page = rows.take(pageSize)
        return SyncResponse(
            accepted, rejected,
            page.map { WireRecordSeq(it.key, it.value.kind, it.value.hlc, it.value.blob, it.value.seq) },
            page.lastOrNull()?.value?.seq ?: since,
            rows.size > pageSize,
        )
    }

    override suspend fun devices(auth: ApiAuth): List<DeviceInfo> {
        val me = auth(auth)
        return devices.map { DeviceInfo(it.id, it.name, it.role, 0, it.revoked, it.id == me.id) }
    }

    override suspend fun removeDevice(auth: ApiAuth, id: String) {
        val me = auth(auth)
        if (id != me.id && me.role != "owner") throw SyncApiException(403, "forbidden", "Apenas o dono.")
        devices.first { it.id == id }.revoked = true
        removed += id
    }

    override suspend fun transferOwnership(auth: ApiAuth, id: String) {
        val me = auth(auth)
        val target = devices.first { it.id == id }
        devices.remove(target)
        devices.remove(me)
        devices += Device(target.id, "owner", name = target.name).also { n -> tokens.filterValues { it === target }.keys.forEach { tokens[it] = n } }
        devices += Device(me.id, "member", name = me.name).also { n -> tokens.filterValues { it === me }.keys.forEach { tokens[it] = n } }
    }
}
