package com.buddhilive.aira

import kotlin.test.Test
import kotlin.test.assertTrue

class AppTest {
    @Test
    fun platformInfoIsPopulated() {
        val platform = getPlatform()
        assertTrue(platform.name.isNotBlank(), "Platform name should not be blank")
        assertTrue(platform.architecture.isNotBlank(), "Architecture should not be blank")
        assertTrue(platform.runtimeVersion.isNotBlank(), "Runtime version should not be blank")
    }
}
