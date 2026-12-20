package com.cftx.terminal.domain.engine

enum class ApiKeyStatus {
    VERIFIED_ENCRYPTED,
    NOT_CONFIGURED
}

data class TerminalSessionState(
    val operatorEmail: String = "",
    val apiKeyStatus: ApiKeyStatus = ApiKeyStatus.NOT_CONFIGURED,
    val maskedApiKey: String? = null,
    val mainnetReachable: Boolean = false,
    val latencyMs: Long? = null
)
