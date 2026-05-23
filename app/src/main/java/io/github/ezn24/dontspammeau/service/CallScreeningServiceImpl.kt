package io.github.ezn24.dontspammeau.service

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import android.telecom.Call
import android.telecom.CallScreeningService
import android.telecom.CallScreeningService.CallResponse
import android.util.Log
import androidx.core.content.ContextCompat
import io.github.ezn24.dontspammeau.data.CallRepository
import io.github.ezn24.dontspammeau.network.SpamCheckResult
import io.github.ezn24.dontspammeau.ui.EnglishStrings
import io.github.ezn24.dontspammeau.ui.TraditionalChineseStrings
import io.github.ezn24.dontspammeau.ui.localizeReason
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class CallScreeningServiceImpl : CallScreeningService() {

    private lateinit var repository: CallRepository
    private val serviceScope = CoroutineScope(Dispatchers.Main)

    override fun onCreate() {
        super.onCreate()
        repository = CallRepository(applicationContext)
    }

    override fun onScreenCall(callDetails: Call.Details) {
        // Only process incoming calls
        if (callDetails.callDirection != Call.Details.DIRECTION_INCOMING) {
            respondWithAllow(callDetails)
            return
        }

        val handle = callDetails.handle
        val rawNumber = handle?.schemeSpecificPart ?: ""
        
        Log.d("CallScreeningService", "Screening incoming call from number: $rawNumber")

        if (rawNumber.isEmpty()) {
            val blockHidden = repository.getSetting("block_hidden_enabled", false)
            if (blockHidden) {
                Log.d("CallScreeningService", "Blocking hidden/empty number")
                respondWithBlock(callDetails, rawNumber, "Hidden / Private number blocked", null)
            } else {
                respondWithAllow(callDetails)
            }
            return
        }

        // Run checking in background coroutine to prevent blocking the main thread
        serviceScope.launch {
            try {
                // 1. Check if caller is in Contacts (bypass screening if true)
                val bypassContacts = repository.getSetting("bypass_contacts_enabled", true)
                if (bypassContacts && isNumberInContacts(applicationContext, rawNumber)) {
                    Log.d("CallScreeningService", "Number $rawNumber is in Contacts. Allowing.")
                    respondWithAllow(callDetails)
                    return@launch
                }

                // 2. Check Custom Rules (Blacklist/Whitelist)
                val localRuleDecision = repository.checkLocalRules(rawNumber)
                if (localRuleDecision != null) {
                    if (localRuleDecision) {
                        // Blacklisted
                        Log.d("CallScreeningService", "Number $rawNumber matches Custom Blacklist.")
                        respondWithBlock(callDetails, rawNumber, "Custom Blacklist", null)
                    } else {
                        // Whitelisted
                        Log.d("CallScreeningService", "Number $rawNumber matches Custom Whitelist.")
                        respondWithAllow(callDetails)
                    }
                    return@launch
                }

                // 3. Check International Call settings
                val blockInternational = repository.getSetting("block_international_enabled", false)
                if (blockInternational && isInternationalNumber(rawNumber)) {
                    Log.d("CallScreeningService", "Blocking international call: $rawNumber")
                    respondWithBlock(callDetails, rawNumber, "Block International Calls setting is active", null)
                    return@launch
                }

                // 4. Perform Online Database check with strict timeout of 2.5 seconds
                val onlineResult = withTimeoutOrNull(2500) {
                    repository.evaluateNumber(rawNumber)
                }

                if (onlineResult != null && onlineResult.isSpam) {
                    val reason = if (onlineResult.source.isNotEmpty()) {
                        "Spam from ${onlineResult.source}"
                    } else {
                        "Flagged as spam by online directory"
                    }
                    val spamAction = repository.getSetting("spam_action", "block")
                    Log.d("CallScreeningService", "Spam call detected: $rawNumber. Action: $spamAction")
                    
                    when (spamAction) {
                        "silence" -> respondWithSilence(callDetails, rawNumber, reason, onlineResult)
                        "allow" -> respondWithAllowAndWarning(callDetails, rawNumber, reason, onlineResult)
                        else -> respondWithBlock(callDetails, rawNumber, "Blocked: $reason", onlineResult)
                    }
                } else {
                    Log.d("CallScreeningService", "Allowing number $rawNumber (online check clean/timeout)")
                    respondWithAllow(callDetails)
                    // Still log the screening event as allowed (with score/carrier if we got one)
                    if (onlineResult != null) {
                        repository.logScreenedCall(rawNumber, false, "Allowed (Clean/Safe)", onlineResult)
                    }
                }
            } catch (e: Exception) {
                Log.e("CallScreeningService", "Error in call screening process: ${e.message}", e)
                respondWithAllow(callDetails)
            }
        }
    }

    private fun respondWithAllow(callDetails: Call.Details) {
        val response = CallResponse.Builder().build()
        respondToCall(callDetails, response)
    }

    private fun respondWithBlock(
        callDetails: Call.Details,
        number: String,
        reason: String,
        result: SpamCheckResult?
    ) {
        // Block the call, reject it, and skip notifying the user (or show blocked call log depending on OS)
        val response = CallResponse.Builder()
            .setDisallowCall(true)
            .setRejectCall(true)
            .setSkipCallLog(false)      // Log it in system call logs
            .setSkipNotification(false)  // Keep system notification of blocked call
            .build()

        respondToCall(callDetails, response)

        // Show system notification instead of popup overlay when call is blocked
        showBlockNotification(
            number = number,
            carrier = result?.carrier ?: "Unknown",
            score = result?.score ?: 0,
            reason = reason
        )

        // Log to our own internal database
        serviceScope.launch {
            repository.logScreenedCall(number, true, reason, result)
        }
    }

    private fun respondWithSilence(
        callDetails: Call.Details,
        number: String,
        reason: String,
        result: SpamCheckResult?
    ) {
        val builder = CallResponse.Builder()
            .setDisallowCall(false)
            .setRejectCall(false)
            .setSkipCallLog(false)
            .setSkipNotification(false)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            builder.setSilenceCall(true)
        }

        respondToCall(callDetails, builder.build())

        // Show spam overlay popup
        showSpamPopup(
            number = number,
            carrier = result?.carrier ?: "Unknown",
            score = result?.score ?: 0,
            reason = "Muted: $reason"
        )

        // Log to our own internal database
        serviceScope.launch {
            repository.logScreenedCall(number, false, "Muted: $reason", result)
        }
    }

    private fun respondWithAllowAndWarning(
        callDetails: Call.Details,
        number: String,
        reason: String,
        result: SpamCheckResult?
    ) {
        val response = CallResponse.Builder().build()
        respondToCall(callDetails, response)

        // Show spam overlay popup
        showSpamPopup(
            number = number,
            carrier = result?.carrier ?: "Unknown",
            score = result?.score ?: 0,
            reason = "Warning: $reason"
        )

        // Log to our own internal database
        serviceScope.launch {
            repository.logScreenedCall(number, false, "Allowed Warning: $reason", result)
        }
    }

    private fun showSpamPopup(number: String, carrier: String, score: Int, reason: String) {
        val popupEnabled = repository.getSetting("popup_enabled", true)
        if (!popupEnabled) return
        
        try {
            val intent = Intent(applicationContext, SpamOverlayService::class.java).apply {
                action = SpamOverlayService.ACTION_SHOW_POPUP
                putExtra(SpamOverlayService.EXTRA_NUMBER, number)
                putExtra(SpamOverlayService.EXTRA_CARRIER, carrier)
                putExtra(SpamOverlayService.EXTRA_SCORE, score)
                putExtra(SpamOverlayService.EXTRA_REASON, reason)
            }
            applicationContext.startService(intent)
        } catch (e: Exception) {
            Log.e("CallScreeningService", "Failed to start SpamOverlayService: ${e.message}")
        }
    }

    private fun showBlockNotification(number: String, carrier: String, score: Int, reason: String) {
        val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        val channelId = "spam_blocking_channel"
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channelName = "Spam Blocking Alerts"
            val channel = android.app.NotificationChannel(
                channelId,
                channelName,
                android.app.NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Notifications shown when spam calls are blocked"
            }
            notificationManager.createNotificationChannel(channel)
        }
        
        val strings = if (repository.getSetting("app_language", "en") == "zh-TW") {
            TraditionalChineseStrings
        } else {
            EnglishStrings
        }
        
        val title = strings.blockedSpamTitle
        val text = "$number ($carrier) - ${strings.localizeReason(reason)}"
        
        val notification = androidx.core.app.NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle(title)
            .setContentText(text)
            .setPriority(androidx.core.app.NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .build()
            
        notificationManager.notify(System.currentTimeMillis().toInt(), notification)
    }

    private fun isInternationalNumber(number: String): Boolean {
        // Australian country code is +61.
        // If it starts with + and not +61, it is international.
        val clean = number.trim()
        return clean.startsWith("+") && !clean.startsWith("+61")
    }

    private fun isNumberInContacts(context: Context, phoneNumber: String): Boolean {
        if (ContextCompat.checkSelfPermission(context, android.Manifest.permission.READ_CONTACTS) 
            != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            return false
        }
        
        val uri = Uri.withAppendedPath(
            ContactsContract.PhoneLookup.CONTENT_FILTER_URI, 
            Uri.encode(phoneNumber)
        )
        val projection = arrayOf(ContactsContract.PhoneLookup._ID)
        context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
            if (cursor.count > 0) {
                return true
            }
        }
        return false
    }
}
