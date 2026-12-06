package app.ridecompanion.adapters

import android.util.Log
import app.ridecompanion.core.Beacon
import app.ridecompanion.core.GroupCode
import app.ridecompanion.core.GroupEvent
import app.ridecompanion.core.GroupEventType
import app.ridecompanion.core.GroupLink
import app.ridecompanion.core.GroupState
import app.ridecompanion.core.JoinResult
import app.ridecompanion.core.Rider
import app.ridecompanion.core.RiderProfile
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout

/**
 * Group riding over Firebase Realtime Database (free Spark plan), signed in anonymously: each phone gets a hidden ID,
 * the rider never sees a sign-in screen. Layout (see database.rules.json for who may read and write what):
 *
 * ```
 * groups/<code>/meta            { lead, createdAt, expiresAt }
 * groups/<code>/members/<id>    { name, phone?, joinedAt }
 * groups/<code>/loc/<id>        { lat, lng, speed, heading?, time, movingAt }   latest position only, no trail
 * groups/<code>/events/<auto>   { type: sos | regroup, from, lat, lng, time }
 * ```
 * Ending the group deletes all of it.
 */
class FirebaseGroupLink : GroupLink {

    private val auth = FirebaseAuth.getInstance()
    private val db = FirebaseDatabase.getInstance()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow<GroupState?>(null)
    override val state: StateFlow<GroupState?> = _state

    private var group: DatabaseReference? = null
    private var listener: ValueEventListener? = null
    private var myId: String? = null

    private suspend fun signIn(): String = withTimeout(NETWORK_MS) {
        auth.currentUser?.uid ?: auth.signInAnonymously().await().user!!.uid
    }

    override suspend fun create(me: RiderProfile): String? {
        val uid = runCatching { signIn() }.onFailure { log("sign-in", it) }.getOrNull() ?: return null
        repeat(5) {
            val code = GroupCode.generate()
            val now = System.currentTimeMillis()
            val data = mapOf(
                "meta" to mapOf("lead" to uid, "createdAt" to ServerValue.TIMESTAMP, "expiresAt" to now + LIFETIME_MS),
                "members" to mapOf(uid to member(me)),
            )
            // The rules refuse a code that is already taken, so a clash just tries another.
            val ok = runCatching { withTimeout(NETWORK_MS) { db.getReference("groups/$code").setValue(data).await() } }
                .onFailure { log("create", it) }.isSuccess
            if (ok) { listen(code, uid); return code }
        }
        return null
    }

    override suspend fun join(code: String, me: RiderProfile): JoinResult {
        val uid = runCatching { signIn() }.getOrElse { return JoinResult.Failed(it.message ?: "offline") }
        return runCatching {
            withTimeout(NETWORK_MS) {
                val meta = db.getReference("groups/$code/meta").get().await()
                when {
                    !meta.exists() -> JoinResult.NoSuchGroup
                    (meta.child("expiresAt").getValue(Long::class.java) ?: 0L) < System.currentTimeMillis() -> JoinResult.Expired
                    else -> {
                        db.getReference("groups/$code/members/$uid").setValue(member(me)).await()
                        listen(code, uid)
                        JoinResult.Joined(code)
                    }
                }
            }
        }.getOrElse { log("join", it); JoinResult.Failed(it.message ?: "offline") }
    }

    override fun resume(code: String) {
        if (group?.key == code) return
        scope.launch {
            val uid = runCatching { signIn() }.getOrNull() ?: return@launch
            listen(code, uid)
        }
    }

    override fun updateProfile(me: RiderProfile) {
        val uid = myId ?: return
        group?.child("members")?.child(uid)?.updateChildren(mapOf("name" to me.name, "phone" to me.phone))
    }

    override fun sendBeacon(beacon: Beacon) {
        val uid = myId ?: return
        group?.child("loc")?.child(uid)?.setValue(
            mapOf(
                "lat" to beacon.lat,
                "lng" to beacon.lng,
                "speed" to beacon.speedKmh,
                "heading" to beacon.headingDeg?.toDouble(),
                "time" to beacon.timeMs,
                "movingAt" to beacon.movingAtMs,
            ),
        )
    }

    override fun sendEvent(type: GroupEventType, lat: Double, lng: Double) {
        val uid = myId ?: return
        group?.child("events")?.push()?.setValue(
            mapOf("type" to type.name.lowercase(), "from" to uid, "lat" to lat, "lng" to lng, "time" to System.currentTimeMillis()),
        )
    }

    override fun cancelEvent(id: String) {
        group?.child("events")?.child(id)?.removeValue()
    }

    override fun leave() {
        val g = group ?: return
        val uid = myId
        val lead = _state.value?.isLead == true
        stopListening()
        if (lead) {
            g.removeValue()
        } else if (uid != null) {
            g.child("loc").child(uid).removeValue()
            g.child("members").child(uid).removeValue()
        }
        _state.value = null
    }

    private fun listen(code: String, uid: String) {
        stopListening()
        myId = uid
        val ref = db.getReference("groups/$code")
        group = ref
        listener = ref.addValueEventListener(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val parsed = parse(code, uid, snapshot)
                // Gone (the lead ended it), expired, or this rider is no longer a member.
                if (parsed == null) { stopListening(); _state.value = null } else _state.value = parsed
            }

            override fun onCancelled(error: DatabaseError) {
                // Permission denied once the group is deleted or we were removed.
                Log.w(TAG, "group listener: ${error.message}")
                stopListening()
                _state.value = null
            }
        })
    }

    private fun stopListening() {
        listener?.let { group?.removeEventListener(it) }
        listener = null
        group = null
    }

    private fun parse(code: String, uid: String, s: DataSnapshot): GroupState? {
        if (!s.exists()) return null
        val meta = s.child("meta")
        val lead = meta.child("lead").getValue(String::class.java) ?: return null
        val expiresAt = meta.child("expiresAt").getValue(Long::class.java) ?: 0L
        if (expiresAt < System.currentTimeMillis()) return null
        val riders = s.child("members").children.mapNotNull { m ->
            val id = m.key ?: return@mapNotNull null
            Rider(id, m.child("name").getValue(String::class.java).orEmpty().ifBlank { "Rider" }, m.child("phone").getValue(String::class.java))
        }.associateBy { it.id }
        if (uid !in riders) return null
        val beacons = s.child("loc").children.mapNotNull { l ->
            val id = l.key ?: return@mapNotNull null
            val lat = l.child("lat").getValue(Double::class.java) ?: return@mapNotNull null
            val lng = l.child("lng").getValue(Double::class.java) ?: return@mapNotNull null
            val time = l.child("time").getValue(Long::class.java) ?: 0L
            id to Beacon(
                lat = lat,
                lng = lng,
                speedKmh = l.child("speed").getValue(Long::class.java)?.toInt() ?: 0,
                headingDeg = l.child("heading").getValue(Double::class.java)?.toFloat(),
                timeMs = time,
                movingAtMs = l.child("movingAt").getValue(Long::class.java) ?: time,
            )
        }.toMap()
        val events = s.child("events").children.mapNotNull { e ->
            val type = when (e.child("type").getValue(String::class.java)) {
                "sos" -> GroupEventType.SOS
                "regroup" -> GroupEventType.REGROUP
                else -> return@mapNotNull null
            }
            GroupEvent(
                id = e.key ?: return@mapNotNull null,
                type = type,
                fromId = e.child("from").getValue(String::class.java) ?: return@mapNotNull null,
                lat = e.child("lat").getValue(Double::class.java) ?: return@mapNotNull null,
                lng = e.child("lng").getValue(Double::class.java) ?: return@mapNotNull null,
                timeMs = e.child("time").getValue(Long::class.java) ?: 0L,
            )
        }.sortedBy { it.timeMs }
        return GroupState(code, lead, uid, expiresAt, riders, beacons, events)
    }

    private fun member(me: RiderProfile) = mapOf("name" to me.name.take(40), "phone" to me.phone, "joinedAt" to ServerValue.TIMESTAMP)

    private fun log(what: String, e: Throwable) = Log.w(TAG, "$what failed: ${e.message}")

    private companion object {
        const val TAG = "GroupLink"
        const val NETWORK_MS = 12_000L
        const val LIFETIME_MS = 24 * 60 * 60 * 1000L
    }
}
