package com.rc.agent.data

import android.content.Context
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.snapshots
import com.rc.agent.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class AgentRepository(private val context: Context) {

    companion object {
        val DEFAULT_PAYMENT_METHODS = listOf("Bkash", "Nagad", "Rocket", "USDT")
    }

    private val db: FirebaseFirestore
        get() = FirebaseFirestore.getInstance(context.applicationContext.getString(R.string.firestore_database_id))

    fun getTodayDateKey(): String {
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    }

    private fun mapAgentSession(doc: DocumentSnapshot): AgentSession {
        return AgentSession(
            agentId = doc.id,
            agentName = doc.getString("agentName") ?: "Agent",
            username = doc.getString("username").orEmpty(),
            adminUid = doc.getString("adminUid").orEmpty(),
            status = doc.getString("status") ?: "ACTIVE",
            portalStatus = doc.getString("portalStatus") ?: "ACTIVE",
            withdrawEnabled = doc.getBoolean("withdrawEnabled") ?: true,
            minWithdraw = doc.getDouble("minWithdraw") ?: 50.0,
            stexActive = doc.getBoolean("stexActive") ?: false,
            mkActive = doc.getBoolean("mkActive") ?: false,
            slActive = doc.getBoolean("slActive") ?: false,
            arzenActive = doc.getBoolean("arzenActive") ?: false,
            channelUrl = doc.getString("channelUrl").orEmpty()
        )
    }

    private fun mapFirestoreErrorMsg(e: Throwable): String {
        val ffe = generateSequence(e) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        return when (ffe?.code) {
            FirebaseFirestoreException.Code.PERMISSION_DENIED ->
                "ডাটাবেস অনুমতি পাওয়া যায়নি (Permission Denied)।"
            FirebaseFirestoreException.Code.UNAVAILABLE,
            FirebaseFirestoreException.Code.DEADLINE_EXCEEDED ->
                "ইন্টারনেট সংযোগ দুর্বল বা অফলাইন। নেটওয়ার্ক চেক করে রিফ্রেশ করুন।"
            else -> e.localizedMessage ?: "সার্ভারের সাথে সংযোগ ব্যর্থ হয়েছে।"
        }
    }

    suspend fun loginAgent(username: String, password: String): Result<AgentSession> = withContext(Dispatchers.IO) {
        val cleanUser = username.trim().lowercase(Locale.US)
        val cleanPass = password.trim()
        if (cleanUser.isEmpty() || cleanPass.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("ইউজারনেম এবং পাসওয়ার্ড উভয়ই প্রদান করুন।"))
        }

        try {
            val query = db.collection("agent_locks").whereEqualTo("username", cleanUser)
            val querySnapshot = try {
                query.get(Source.SERVER).await()
            } catch (serverErr: Exception) {
                val ffe = generateSequence<Throwable>(serverErr) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (ffe?.code == FirebaseFirestoreException.Code.UNAVAILABLE ||
                    ffe?.code == FirebaseFirestoreException.Code.DEADLINE_EXCEEDED
                ) {
                    query.get().await()
                } else {
                    throw serverErr
                }
            }

            if (querySnapshot.isEmpty) {
                return@withContext Result.failure(IllegalArgumentException("এই ইউজারনেমে কোনো এজেন্ট অ্যাকাউন্ট পাওয়া যায়নি। অ্যাডমিনের সাথে যোগাযোগ করুন।"))
            }

            val withPassword = querySnapshot.documents.filter { doc ->
                !doc.getString("passwordSalt").isNullOrBlank() &&
                    !doc.getString("passwordHash").isNullOrBlank()
            }
            if (withPassword.isEmpty()) {
                return@withContext Result.failure(IllegalStateException("এই অ্যাকাউন্টে পাসওয়ার্ড সেট করা নেই। অ্যাডমিন প্যানেল থেকে পাসওয়ার্ড সেট করুন।"))
            }

            val matched = withPassword.filter { doc ->
                val salt = doc.getString("passwordSalt").orEmpty()
                val hash = doc.getString("passwordHash").orEmpty()
                PasswordHasher.verifyPassword(cleanPass, salt, hash)
            }
            if (matched.isEmpty()) {
                return@withContext Result.failure(IllegalArgumentException("ভুল পাসওয়ার্ড! সঠিক পাসওয়ার্ড দিয়ে চেষ্টা করুন।"))
            }

            val bestDoc = matched.sortedWith(
                compareByDescending<DocumentSnapshot> {
                    val p = (it.getString("portalStatus") ?: "ACTIVE").equals("ACTIVE", ignoreCase = true)
                    val s = (it.getString("status") ?: "ACTIVE").equals("ACTIVE", ignoreCase = true)
                    p && s
                }.thenByDescending {
                    (it.getString("portalStatus") ?: "ACTIVE").equals("ACTIVE", ignoreCase = true)
                }.thenByDescending {
                    it.getTimestamp("updatedAt")?.seconds ?: 0L
                }
            ).first()

            val session = mapAgentSession(bestDoc)
            if (!session.isPortalActive) {
                return@withContext Result.failure(IllegalStateException("⛔ অ্যাডমিন আপনার RC AJENT অ্যাকাউন্টটি ব্লক করেছেন।"))
            }
            Result.success(session)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IllegalStateException(mapFirestoreErrorMsg(e), e))
        }
    }

    suspend fun refreshSession(agentId: String): Result<AgentSession?> = withContext(Dispatchers.IO) {
        try {
            val ref = db.collection("agent_locks").document(agentId)
            val snap = try {
                ref.get(Source.SERVER).await()
            } catch (serverErr: Exception) {
                val ffe = generateSequence<Throwable>(serverErr) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (ffe?.code == FirebaseFirestoreException.Code.UNAVAILABLE ||
                    ffe?.code == FirebaseFirestoreException.Code.DEADLINE_EXCEEDED
                ) {
                    ref.get().await()
                } else {
                    throw serverErr
                }
            }
            Result.success(if (snap.exists()) mapAgentSession(snap) else null)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IllegalStateException(mapFirestoreErrorMsg(e), e))
        }
    }

    fun observeAgentStatus(agentId: String): Flow<AgentSession?> = flow {
        emitAll(
            db.collection("agent_locks")
                .document(agentId)
                .snapshots()
                .map { snap ->
                    if (!snap.exists()) {
                        if (!snap.metadata.isFromCache) {
                            AgentSession(
                                agentId = agentId,
                                status = "BLOCKED",
                                portalStatus = "BLOCKED"
                            )
                        } else {
                            null
                        }
                    } else {
                        mapAgentSession(snap)
                    }
                }
                .catch { e ->
                    if (e is CancellationException) throw e
                }
        )
    }

    fun observeTodayStats(agentId: String): Flow<DailyOtpStatsDoc> = flow {
        val todayKey = getTodayDateKey()
        emitAll(
            db.collection("agents")
                .document(agentId)
                .collection("stats")
                .document(todayKey)
                .snapshots()
                .map { snap ->
                    if (snap.exists()) {
                        snap.toObject(DailyOtpStatsDoc::class.java) ?: DailyOtpStatsDoc(dateKey = todayKey)
                    } else {
                        DailyOtpStatsDoc(dateKey = todayKey)
                    }
                }
        )
    }

    fun observeOtpRates(agentId: String): Flow<OtpRatesDoc> = flow {
        emitAll(
            db.collection("agents")
                .document(agentId)
                .collection("rates")
                .document("current")
                .snapshots()
                .map { snap ->
                    if (snap.exists()) {
                        val gRate = snap.getDouble("globalRate") ?: 5.0
                        val rawRanges = snap.get("rangeRates") as? Map<*, *> ?: emptyMap<String, Any>()
                        val cleanRanges = rawRanges.entries.mapNotNull { entry ->
                            val k = entry.key?.toString() ?: return@mapNotNull null
                            val v = (entry.value as? Number)?.toDouble() ?: return@mapNotNull null
                            k to v
                        }.toMap()
                        OtpRatesDoc(id = "current", globalRate = gRate, rangeRates = cleanRanges)
                    } else {
                        OtpRatesDoc(id = "current", globalRate = 5.0, rangeRates = emptyMap())
                    }
                }
        )
    }

    suspend fun saveOtpRates(
        agentId: String,
        globalRate: Double,
        rangeRates: Map<String, Double>
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val payload = mapOf(
                "globalRate" to globalRate.coerceAtLeast(0.1),
                "rangeRates" to rangeRates,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("agents").document(agentId)
                .collection("rates").document("current")
                .set(payload)
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IllegalStateException(mapFirestoreErrorMsg(e), e))
        }
    }

    private fun mapWithdrawDoc(doc: DocumentSnapshot): WithdrawRequestDoc {
        return WithdrawRequestDoc(
            id = doc.id,
            agentId = doc.getString("agentId").orEmpty(),
            userUid = doc.getString("userUid").orEmpty(),
            userName = doc.getString("userName").orEmpty(),
            paymentMethod = doc.getString("paymentMethod") ?: "Bkash",
            accountNumber = doc.getString("accountNumber").orEmpty(),
            amount = (doc.get("amount") as? Number)?.toDouble() ?: 0.0,
            status = doc.getString("status") ?: WithdrawRequestDoc.STATUS_PENDING,
            createdAt = doc.getTimestamp("createdAt"),
            updatedAt = doc.getTimestamp("updatedAt")
        )
    }

    fun observeWithdrawRequests(agentId: String): Flow<Result<List<WithdrawRequestDoc>>> = flow {
        emitAll(
            db.collection("agents")
                .document(agentId)
                .collection("withdraw_requests")
                .limit(200)
                .snapshots()
                .map { snap ->
                    val list = snap.documents.map { mapWithdrawDoc(it) }
                        .sortedByDescending { it.createdAt?.seconds ?: 0L }
                    Result.success(list)
                }
                .catch { e ->
                    if (e is CancellationException) throw e
                    emit(Result.failure(IllegalStateException(mapFirestoreErrorMsg(e), e)))
                }
        )
    }

    suspend fun fetchWithdrawRequestsOnce(agentId: String): Result<List<WithdrawRequestDoc>> = withContext(Dispatchers.IO) {
        try {
            val snap = db.collection("agents")
                .document(agentId)
                .collection("withdraw_requests")
                .limit(200)
                .get(Source.SERVER)
                .await()
            val list = snap.documents
                .map { mapWithdrawDoc(it) }
                .sortedByDescending { it.createdAt?.seconds ?: 0L }
            Result.success(list)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IllegalStateException(mapFirestoreErrorMsg(e), e))
        }
    }

    fun observePaymentMethods(agentId: String): Flow<List<String>> = flow {
        emitAll(
            db.collection("agents")
                .document(agentId)
                .collection("rates")
                .document("payment_methods")
                .snapshots()
                .map { snap ->
                    if (!snap.exists()) {
                        DEFAULT_PAYMENT_METHODS
                    } else {
                        val raw = snap.get("methods") as? List<*>
                        raw?.mapNotNull { it?.toString()?.trim()?.takeIf { m -> m.isNotEmpty() } }
                            ?: DEFAULT_PAYMENT_METHODS
                    }
                }
                .catch { e ->
                    if (e is CancellationException) throw e
                    emit(DEFAULT_PAYMENT_METHODS)
                }
        )
    }

    suspend fun savePaymentMethods(
        agentId: String,
        methods: List<String>
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val clean = methods.map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
            db.collection("agents").document(agentId)
                .collection("rates").document("payment_methods")
                .set(
                    mapOf(
                        "methods" to clean,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IllegalStateException(mapFirestoreErrorMsg(e), e))
        }
    }

    suspend fun updateWithdrawRequestStatus(
        agentId: String,
        reqId: String,
        newStatus: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val agentRef = db.collection("agents").document(agentId)
            val reqRef = agentRef.collection("withdraw_requests").document(reqId)
            db.runTransaction { tx ->
                val reqSnap = tx.get(reqRef)
                if (!reqSnap.exists()) {
                    throw IllegalStateException("উইথড্র রিকোয়েস্ট পাওয়া যায়নি।")
                }
                val currentStatus = reqSnap.getString("status") ?: WithdrawRequestDoc.STATUS_PENDING
                if (!currentStatus.equals(WithdrawRequestDoc.STATUS_PENDING, ignoreCase = true)) {
                    throw IllegalStateException("এই রিকোয়েস্টটি ইতিমধ্যেই $currentStatus করা হয়েছে।")
                }
                val userUid = reqSnap.getString("userUid").orEmpty()
                val amount = reqSnap.getDouble("amount") ?: 0.0
                val userSnap = if (userUid.isNotEmpty() && amount > 0.0) {
                    tx.get(agentRef.collection("users").document(userUid))
                } else {
                    null
                }

                if (userSnap != null && userSnap.exists()) {
                    val userRef = userSnap.reference
                    if (newStatus.equals(WithdrawRequestDoc.STATUS_REJECTED, ignoreCase = true)) {
                        val currentBal = userSnap.getDouble("balance") ?: 0.0
                        tx.update(
                            userRef,
                            mapOf(
                                "balance" to (currentBal + amount),
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                    } else if (newStatus.equals(WithdrawRequestDoc.STATUS_APPROVED, ignoreCase = true)) {
                        val currentWithdrawn = userSnap.getDouble("totalWithdrawn") ?: 0.0
                        tx.update(
                            userRef,
                            mapOf(
                                "totalWithdrawn" to (currentWithdrawn + amount),
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                    }
                }

                tx.update(
                    reqRef,
                    mapOf(
                        "status" to newStatus,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }.await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IllegalStateException(mapFirestoreErrorMsg(e), e))
        }
    }

    private fun mapUserDoc(doc: DocumentSnapshot): UserBalanceDoc {
        val rawUid = doc.getString("userUid")?.takeIf { it.isNotBlank() } ?: doc.id
        return UserBalanceDoc(
            userUid = rawUid,
            userName = doc.getString("userName")?.takeIf { it.isNotBlank() } ?: rawUid,
            balance = (doc.get("balance") as? Number)?.toDouble() ?: 0.0,
            totalEarned = (doc.get("totalEarned") as? Number)?.toDouble() ?: 0.0,
            totalWithdrawn = (doc.get("totalWithdrawn") as? Number)?.toDouble() ?: 0.0,
            totalOtps = (doc.get("totalOtps") as? Number)?.toLong() ?: 0L,
            customRate = (doc.get("customRate") as? Number)?.toDouble(),
            isBlocked = doc.getBoolean("isBlocked") ?: false,
            updatedAt = doc.getTimestamp("updatedAt")
        )
    }

    fun observeUsers(agentId: String): Flow<Result<List<UserBalanceDoc>>> = flow {
        emitAll(
            db.collection("agents")
                .document(agentId)
                .collection("users")
                .limit(300)
                .snapshots()
                .map { snap ->
                    val list = snap.documents
                        .map { mapUserDoc(it) }
                        .sortedByDescending { it.updatedAt?.seconds ?: 0L }
                    Result.success(list)
                }
                .catch { e ->
                    if (e is CancellationException) throw e
                    emit(Result.failure(IllegalStateException(mapFirestoreErrorMsg(e), e)))
                }
        )
    }

    suspend fun fetchUsersOnce(agentId: String): Result<List<UserBalanceDoc>> = withContext(Dispatchers.IO) {
        try {
            val snap = db.collection("agents")
                .document(agentId)
                .collection("users")
                .limit(300)
                .get(Source.SERVER)
                .await()
            val list = snap.documents
                .map { mapUserDoc(it) }
                .sortedByDescending { it.updatedAt?.seconds ?: 0L }
            Result.success(list)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IllegalStateException(mapFirestoreErrorMsg(e), e))
        }
    }

    suspend fun setUserBlocked(
        agentId: String,
        userUid: String,
        blocked: Boolean
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            db.collection("agents").document(agentId)
                .collection("users").document(userUid)
                .set(
                    mapOf(
                        "userUid" to userUid,
                        "isBlocked" to blocked,
                        "updatedAt" to FieldValue.serverTimestamp()
                    ),
                    com.google.firebase.firestore.SetOptions.merge()
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IllegalStateException(mapFirestoreErrorMsg(e), e))
        }
    }

    suspend fun adjustUserBalance(
        agentId: String,
        userUid: String,
        delta: Double
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val userRef = db.collection("agents").document(agentId)
                .collection("users").document(userUid)
            db.runTransaction { tx ->
                val snap = tx.get(userRef)
                val currentBal = if (snap.exists()) ((snap.get("balance") as? Number)?.toDouble() ?: 0.0) else 0.0
                val currentEarned = if (snap.exists()) ((snap.get("totalEarned") as? Number)?.toDouble() ?: 0.0) else 0.0
                val newBal = (currentBal + delta).coerceAtLeast(0.0)
                val newEarned = if (delta > 0) currentEarned + delta else currentEarned
                val updates = mapOf(
                    "userUid" to userUid,
                    "balance" to newBal,
                    "totalEarned" to newEarned,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                tx.set(userRef, updates, com.google.firebase.firestore.SetOptions.merge())
            }.await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IllegalStateException(mapFirestoreErrorMsg(e), e))
        }
    }

    fun observeMinWithdraw(agentId: String): Flow<Double> = flow {
        emitAll(
            db.collection("agents")
                .document(agentId)
                .collection("rates")
                .document("withdraw_settings")
                .snapshots()
                .map { snap ->
                    if (!snap.exists()) {
                        50.0
                    } else {
                        ((snap.get("minWithdraw") as? Number)?.toDouble() ?: 50.0).coerceAtLeast(1.0)
                    }
                }
                .catch { e ->
                    if (e is CancellationException) throw e
                    emit(50.0)
                }
        )
    }

    suspend fun saveMinWithdraw(
        agentId: String,
        minWithdraw: Double
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val cleanMin = minWithdraw.coerceAtLeast(1.0)
        try {
            db.collection("agents").document(agentId)
                .collection("rates").document("withdraw_settings")
                .set(
                    mapOf(
                        "minWithdraw" to cleanMin,
                        "updatedAt" to FieldValue.serverTimestamp()
                    ),
                    com.google.firebase.firestore.SetOptions.merge()
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IllegalStateException(mapFirestoreErrorMsg(e), e))
        }
    }

    suspend fun setUserCustomRate(
        agentId: String,
        userUid: String,
        customRate: Double?
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            db.collection("agents").document(agentId)
                .collection("users").document(userUid)
                .set(
                    mapOf(
                        "userUid" to userUid,
                        "customRate" to customRate,
                        "updatedAt" to FieldValue.serverTimestamp()
                    ),
                    com.google.firebase.firestore.SetOptions.merge()
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IllegalStateException(mapFirestoreErrorMsg(e), e))
        }
    }
}
