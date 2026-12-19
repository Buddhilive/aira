package com.buddhilive.aira

interface Platform {
    val name: String
    val osVersion: String
    val architecture: String
    val runtimeVersion: String
}

expect fun getPlatform(): Platform
