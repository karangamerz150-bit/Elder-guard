package com.example.domain

data class ValidationResult(
    val isValid: Boolean,
    val errorMessage: String? = null
)

/**
 * Enforces strict Indian mobile phone numbers only (+91 followed by 10 digits starting with 6, 7, 8, or 9).
 */
object PhoneValidator {

    private val allowedCharsRegex = Regex("^[+0-9\\s()\\-]+$")
    private val indianE164Regex = Regex("^\\+91[6-9][0-9]{9}$")
    private val emailRegex = Regex("^[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}$")

    /**
     * Normalizes a valid Indian mobile number into canonical `+91XXXXXXXXXX` format.
     * Accepts:
     * - `9876543210` (10 digits starting 6-9)
     * - `09876543210` (leading 0 + 10 digits starting 6-9)
     * - `919876543210` or `+919876543210` (with optional spaces/hyphens/parentheses)
     * Returns null if the number is NOT a valid Indian mobile number.
     */
    fun normalizeIndianPhoneOrNull(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || !allowedCharsRegex.matches(trimmed)) return null

        val compact = trimmed.replace(Regex("[\\s()\\-]"), "")
        val tenDigits = when {
            compact.startsWith("+91") -> compact.removePrefix("+91")
            compact.startsWith("+") -> return null // Reject non-Indian country codes (+1, +44, etc.)
            compact.startsWith("0091") -> compact.removePrefix("0091")
            compact.startsWith("91") && compact.length == 12 -> compact.removePrefix("91")
            compact.startsWith("0") && compact.length == 11 -> compact.removePrefix("0")
            else -> compact
        }

        if (tenDigits.length != 10 || !tenDigits.all { it.isDigit() }) return null
        if (tenDigits[0] !in '6'..'9') return null

        val normalized = "+91$tenDigits"
        return if (indianE164Regex.matches(normalized)) normalized else null
    }

    fun isValidIndianMobile(raw: String): Boolean = normalizeIndianPhoneOrNull(raw) != null

    /**
     * Returns canonical `+91XXXXXXXXXX` when valid, or strips formatting otherwise.
     */
    fun normalizePhone(raw: String): String =
        normalizeIndianPhoneOrNull(raw) ?: raw.trim().replace(Regex("[\\s()\\-]"), "")

    fun validateContact(name: String, phone: String, relationship: String): ValidationResult {
        val cleanName = name.trim()
        val cleanPhone = phone.trim()
        val cleanRelation = relationship.trim()

        if (cleanName.isEmpty()) {
            return ValidationResult(false, "Please enter the contact's name.")
        }
        if (cleanName.length > 80) {
            return ValidationResult(false, "Name must be 80 characters or fewer.")
        }
        if (cleanPhone.isEmpty()) {
            return ValidationResult(false, "Please enter an Indian mobile number.")
        }
        if (normalizeIndianPhoneOrNull(cleanPhone) == null) {
            return ValidationResult(
                false,
                "Only valid Indian mobile numbers are allowed (10 digits starting with 6, 7, 8, or 9, with optional +91)."
            )
        }
        if (cleanRelation.length > 50) {
            return ValidationResult(false, "Relationship must be 50 characters or fewer.")
        }
        return ValidationResult(true)
    }

    fun validateEmail(raw: String): ValidationResult {
        val clean = raw.trim().lowercase()
        if (clean.isEmpty()) {
            return ValidationResult(false, "Please enter a family member's Google email address.")
        }
        if (clean.length > 120 || !emailRegex.matches(clean)) {
            return ValidationResult(false, "Please enter a valid email address (e.g., family@gmail.com).")
        }
        return ValidationResult(true)
    }
}
