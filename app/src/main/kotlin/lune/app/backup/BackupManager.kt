package lune.app.backup

import android.content.Context
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.tasks.await
import lune.app.BuildConfig
import lune.core.backup.BackupRemote
import lune.core.backup.BackupSync
import lune.core.store.PlacesStore

/** Firestore document users/{uid}/backup/main holding the backup JSON. */
class FirestoreRemote : BackupRemote {
    private fun doc(uid: String) =
        FirebaseFirestore.getInstance().collection("users").document(uid).collection("backup").document("main")

    override suspend fun read(uid: String): String? = doc(uid).get().await().getString("json")

    override suspend fun write(uid: String, json: String) {
        doc(uid).set(mapOf("json" to json, "updatedAt" to FieldValue.serverTimestamp())).await()
    }
}

/** Optional Google sign-in (Credential Manager + Firebase Auth) and the backup sync built on it. */
class BackupManager(private val store: PlacesStore) {
    val available: Boolean = BuildConfig.BACKUP_AVAILABLE

    private val _email = MutableStateFlow(if (available) FirebaseAuth.getInstance().currentUser?.email else null)
    val email: StateFlow<String?> = _email.asStateFlow()

    val sync: BackupSync? = if (available) {
        BackupSync(store, FirestoreRemote()) { FirebaseAuth.getInstance().currentUser?.uid }
    } else null

    /** Returns null on success, or a message to show. */
    suspend fun signIn(activityContext: Context): String? {
        if (!available) return "Backup isn't set up in this build."
        return try {
            val res = activityContext.resources
            val idRes = res.getIdentifier("default_web_client_id", "string", activityContext.packageName)
            if (idRes == 0) return "Backup isn't set up in this build."
            val option = GetGoogleIdOption.Builder()
                .setFilterByAuthorizedAccounts(false)
                .setServerClientId(res.getString(idRes))
                .build()
            val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
            val credential = CredentialManager.create(activityContext).getCredential(activityContext, request).credential
            if (credential is CustomCredential && credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(credential.data).idToken
                FirebaseAuth.getInstance().signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                _email.value = FirebaseAuth.getInstance().currentUser?.email
                store.updateSettings { it.copy(backupEnabled = true) }
                sync?.pushNow()
                null
            } else {
                "Sign-in didn't return a Google account."
            }
        } catch (e: Exception) {
            "Couldn't sign in: ${e.message ?: "unknown error"}"
        }
    }

    suspend fun signOut() {
        if (!available) return
        FirebaseAuth.getInstance().signOut()
        _email.value = null
        store.updateSettings { it.copy(backupEnabled = false) }
    }
}
