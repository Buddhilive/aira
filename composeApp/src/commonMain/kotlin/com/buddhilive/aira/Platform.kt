package com.buddhilive.aira

import com.buddhilive.aira.model.AttachedFile
import com.buddhilive.aira.model.DownloadProgressSnapshot
import com.buddhilive.aira.model.LocalModelState
import com.buddhilive.aira.model.ModelDownloadResult
import com.buddhilive.aira.model.TokenValidationResult

interface Platform {
    val name: String
    val osVersion: String
    val architecture: String
    val runtimeVersion: String
}

expect fun getPlatform(): Platform

expect fun currentTimeMillis(): Long

expect fun pickAttachments(): List<AttachedFile>

expect fun readPersistedStateJson(): String?

expect fun writePersistedStateJson(json: String)

expect fun openExternalUrl(url: String)

expect fun getLitertLmModelsDir(): String

expect fun inspectLocalModel(): LocalModelState

expect suspend fun validateHfTokenAndRepo(token: String, repo: String): TokenValidationResult

expect suspend fun downloadModelFile(
    token: String,
    repo: String,
    filename: String,
    expectedSizeBytes: Long,
    onProgress: (DownloadProgressSnapshot) -> Unit,
): ModelDownloadResult

expect fun deletePartialModelFiles()

expect fun deleteInstalledModel(filename: String): Boolean
