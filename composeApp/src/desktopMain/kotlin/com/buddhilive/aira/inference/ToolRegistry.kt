package com.buddhilive.aira.inference

import com.google.ai.edge.litertlm.ToolProvider

/**
 * Provision for registering LiteRT-LM tools (`ToolSet` / `OpenApiTool`) later.
 *
 * To enable a tool in the future:
 * 1. Implement `ToolSet` and annotate methods with `@Tool` and parameters with `@ToolParam`.
 * 2. Register it via `com.google.ai.edge.litertlm.tool(MyToolSet())`.
 */
object ToolRegistry {
    private val providers = mutableListOf<ToolProvider>()

    fun register(provider: ToolProvider) {
        synchronized(providers) {
            providers.add(provider)
        }
    }

    fun clear() {
        synchronized(providers) {
            providers.clear()
        }
    }

    fun getProviders(): List<ToolProvider> = synchronized(providers) {
        providers.toList()
    }
}
