package com.example.data.local.diagnostics

import com.example.data.local.db.ActivityLogDao
import com.example.data.local.db.ActivityLogEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

object ActivityStatus {
    const val SUCCESS = "SUCCESS"
    const val PARTIAL = "PARTIAL"
    const val FAILED = "FAILED"
    const val CANCELLED = "CANCELLED"
}

class ActivityLogger(
    private val activityLogDao: ActivityLogDao
) {
    val recentLogs: Flow<List<ActivityLogEntity>> = activityLogDao.observeRecentLogs(300)

    suspend fun log(
        operation: String,
        provider: String,
        fileRef: String,
        status: String,
        summary: String,
        errorCategory: String = "",
        recoveryAction: String = "",
        isSensitiveRef: Boolean = false
    ) = withContext(Dispatchers.IO) {
        val safeRef = if (isSensitiveRef) "[Redacted Protected Item]" else sanitizeDetails(fileRef, maxLen = 96)
        val safeSummary = sanitizeDetails(summary, maxLen = 220)
        val safeRecovery = sanitizeDetails(recoveryAction, maxLen = 160)
        runCatching {
            activityLogDao.insertLog(
                ActivityLogEntity(
                    timestampMs = System.currentTimeMillis(),
                    operation = operation.take(48),
                    provider = provider.take(36),
                    fileRef = safeRef,
                    status = status.take(24),
                    errorCategory = errorCategory.take(48),
                    summary = safeSummary,
                    recoveryAction = safeRecovery
                )
            )
        }
    }

    suspend fun pruneExpiredLogs(retentionDays: Int): Int = withContext(Dispatchers.IO) {
        val days = retentionDays.coerceIn(1, 365).toLong()
        val cutoff = System.currentTimeMillis() - days * 24L * 60L * 60L * 1000L
        activityLogDao.deleteOlderThan(cutoff)
    }

    suspend fun clearAllLogs() = withContext(Dispatchers.IO) {
        activityLogDao.clearAll()
    }

    companion object {
        private val SENSITIVE_PATTERNS = listOf(
            Regex("""(?i)(bearer\s+)[A-Za-z0-9\-._~+/]+=*"""),
            Regex("""(?i)(token|pin|passphrase|password|secret|key|wrappedKeyHex|wrapIvHex)\s*[:=]\s*\S+""")
        )

        fun sanitizeDetails(raw: String, maxLen: Int = 220): String {
            var sanitized = raw.replace(Regex("[\\u0000-\\u001F\\u007F]"), " ").trim()
            if (sanitized.contains("pdvault://", ignoreCase = true) || sanitized.contains("private_vault", ignoreCase = true)) {
                sanitized = sanitized.replace(Regex("""pdvault://\S+"""), "pdvault://[redacted]")
            }
            SENSITIVE_PATTERNS.forEach { pattern ->
                sanitized = sanitized.replace(pattern) { match ->
                    val prefix = match.groupValues.getOrNull(1).orEmpty()
                    if (prefix.isNotEmpty()) "$prefix[REDACTED]" else "[REDACTED]"
                }
            }
            return if (sanitized.length > maxLen) sanitized.take(maxLen - 3) + "..." else sanitized
        }
    }
}
