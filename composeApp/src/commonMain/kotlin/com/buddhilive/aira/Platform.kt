package com.buddhilive.aira

import com.buddhilive.aira.model.AttachedFile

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
