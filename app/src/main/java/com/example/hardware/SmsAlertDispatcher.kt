package com.example.hardware

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import com.example.data.local.EmergencyContactEntity
import com.example.domain.PhoneValidator
import com.example.domain.SmsDeliveryState
import com.example.domain.SmsRecipientResult
import com.example.receiver.SmsStatusReceiver

data class SmsBatchDispatchReport(
    val results: List<SmsRecipientResult>,
    val fallbackRequired: Boolean,
    val fallbackPhones: List<String>,
    val messageBody: String,
    val summaryText: String
)

interface SmsGateway {
    fun hasSmsPermission(): Boolean
    fun isSimReady(): Boolean
    fun sendMultipartSms(
        incidentId: String,
        contact: EmergencyContactEntity,
        messageBody: String
    ): SmsRecipientResult
}

/**
 * Real Android SIM SMS dispatcher for Indian mobile numbers (+91[6-9]XXXXXXXXX) using
 * SubscriptionManager-aware [SmsManager], Dual-SIM slot detection, Android 11+ PendingIntent
 * compatibility, and per-recipient SENT/DELIVERED carrier tracking.
 */
class AndroidSmsGateway(private val context: Context) : SmsGateway {

    private val appContext = context.applicationContext

    override fun hasSmsPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            appContext, Manifest.permission.SEND_SMS
        ) == PackageManager.PERMISSION_GRANTED

    override fun isSimReady(): Boolean = isAnySimReady(appContext)

    override fun sendMultipartSms(
        incidentId: String,
        contact: EmergencyContactEntity,
        messageBody: String
    ): SmsRecipientResult {
        // Strict Indian mobile number enforcement before touching carrier radio
        val normalizedIndianPhone = PhoneValidator.normalizeIndianPhoneOrNull(contact.phoneNumber)
            ?: return SmsRecipientResult(
                contactId = contact.id,
                contactName = contact.name,
                phoneNumber = contact.phoneNumber,
                state = SmsDeliveryState.INVALID_INDIAN_NUMBER,
                detail = "Blocked: only valid Indian mobile numbers (+91, 10 digits starting with 6-9) are allowed."
            )

        if (!hasSmsPermission()) {
            return SmsRecipientResult(
                contactId = contact.id,
                contactName = contact.name,
                phoneNumber = normalizedIndianPhone,
                state = SmsDeliveryState.PERMISSION_DENIED,
                detail = "SEND_SMS permission was not granted."
            )
        }
        if (!isSimReady()) {
            return SmsRecipientResult(
                contactId = contact.id,
                contactName = contact.name,
                phoneNumber = normalizedIndianPhone,
                state = SmsDeliveryState.NO_SIM_OR_SERVICE,
                detail = "No active SIM card detected in any SIM slot."
            )
        }

        return try {
            val smsManager = resolveDefaultSmsManager()
            val parts = smsManager.divideMessage(messageBody)
            val sentIntents = ArrayList<PendingIntent>(parts.size)
            val deliveredIntents = ArrayList<PendingIntent>(parts.size)

            val pendingIntentFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }

            parts.indices.forEach { partIndex ->
                val baseRequestCode = (incidentId.hashCode() * 31) + (contact.id.hashCode() * 7) + partIndex
                val sentIntent = Intent(appContext, SmsStatusReceiver::class.java).apply {
                    action = SmsStatusReceiver.ACTION_SMS_SENT
                    putExtra(SmsStatusReceiver.EXTRA_INCIDENT_ID, incidentId)
                    putExtra(SmsStatusReceiver.EXTRA_CONTACT_ID, contact.id)
                    putExtra(SmsStatusReceiver.EXTRA_CONTACT_NAME, contact.name)
                    putExtra(SmsStatusReceiver.EXTRA_PHONE, normalizedIndianPhone)
                    putExtra(SmsStatusReceiver.EXTRA_PART_INDEX, partIndex)
                    putExtra(SmsStatusReceiver.EXTRA_PART_COUNT, parts.size)
                }
                val deliveredIntent = Intent(appContext, SmsStatusReceiver::class.java).apply {
                    action = SmsStatusReceiver.ACTION_SMS_DELIVERED
                    putExtra(SmsStatusReceiver.EXTRA_INCIDENT_ID, incidentId)
                    putExtra(SmsStatusReceiver.EXTRA_CONTACT_ID, contact.id)
                    putExtra(SmsStatusReceiver.EXTRA_CONTACT_NAME, contact.name)
                    putExtra(SmsStatusReceiver.EXTRA_PHONE, normalizedIndianPhone)
                    putExtra(SmsStatusReceiver.EXTRA_PART_INDEX, partIndex)
                    putExtra(SmsStatusReceiver.EXTRA_PART_COUNT, parts.size)
                }

                sentIntents.add(
                    PendingIntent.getBroadcast(
                        appContext,
                        baseRequestCode and 0x7FFFFFFF,
                        sentIntent,
                        pendingIntentFlags
                    )
                )
                deliveredIntents.add(
                    PendingIntent.getBroadcast(
                        appContext,
                        (baseRequestCode + 100_000) and 0x7FFFFFFF,
                        deliveredIntent,
                        pendingIntentFlags
                    )
                )
            }

            if (parts.size <= 1) {
                smsManager.sendTextMessage(
                    normalizedIndianPhone,
                    null,
                    parts.firstOrNull() ?: messageBody,
                    sentIntents.firstOrNull(),
                    deliveredIntents.firstOrNull()
                )
            } else {
                smsManager.sendMultipartTextMessage(
                    normalizedIndianPhone,
                    null,
                    parts,
                    sentIntents,
                    deliveredIntents
                )
            }

            SmsRecipientResult(
                contactId = contact.id,
                contactName = contact.name,
                phoneNumber = normalizedIndianPhone,
                state = SmsDeliveryState.QUEUED,
                detail = "SMS submitted to Indian SIM radio (${parts.size} part${if (parts.size == 1) "" else "s"}); awaiting carrier SENT/DELIVERED receipt."
            )
        } catch (e: SecurityException) {
            SmsRecipientResult(
                contactId = contact.id,
                contactName = contact.name,
                phoneNumber = normalizedIndianPhone,
                state = SmsDeliveryState.PERMISSION_DENIED,
                detail = e.localizedMessage ?: "SMS permission rejected by Android."
            )
        } catch (e: Exception) {
            SmsRecipientResult(
                contactId = contact.id,
                contactName = contact.name,
                phoneNumber = normalizedIndianPhone,
                state = SmsDeliveryState.FAILED_GENERIC,
                detail = e.localizedMessage ?: "Unable to submit SMS to SIM."
            )
        }
    }

    /**
     * Resolves the real Dual-SIM default SMS subscription manager on Android 11+ (API 30) and
     * Android 12+ (API 31+) so Dual-SIM phones (Jio/Airtel/Vi in Slot 1 or Slot 2) dispatch reliably.
     */
    @Suppress("DEPRECATION")
    private fun resolveDefaultSmsManager(): SmsManager {
        val defaultSubId = try {
            SubscriptionManager.getDefaultSmsSubscriptionId()
        } catch (_: Exception) {
            SubscriptionManager.INVALID_SUBSCRIPTION_ID
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val baseManager = appContext.getSystemService(SmsManager::class.java)
            if (baseManager != null) {
                return if (defaultSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
                    runCatching { baseManager.createForSubscriptionId(defaultSubId) }
                        .getOrDefault(baseManager)
                } else {
                    baseManager
                }
            }
        }

        if (defaultSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
            runCatching { SmsManager.getSmsManagerForSubscriptionId(defaultSubId) }
                .getOrNull()
                ?.let { return it }
        }

        return SmsManager.getDefault()
    }

    companion object {
        /**
         * Dual-SIM safe SIM readiness check across all active SIM slots.
         * Prevents false "No SIM" errors on Indian Dual-SIM phones when the active SIM is in Slot 2.
         */
        @Suppress("DEPRECATION")
        fun isAnySimReady(context: Context): Boolean {
            val appCtx = context.applicationContext
            val tm = appCtx.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
                ?: return false
            return try {
                if (tm.simState == TelephonyManager.SIM_STATE_READY) {
                    return true
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    val slotCount = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        tm.activeModemCount.coerceAtLeast(1)
                    } else {
                        tm.phoneCount.coerceAtLeast(1)
                    }
                    for (slot in 0 until slotCount) {
                        if (tm.getSimState(slot) == TelephonyManager.SIM_STATE_READY) {
                            return true
                        }
                    }
                }
                val defaultSmsSub = SubscriptionManager.getDefaultSmsSubscriptionId()
                defaultSmsSub != SubscriptionManager.INVALID_SUBSCRIPTION_ID
            } catch (_: Exception) {
                false
            }
        }
    }
}

class SmsAlertDispatcher(private val gateway: SmsGateway) {

    fun dispatchAlerts(
        incidentId: String,
        recipients: List<EmergencyContactEntity>,
        messageBody: String,
        dryRunTest: Boolean = false
    ): SmsBatchDispatchReport {
        if (recipients.isEmpty()) {
            return SmsBatchDispatchReport(
                results = emptyList(),
                fallbackRequired = false,
                fallbackPhones = emptyList(),
                messageBody = messageBody,
                summaryText = "No emergency contacts selected. Add at least one Indian mobile number (+91) to receive SMS alerts."
            )
        }

        if (dryRunTest) {
            val dryResults = recipients.map { contact ->
                val normalized = PhoneValidator.normalizeIndianPhoneOrNull(contact.phoneNumber)
                if (normalized == null) {
                    SmsRecipientResult(
                        contactId = contact.id,
                        contactName = contact.name,
                        phoneNumber = contact.phoneNumber,
                        state = SmsDeliveryState.INVALID_INDIAN_NUMBER,
                        detail = "Invalid non-Indian number (would be blocked in real alert)."
                    )
                } else {
                    SmsRecipientResult(
                        contactId = contact.id,
                        contactName = contact.name,
                        phoneNumber = normalized,
                        state = SmsDeliveryState.DRY_RUN_TEST,
                        detail = "Safe test dry-run verified for $normalized — no real SMS sent."
                    )
                }
            }
            return SmsBatchDispatchReport(
                results = dryResults,
                fallbackRequired = false,
                fallbackPhones = emptyList(),
                messageBody = messageBody,
                summaryText = "Safe Test Mode dry-run: verified alert for ${recipients.size} contact(s) without sending real SMS."
            )
        }

        val results = recipients.map { contact ->
            // Enforce strict Indian mobile number validation even when a fake gateway is injected in tests
            val normalized = PhoneValidator.normalizeIndianPhoneOrNull(contact.phoneNumber)
            if (normalized == null) {
                SmsRecipientResult(
                    contactId = contact.id,
                    contactName = contact.name,
                    phoneNumber = contact.phoneNumber,
                    state = SmsDeliveryState.INVALID_INDIAN_NUMBER,
                    detail = "Blocked: only valid Indian mobile numbers (+91, 10 digits starting with 6-9) are allowed."
                )
            } else {
                gateway.sendMultipartSms(
                    incidentId = incidentId,
                    contact = contact.copy(phoneNumber = normalized),
                    messageBody = messageBody
                )
            }
        }

        val failedOrBlocked = results.filter {
            it.state == SmsDeliveryState.PERMISSION_DENIED ||
                it.state == SmsDeliveryState.NO_SIM_OR_SERVICE ||
                it.state == SmsDeliveryState.FAILED_GENERIC
        }

        val validFallbackPhones = failedOrBlocked.mapNotNull {
            PhoneValidator.normalizeIndianPhoneOrNull(it.phoneNumber)
        }

        val summary = results.joinToString("; ") { r ->
            "${r.contactName}: ${r.state.displayLabel}"
        }

        return SmsBatchDispatchReport(
            results = results,
            fallbackRequired = validFallbackPhones.isNotEmpty(),
            fallbackPhones = validFallbackPhones,
            messageBody = messageBody,
            summaryText = summary
        )
    }

    companion object {
        fun buildSmsAppFallbackIntent(phoneNumbers: List<String>, messageBody: String): Intent {
            val joined = phoneNumbers
                .mapNotNull { PhoneValidator.normalizeIndianPhoneOrNull(it) }
                .distinct()
                .joinToString(";")
            return Intent(Intent.ACTION_SENDTO).apply {
                data = Uri.parse("smsto:$joined")
                putExtra("sms_body", messageBody)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }
}
