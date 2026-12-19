package com.buddhilive.aira

private class JvmPlatform : Platform {
    override val name: String = System.getProperty("os.name") ?: "Unknown OS"
    override val osVersion: String = System.getProperty("os.version") ?: "Unknown"
    override val architecture: String = System.getProperty("os.arch") ?: "Unknown"
    override val runtimeVersion: String = System.getProperty("java.version") ?: "Unknown"
}

actual fun getPlatform(): Platform = JvmPlatform()
