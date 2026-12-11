package com.example.domain

/**
 * Pure domain matcher for Individual SMS Acknowledgement ("OK").
 *
 * Security & correctness guarantees:
 * 1. Exact keyword match ONLY: trimmed message body must equal "OK" (case-insensitive).
 *    Unrelated texts (e.g., "Are you okay?", "On my way", "OK thanks") are strictly ignored.
 * 2. Authorized sender matching ONLY: normalizes sender phone number using [PhoneValidator]
 *    and compares against the exact canonical Indian mobile number of unacknowledged recipients
 *    on the active emergency incident.
 * 3. Duplicate reply protection: already-acknowledged recipients are skipped cleanly.
 */
object SmsAcknowledgementMatcher {

    const val EXACT_ACK_KEYWORD = "OK"

    fun isExactAckKeyword(rawBody: String?): Boolean {
        if (rawBody.isNullOrBlank()) return false
        return rawBody.trim().equals(EXACT_ACK_KEYWORD, ignoreCase = true)
    }

    /**
     * Normalizes an incoming carrier sender string (which may be "+919876543210", "919876543210",
     * "09876543210", or "9876543210") to canonical Indian "+91XXXXXXXXXX" format, or null if
     * it is an alphanumeric carrier short-code or non-Indian number.
     */
    fun normalizeSenderPhoneOrNull(rawSender: String?): String? {
        if (rawSender.isNullOrBlank()) return null
        return PhoneValidator.normalizeIndianPhoneOrNull(rawSender)
    }

    /**
     * Returns true ONLY if [incomingSender] belongs to [expectedRecipientPhone] and [incomingBody]
     * is the exact acknowledgement keyword "OK".
     */
    fun matchesRecipientAck(
        incomingSender: String?,
        incomingBody: String?,
        expectedRecipientPhone: String
    ): Boolean {
        if (!isExactAckKeyword(incomingBody)) return false
        val normalizedSender = normalizeSenderPhoneOrNull(incomingSender) ?: return false
        val normalizedExpected = PhoneValidator.normalizeIndianPhoneOrNull(expectedRecipientPhone) ?: return false
        return normalizedSender == normalizedExpected
    }
}
