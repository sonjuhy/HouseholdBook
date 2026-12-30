package com.budget.householdbook.data.sync

import android.app.Activity
import android.content.Context
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.budget.householdbook.core.database.AppDatabase
import com.budget.householdbook.data.local.dao.LedgerSpaceDao
import com.budget.householdbook.data.local.dao.TransactionDao
import com.budget.householdbook.data.local.entity.TransactionEntity
import com.budget.householdbook.data.work.BackgroundWorkScheduler
import com.budget.householdbook.domain.usecase.shouldUploadShared
import com.budget.householdbook.domain.model.RemoteCategory
import com.budget.householdbook.domain.model.SyncStatus
import com.budget.householdbook.domain.model.TransactionType
import com.budget.householdbook.domain.model.UserTier
import com.budget.householdbook.domain.usecase.SharedCategorySync
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.DocumentChange
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.budget.householdbook.domain.model.SharedRoomMembers
import com.budget.householdbook.domain.model.MemberNames
import com.budget.householdbook.domain.model.SharedRoomInfo
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.security.SecureRandom

/**
 * 구글 로그인 결과 및 서버에서 판별된 플랜(Free/Pro)·초대 정보
 */
data class GoogleLoginResult(
    val uid: String,
    val email: String,
    val displayName: String,
    val resolvedTier: UserTier,
    val inviteCode: String,
    val memberNamesCsv: String,
    val isInvitedJoin: Boolean,
    val isExistingUser: Boolean,
    val inviterName: String? = null
)

/**
 * 공유 장부 방의 멤버(memberEmails)가 아닌 계정으로 접근하려 할 때 발생
 */
class NotRoomMemberException(val inviteCode: String) : IllegalStateException(
    "초대받지 않은 공유 장부예요. 초대받은 구글 계정으로 로그인하거나 다시 초대를 요청해 주세요."
)

/**
 * Firebase(Google Auth + Cloud Firestore) 실시간 동기화 및 구글 계정 초대 매니저
 *
 * Firestore 구조 (`firestore.rules`와 함께 변경해야 함):
 * - `pro_members/{이메일}`: 함께 쓰기 허가 명단 (Firebase 콘솔에서만 관리, 앱은 읽기만)
 * - `users/{uid}`: 내 프로필·플랜 (본인만 접근)
 * - `invitations/{inviteCode}__{partnerEmail}`: 초대장 (초대한 멤버·초대받은 사람만 접근)
 * - `shared_spaces/{inviteCode}`: 방 정보 + `memberEmails` 멤버 명단 (멤버만 접근)
 * - `shared_spaces/{inviteCode}/transactions/{remoteId}`: 공통 생활비 내역 (멤버만 접근)
 *
 * 모든 클라우드 접근은 구글 공식 인증 창으로 로그인한 계정만 가능합니다 (익명 로그인 사용 안 함).
 */
class RemoteSyncManager(
    private val context: Context,
    private val transactionDao: TransactionDao,
    private val spaceDao: LedgerSpaceDao,
    private val workScheduler: BackgroundWorkScheduler,
    private val categorySync: SharedCategorySync
) {
    private val syncScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _lastSyncMessage = MutableStateFlow("이 휴대폰에 저장돼요")
    val lastSyncMessage: StateFlow<String> = _lastSyncMessage.asStateFlow()

    private var activeRoomCode: String? = null
    private var snapshotRegistration: ListenerRegistration? = null
    private var categoryRegistration: ListenerRegistration? = null

    // 이번 실행 중 공용 분류를 처음 맞춘 "이메일|초대번호" (그 뒤로는 바꾼 분류가 있을 때만 분류 목록을 읽음)
    private var categoriesSyncedRoomKey: String? = null

    // 마지막으로 받은 초대장을 확인한 시각 (앱을 열고 닫을 때마다 조회하지 않도록)
    private var lastInvitationCheckAt = 0L

    // 이번 실행 중 멤버 확인을 마친 "이메일|초대번호" (매 동기화마다 방 문서를 다시 읽지 않기 위함)
    private var verifiedRoomKey: String? = null

    fun isFirebaseConfigured(): Boolean {
        return runCatching {
            FirebaseApp.getApps(context).isNotEmpty()
        }.getOrDefault(false)
    }

    /**
     * 구글 공식 인증으로 로그인된 Firebase 사용자 (익명·이메일 없는 세션은 제외)
     */
    /**
     * Credential Manager의 'Google 계정으로 로그인' 창을 띄워 Google ID 토큰을 받음
     * - Firebase 콘솔에 앱 서명 SHA-1이 등록되어 있고, 그 뒤 받은 google-services.json에
     *   웹 클라이언트 ID(default_web_client_id)가 들어 있어야 동작
     */
    private suspend fun requestGoogleIdToken(activity: Activity): String {
        val webClientId = defaultWebClientId()
            ?: throw IllegalStateException(GOOGLE_SIGN_IN_SETUP_MESSAGE)
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(GetSignInWithGoogleOption.Builder(webClientId).build())
            .build()
        val response = try {
            CredentialManager.create(activity).getCredential(activity, request)
        } catch (e: GetCredentialCancellationException) {
            throw IllegalStateException("구글 로그인을 취소했습니다.", e)
        } catch (e: NoCredentialException) {
            throw IllegalStateException("이 기기에 로그인된 구글 계정이 없습니다. 기기 설정에서 구글 계정을 추가한 뒤 다시 시도해주세요.", e)
        } catch (e: GetCredentialException) {
            throw IllegalStateException(friendlySignInError(e), e)
        }
        val credential = response.credential
        if (credential is CustomCredential && credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
            return GoogleIdTokenCredential.createFrom(credential.data).idToken
        }
        throw IllegalStateException("구글 계정 정보를 받지 못했습니다. 다시 시도해주세요.")
    }

    /** google-services 플러그인이 만든 웹 클라이언트 ID (google-services.json에 OAuth 클라이언트가 없으면 null) */
    private fun defaultWebClientId(): String? {
        val resId = context.resources.getIdentifier("default_web_client_id", "string", context.packageName)
        return if (resId == 0) null else context.getString(resId).takeIf { it.isNotBlank() }
    }

    /** Firebase·Google 로그인 오류를 사용자가 할 일 위주의 문장으로 */
    private fun friendlySignInError(error: Throwable): String {
        val raw = "${error.message} ${error.cause?.message}"
        return when {
            listOf("INVALID_CERT_HASH", "28444", "Developer console is not set up", "10:").any { raw.contains(it) } ->
                GOOGLE_SIGN_IN_SETUP_MESSAGE
            raw.contains("network", ignoreCase = true) || raw.contains("7:") ->
                "인터넷 연결을 확인한 뒤 다시 시도해주세요."
            raw.contains("OPERATION_NOT_ALLOWED") || raw.contains("not enabled", ignoreCase = true) ->
                "Firebase 콘솔 > Authentication에서 Google 로그인을 사용 설정해주세요."
            else -> "구글 로그인 중 문제가 발생했습니다. (${error.message ?: error.javaClass.simpleName})"
        }
    }

    /** 지금 공유 장부에 업로드할 수 있는 상태인지 (Firebase 설정 + 구글 계정 로그인) */
    fun canSyncNow(): Boolean = isFirebaseConfigured() && currentGoogleUser() != null

    fun currentGoogleDisplayName(): String? =
        if (isFirebaseConfigured()) currentGoogleUser()?.displayName?.trim()?.takeIf { it.isNotBlank() } else null

    private fun currentGoogleUser(): FirebaseUser? {
        val user = FirebaseAuth.getInstance().currentUser ?: return null
        if (user.isAnonymous || user.email.isNullOrBlank()) return null
        if (user.providerData.none { it.providerId == GoogleAuthProvider.PROVIDER_ID }) return null
        return user
    }

    private suspend fun isApproved(firestore: FirebaseFirestore, email: String): Boolean =
        firestore.collection(PRO_MEMBERS).document(email).get().await().exists()

    /**
     * 로그인한 계정이 함께 쓰기 허가 명단에 있는지
     * @return 로그인하지 않았으면 false, 인터넷 오류 등으로 확인하지 못했으면 null
     */
    suspend fun isSharingApproved(): Boolean? {
        if (!isFirebaseConfigured()) return false
        val user = currentGoogleUser() ?: return false
        val email = user.email.orEmpty().trim().lowercase()
        return runCatching { isApproved(FirebaseFirestore.getInstance(), email) }.getOrNull()
    }

    private fun userProfileDoc(firestore: FirebaseFirestore, uid: String) =
        firestore.collection(USERS).document(uid)

    private fun invitationDoc(firestore: FirebaseFirestore, inviteCode: String, partnerEmail: String) =
        firestore.collection(INVITATIONS).document(invitationDocId(inviteCode, partnerEmail))

    private fun roomDoc(firestore: FirebaseFirestore, inviteCode: String) =
        firestore.collection(SHARED_SPACES).document(inviteCode)

    private fun roomTransactions(firestore: FirebaseFirestore, inviteCode: String) =
        roomDoc(firestore, inviteCode).collection("transactions")

    private fun roomCategories(firestore: FirebaseFirestore, inviteCode: String) =
        roomDoc(firestore, inviteCode).collection("categories")

    private fun DocumentSnapshot.toRemoteCategory(): RemoteCategory? {
        val name = getString("name")?.takeIf { it.isNotBlank() } ?: return null
        return RemoteCategory(
            remoteId = getString("remoteId") ?: id,
            parentRemoteId = getString("parentRemoteId"),
            transactionType = runCatching { TransactionType.valueOf(getString("transactionType").orEmpty()) }
                .getOrDefault(TransactionType.EXPENSE),
            name = name,
            emoji = getString("emoji").orEmpty().ifBlank { "🏷️" },
            colorHex = getString("colorHex") ?: "#2563EB",
            sortOrder = getLong("sortOrder")?.toInt() ?: 0,
            isArchived = getBoolean("isArchived") ?: false,
            updatedAt = getLong("updatedAt") ?: 0L
        )
    }

    private fun RemoteCategory.toPayload() = mapOf(
        "remoteId" to remoteId,
        "parentRemoteId" to parentRemoteId,
        "spaceId" to AppDatabase.SPACE_ID_SHARED,
        "transactionType" to transactionType.name,
        "name" to name,
        "emoji" to emoji,
        "colorHex" to colorHex,
        "sortOrder" to sortOrder,
        "isArchived" to isArchived,
        "updatedAt" to updatedAt
    )

    /**
     * 공용 분류 맞추기: 공유 장부의 분류를 먼저 받아 합친 뒤, 공유 장부에 없거나 내 쪽이 더 최근인 분류를 올림
     * (거래보다 먼저 올려야 상대 휴대폰이 거래의 분류를 찾을 수 있음)
     */
    private suspend fun syncCategories(firestore: FirebaseFirestore, inviteCode: String) {
        val ref = roomCategories(firestore, inviteCode)
        val remote = ref.get().await().documents.mapNotNull { it.toRemoteCategory() }
        categorySync.applyRemote(remote, isFullSnapshot = true)

        val remoteUpdatedAt = remote.associate { it.remoteId to it.updatedAt }
        val uploads = categorySync.toUpload(remoteUpdatedAt)
        uploads.chunked(400).forEach { chunk ->
            val batch = firestore.batch()
            chunk.forEach { (_, category) -> batch.set(ref.document(category.remoteId), category.toPayload()) }
            batch.commit().await()
        }
        categorySync.markUploaded(uploads.map { it.first }, remoteUpdatedAt)
    }

    /** 거래가 가리키는 공용 분류가 아직 내 휴대폰에 없으면 공유 장부에서 (대분류까지) 받아옴 */
    private suspend fun resolveSharedCategoryId(inviteCode: String, remoteId: String?): Long? {
        if (remoteId.isNullOrBlank()) return null
        categorySync.localIdOf(remoteId)?.let { return it }
        return runCatching {
            val ref = roomCategories(FirebaseFirestore.getInstance(), inviteCode)
            val category = ref.document(remoteId).get().await().toRemoteCategory() ?: return null
            val parent = category.parentRemoteId
                ?.takeIf { categorySync.localIdOf(it) == null }
                ?.let { ref.document(it).get().await().toRemoteCategory() }
            categorySync.applyRemote(listOfNotNull(parent, category))
            categorySync.localIdOf(remoteId)
        }.getOrNull()
    }

    /**
     * 방 문서를 확인해 내가 멤버인지 검증합니다. 방이 아직 없으면 [allowCreate]일 때 내가 방장인 새 방을 만듭니다.
     * 멤버가 아니면 [NotRoomMemberException]을 던집니다.
     */
    private suspend fun ensureRoomMembership(
        firestore: FirebaseFirestore,
        inviteCode: String,
        uid: String,
        email: String,
        memberNamesCsv: String?,
        allowCreate: Boolean
    ) {
        val ref = roomDoc(firestore, inviteCode)
        val snap = try {
            ref.get().await()
        } catch (e: FirebaseFirestoreException) {
            if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                throw NotRoomMemberException(inviteCode)
            }
            throw e
        }
        val now = System.currentTimeMillis()

        if (!snap.exists()) {
            if (!allowCreate) throw NotRoomMemberException(inviteCode)
            ref.set(
                mapOf(
                    "inviteCode" to inviteCode,
                    "ownerUid" to uid,
                    "ownerEmail" to email,
                    "memberEmails" to listOf(email),
                    "joinedEmails" to listOf(email),
                    "memberNames" to mapOf(email to myDisplayName()),
                    "memberNamesCsv" to memberNamesCsv.orEmpty(),
                    "createdAt" to now,
                    "updatedAt" to now
                )
            ).await()
        } else {
            val members = (snap.get("memberEmails") as? List<*>)?.filterIsInstance<String>().orEmpty()
            if (email !in members) throw NotRoomMemberException(inviteCode)
            if (!memberNamesCsv.isNullOrBlank() && snap.getString("memberNamesCsv") != memberNamesCsv) {
                ref.set(
                    mapOf("memberNamesCsv" to memberNamesCsv, "updatedAt" to now),
                    SetOptions.merge()
                ).await()
            }
        }
        verifiedRoomKey = "$email|$inviteCode"
    }

    /**
     * 내 이메일로 도착한 대기 중(PENDING) 초대장 중 가장 최근 것
     */
    private suspend fun findPendingInvitation(firestore: FirebaseFirestore, email: String): DocumentSnapshot? {
        return firestore.collection(INVITATIONS)
            .whereEqualTo("partnerEmail", email)
            .get()
            .await()
            .documents
            .filter { it.getString("status") == "PENDING" }
            .maxByOrNull { it.getLong("createdAt") ?: 0L }
    }

    /**
     * 내 이메일로 온 대기 중 초대장 중 지금 들어갈 수 있는 것
     * (방이 사라졌거나 명단에서 빠진 초대장은 거절 처리하고 null)
     */
    private suspend fun findUsableInvitation(firestore: FirebaseFirestore, uid: String, email: String): DocumentSnapshot? {
        return findPendingInvitation(firestore, email)?.takeIf { invite ->
            val code = invite.getString("inviteCode")?.takeIf { isValidInviteCode(it) }
            val usable = code != null && try {
                ensureRoomMembership(firestore, code, uid, email, memberNamesCsv = null, allowCreate = false)
                true
            } catch (e: NotRoomMemberException) {
                false // 인터넷 오류 등 다른 실패는 그대로 호출한 쪽에 알림
            }
            if (!usable) {
                runCatching {
                    invite.reference.set(
                        mapOf("status" to "DECLINED", "partnerUid" to uid),
                        SetOptions.merge()
                    ).await()
                }
            }
            usable
        }
    }

    /** 초대 수락: 방 문서·초대장·내 프로필에 기록하고 이 휴대폰의 공통 생활비를 그 공유 장부로 연결 */
    private suspend fun acceptInvitation(
        firestore: FirebaseFirestore,
        inviteSnap: DocumentSnapshot,
        uid: String,
        email: String,
        displayName: String
    ): GoogleLoginResult {
        val now = System.currentTimeMillis()
        val invitedCode = inviteSnap.getString("inviteCode")!!
        val inviterName = inviteSnap.getString("inviterName") ?: "파트너"
        val memberNamesCsv = inviteSnap.getString("memberNamesCsv")
            ?.takeIf { it.isNotBlank() }
            ?: "$inviterName, $displayName"

        // 초대한 사람이 이미 방 멤버(memberEmails)에 내 이메일을 추가해 두었으므로 멤버 확인만 수행
        ensureRoomMembership(
            firestore = firestore,
            inviteCode = invitedCode,
            uid = uid,
            email = email,
            memberNamesCsv = memberNamesCsv,
            allowCreate = false
        )

        // 방 문서에 '참여 중'으로 기록 (방장이 멤버 관리 화면에서 수락 여부를 볼 수 있도록)
        roomDoc(firestore, invitedCode).set(
            mapOf(
                "joinedEmails" to FieldValue.arrayUnion(email),
                "memberNames" to mapOf(email to displayName),
                "updatedAt" to now
            ),
            SetOptions.merge()
        ).await()

        // 초대를 받은 구글 계정은 즉시 프리미엄(함께 쓰기) 및 해당 초대방으로 자동 연결
        val resolvedTier = UserTier.PRO
        inviteSnap.reference.set(
            mapOf(
                "status" to "ACCEPTED",
                "acceptedAt" to now,
                "partnerUid" to uid,
                "partnerName" to displayName
            ),
            SetOptions.merge()
        ).await()

        userProfileDoc(firestore, uid).set(
            mapOf(
                "uid" to uid,
                "email" to email,
                "displayName" to displayName,
                "userTier" to resolvedTier.name,
                "inviteCode" to invitedCode,
                "memberNamesCsv" to memberNamesCsv,
                "updatedAt" to now
            ),
            SetOptions.merge()
        ).await()

        spaceDao.updateShareConfig(
            spaceId = AppDatabase.SPACE_ID_SHARED,
            memberNamesCsv = memberNamesCsv,
            inviteCode = invitedCode,
            isShared = true
        )

        return GoogleLoginResult(
            uid = uid,
            email = email,
            displayName = displayName,
            resolvedTier = resolvedTier,
            inviteCode = invitedCode,
            memberNamesCsv = memberNamesCsv,
            isInvitedJoin = true,
            isExistingUser = true,
            inviterName = inviterName
        )
    }

    /**
     * 이미 로그인해 둔 상태에서 내 이메일로 새 초대장이 왔으면 수락해 그 공유 장부로 연결
     * (로그인할 때만 확인하면, 로그인해 둔 사람은 초대를 받아도 다시 로그인해야 했음)
     * - 앱을 열거나 다시 돌아올 때마다 부르므로 [INVITATION_CHECK_INTERVAL_MS] 안에는 다시 조회하지 않음
     * @param preferredName 장부에 표시할 내 이름 (비어 있으면 구글 프로필 이름)
     * @return 수락한 초대 (로그인하지 않았거나 받은 초대가 없으면 null)
     */
    suspend fun acceptPendingInvitationIfSignedIn(preferredName: String?): Result<GoogleLoginResult?> {
        if (!isFirebaseConfigured()) return Result.success(null)
        val user = currentGoogleUser() ?: return Result.success(null)
        val nowMs = System.currentTimeMillis()
        if (nowMs - lastInvitationCheckAt < INVITATION_CHECK_INTERVAL_MS) return Result.success(null)
        lastInvitationCheckAt = nowMs
        return runCatching {
            val email = user.email.orEmpty().trim().lowercase()
            val firestore = FirebaseFirestore.getInstance()
            if (!isApproved(firestore, email)) return@runCatching null
            val invite = findUsableInvitation(firestore, user.uid, email) ?: return@runCatching null
            val displayName = preferredName?.trim()?.takeIf { it.isNotBlank() }
                ?: user.displayName?.trim()?.takeIf { it.isNotBlank() }
                ?: email.substringBefore("@")
            acceptInvitation(firestore, invite, user.uid, email, displayName)
        }.onFailure { lastInvitationCheckAt = 0L }
    }

    /**
     * 구글 계정으로 로그인하고, Firestore에서
     * 1) 도착한 초대장(`invitations`)이 있는지 확인하고,
     * 2) 기존 회원(`users`)의 플랜이 PRO인지 FREE인지 확인하여 그에 맞게 자동으로 설정합니다.
     *
     * 이메일을 직접 입력해도 반드시 구글 공식 인증 창으로 본인 확인을 거치며,
     * 인증된 계정이 입력한 이메일과 다르면 로그인하지 않습니다.
     */
    suspend fun signInWithGoogleAccount(
        activity: Activity?,
        manualGoogleEmail: String? = null,
        manualDisplayName: String? = null
    ): Result<GoogleLoginResult> {
        if (!isFirebaseConfigured()) {
            return Result.failure(IllegalStateException("Firebase 설정(google-services.json)을 확인해주세요."))
        }

        return runCatching {
            val auth = FirebaseAuth.getInstance()
            val requestedEmail = manualGoogleEmail?.trim()?.lowercase().orEmpty()

            // 1. 이미 같은 구글 계정으로 인증되어 있으면 재사용, 아니면 공식 Google OAuth 창으로 로그인
            var user = currentGoogleUser()
                ?.takeIf { requestedEmail.isBlank() || it.email?.lowercase() == requestedEmail }
            if (user == null) {
                if (activity == null) {
                    throw IllegalStateException("구글 인증 창을 열 수 없습니다. 앱 화면에서 다시 시도해주세요.")
                }
                // 예전 버전의 익명 세션이나 다른 구글 계정 세션은 정리
                if (auth.currentUser != null) auth.signOut()
                // Firebase가 Android에 권장하는 방식: Credential Manager로 Google ID 토큰을 받아 Firebase에 로그인
                // (이전에는 OAuthProvider("google.com") 웹 창을 띄웠으나 Firebase 문서의 Android용 Google 로그인 방식이 아님)
                val idToken = requestGoogleIdToken(activity)
                val credential = GoogleAuthProvider.getCredential(idToken, null)
                user = try {
                    auth.signInWithCredential(credential).await().user
                } catch (e: Exception) {
                    throw IllegalStateException(friendlySignInError(e), e)
                }
            }

            val email = user?.email?.trim()?.lowercase().orEmpty()
            if (user == null || email.isBlank()) {
                auth.signOut()
                throw IllegalStateException("구글 계정 정보를 확인하지 못했습니다. 다시 로그인해주세요.")
            }
            if (requestedEmail.isNotBlank() && requestedEmail != email) {
                auth.signOut()
                throw IllegalArgumentException(
                    "입력한 이메일($requestedEmail)과 인증한 구글 계정($email)이 다릅니다. 같은 계정으로 다시 로그인해주세요."
                )
            }

            val uid = user.uid
            val displayName = manualDisplayName?.trim()?.takeIf { it.isNotBlank() }
                ?: user.displayName?.trim()?.takeIf { it.isNotBlank() }
                ?: email.substringBefore("@")

            val firestore = FirebaseFirestore.getInstance()
            val now = System.currentTimeMillis()
            val userDocRef = userProfileDoc(firestore, uid)

            // 2. 허가받은 계정은 내 구글 이메일로 도착한 '함께 쓰기 초대장'이 있으면 수락하고 그 공유 장부로 연결
            val approved = isApproved(firestore, email)
            if (approved) {
                findUsableInvitation(firestore, uid, email)?.let { invite ->
                    return@runCatching acceptInvitation(firestore, invite, uid, email, displayName)
                }
            }

            // 3. 기존에 가입된 구글 계정 프로필에서 PRO인지 FREE인지 확인 (허가가 없으면 저장된 값과 관계없이 FREE)
            val userSnap = userDocRef.get().await()

            if (userSnap.exists()) {
                val savedTierStr = userSnap.getString("userTier") ?: UserTier.FREE.name
                val resolvedTier = runCatching { UserTier.valueOf(savedTierStr) }
                    .getOrDefault(UserTier.FREE)
                    .takeIf { approved }
                    ?: UserTier.FREE
                val savedInviteCode = userSnap.getString("inviteCode")
                    ?.takeIf { isValidInviteCode(it) }
                    ?: generateInviteCode()
                // 직접 바꾼 이름이 있으면 그 이름, 없거나 예전 예시 이름이면 구글 프로필 이름
                val savedName = userSnap.getString("displayName")
                    ?.takeIf { it.isNotBlank() && it != MemberNames.LEGACY_PLACEHOLDER_NAME }
                    ?: displayName
                val savedMembers = MemberNames.clean(userSnap.getString("memberNamesCsv").orEmpty(), savedName)
                    .joinToString(", ")
                    .ifBlank { savedName }

                userDocRef.set(
                    mapOf(
                        "uid" to uid,
                        "email" to email,
                        "displayName" to savedName,
                        "inviteCode" to savedInviteCode,
                        "lastLoginAt" to now
                    ),
                    SetOptions.merge()
                ).await()

                spaceDao.updateShareConfig(
                    spaceId = AppDatabase.SPACE_ID_SHARED,
                    memberNamesCsv = savedMembers,
                    inviteCode = if (resolvedTier == UserTier.PRO) savedInviteCode else null,
                    isShared = resolvedTier == UserTier.PRO
                )

                return@runCatching GoogleLoginResult(
                    uid = uid,
                    email = email,
                    displayName = savedName,
                    resolvedTier = resolvedTier,
                    inviteCode = savedInviteCode,
                    memberNamesCsv = savedMembers,
                    isInvitedJoin = false,
                    isExistingUser = true
                )
            }

            // 4. 처음 로그인한 신규 구글 계정인 경우: 기본(FREE)으로 시작하고 프로필을 Firestore에 생성
            val newTier = UserTier.FREE
            val generatedCode = generateInviteCode()
            val defaultMembers = displayName

            userDocRef.set(
                mapOf(
                    "uid" to uid,
                    "email" to email,
                    "displayName" to displayName,
                    "userTier" to newTier.name,
                    "inviteCode" to generatedCode,
                    "memberNamesCsv" to defaultMembers,
                    "createdAt" to now,
                    "updatedAt" to now
                )
            ).await()

            spaceDao.updateShareConfig(
                spaceId = AppDatabase.SPACE_ID_SHARED,
                memberNamesCsv = defaultMembers,
                inviteCode = null,
                isShared = false
            )

            GoogleLoginResult(
                uid = uid,
                email = email,
                displayName = displayName,
                resolvedTier = newTier,
                inviteCode = generatedCode,
                memberNamesCsv = defaultMembers,
                isInvitedJoin = false,
                isExistingUser = false
            )
        }
    }

    /**
     * 사용자가 플랜(Free/Pro)이나 공유 멤버를 변경했을 때 Firestore 프로필에도 저장합니다.
     * 구글 계정으로 로그인되어 있지 않으면 아무것도 하지 않습니다.
     */
    suspend fun syncUserProfileTierToCloud(
        email: String,
        displayName: String,
        tier: UserTier,
        inviteCode: String?,
        memberNamesCsv: String
    ) {
        if (!isFirebaseConfigured() || email.isBlank()) return
        runCatching {
            val user = currentGoogleUser() ?: return@runCatching
            val userEmail = user.email.orEmpty().trim().lowercase()
            if (userEmail != email.trim().lowercase()) return@runCatching
            val firestore = FirebaseFirestore.getInstance()
            val payload = buildMap<String, Any> {
                put("uid", user.uid)
                put("email", userEmail)
                put("displayName", displayName)
                put("userTier", tier.name)
                put("memberNamesCsv", memberNamesCsv)
                put("updatedAt", System.currentTimeMillis())
                inviteCode?.takeIf { isValidInviteCode(it) }?.let { put("inviteCode", it) }
            }
            userProfileDoc(firestore, user.uid).set(payload, SetOptions.merge()).await()
        }
    }

    /**
     * 상대방의 구글 계정(이메일)으로 함께 쓰기 초대장을 발송합니다.
     * 상대방 이메일을 방 멤버(memberEmails)에 추가하므로, 상대방이 해당 구글 계정으로 로그인하면
     * 초대번호 입력 없이도 자동으로 프리미엄 공유 장부에 연결됩니다.
     */
    suspend fun sendGoogleAccountInvitation(
        inviterEmail: String,
        inviterName: String,
        partnerGoogleEmail: String,
        partnerName: String,
        inviteCode: String
    ): Result<String> {
        if (!isFirebaseConfigured()) {
            return Result.failure(IllegalStateException("Firebase 연결을 확인해주세요."))
        }
        val user = currentGoogleUser()
            ?: return Result.failure(IllegalStateException("함께 쓰기 초대는 구글 계정으로 로그인한 뒤 보낼 수 있습니다."))
        val myEmail = user.email.orEmpty().trim().lowercase()
        val cleanPartnerEmail = partnerGoogleEmail.trim().lowercase()
        if (!cleanPartnerEmail.contains("@") || cleanPartnerEmail.contains("/")) {
            return Result.failure(IllegalArgumentException("초대할 분의 올바른 구글 이메일(예: partner@gmail.com)을 입력해주세요."))
        }
        if (cleanPartnerEmail == myEmail) {
            return Result.failure(IllegalArgumentException("내 구글 계정이 아닌 상대방의 이메일을 입력해주세요."))
        }
        if (inviterEmail.isNotBlank() && inviterEmail.trim().lowercase() != myEmail) {
            return Result.failure(IllegalStateException("로그인 정보가 바뀌었습니다. 구글 계정으로 다시 로그인해주세요."))
        }

        return runCatching {
            val firestore = FirebaseFirestore.getInstance()
            if (!isApproved(firestore, myEmail)) throw IllegalStateException(NOT_APPROVED_MESSAGE)
            if (!isApproved(firestore, cleanPartnerEmail)) {
                throw IllegalStateException("$cleanPartnerEmail 계정은 아직 함께 쓰기 허가를 받지 않았어요.")
            }
            val now = System.currentTimeMillis()
            val cleanCode = inviteCode.trim().uppercase().takeIf { isValidInviteCode(it) }
                ?: generateInviteCode()
            val resolvedPartnerName = partnerName.trim().ifBlank { cleanPartnerEmail.substringBefore("@") }
            val resolvedInviterName = inviterName.trim().ifBlank { "나" }
            val combinedMembers = "$resolvedInviterName, $resolvedPartnerName"

            // 1. 내가 이 방의 멤버인지 확인 (방이 없으면 내가 방장인 새 방 생성)
            ensureRoomMembership(
                firestore = firestore,
                inviteCode = cleanCode,
                uid = user.uid,
                email = myEmail,
                memberNamesCsv = null,
                allowCreate = true
            )

            // 2. 상대방 이메일을 방 멤버로 추가 (규칙상 초대장보다 먼저 추가되어 있어야 함)
            //    joinedEmails에는 넣지 않음 → 상대가 로그인해 수락하기 전까지 '수락 대기'
            val roomSnap = roomDoc(firestore, cleanCode).get().await()
            val payload = mutableMapOf<String, Any>(
                "memberNamesCsv" to combinedMembers,
                "memberEmails" to FieldValue.arrayUnion(cleanPartnerEmail),
                "memberNames" to mapOf(cleanPartnerEmail to resolvedPartnerName),
                "updatedAt" to now
            )
            // 참여 기록이 없던 예전 방: 지금까지의 멤버는 모두 참여한 것으로 기록 (방장만 가능)
            if (!roomSnap.contains("joinedEmails") && roomSnap.getString("ownerEmail") == myEmail) {
                payload["joinedEmails"] = (roomSnap.get("memberEmails") as? List<*>)?.filterIsInstance<String>().orEmpty()
            }
            roomDoc(firestore, cleanCode).set(payload, SetOptions.merge()).await()

            // 3. 상대방 이메일 주소로 초대장 문서 생성
            invitationDoc(firestore, cleanCode, cleanPartnerEmail).set(
                mapOf(
                    "inviteCode" to cleanCode,
                    "inviterUid" to user.uid,
                    "inviterEmail" to myEmail,
                    "inviterName" to resolvedInviterName,
                    "partnerEmail" to cleanPartnerEmail,
                    "partnerName" to resolvedPartnerName,
                    "memberNamesCsv" to combinedMembers,
                    "status" to "PENDING",
                    "createdAt" to now
                ),
                SetOptions.merge()
            ).await()

            // 4. 내 프로필에도 멤버 및 초대번호 저장
            userProfileDoc(firestore, user.uid).set(
                mapOf(
                    "uid" to user.uid,
                    "email" to myEmail,
                    "userTier" to UserTier.PRO.name,
                    "inviteCode" to cleanCode,
                    "memberNamesCsv" to combinedMembers,
                    "updatedAt" to now
                ),
                SetOptions.merge()
            ).await()

            spaceDao.updateShareConfig(
                spaceId = AppDatabase.SPACE_ID_SHARED,
                memberNamesCsv = combinedMembers,
                inviteCode = cleanCode,
                isShared = true
            )

            cleanCode
        }
    }

    // ---------------- 멤버 관리 (초대 취소 · 내보내기 · 나가기) ----------------

    /** 지금 연결된 공유 장부의 멤버 목록 (방장 / 함께 쓰는 중 / 수락 대기) */
    suspend fun loadRoomMembers(): Result<SharedRoomInfo> = runCatching {
        val (firestore, inviteCode, myEmail) = requireRoomContext()
        val snap = try {
            roomDoc(firestore, inviteCode).get().await()
        } catch (e: FirebaseFirestoreException) {
            if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                handleNoLongerMember(inviteCode)
                throw NotRoomMemberException(inviteCode)
            }
            throw e
        }
        if (!snap.exists()) throw IllegalStateException("아직 공유 장부가 만들어지지 않았습니다. 먼저 상대방을 초대해주세요.")
        val info = roomInfoFrom(snap, inviteCode, myEmail)
        // 방장을 넘겨받았는데 방 문서에 내 uid가 아직 없으면 채워 둠 (넘길 때 상대 uid를 모를 수 있음)
        val myUid = currentGoogleUser()?.uid
        if (info.amIOwner && myUid != null && snap.getString("ownerUid") != myUid) {
            runCatching { roomDoc(firestore, inviteCode).update("ownerUid", myUid).await() }
        }
        info
    }

    /** 아직 수락하지 않은 초대를 취소 (멤버 누구나) */
    suspend fun cancelInvitation(partnerEmail: String): Result<SharedRoomInfo> = runCatching {
        val (firestore, inviteCode, myEmail) = requireRoomContext()
        val user = currentGoogleUser() ?: throw IllegalStateException(LOGIN_REQUIRED_MESSAGE)
        val target = partnerEmail.trim().lowercase()
        val info = loadRoomMembers().getOrThrow()
        val member = info.members.firstOrNull { it.email == target }
            ?: throw IllegalStateException("이미 명단에 없는 초대입니다.")
        check(info.canCancelInvitation(member)) { "이미 함께 쓰고 있는 멤버는 초대 취소 대신 내보내기를 사용하세요." }

        roomDoc(firestore, inviteCode).update(
            FieldPath.of("memberEmails"), FieldValue.arrayRemove(target),
            FieldPath.of("memberNames", target), FieldValue.delete(),
            FieldPath.of("updatedAt"), System.currentTimeMillis()
        ).await()
        // 초대장도 취소 상태로 (상대가 로그인해도 자동 연결되지 않도록). 초대장이 없으면 무시
        runCatching {
            invitationDoc(firestore, inviteCode, target).update(
                mapOf("status" to "CANCELED", "inviterUid" to user.uid, "inviterEmail" to myEmail)
            ).await()
        }
        refreshLocalMembers(loadRoomMembers().getOrThrow())
    }

    /** 함께 쓰던 멤버를 내보내기 (방장만) */
    suspend fun removeMember(memberEmail: String): Result<SharedRoomInfo> = runCatching {
        val (firestore, inviteCode, _) = requireRoomContext()
        val target = memberEmail.trim().lowercase()
        val info = loadRoomMembers().getOrThrow()
        val member = info.members.firstOrNull { it.email == target }
            ?: throw IllegalStateException("이미 명단에 없는 멤버입니다.")
        check(info.canRemove(member)) { "멤버 내보내기는 방장만 할 수 있습니다." }

        roomDoc(firestore, inviteCode).update(
            FieldPath.of("memberEmails"), FieldValue.arrayRemove(target),
            FieldPath.of("joinedEmails"), FieldValue.arrayRemove(target),
            FieldPath.of("memberNames", target), FieldValue.delete(),
            FieldPath.of("updatedAt"), System.currentTimeMillis()
        ).await()
        refreshLocalMembers(loadRoomMembers().getOrThrow())
    }

    /**
     * 이 공유 장부에서 나가기 (방장이 아닌 멤버만)
     * - 내 휴대폰의 기록은 그대로 두고, 이후로는 혼자 쓰기 장부로 동작
     */
    suspend fun leaveRoom(): Result<Unit> = runCatching {
        val (firestore, inviteCode, myEmail) = requireRoomContext()
        val user = currentGoogleUser() ?: throw IllegalStateException(LOGIN_REQUIRED_MESSAGE)
        val info = loadRoomMembers().getOrThrow()
        check(info.canLeave) { "방장은 나갈 수 없습니다. 다른 멤버에게 방장을 넘긴 뒤 나가주세요." }

        roomDoc(firestore, inviteCode).update(
            FieldPath.of("memberEmails"), FieldValue.arrayRemove(myEmail),
            FieldPath.of("joinedEmails"), FieldValue.arrayRemove(myEmail),
            FieldPath.of("memberNames", myEmail), FieldValue.delete(),
            FieldPath.of("updatedAt"), System.currentTimeMillis()
        ).await()
        // 다음 로그인 때 나간 방으로 다시 연결되지 않도록 내 프로필의 초대번호를 새 번호로
        userProfileDoc(firestore, user.uid).set(
            mapOf("inviteCode" to generateInviteCode(), "updatedAt" to System.currentTimeMillis()),
            SetOptions.merge()
        ).await()
        handleNoLongerMember(inviteCode, message = "공유 장부에서 나왔어요 · 이 휴대폰에만 저장돼요")
    }

    /**
     * 장부에 표시할 내 이름 변경: 내 프로필과, 함께 쓰는 장부가 있으면 멤버 명단의 내 이름도 바꿈
     * 로그인하지 않았으면 아무것도 하지 않음 (이 휴대폰 설정만 바뀜)
     */
    suspend fun updateDisplayName(name: String): Result<Unit> = runCatching {
        if (!isFirebaseConfigured()) return@runCatching
        val user = currentGoogleUser() ?: return@runCatching
        val myEmail = user.email.orEmpty().trim().lowercase()
        val firestore = FirebaseFirestore.getInstance()
        val now = System.currentTimeMillis()
        userProfileDoc(firestore, user.uid).set(
            mapOf("uid" to user.uid, "email" to myEmail, "displayName" to name, "updatedAt" to now),
            SetOptions.merge()
        ).await()
        val inviteCode = spaceDao.getSpaceById(AppDatabase.SPACE_ID_SHARED)?.inviteCode?.takeIf { isValidInviteCode(it) }
            ?: return@runCatching
        // 공유 장부가 있고 내가 멤버일 때만 (방이 없거나 멤버가 아니면 조용히 넘어감)
        runCatching {
            roomDoc(firestore, inviteCode).update(
                FieldPath.of("memberNames", myEmail), name,
                FieldPath.of("updatedAt"), now
            ).await()
            refreshLocalMembers(loadRoomMembers().getOrThrow())
        }
    }

    /**
     * 방장 넘기기 (방장만, 함께 쓰는 중인 멤버에게만)
     * - 넘긴 뒤에는 일반 멤버가 되어 나가기·탈퇴를 할 수 있음
     */
    suspend fun transferOwnership(newOwnerEmail: String): Result<SharedRoomInfo> = runCatching {
        val (firestore, inviteCode, _) = requireRoomContext()
        val target = newOwnerEmail.trim().lowercase()
        val info = loadRoomMembers().getOrThrow()
        val member = info.members.firstOrNull { it.email == target }
            ?: throw IllegalStateException("이미 명단에 없는 멤버입니다.")
        check(info.canTransferOwnership(member)) { "방장은 함께 쓰는 중인 다른 멤버에게만 넘길 수 있습니다." }

        val ref = roomDoc(firestore, inviteCode)
        // 참여 기록이 없던 예전 방: 규칙상 '참여한 멤버'에게만 넘길 수 있으므로 먼저 지금 명단을 참여로 기록
        val snap = ref.get().await()
        if (!snap.contains("joinedEmails")) {
            ref.update("joinedEmails", (snap.get("memberEmails") as? List<*>)?.filterIsInstance<String>().orEmpty()).await()
        }
        // 새 방장의 uid: 초대를 수락할 때 초대장에 남긴 값. 모르면 비워 두고 새 방장이 멤버 목록을 열 때 채움
        val newOwnerUid = runCatching {
            invitationDoc(firestore, inviteCode, target).get().await().getString("partnerUid")
        }.getOrNull().orEmpty()
        ref.update(
            mapOf(
                "ownerEmail" to target,
                "ownerUid" to newOwnerUid,
                "updatedAt" to System.currentTimeMillis()
            )
        ).await()
        refreshLocalMembers(loadRoomMembers().getOrThrow())
    }

    /**
     * 회원 탈퇴: 클라우드에 남은 내 정보를 지우고 구글 로그인 계정(Firebase 사용자)을 삭제합니다.
     * 1. 함께 쓰는 멤버가 남은 방장이면 중단 (먼저 방장 넘기기)
     * 2. 구글 계정 재확인 (Firebase는 최근에 로그인한 사용자만 삭제를 허용)
     * 3. 공유 장부 정리: 혼자 남은 방장이면 공유 거래와 방을 삭제, 멤버이면 나가기
     *    (멤버가 남긴 공통 생활비 기록은 다른 멤버의 장부에 남음)
     * 4. 내가 보낸·받은 초대장, 내 프로필(`users/{uid}`) 삭제 → 5. Firebase 사용자 삭제
     *
     * 이 휴대폰의 기록은 여기서 건드리지 않습니다 (지울지는 호출하는 쪽에서 결정).
     */
    suspend fun deleteAccount(activity: Activity?): Result<Unit> = runCatching {
        if (!isFirebaseConfigured()) throw IllegalStateException("Firebase 연결을 확인해주세요.")
        val user = currentGoogleUser() ?: throw IllegalStateException(LOGIN_REQUIRED_MESSAGE)
        val myEmail = user.email.orEmpty().trim().lowercase()
        val firestore = FirebaseFirestore.getInstance()

        // 1. 지금 연결된 공유 장부 (없거나 이미 멤버가 아니면 정리할 것 없음)
        val inviteCode = spaceDao.getSpaceById(AppDatabase.SPACE_ID_SHARED)?.inviteCode?.takeIf { isValidInviteCode(it) }
        val room = inviteCode?.let { code ->
            runCatching { roomDoc(firestore, code).get().await() }
                .getOrElse { if (it.isPermissionDenied()) null else throw it }
                ?.takeIf { it.exists() }
                ?.let { roomInfoFrom(it, code, myEmail) }
        }
        if (room?.mustTransferBeforeLeaving == true) {
            throw IllegalStateException(
                "함께 쓰는 멤버가 있어 바로 탈퇴할 수 없습니다. '함께 쓰는 멤버 관리'에서 방장을 넘긴 뒤 다시 시도해주세요."
            )
        }

        // 2. 본인 확인
        if (activity == null) throw IllegalStateException("구글 인증 창을 열 수 없습니다. 앱 화면에서 다시 시도해주세요.")
        val idToken = requestGoogleIdToken(activity)
        try {
            user.reauthenticate(GoogleAuthProvider.getCredential(idToken, null)).await()
        } catch (e: Exception) {
            throw IllegalStateException("탈퇴할 구글 계정($myEmail)을 다시 선택해주세요.", e)
        }

        // 3. 공유 장부 정리
        stopRealtimeListener()
        verifiedRoomKey = null
        if (room != null) {
            val ref = roomDoc(firestore, room.inviteCode)
            if (room.amIOwner) {
                val txRefs = roomTransactions(firestore, room.inviteCode).get().await().documents.map { it.reference }
                val categoryRefs = roomCategories(firestore, room.inviteCode).get().await().documents.map { it.reference }
                deleteInBatches(firestore, txRefs + categoryRefs)
                ref.delete().await()
            } else {
                ref.update(
                    FieldPath.of("memberEmails"), FieldValue.arrayRemove(myEmail),
                    FieldPath.of("joinedEmails"), FieldValue.arrayRemove(myEmail),
                    FieldPath.of("memberNames", myEmail), FieldValue.delete(),
                    FieldPath.of("updatedAt"), System.currentTimeMillis()
                ).await()
            }
        }

        // 4. 초대장과 프로필
        val invitations = firestore.collection(INVITATIONS)
        val sent = invitations.whereEqualTo("inviterUid", user.uid).get().await().documents
        val received = invitations.whereEqualTo("partnerEmail", myEmail).get().await().documents
        deleteInBatches(firestore, (sent + received).distinctBy { it.id }.map { it.reference })
        userProfileDoc(firestore, user.uid).delete().await()

        // 5. 로그인 계정
        user.delete().await()
        _lastSyncMessage.value = "이 휴대폰에만 저장돼요"
    }

    /** Firestore 일괄 쓰기는 한 번에 500건까지 */
    private suspend fun deleteInBatches(firestore: FirebaseFirestore, refs: List<DocumentReference>) {
        refs.chunked(400).forEach { chunk ->
            val batch = firestore.batch()
            chunk.forEach { batch.delete(it) }
            batch.commit().await()
        }
    }

    private data class RoomContext(val firestore: FirebaseFirestore, val inviteCode: String, val myEmail: String)

    private suspend fun requireRoomContext(): RoomContext {
        if (!isFirebaseConfigured()) throw IllegalStateException("Firebase 연결을 확인해주세요.")
        val user = currentGoogleUser() ?: throw IllegalStateException(LOGIN_REQUIRED_MESSAGE)
        val inviteCode = spaceDao.getSpaceById(AppDatabase.SPACE_ID_SHARED)?.inviteCode
            ?.takeIf { isValidInviteCode(it) }
            ?: throw IllegalStateException("아직 함께 쓰는 공유 장부가 없습니다. 먼저 상대방을 초대해주세요.")
        return RoomContext(FirebaseFirestore.getInstance(), inviteCode, user.email.orEmpty().trim().lowercase())
    }

    private fun roomInfoFrom(snap: DocumentSnapshot, inviteCode: String, myEmail: String): SharedRoomInfo {
        val names = (snap.get("memberNames") as? Map<*, *>)
            ?.mapNotNull { (k, v) -> (k as? String)?.let { key -> (v as? String)?.let { key to it } } }
            ?.toMap()
            .orEmpty()
        return SharedRoomMembers.build(
            inviteCode = inviteCode,
            ownerEmail = snap.getString("ownerEmail").orEmpty(),
            memberEmails = (snap.get("memberEmails") as? List<*>)?.filterIsInstance<String>().orEmpty(),
            joinedEmails = (snap.get("joinedEmails") as? List<*>)?.filterIsInstance<String>(),
            memberNames = names,
            myEmail = myEmail
        )
    }

    /** 장부 화면의 '함께 쓰는 멤버' 이름 목록을 실제 명단에 맞춤 */
    private suspend fun refreshLocalMembers(info: SharedRoomInfo): SharedRoomInfo {
        spaceDao.updateShareConfig(
            spaceId = AppDatabase.SPACE_ID_SHARED,
            memberNamesCsv = info.joinedNamesCsv(),
            inviteCode = info.inviteCode,
            isShared = true
        )
        return info
    }

    /**
     * 내가 더 이상 이 공유 장부의 멤버가 아닐 때 (나갔거나 방장이 내보냄):
     * 실시간 연결을 끊고 내 휴대폰의 공통 생활비를 혼자 쓰기 상태로 돌림 (기록은 유지)
     */
    private suspend fun handleNoLongerMember(
        inviteCode: String,
        message: String = "공유 장부에서 빠졌어요 · 이 휴대폰에만 저장돼요"
    ) {
        stopRealtimeListener()
        verifiedRoomKey = null
        val shared = spaceDao.getSpaceById(AppDatabase.SPACE_ID_SHARED)
        if (shared?.inviteCode == inviteCode) {
            spaceDao.updateShareConfig(
                spaceId = AppDatabase.SPACE_ID_SHARED,
                memberNamesCsv = myDisplayName(),
                inviteCode = null,
                isShared = false
            )
        }
        _lastSyncMessage.value = message
    }

    private fun myDisplayName(): String =
        currentGoogleUser()?.let { it.displayName?.takeIf { name -> name.isNotBlank() } ?: it.email?.substringBefore("@") }
            ?: "나"

    suspend fun signOutGoogleAccount() {
        stopRealtimeListener()
        verifiedRoomKey = null
        runCatching {
            if (isFirebaseConfigured()) {
                FirebaseAuth.getInstance().signOut()
            }
        }
        _lastSyncMessage.value = "로그아웃됨 · 이 휴대폰에만 저장돼요"
    }

    suspend fun syncIfEligible(userTier: UserTier, isRemoteShared: Boolean): Boolean {
        if (userTier != UserTier.PRO) {
            stopRealtimeListener()
            _lastSyncMessage.value = "이 휴대폰에만 저장돼요"
            return false
        }
        if (!isRemoteShared) {
            stopRealtimeListener()
            _lastSyncMessage.value = "이 휴대폰에만 저장돼요"
            return false
        }

        if (!isFirebaseConfigured()) {
            transactionDao.markAllUploadsSynced()
            transactionDao.purgePendingDeletes()
            _lastSyncMessage.value = "이 휴대폰에 저장돼요"
            return false
        }

        // 공유 장부는 구글 계정으로 인증된 멤버만 접근 가능 (대기 내역은 로그인 후 업로드)
        val user = currentGoogleUser()
        if (user == null) {
            stopRealtimeListener()
            _lastSyncMessage.value = "로그인하면 함께 쓰는 장부에 반영돼요"
            return false
        }
        val email = user.email.orEmpty().trim().lowercase()

        return runCatching {
            val sharedSpace = spaceDao.getSpaceById(AppDatabase.SPACE_ID_SHARED)
            // 초대번호가 없거나 예전 형식(고정값 HB-2026 등)이면 추측 불가능한 새 번호를 발급해 저장
            val inviteCode = sharedSpace?.inviteCode?.takeIf { isValidInviteCode(it) }
                ?: generateInviteCode().also { newCode ->
                    spaceDao.updateShareConfig(
                        spaceId = AppDatabase.SPACE_ID_SHARED,
                        memberNamesCsv = sharedSpace?.memberNamesCsv ?: "나",
                        inviteCode = newCode,
                        isShared = true
                    )
                }

            val firestore = FirebaseFirestore.getInstance()
            if (verifiedRoomKey != "$email|$inviteCode") {
                ensureRoomMembership(
                    firestore = firestore,
                    inviteCode = inviteCode,
                    uid = user.uid,
                    email = email,
                    memberNamesCsv = null,
                    allowCreate = true
                )
            }

            ensureRealtimeListener(inviteCode)

            val roomKey = "$email|$inviteCode"
            if (categoriesSyncedRoomKey != roomKey || categorySync.hasPendingUploads()) {
                // 분류를 못 맞춰도 거래 동기화는 계속 (서버 규칙이 아직 예전 버전인 경우 등 → 다음 동기화 때 다시 시도)
                runCatching { syncCategories(firestore, inviteCode) }
                    .onSuccess { categoriesSyncedRoomKey = roomKey }
            }

            val collectionRef = roomTransactions(firestore, inviteCode)

            // 삭제 대기 내역을 먼저 원격에서 지운 뒤 로컬에서도 완전히 제거
            for (tx in transactionDao.getPendingDeleteTransactions(AppDatabase.SPACE_ID_SHARED)) {
                collectionRef.document(tx.remoteId).delete().await()
                transactionDao.deleteById(tx.id)
            }

            // 공통 생활비 공간의 내역만 업로드 (개인 용돈은 공유 장부로 절대 올리지 않음)
            // 올릴 것이 없으면 아무것도 올리지 않음. 새 공유 장부에 연결될 때는 updateShareConfig가 전체를 올릴 대상으로 표시함
            val pendingList = transactionDao.getPendingUploadTransactions(AppDatabase.SPACE_ID_SHARED)

            if (pendingList.isNotEmpty()) {
                for (tx in pendingList) {
                    val payload = mapOf(
                        "remoteId" to tx.remoteId,
                        "spaceId" to tx.spaceId,
                        "type" to tx.type.name,
                        "amount" to tx.amount,
                        // 로컬 id는 휴대폰마다 달라 원격 ID로 분류를 찾음 (예전 버전 앱을 위해 id도 함께)
                        "categoryId" to tx.categoryId,
                        "subCategoryId" to tx.subCategoryId,
                        "categoryRemoteId" to categorySync.remoteIdOf(tx.categoryId),
                        "subCategoryRemoteId" to categorySync.remoteIdOf(tx.subCategoryId),
                        "merchantOrTitle" to tx.merchantOrTitle,
                        "memo" to tx.memo,
                        "isCanceled" to tx.isCanceled,
                        "authorName" to tx.authorName,
                        "transactionDate" to tx.transactionDate,
                        "updatedAt" to tx.updatedAt
                    )
                    val docRef = collectionRef.document(tx.remoteId)
                    // 상대가 그 사이 더 나중에 고쳤으면 덮어쓰지 않음 (상대 내용은 실시간 리스너가 반영)
                    firestore.runTransaction { remote ->
                        val remoteUpdatedAt = remote.get(docRef).getLong("updatedAt")
                        if (shouldUploadShared(tx.updatedAt, remoteUpdatedAt)) {
                            remote.set(docRef, payload, SetOptions.merge())
                        }
                        null
                    }.await()
                    transactionDao.markUploaded(tx.id, tx.updatedAt)
                }
            }

            _lastSyncMessage.value = "함께 쓰는 장부와 동기화됨"
            true
        }.getOrElse { error ->
            if (error is NotRoomMemberException || error.isPermissionDenied()) {
                spaceDao.getSpaceById(AppDatabase.SPACE_ID_SHARED)?.inviteCode?.let { code ->
                    syncScope.launch { handleNoLongerMember(code) }
                }
                stopRealtimeListener()
                verifiedRoomKey = null
                _lastSyncMessage.value = error.message?.takeIf { error is NotRoomMemberException }
                    ?: "이 공유 장부에 접근할 수 없어요. 초대받은 계정으로 로그인해 주세요."
            } else {
                _lastSyncMessage.value = "인터넷에 연결되면 자동으로 동기화돼요"
                // 오프라인 등 일시적 실패: 인터넷이 연결되면 SyncWorker가 대신 업로드
                workScheduler.requestSharedSync()
            }
            false
        }
    }

    private fun Throwable.isPermissionDenied(): Boolean =
        this is FirebaseFirestoreException && code == FirebaseFirestoreException.Code.PERMISSION_DENIED

    private fun ensureRealtimeListener(inviteCode: String) {
        if (!isFirebaseConfigured()) return
        if (activeRoomCode == inviteCode && snapshotRegistration != null) return

        stopRealtimeListener()
        activeRoomCode = inviteCode

        runCatching {
            val firestore = FirebaseFirestore.getInstance()
            // 함께 쓰는 사람이 공용 분류를 추가·수정·삭제하면 내 휴대폰에도 반영 (권한 오류는 거래 쪽에서 처리)
            categoryRegistration = roomCategories(firestore, inviteCode)
                .addSnapshotListener { snapshot, error ->
                    if (error != null || snapshot == null) return@addSnapshotListener
                    val remote = snapshot.documents.mapNotNull { it.toRemoteCategory() }
                    syncScope.launch { runCatching { categorySync.applyRemote(remote, isFullSnapshot = true) } }
                }
            snapshotRegistration = roomTransactions(firestore, inviteCode)
                .addSnapshotListener { snapshot, error ->
                    if (error?.isPermissionDenied() == true) {
                        // 방에서 내보내졌거나 로그아웃된 경우: 더 이상 수신하지 않고, 멤버가 아니게 되었으면 혼자 쓰기로
                        if (currentGoogleUser() != null) syncScope.launch { handleNoLongerMember(inviteCode) }
                        stopRealtimeListener()
                        verifiedRoomKey = null
                        _lastSyncMessage.value = "이 공유 장부에 접근할 수 없어요. 초대받은 계정으로 로그인해 주세요."
                        return@addSnapshotListener
                    }
                    if (error != null || snapshot == null) return@addSnapshotListener
                    syncScope.launch {
                        // 다른 멤버가 삭제한 내역은 내 휴대폰에서도 제거
                        for (change in snapshot.documentChanges) {
                            if (change.type == DocumentChange.Type.REMOVED) {
                                val removedId = change.document.getString("remoteId") ?: change.document.id
                                transactionDao.deleteByRemoteId(removedId)
                            }
                        }
                        for (doc in snapshot.documents) {
                            val remoteId = doc.getString("remoteId") ?: doc.id
                            // 공유 장부에는 공통 생활비만 존재해야 하므로 다른 공간 문서는 무시
                            val spaceId = doc.getString("spaceId") ?: AppDatabase.SPACE_ID_SHARED
                            if (spaceId != AppDatabase.SPACE_ID_SHARED) continue
                            val typeName = doc.getString("type") ?: TransactionType.EXPENSE.name
                            val type = runCatching { TransactionType.valueOf(typeName) }
                                .getOrDefault(TransactionType.EXPENSE)
                            val amount = doc.getLong("amount") ?: continue
                            val resolvedCategoryId = resolveSharedCategoryId(inviteCode, doc.getString("categoryRemoteId"))
                            val categoryId = resolvedCategoryId ?: doc.getLong("categoryId") ?: 1L
                            val subCategoryRemoteId = doc.getString("subCategoryRemoteId")
                            val subCategoryId = if (subCategoryRemoteId != null) {
                                resolveSharedCategoryId(inviteCode, subCategoryRemoteId)
                            } else {
                                doc.getLong("subCategoryId")
                            }
                            val merchantOrTitle = doc.getString("merchantOrTitle") ?: "공유 내역"
                            val memo = doc.getString("memo").orEmpty()
                            val isCanceled = doc.getBoolean("isCanceled") ?: false
                            val authorName = doc.getString("authorName") ?: "멤버"
                            val transactionDate = doc.getLong("transactionDate") ?: System.currentTimeMillis()
                            val updatedAt = doc.getLong("updatedAt") ?: transactionDate

                            val existing = transactionDao.getByRemoteId(remoteId)
                            if (existing?.syncStatus == SyncStatus.PENDING_DELETE) continue
                            if (existing == null) {
                                transactionDao.insertTransaction(
                                    TransactionEntity(
                                        remoteId = remoteId,
                                        spaceId = spaceId,
                                        type = type,
                                        amount = amount,
                                        categoryId = categoryId,
                                        subCategoryId = subCategoryId,
                                        merchantOrTitle = merchantOrTitle,
                                        memo = memo,
                                        isCanceled = isCanceled,
                                        authorName = authorName,
                                        transactionDate = transactionDate,
                                        updatedAt = updatedAt,
                                        syncStatus = SyncStatus.SYNCED
                                    )
                                )
                            } else if (updatedAt > existing.updatedAt) {
                                transactionDao.insertTransaction(
                                    existing.copy(
                                        type = type,
                                        amount = amount,
                                        categoryId = categoryId,
                                        subCategoryId = subCategoryId,
                                        merchantOrTitle = merchantOrTitle,
                                        memo = memo,
                                        isCanceled = isCanceled,
                                        authorName = authorName,
                                        transactionDate = transactionDate,
                                        updatedAt = updatedAt,
                                        syncStatus = SyncStatus.SYNCED
                                    )
                                )
                            } else if (
                                resolvedCategoryId != null && existing.syncStatus == SyncStatus.SYNCED &&
                                (existing.categoryId != categoryId || existing.subCategoryId != subCategoryId)
                            ) {
                                // 업데이트 전에 휴대폰마다 다른 분류 id로 받아 둔 거래를 같은 분류로 바로잡음
                                transactionDao.insertTransaction(
                                    existing.copy(categoryId = categoryId, subCategoryId = subCategoryId)
                                )
                            }
                        }
                    }
                }
        }
    }

    companion object {
        /** SHA-1 미등록 등 Firebase 설정 문제로 구글 로그인이 막혔을 때 안내 */
        private const val LOGIN_REQUIRED_MESSAGE = "구글 계정으로 로그인한 뒤 이용할 수 있습니다."
        private const val NOT_APPROVED_MESSAGE = "함께 쓰기는 허가받은 계정만 쓸 수 있어요."

        const val GOOGLE_SIGN_IN_SETUP_MESSAGE =
            "구글 로그인 설정이 끝나지 않았습니다. Firebase 콘솔에 이 앱의 SHA-1 인증서 지문을 등록하고, " +
                "새 google-services.json을 받아 앱에 넣은 뒤 다시 빌드해주세요."

        private const val PRO_MEMBERS = "pro_members"
        private const val USERS = "users"
        private const val INVITATIONS = "invitations"
        private const val SHARED_SPACES = "shared_spaces"

        /** 로그인해 둔 상태에서 받은 초대장을 다시 확인하기까지 최소 간격 */
        private const val INVITATION_CHECK_INTERVAL_MS = 15_000L

        // 헷갈리는 문자(0/O, 1/I/L)를 뺀 31자 중 8자리 → 약 8,500억 가지 조합
        private const val INVITE_CODE_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
        private val secureRandom = SecureRandom()

        // firestore.rules의 isValidInviteCode()와 같은 형식으로 유지해야 함
        private val INVITE_CODE_REGEX = Regex("^HB-[A-HJKMNP-Z2-9]{4}-[A-HJKMNP-Z2-9]{4}$")

        fun generateInviteCode(): String {
            val chars = (1..8).map { INVITE_CODE_ALPHABET[secureRandom.nextInt(INVITE_CODE_ALPHABET.length)] }
            return "HB-" + chars.take(4).joinToString("") + "-" + chars.drop(4).joinToString("")
        }

        /** 서버 규칙에서 방을 만들 수 있는 초대번호 형식인지 (예전 고정값 `HB-2026` 등은 false) */
        fun isValidInviteCode(code: String?): Boolean = code != null && INVITE_CODE_REGEX.matches(code)

        /** 초대장 문서 ID — firestore.rules에서 `{inviteCode}__{partnerEmail}` 형식을 검증함 */
        fun invitationDocId(inviteCode: String, partnerEmail: String): String =
            "${inviteCode}__${partnerEmail.trim().lowercase()}"
    }

    private fun stopRealtimeListener() {
        snapshotRegistration?.remove()
        snapshotRegistration = null
        categoryRegistration?.remove()
        categoryRegistration = null
        categoriesSyncedRoomKey = null
        activeRoomCode = null
    }
}
