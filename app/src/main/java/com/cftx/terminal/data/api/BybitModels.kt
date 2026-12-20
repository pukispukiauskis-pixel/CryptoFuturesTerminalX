package com.cftx.terminal.data.api

data class BybitServerHealth(
    val reachable: Boolean,
    val latencyMs: Long?,
    val serverTimeSeconds: Long?,
    val errorMessage: String? = null
)
