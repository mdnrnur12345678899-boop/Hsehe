package com.example.data

import android.content.Context
import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

@Keep
@IgnoreExtraProperties
data class UserWalletProfile(
    @DocumentId val userUid: String = "",
    val userName: String = "",
    val passwordHash: String = "",
    val balance: Double = 0.0,
    val totalEarned: Double = 0.0,
    val totalWithdrawn: Double = 0.0,
    val totalOtps: Long = 0L,
    val customRate: Double? = null,
    val isBlocked: Boolean = false,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class UserWithdrawRequest(
    @DocumentId val id: String = "",
    val agentId: String = "",
    val userUid: String = "",
    val userName: String = "",
    val paymentMethod: String = "Bkash",
    val accountNumber: String = "",
    val amount: Double = 0.0,
    val status: String = "PENDING",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

object UserWalletManager {
    private const val PREF_NAME = "rc_user_wallet_prefs"
    private const val KEY_USER_UID = "wallet_user_uid"
    private const val KEY_USER_NAME = "wallet_user_name"
    val DEFAULT_PAYMENT_METHODS = listOf("Bkash", "Nagad", "Rocket", "USDT")
    private val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    internal fun toSafeUserUid(cleanUser: String): String {
        val asciiSlug = cleanUser.lowercase(Locale.US)
            .replace(Regex("[^a-z0-9_\\-]"), "_")
            .replace(Regex("_+"), "_")
            .trim('_', '-')
        return if (asciiSlug.length >= 2 && asciiSlug.any { it.isLetterOrDigit() }) {
            asciiSlug.take(48)
        } else {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(cleanUser.lowercase(Locale.US).toByteArray(Charsets.UTF_8))
                .take(8)
                .joinToString("") { "%02x".format(it) }
            "u_$digest"
        }
    }

    private fun hashPass(pass: String, userUid: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("rc_user_${userUid}_$pass".toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun getLoggedInUserUid(context: Context): String {
        return context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getString(KEY_USER_UID, "")?.trim().orEmpty()
    }

    fun getLoggedInUserName(context: Context): String {
        return context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getString(KEY_USER_NAME, "")?.trim().orEmpty()
    }

    fun logoutUser(context: Context) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_USER_UID)
            .remove(KEY_USER_NAME)
            .apply()
    }

    private fun saveUserSession(context: Context, userUid: String, userName: String) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_USER_UID, userUid)
            .putString(KEY_USER_NAME, userName)
            .apply()
    }

    private fun mapFirestoreError(e: Exception): String {
        val ffe = generateSequence<Throwable>(e) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        return when (ffe?.code) {
            FirebaseFirestoreException.Code.PERMISSION_DENIED ->
                "সার্ভার অনুমতি দেয়নি (Permission Denied)। অ্যাডমিনের সাথে যোগাযোগ করুন।"
            FirebaseFirestoreException.Code.UNAVAILABLE,
            FirebaseFirestoreException.Code.DEADLINE_EXCEEDED ->
                "ইন্টারনেট সংযোগ দুর্বল বা অফলাইন। নেটওয়ার্ক চালু করে আবার চেষ্টা করুন।"
            else -> e.localizedMessage ?: "সার্ভারের সাথে সংযোগ ব্যর্থ হয়েছে।"
        }
    }

    suspend fun loginOrRegisterUser(
        context: Context,
        agentId: String,
        username: String,
        password: String,
        isSignUp: Boolean
    ): Result<UserWalletProfile> = withContext(Dispatchers.IO) {
        val cleanUser = username.trim()
        val cleanPass = password.trim()
        if (cleanUser.length !in 2..32) {
            return@withContext Result.failure(IllegalArgumentException("ইউজারনেম ২ থেকে ৩২ অক্ষরের মধ্যে দিন।"))
        }
        if (cleanPass.length < 4) {
            return@withContext Result.failure(IllegalArgumentException("পাসওয়ার্ড কমপক্ষে ৪ অক্ষরের দিন।"))
        }
        val cleanUid = toSafeUserUid(cleanUser)
        val cleanAgentId = agentId.trim()
        if (cleanAgentId.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("এজেন্ট তথ্য পাওয়া যায়নি।"))
        }

        try {
            val db = FirebaseManager.getFirestore(context)
            val userRef = db.collection("agents").document(cleanAgentId)
                .collection("users").document(cleanUid)
            val snap = try {
                userRef.get(Source.SERVER).await()
            } catch (serverErr: Exception) {
                if (isSignUp) throw serverErr
                userRef.get().await()
            }
            val passHash = hashPass(cleanPass, cleanUid)

            if (isSignUp) {
                if (snap.exists()) {
                    return@withContext Result.failure(IllegalStateException("এই ইউজারনেমটি ইতিমধ্যেই নেওয়া হয়েছে! লগইন করুন।"))
                }
                val payload = mapOf(
                    "userUid" to cleanUid,
                    "agentId" to cleanAgentId,
                    "userName" to cleanUser,
                    "passwordHash" to passHash,
                    "balance" to 0.0,
                    "totalEarned" to 0.0,
                    "totalWithdrawn" to 0.0,
                    "totalOtps" to 0L,
                    "isBlocked" to false,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                userRef.set(payload).await()
                val verifiedSnap = userRef.get(Source.SERVER).await()
                if (!verifiedSnap.exists()) {
                    return@withContext Result.failure(IllegalStateException("সার্ভারে অ্যাকাউন্ট সেভ নিশ্চিত করা যায়নি। আবার চেষ্টা করুন।"))
                }
                saveUserSession(context, cleanUid, cleanUser)
                Result.success(UserWalletProfile(userUid = cleanUid, userName = cleanUser))
            } else {
                if (!snap.exists()) {
                    return@withContext Result.failure(IllegalArgumentException("এই নামে কোনো অ্যাকাউন্ট নেই। নতুন অ্যাকাউন্ট খুলুন।"))
                }
                val storedHash = snap.getString("passwordHash").orEmpty()
                if (storedHash.isNotEmpty() && storedHash != passHash) {
                    return@withContext Result.failure(IllegalArgumentException("ভুল পাসওয়ার্ড! সঠিক পাসওয়ার্ড দিন।"))
                }
                val isBlocked = snap.getBoolean("isBlocked") ?: false
                if (isBlocked) {
                    return@withContext Result.failure(IllegalStateException("⛔ এজেন্ট আপনার অ্যাকাউন্টটি ব্লক করেছেন।"))
                }
                try {
                    userRef.update("updatedAt", FieldValue.serverTimestamp()).await()
                } catch (_: Throwable) {}
                val profile = snap.toObject(UserWalletProfile::class.java)
                    ?: UserWalletProfile(userUid = cleanUid, userName = cleanUser)
                saveUserSession(context, cleanUid, profile.userName.ifBlank { cleanUser })
                Result.success(profile)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IllegalStateException(mapFirestoreError(e), e))
        }
    }

    suspend fun fetchUserWalletOnce(
        context: Context,
        agentId: String,
        userUid: String
    ): Result<UserWalletProfile?> = withContext(Dispatchers.IO) {
        if (agentId.isBlank() || userUid.isBlank()) {
            return@withContext Result.success(null)
        }
        try {
            val db = FirebaseManager.getFirestore(context)
            val ref = db.collection("agents").document(agentId)
                .collection("users").document(userUid)
            val snap = try {
                ref.get(Source.SERVER).await()
            } catch (_: Exception) {
                ref.get().await()
            }
            val profile = if (snap.exists()) snap.toObject(UserWalletProfile::class.java) else null
            Result.success(profile)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun observeUserWallet(context: Context, agentId: String, userUid: String): Flow<UserWalletProfile?> = flow {
        if (agentId.isBlank() || userUid.isBlank()) {
            emit(null)
            return@flow
        }
        val db = FirebaseManager.getFirestore(context)
        emitAll(
            db.collection("agents")
                .document(agentId)
                .collection("users")
                .document(userUid)
                .snapshots()
                .map { snap ->
                    if (snap.exists()) snap.toObject(UserWalletProfile::class.java) else null
                }
                .catch { e ->
                    if (e is CancellationException) throw e
                }
        )
    }

    fun observeMinWithdraw(context: Context, agentId: String): Flow<Double> = flow {
        if (agentId.isBlank()) {
            emit(50.0)
            return@flow
        }
        val db = FirebaseManager.getFirestore(context)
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

    suspend fun fetchMinWithdrawOnce(context: Context, agentId: String): Double = withContext(Dispatchers.IO) {
        if (agentId.isBlank()) return@withContext 50.0
        try {
            val db = FirebaseManager.getFirestore(context)
            val ref = db.collection("agents").document(agentId)
                .collection("rates").document("withdraw_settings")
            val snap = try {
                ref.get(Source.SERVER).await()
            } catch (_: Exception) {
                ref.get().await()
            }
            if (!snap.exists()) 50.0
            else ((snap.get("minWithdraw") as? Number)?.toDouble() ?: 50.0).coerceAtLeast(1.0)
        } catch (_: Throwable) {
            50.0
        }
    }

    fun observeUserWithdrawRequests(context: Context, agentId: String, userUid: String): Flow<List<UserWithdrawRequest>> = flow {
        if (agentId.isBlank() || userUid.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val db = FirebaseManager.getFirestore(context)
        emitAll(
            db.collection("agents")
                .document(agentId)
                .collection("withdraw_requests")
                .whereEqualTo("userUid", userUid)
                .limit(100)
                .snapshots()
                .map { snap ->
                    snap.toObjects(UserWithdrawRequest::class.java)
                        .sortedByDescending { it.createdAt?.seconds ?: 0L }
                }
                .catch { e ->
                    if (e is CancellationException) throw e
                }
        )
    }

    fun observePaymentMethods(context: Context, agentId: String): Flow<List<String>> = flow {
        if (agentId.isBlank()) {
            emit(DEFAULT_PAYMENT_METHODS)
            return@flow
        }
        val db = FirebaseManager.getFirestore(context)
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

    suspend fun submitWithdrawRequest(
        context: Context,
        agentId: String,
        userUid: String,
        userName: String,
        paymentMethod: String,
        accountNumber: String,
        amount: Double
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val cleanNum = accountNumber.trim()
        if (cleanNum.length < 5) {
            return@withContext Result.failure(IllegalArgumentException("সঠিক অ্যাকাউন্ট নম্বর দিন।"))
        }
        if (amount <= 0.0) {
            return@withContext Result.failure(IllegalArgumentException("সঠিক পরিমাণ লিখুন।"))
        }

        try {
            val db = FirebaseManager.getFirestore(context)
            val minWithdraw = fetchMinWithdrawOnce(context, agentId)
            if (amount < minWithdraw) {
                val minText = if (minWithdraw % 1.0 == 0.0) {
                    minWithdraw.toInt().toString()
                } else {
                    String.format(Locale.US, "%.2f", minWithdraw)
                }
                return@withContext Result.failure(IllegalArgumentException("সর্বনিম্ন উইথড্র পরিমাণ ৳ $minText"))
            }

            val userRef = db.collection("agents").document(agentId).collection("users").document(userUid)
            val reqId = "wd_${UUID.randomUUID().toString().replace("-", "").take(14)}"
            val reqRef = db.collection("agents").document(agentId).collection("withdraw_requests").document(reqId)

            db.runTransaction { tx ->
                val userSnap = tx.get(userRef)
                if (!userSnap.exists()) {
                    throw IllegalStateException("ইউজার অ্যাকাউন্ট পাওয়া যায়নি।")
                }
                if (userSnap.getBoolean("isBlocked") == true) {
                    throw IllegalStateException("⛔ এজেন্ট আপনার অ্যাকাউন্টটি ব্লক করেছেন।")
                }
                val currentBal = (userSnap.get("balance") as? Number)?.toDouble() ?: 0.0
                if (currentBal < amount) {
                    throw IllegalStateException("পর্যাপ্ত ব্যালেন্স নেই! (বর্তমান ব্যালেন্স: ৳ ${String.format(Locale.US, "%.2f", currentBal)})")
                }
                tx.update(
                    userRef,
                    mapOf(
                        "balance" to (currentBal - amount),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                tx.set(
                    reqRef,
                    mapOf(
                        "agentId" to agentId,
                        "userUid" to userUid,
                        "userName" to userName,
                        "paymentMethod" to paymentMethod.trim(),
                        "accountNumber" to cleanNum,
                        "amount" to amount,
                        "status" to "PENDING",
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }.await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IllegalStateException(mapFirestoreError(e), e))
        }
    }

    fun recordOtpEarnedAsync(
        context: Context,
        provider: NumberApiProvider,
        phoneNumber: String
    ) {
        val appCtx = context.applicationContext
        val lock = AgentLockManager.getConfig(appCtx)
        val agentId = lock.agentId.trim()
        if (!lock.isLocked || agentId.isEmpty()) return

        bgScope.launch {
            try {
                val db = FirebaseManager.getFirestore(appCtx)
                val todayKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                val statsRef = db.collection("agents").document(agentId)
                    .collection("stats").document(todayKey)

                val fieldKey = when (provider) {
                    NumberApiProvider.STEX -> "stexCount"
                    NumberApiProvider.MK_NETWORK -> "mkCount"
                    NumberApiProvider.SL_VIRTUAL -> "slCount"
                    NumberApiProvider.ARZEN_SMS -> "arzenCount"
                }

                statsRef.set(
                    mapOf(
                        fieldKey to FieldValue.increment(1L),
                        "totalCount" to FieldValue.increment(1L),
                        "updatedAt" to FieldValue.serverTimestamp()
                    ),
                    SetOptions.merge()
                ).await()

                val userUid = getLoggedInUserUid(appCtx)
                if (userUid.isNotEmpty()) {
                    val userRef = db.collection("agents").document(agentId)
                        .collection("users").document(userUid)
                    val userSnap = try {
                        userRef.get(Source.SERVER).await()
                    } catch (_: Throwable) {
                        userRef.get().await()
                    }
                    if (userSnap.getBoolean("isBlocked") == true) {
                        return@launch
                    }

                    val ratesSnap = try {
                        db.collection("agents").document(agentId)
                            .collection("rates").document("current").get(Source.SERVER).await()
                    } catch (_: Throwable) {
                        db.collection("agents").document(agentId)
                            .collection("rates").document("current").get().await()
                    }
                    val globalRate = (ratesSnap.get("globalRate") as? Number)?.toDouble() ?: 5.0
                    val rangeRatesRaw = ratesSnap.get("rangeRates") as? Map<*, *>
                    val cleanDigits = phoneNumber.replace(Regex("[^0-9]"), "")
                    var matchedRangeRate: Double? = null
                    if (rangeRatesRaw != null) {
                        var longestMatch = 0
                        for ((k, v) in rangeRatesRaw) {
                            val prefix = k?.toString()?.trim().orEmpty()
                            val rVal = (v as? Number)?.toDouble()
                            if (prefix.isNotEmpty() && rVal != null &&
                                (cleanDigits.startsWith(prefix) || phoneNumber.startsWith(prefix)) &&
                                prefix.length > longestMatch
                            ) {
                                longestMatch = prefix.length
                                matchedRangeRate = rVal
                            }
                        }
                    }

                    val customUserRate = (userSnap.get("customRate") as? Number)?.toDouble()
                    val reward = customUserRate ?: matchedRangeRate ?: globalRate

                    val userName = getLoggedInUserName(appCtx).ifBlank { userUid }
                    userRef.set(
                        mapOf(
                            "userUid" to userUid,
                            "userName" to userName,
                            "agentId" to agentId,
                            "balance" to FieldValue.increment(reward),
                            "totalEarned" to FieldValue.increment(reward),
                            "totalOtps" to FieldValue.increment(1L),
                            "updatedAt" to FieldValue.serverTimestamp()
                        ),
                        SetOptions.merge()
                    ).await()
                }
            } catch (_: Throwable) {
                // Non-fatal stats update
            }
        }
    }
}
