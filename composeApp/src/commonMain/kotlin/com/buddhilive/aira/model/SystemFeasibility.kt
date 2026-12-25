package com.buddhilive.aira.model

private const val GIB: Double = 1024.0 * 1024.0 * 1024.0

// Balanced thresholds for MedGemma 2 (~4.7 GB) with practical tolerance for firmware/OS-reserved memory.
// Dedicated VRAM tiers: 6 GB (4K), 8 GB (8K), 12 GB (16K), 16 GB+ (32K).
private const val VRAM_4K_MIN_GIB = 5.5
private const val VRAM_8K_MIN_GIB = 7.5
private const val VRAM_16K_MIN_GIB = 11.25
private const val VRAM_32K_MIN_GIB = 15.0

// System RAM / Apple Silicon unified memory tiers: <12 GB (4K), 12 GB (8K), 16 GB (16K), 32 GB+ (32K).
private const val RAM_8K_MIN_GIB = 11.0
private const val RAM_16K_MIN_GIB = 15.0
private const val RAM_32K_MIN_GIB = 30.0

// Soft warning thresholds for currently available physical RAM.
private const val LOW_FREE_RAM_CPU_GIB = 4.0
private const val LOW_FREE_RAM_GPU_GIB = 2.5

enum class ContextMemoryPool {
    DEDICATED_VRAM,
    SYSTEM_OR_UNIFIED,
}

data class GpuInfo(
    val name: String,
    val vramBytes: Long? = null,
    val isUnifiedMemory: Boolean = false,
    val isDiscrete: Boolean = false,
    val source: String = "",
)

data class SystemHardwareInfo(
    val osName: String,
    val architecture: String,
    val totalRamBytes: Long? = null,
    val availableRamBytes: Long? = null,
    val gpu: GpuInfo? = null,
    val gpus: List<GpuInfo> = emptyList(),
    val isAppleSilicon: Boolean = false,
    val windowsDxcAvailable: Boolean? = null,
    val detectionNotes: List<String> = emptyList(),
)

data class SystemFeasibility(
    val hardware: SystemHardwareInfo,
    val gpuBackendFeasible: Boolean,
    val gpuBackendReason: String,
    val feasibleBackends: Set<InferenceBackend>,
    val maxContextForDedicatedGpu: ContextLengthOption,
    val maxContextForSystemOrUnified: ContextLengthOption,
) {
    fun isBackendFeasible(backend: InferenceBackend): Boolean = backend in feasibleBackends

    fun clampBackend(backend: InferenceBackend): InferenceBackend =
        if (isBackendFeasible(backend)) backend else InferenceBackend.AUTO

    fun contextMemoryPool(selectedBackend: InferenceBackend): ContextMemoryPool {
        val hasDedicatedGpu = gpuBackendFeasible && hardware.gpu?.isUnifiedMemory != true
        return when (selectedBackend) {
            InferenceBackend.GPU -> if (hasDedicatedGpu) ContextMemoryPool.DEDICATED_VRAM else ContextMemoryPool.SYSTEM_OR_UNIFIED
            InferenceBackend.AUTO -> if (hasDedicatedGpu) ContextMemoryPool.DEDICATED_VRAM else ContextMemoryPool.SYSTEM_OR_UNIFIED
            InferenceBackend.CPU -> ContextMemoryPool.SYSTEM_OR_UNIFIED
        }
    }

    fun maxContextOption(selectedBackend: InferenceBackend): ContextLengthOption =
        when (contextMemoryPool(selectedBackend)) {
            ContextMemoryPool.DEDICATED_VRAM -> maxContextForDedicatedGpu
            ContextMemoryPool.SYSTEM_OR_UNIFIED -> maxContextForSystemOrUnified
        }

    fun isContextOptionFeasible(option: ContextLengthOption, selectedBackend: InferenceBackend): Boolean =
        option.tokens <= maxContextOption(selectedBackend).tokens

    fun clampContextTokens(tokens: Int, selectedBackend: InferenceBackend): Int {
        val maxOption = maxContextOption(selectedBackend)
        val requested = ContextLengthOption.fromTokens(tokens)
        return if (requested.tokens <= maxOption.tokens) requested.tokens else maxOption.tokens
    }

    fun lowFreeRamWarning(selectedBackend: InferenceBackend): String? {
        val freeBytes = hardware.availableRamBytes ?: return null
        val freeGiB = freeBytes.toDouble() / GIB
        val threshold = when (contextMemoryPool(selectedBackend)) {
            ContextMemoryPool.DEDICATED_VRAM -> LOW_FREE_RAM_GPU_GIB
            ContextMemoryPool.SYSTEM_OR_UNIFIED -> LOW_FREE_RAM_CPU_GIB
        }
        if (freeGiB < threshold) {
            return "Currently available RAM is low (${formatBytes(freeBytes)} free). Close other apps if loading or inference stalls."
        }
        return null
    }

    fun backendMessage(): String {
        return if (gpuBackendFeasible) {
            val gpu = hardware.gpu
            val memDetail = if (gpu?.isUnifiedMemory == true) {
                hardware.totalRamBytes?.let { "${formatBytes(it)} unified memory" } ?: "unified memory"
            } else {
                gpu?.vramBytes?.let { "${formatBytes(it)} VRAM" } ?: "GPU memory verified"
            }
            val gpuName = gpu?.name?.takeIf { it.isNotBlank() } ?: "GPU"
            "Can be changed to GPU, Auto, or CPU ($gpuName · $memDetail). Changing reloads the engine."
        } else {
            "GPU is unavailable ($gpuBackendReason). Only Auto and CPU can be selected; Auto will use CPU. Changing reloads the engine."
        }
    }

    fun contextMessage(selectedBackend: InferenceBackend): String {
        val maxOption = maxContextOption(selectedBackend)
        val poolLabel = when (contextMemoryPool(selectedBackend)) {
            ContextMemoryPool.DEDICATED_VRAM -> {
                hardware.gpu?.vramBytes?.let { "${formatBytes(it)} VRAM" } ?: "dedicated VRAM"
            }
            ContextMemoryPool.SYSTEM_OR_UNIFIED -> {
                val base = hardware.totalRamBytes?.let { formatBytes(it) } ?: "unknown RAM"
                if (hardware.gpu?.isUnifiedMemory == true && selectedBackend != InferenceBackend.CPU) {
                    "$base unified memory"
                } else {
                    "$base system RAM"
                }
            }
        }
        val base = if (maxOption == ContextLengthOption.CTX_4K) {
            if (hardware.totalRamBytes == null && contextMemoryPool(selectedBackend) == ContextMemoryPool.SYSTEM_OR_UNIFIED) {
                "Locked to 4K because system RAM could not be detected."
            } else {
                "Locked to 4K based on $poolLabel. Higher context lengths require more memory."
            }
        } else {
            "Can be changed up to ${maxOption.label} based on $poolLabel. Changing reloads the engine."
        }
        return base
    }
}

fun evaluateSystemFeasibility(hardware: SystemHardwareInfo): SystemFeasibility {
    val totalRamGiB = hardware.totalRamBytes?.let { it.toDouble() / GIB }
    val maxContextForSystemOrUnified = when {
        totalRamGiB == null -> ContextLengthOption.CTX_4K
        totalRamGiB >= RAM_32K_MIN_GIB -> ContextLengthOption.CTX_32K
        totalRamGiB >= RAM_16K_MIN_GIB -> ContextLengthOption.CTX_16K
        totalRamGiB >= RAM_8K_MIN_GIB -> ContextLengthOption.CTX_8K
        else -> ContextLengthOption.CTX_4K
    }

    val gpu = hardware.gpu
    val isWindows = hardware.osName.contains("win", ignoreCase = true)
    val windowsDxcMissing = isWindows && hardware.windowsDxcAvailable == false

    val gpuBackendFeasible: Boolean
    val gpuBackendReason: String
    val maxContextForDedicatedGpu: ContextLengthOption

    when {
        gpu == null -> {
            gpuBackendFeasible = false
            gpuBackendReason = "no compatible GPU detected"
            maxContextForDedicatedGpu = ContextLengthOption.CTX_4K
        }
        windowsDxcMissing -> {
            gpuBackendFeasible = false
            gpuBackendReason = "Windows DXC runtime (dxcompiler.dll) not found"
            maxContextForDedicatedGpu = ContextLengthOption.CTX_4K
        }
        gpu.isUnifiedMemory -> {
            if (totalRamGiB == null) {
                gpuBackendFeasible = false
                gpuBackendReason = "unified memory size could not be detected"
                maxContextForDedicatedGpu = ContextLengthOption.CTX_4K
            } else if (totalRamGiB >= RAM_8K_MIN_GIB) {
                gpuBackendFeasible = true
                gpuBackendReason = "Apple Silicon unified memory verified"
                maxContextForDedicatedGpu = maxContextForSystemOrUnified
            } else {
                gpuBackendFeasible = false
                gpuBackendReason = "unified memory ${formatBytes(hardware.totalRamBytes)} is below 12 GB recommended minimum"
                maxContextForDedicatedGpu = ContextLengthOption.CTX_4K
            }
        }
        gpu.vramBytes == null || gpu.vramBytes <= 0L -> {
            gpuBackendFeasible = false
            gpuBackendReason = "VRAM size could not be detected for ${gpu.name}"
            maxContextForDedicatedGpu = ContextLengthOption.CTX_4K
        }
        else -> {
            val vramGiB = gpu.vramBytes.toDouble() / GIB
            if (vramGiB >= VRAM_4K_MIN_GIB) {
                gpuBackendFeasible = true
                gpuBackendReason = "GPU VRAM verified"
                maxContextForDedicatedGpu = when {
                    vramGiB >= VRAM_32K_MIN_GIB -> ContextLengthOption.CTX_32K
                    vramGiB >= VRAM_16K_MIN_GIB -> ContextLengthOption.CTX_16K
                    vramGiB >= VRAM_8K_MIN_GIB -> ContextLengthOption.CTX_8K
                    else -> ContextLengthOption.CTX_4K
                }
            } else {
                gpuBackendFeasible = false
                gpuBackendReason = "${gpu.name} has ${formatBytes(gpu.vramBytes)} VRAM (6 GB minimum required)"
                maxContextForDedicatedGpu = ContextLengthOption.CTX_4K
            }
        }
    }

    val feasibleBackends = buildSet {
        add(InferenceBackend.AUTO)
        add(InferenceBackend.CPU)
        if (gpuBackendFeasible) {
            add(InferenceBackend.GPU)
        }
    }

    return SystemFeasibility(
        hardware = hardware,
        gpuBackendFeasible = gpuBackendFeasible,
        gpuBackendReason = gpuBackendReason,
        feasibleBackends = feasibleBackends,
        maxContextForDedicatedGpu = maxContextForDedicatedGpu,
        maxContextForSystemOrUnified = maxContextForSystemOrUnified,
    )
}
