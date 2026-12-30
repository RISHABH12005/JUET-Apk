package `in`.juet.studentportal

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

internal data class MailRow(val subject: String, val from: String)
private const val MAIL_SCOPE = "https://www.googleapis.com/auth/gmail.readonly"
private val jobWords = Regex("\\b(placement|recruitment|hiring|internship|vacancy|job|campus\\s+drive|off[ -]campus|walk[ -]in)\\b", RegexOption.IGNORE_CASE)
internal fun looksLikeJob(subject: String) = jobWords.containsMatchIn(subject)

internal class MobileGmailState : ViewModel() {
    var messages by mutableStateOf(List(2) { emptyList<MailRow>() })
        private set
    var accounts by mutableStateOf(List<String?>(2) { null })
        private set
    var pending by mutableStateOf<Int?>(null)
        private set
    var notice by mutableStateOf<String?>(null)
        private set
    private val http = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .callTimeout(12, TimeUnit.SECONDS).build()
    private val base = "https://gmail.googleapis.com/gmail/v1/users/me/".toHttpUrl()

    fun start(slot: Int): Boolean {
        if (pending != null) return false
        pending = slot
        notice = null
        return true
    }

    fun finish(reason: String) {
        notice = reason
        pending = null
    }

    fun clear(slot: Int) {
        if (pending != null) return
        accounts = accounts.toMutableList().also { it[slot] = null }
        messages = messages.toMutableList().also { it[slot] = emptyList() }
        notice = "Mailbox cleared from this app. To revoke Google consent, use your Google Account settings."
    }

    private fun read(url: HttpUrl, token: String): JSONObject {
        val request = Request.Builder().url(url).header("Authorization", "Bearer $token").build()
        http.newCall(request).execute().use {
            if (!it.isSuccessful) throw GmailFailure(it.code)
            return JSONObject(it.body?.string() ?: "{}")
        }
    }

    fun load(token: String?) {
        val slot = pending ?: return
        if (token.isNullOrBlank()) { finish("Google did not grant read-only access."); return }
        viewModelScope.launch {
            try {
                val (email, rows) = withContext(Dispatchers.IO) {
                    val email = read(base.newBuilder().addPathSegment("profile").build(), token)
                        .optString("emailAddress").trim()
                    val isCampus = email.endsWith("@juetguna.in", ignoreCase = true)
                    if (email.isBlank() || isCampus != (slot == 0) ||
                        (slot == 1 && !email.endsWith("@gmail.com", ignoreCase = true))) throw WrongMailbox()
                    val list = read(base.newBuilder().addPathSegment("messages")
                        .addQueryParameter("labelIds", "INBOX").addQueryParameter("maxResults", "15").build(), token)
                        .optJSONArray("messages")
                    val rows = (0 until (list?.length() ?: 0)).mapNotNull { i ->
                        val id = list?.optJSONObject(i)?.optString("id").orEmpty()
                        if (id.isBlank()) return@mapNotNull null
                        val message = try {
                            read(base.newBuilder().addPathSegment("messages").addPathSegment(id)
                                .addQueryParameter("format", "metadata").addQueryParameter("metadataHeaders", "Subject")
                                .addQueryParameter("metadataHeaders", "From").build(), token)
                        } catch (e: GmailFailure) {
                            if (e.code == 404) return@mapNotNull null else throw e
                        }
                        val headers = message.optJSONObject("payload")?.optJSONArray("headers")
                        fun header(key: String): String {
                            for (j in 0 until (headers?.length() ?: 0)) {
                                val h = headers?.optJSONObject(j) ?: continue
                                if (h.optString("name").equals(key, ignoreCase = true)) return h.optString("value").take(350)
                            }
                            return ""
                        }
                        MailRow(header("Subject").ifBlank { "(No subject)" }, header("From"))
                    }
                    email to rows
                }
                accounts = accounts.toMutableList().also { it[slot] = email }
                messages = messages.toMutableList().also { it[slot] = rows }
                finish("Loaded ${rows.size} recent inbox subjects.")
            } catch (_: WrongMailbox) {
                finish(if (slot == 0) "Choose your JUET Google account." else "Choose your personal Gmail account.")
            } catch (e: GmailFailure) {
                finish(when (e.code) {
                    401 -> "Google authorization expired. Tap the account button again."
                    403 -> "Google blocked mailbox access. Check app OAuth setup, consent or your university’s Google policy."
                    429 -> "Gmail is limiting requests. Try again later."
                    else -> "Gmail could not load (HTTP ${e.code}). Try again."
                })
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { finish("Gmail could not load. Check your connection and try again.") }
        }
    }
    private class GmailFailure(val code: Int) : Exception()
    private class WrongMailbox : Exception()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GmailConnectScreen(mail: MobileGmailState) {
    val context = LocalContext.current
    val client = remember(context) { Identity.getAuthorizationClient(context) }
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode != Activity.RESULT_OK) {
            mail.finish("Google authorization cancelled.")
        } else {
            runCatching { client.getAuthorizationResultFromIntent(result.data).accessToken }
                .onSuccess { mail.load(it) }
                .onFailure { mail.finish("Google could not authorize this app. Check its OAuth configuration.") }
        }
    }
    fun authorizeAccount(email: String) {
        val request = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(MAIL_SCOPE)))
            .setAccount(android.accounts.Account(email, "com.google"))
        client.authorize(request.build()).addOnSuccessListener { result ->
            if (result.hasResolution()) {
                val intent = result.pendingIntent
                if (intent == null) mail.finish("Google did not return a consent screen.")
                else runCatching { consent.launch(IntentSenderRequest.Builder(intent.intentSender).build()) }
                    .onFailure { mail.finish("Could not open Google’s consent screen.") }
            } else mail.load(result.accessToken)
        }.addOnFailureListener {
            mail.finish("Google authorization failed. This APK must be registered with Google; your university may also restrict access.")
        }.addOnCanceledListener { mail.finish("Google authorization cancelled.") }
    }

    val choose = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val slot = mail.pending
        val email = result.data?.getStringExtra(android.accounts.AccountManager.KEY_ACCOUNT_NAME)
        if (result.resultCode != Activity.RESULT_OK || email.isNullOrBlank() || slot == null) {
            mail.finish("Google account selection cancelled.")
        } else if (slot == 0 && !email.endsWith("@juetguna.in", ignoreCase = true)) {
            mail.finish("Choose your JUET Google account.")
        } else if (slot == 1 && !email.endsWith("@gmail.com", ignoreCase = true)) {
            mail.finish("Choose your personal Gmail account.")
        } else authorizeAccount(email)
    }
    fun authorize(slot: Int) {
        if (!mail.start(slot)) return
        val existing = mail.accounts[slot]
        if (existing != null) authorizeAccount(existing)
        else runCatching {
            choose.launch(android.accounts.AccountManager.newChooseAccountIntent(
                null, null, arrayOf("com.google"), null, null, null, null
            ))
        }.onFailure { mail.finish("Could not open Android’s Google account chooser.") }
    }

    LazyColumn(Modifier.fillMaxSize().testTag("gmail-list"), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text("Gmail", style = MaterialTheme.typography.headlineMedium)
            Text("Connect two accounts through Google. Refresh reads recent inbox subjects only; there is no background sync in this build.")
            Text("Google authorization and a registered APK signing certificate are required.", style = MaterialTheme.typography.bodySmall)
            mail.notice?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        }
        listOf("University Gmail", "Personal Gmail").forEachIndexed { slot, title ->
            item {
                ElevatedCard(Modifier.fillMaxWidth().testTag("gmail-account-$slot")) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(title, style = MaterialTheme.typography.titleLarge)
                        Text(mail.accounts[slot] ?: "Not connected")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { authorize(slot) }, enabled = mail.pending == null) {
                                Text(if (mail.accounts[slot] == null) "Connect with Google" else "Refresh")
                            }
                            if (mail.accounts[slot] != null) TextButton(onClick = { mail.clear(slot) }, enabled = mail.pending == null) { Text("Clear") }
                        }
                        if (mail.pending == slot) LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                }
            }
            items(mail.messages[slot]) { message ->
                Column(Modifier.padding(vertical = 4.dp)) {
                    Text(message.subject, style = MaterialTheme.typography.titleSmall)
                    Text(message.from, style = MaterialTheme.typography.bodySmall)
                }
            }
        }

    }
}
