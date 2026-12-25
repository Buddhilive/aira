package com.buddhilive.aira

import com.buddhilive.aira.model.GpuInfo
import com.buddhilive.aira.model.SystemHardwareInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.lang.management.ManagementFactory
import java.util.concurrent.TimeUnit

private const val PROBE_TIMEOUT_SECONDS = 5L
private const val MIB = 1024L * 1024L

internal fun findWindowsDxcDir(): File? {
    val osName = System.getProperty("os.name").orEmpty()
    if (!osName.contains("win", ignoreCase = true)) return null

    val archFolder = when (System.getProperty("os.arch").orEmpty().lowercase()) {
        "aarch64", "arm64" -> "arm64"
        "x86", "i386", "i686" -> "x86"
        else -> "x64"
    }

    val candidateDirs = buildList {
        System.getProperty("aira.dxc.dir")?.takeIf { it.isNotBlank() }?.let { add(File(it)) }
        System.getenv("DXC_DIR")?.takeIf { it.isNotBlank() }?.let { add(File(it)) }
        System.getProperty("compose.application.resources.dir")?.takeIf { it.isNotBlank() }?.let { add(File(it)) }
        System.getProperty("user.dir")?.takeIf { it.isNotBlank() }?.let { add(File(it)) }
        System.getProperty("java.home")?.takeIf { it.isNotBlank() }?.let { add(File(it, "bin")) }

        // Windows 10/11 SDK (latest installed version first)
        val programFilesX86 = System.getenv("ProgramFiles(x86)") ?: "C:\\Program Files (x86)"
        val kitsBin = File(programFilesX86, "Windows Kits\\10\\bin")
        if (kitsBin.isDirectory) {
            kitsBin.listFiles()
                ?.filter { it.isDirectory && it.name.startsWith("10.") }
                ?.sortedByDescending { it.name }
                ?.forEach { versionDir ->
                    add(File(versionDir, archFolder))
                }
        }

        System.getenv("PATH")
            ?.split(File.pathSeparatorChar)
            ?.filter { it.isNotBlank() }
            ?.forEach { add(File(it)) }
    }

    return candidateDirs.firstOrNull { dir -> File(dir, "dxcompiler.dll").isFile }
}

actual fun refreshAvailableRamBytes(): Long? = readMemoryViaMxBean().second

actual suspend fun analyzeSystemHardware(): SystemHardwareInfo = withContext(Dispatchers.IO) {
    val osName = System.getProperty("os.name").orEmpty().ifBlank { "Unknown OS" }
    val arch = System.getProperty("os.arch").orEmpty().ifBlank { "Unknown" }
    val osLower = osName.lowercase()
    val isWindows = osLower.contains("win")
    val isMac = osLower.contains("mac") || osLower.contains("darwin")
    val isLinux = osLower.contains("linux")
    val isAppleSilicon = isMac && (arch.contains("aarch64", ignoreCase = true) || arch.contains("arm64", ignoreCase = true))

    val notes = mutableListOf<String>()

    var (totalRam, availableRam) = readMemoryViaMxBean()
    if (totalRam == null && isLinux) {
        val memInfo = readLinuxMemInfo()
        totalRam = memInfo.first
        availableRam = availableRam ?: memInfo.second
    } else if (totalRam == null && isMac) {
        totalRam = readMacTotalRamBytes()
    }
    if (totalRam == null) {
        notes += "Could not detect total system RAM."
    }

    val windowsDxcAvailable = if (isWindows) findWindowsDxcDir() != null else null

    val gpus = when {
        isWindows -> detectWindowsGpus(notes)
        isMac -> detectMacGpus(isAppleSilicon, totalRam, notes)
        isLinux -> detectLinuxGpus(notes)
        else -> emptyList()
    }

    val bestGpu = selectBestGpu(gpus)

    SystemHardwareInfo(
        osName = osName,
        architecture = arch,
        totalRamBytes = totalRam,
        availableRamBytes = availableRam,
        gpu = bestGpu,
        gpus = gpus,
        isAppleSilicon = isAppleSilicon,
        windowsDxcAvailable = windowsDxcAvailable,
        detectionNotes = notes,
    )
}

private fun readMemoryViaMxBean(): Pair<Long?, Long?> {
    val bean = ManagementFactory.getOperatingSystemMXBean()
    val comSunBean = bean as? com.sun.management.OperatingSystemMXBean ?: return null to null
    val total = runCatching { comSunBean.totalMemorySize }.getOrNull()?.takeIf { it > 0L }
    val free = runCatching { comSunBean.freeMemorySize }.getOrNull()?.takeIf { it >= 0L }
    return total to free
}

private fun readLinuxMemInfo(): Pair<Long?, Long?> = runCatching {
    val file = File("/proc/meminfo")
    if (!file.isFile) return@runCatching null to null
    var total: Long? = null
    var available: Long? = null
    file.forEachLine { line ->
        when {
            line.startsWith("MemTotal:") -> {
                total = parseFirstLong(line)?.times(1024L)
            }
            line.startsWith("MemAvailable:") -> {
                available = parseFirstLong(line)?.times(1024L)
            }
        }
    }
    total to available
}.getOrDefault(null to null)

private fun readMacTotalRamBytes(): Long? {
    val out = runProbeCommand("sysctl", "-n", "hw.memsize") ?: return null
    return out.trim().toLongOrNull()?.takeIf { it > 0L }
}

private fun detectWindowsGpus(notes: MutableList<String>): List<GpuInfo> {
    val detected = mutableListOf<GpuInfo>()

    // 1. nvidia-smi provides accurate dedicated VRAM for NVIDIA GPUs
    detected += detectNvidiaSmiGpus()

    // 2. PowerShell registry (qwMemorySize avoids Win32_VideoController's 4 GB uint32 cap) + WMI fallback
    val psScript = """
        ${'$'}found = @()
        ${'$'}classKey = 'HKLM:\SYSTEM\ControlSet001\Control\Class\{4d36e968-e325-11ce-bfc1-08002be10318}'
        if (Test-Path ${'$'}classKey) {
            Get-ChildItem ${'$'}classKey -ErrorAction SilentlyContinue | Where-Object { ${'$'}_.PSChildName -match '^\d{4}${'$'}' } | ForEach-Object {
                ${'$'}p = Get-ItemProperty ${'$'}_.PSPath -ErrorAction SilentlyContinue
                if (${'$'}p -and ${'$'}p.DriverDesc) {
                    ${'$'}vram = 0
                    if (${'$'}p.'HardwareInformation.qwMemorySize') { ${'$'}vram = [int64]${'$'}p.'HardwareInformation.qwMemorySize' }
                    elseif (${'$'}p.'HardwareInformation.MemorySize' -is [int64] -or ${'$'}p.'HardwareInformation.MemorySize' -is [int32] -or ${'$'}p.'HardwareInformation.MemorySize' -is [uint32]) { ${'$'}vram = [int64]${'$'}p.'HardwareInformation.MemorySize' }
                    ${'$'}found += ('REG|' + ${'$'}p.DriverDesc + '|' + ${'$'}vram)
                }
            }
        }
        Get-CimInstance Win32_VideoController -ErrorAction SilentlyContinue | ForEach-Object {
            if (${'$'}_.Name) {
                ${'$'}vram = if (${'$'}_.AdapterRAM) { [int64]${'$'}_.AdapterRAM } else { 0 }
                ${'$'}found += ('WMI|' + ${'$'}_.Name + '|' + ${'$'}vram)
            }
        }
        ${'$'}found -join "`n"
    """.trimIndent()

    val psOutput = runProbeCommand(
        "powershell.exe",
        "-NoProfile",
        "-NonInteractive",
        "-ExecutionPolicy",
        "Bypass",
        "-Command",
        psScript,
    )
    if (psOutput != null) {
        psOutput.lineSequence()
            .map { it.trim() }
            .filter { it.isNotBlank() && it.contains('|') }
            .forEach { line ->
                val parts = line.split('|')
                if (parts.size >= 3) {
                    val source = parts[0].trim()
                    val name = parts[1].trim()
                    val vram = parts[2].trim().toLongOrNull()?.takeIf { it > 0L }
                    if (name.isNotBlank() && !isVirtualAdapter(name)) {
                        val existing = detected.indexOfFirst { it.name.equals(name, ignoreCase = true) }
                        if (existing == -1) {
                            detected += GpuInfo(
                                name = name,
                                vramBytes = vram,
                                isUnifiedMemory = false,
                                isDiscrete = isLikelyDiscreteGpu(name, vram),
                                source = source,
                            )
                        } else if (vram != null && (detected[existing].vramBytes == null || vram > detected[existing].vramBytes!!)) {
                            detected[existing] = detected[existing].copy(
                                vramBytes = vram,
                                isDiscrete = detected[existing].isDiscrete || isLikelyDiscreteGpu(name, vram),
                            )
                        }
                    }
                }
            }
    } else if (detected.isEmpty()) {
        notes += "PowerShell GPU query failed or timed out."
    }

    return detected
}

private fun detectMacGpus(
    isAppleSilicon: Boolean,
    totalRamBytes: Long?,
    notes: MutableList<String>,
): List<GpuInfo> {
    val output = runProbeCommand("system_profiler", "SPDisplaysDataType")
    if (output == null) {
        notes += "Could not run system_profiler to inspect GPU."
        return if (isAppleSilicon) {
            listOf(
                GpuInfo(
                    name = "Apple Silicon GPU",
                    vramBytes = totalRamBytes,
                    isUnifiedMemory = true,
                    isDiscrete = false,
                    source = "arch-fallback",
                ),
            )
        } else {
            emptyList()
        }
    }

    val gpus = mutableListOf<GpuInfo>()
    var currentName: String? = null
    var currentVram: Long? = null

    fun flushCurrent() {
        val name = currentName?.takeIf { it.isNotBlank() } ?: return
        val unified = isAppleSilicon || name.contains("Apple ", ignoreCase = true)
        gpus += GpuInfo(
            name = name,
            vramBytes = if (unified) totalRamBytes else currentVram,
            isUnifiedMemory = unified,
            isDiscrete = !unified && isLikelyDiscreteGpu(name, currentVram),
            source = "system_profiler",
        )
        currentName = null
        currentVram = null
    }

    output.lineSequence().forEach { rawLine ->
        val line = rawLine.trim()
        when {
            line.startsWith("Chipset Model:") -> {
                flushCurrent()
                currentName = line.substringAfter("Chipset Model:").trim()
            }
            line.startsWith("VRAM (Total):") || line.startsWith("VRAM (Dynamic, Max):") -> {
                val parsed = parseSizeToBytes(line.substringAfter(':').trim())
                if (parsed != null && (currentVram == null || parsed > currentVram!!)) {
                    currentVram = parsed
                }
            }
        }
    }
    flushCurrent()
    return gpus
}

private fun detectLinuxGpus(notes: MutableList<String>): List<GpuInfo> {
    val detected = mutableListOf<GpuInfo>()
    detected += detectNvidiaSmiGpus()

    // AMD / sysfs VRAM probe
    runCatching {
        val drmDir = File("/sys/class/drm")
        if (drmDir.isDirectory) {
            drmDir.listFiles()
                ?.filter { it.isDirectory && Regex("^card\\d+$").matches(it.name) }
                ?.forEach { cardDir ->
                    val vramFile = File(cardDir, "device/mem_info_vram_total")
                    if (vramFile.isFile) {
                        val vramBytes = vramFile.readText().trim().toLongOrNull()?.takeIf { it > 0L }
                        val vendorFile = File(cardDir, "device/vendor")
                        val vendor = runCatching { vendorFile.readText().trim() }.getOrDefault("")
                        val label = when (vendor.lowercase()) {
                            "0x1002" -> "AMD GPU (${cardDir.name})"
                            "0x10de" -> "NVIDIA GPU (${cardDir.name})"
                            "0x8086" -> "Intel GPU (${cardDir.name})"
                            else -> "GPU (${cardDir.name})"
                        }
                        if (vramBytes != null && detected.none { it.source == "nvidia-smi" && vendor.equals("0x10de", ignoreCase = true) }) {
                            detected += GpuInfo(
                                name = label,
                                vramBytes = vramBytes,
                                isUnifiedMemory = false,
                                isDiscrete = isLikelyDiscreteGpu(label, vramBytes),
                                source = "sysfs",
                            )
                        }
                    }
                }
        }
    }

    if (detected.isEmpty()) {
        val lspci = runProbeCommand("lspci")
        if (lspci != null) {
            lspci.lineSequence()
                .filter { it.contains("VGA compatible controller", ignoreCase = true) || it.contains("3D controller", ignoreCase = true) }
                .forEach { line ->
                    val name = line.substringAfter("controller:", "").trim().ifBlank { line.trim() }
                    if (name.isNotBlank()) {
                        detected += GpuInfo(
                            name = name,
                            vramBytes = null,
                            isUnifiedMemory = false,
                            isDiscrete = isLikelyDiscreteGpu(name, null),
                            source = "lspci",
                        )
                    }
                }
        } else {
            notes += "Could not detect GPU (nvidia-smi/sysfs/lspci unavailable)."
        }
    }

    return detected
}

private fun detectNvidiaSmiGpus(): List<GpuInfo> {
    val output = runProbeCommand(
        "nvidia-smi",
        "--query-gpu=name,memory.total",
        "--format=csv,noheader,nounits",
    ) ?: return emptyList()

    return output.lineSequence()
        .map { it.trim() }
        .filter { it.isNotBlank() && it.contains(',') }
        .mapNotNull { line ->
            val lastComma = line.lastIndexOf(',')
            val name = line.substring(0, lastComma).trim()
            val mib = line.substring(lastComma + 1).trim().toDoubleOrNull()
            val vramBytes = mib?.takeIf { it > 0.0 }?.let { (it * MIB).toLong() }
            if (name.isBlank()) null else GpuInfo(
                name = name,
                vramBytes = vramBytes,
                isUnifiedMemory = false,
                isDiscrete = true,
                source = "nvidia-smi",
            )
        }
        .toList()
}

private fun selectBestGpu(gpus: List<GpuInfo>): GpuInfo? {
    if (gpus.isEmpty()) return null
    return gpus.maxWithOrNull(
        compareBy<GpuInfo> { it.isDiscrete }
            .thenBy { it.isUnifiedMemory }
            .thenBy { it.vramBytes ?: -1L },
    )
}

private fun isVirtualAdapter(name: String): Boolean {
    val lower = name.lowercase()
    return lower.contains("microsoft basic display") ||
        lower.contains("parsec virtual") ||
        lower.contains("spacedesk") ||
        lower.contains("virtual desktop")
}

private fun isLikelyDiscreteGpu(name: String, vramBytes: Long?): Boolean {
    val lower = name.lowercase()
    if (lower.contains("nvidia") || lower.contains("geforce") || lower.contains("rtx") ||
        lower.contains("gtx") || lower.contains("quadro") || lower.contains("tesla") ||
        lower.contains("radeon rx") || lower.contains("radeon pro") || lower.contains("intel arc")
    ) {
        return true
    }
    return vramBytes != null && vramBytes >= 3L * 1024L * 1024L * 1024L &&
        !lower.contains("uhd") && !lower.contains("iris")
}

private fun parseFirstLong(line: String): Long? =
    Regex("\\d+").find(line)?.value?.toLongOrNull()

private fun parseSizeToBytes(raw: String): Long? {
    val match = Regex("([0-9]+(?:\\.[0-9]+)?)\\s*(GB|GiB|MB|MiB)", RegexOption.IGNORE_CASE).find(raw)
        ?: return null
    val value = match.groupValues[1].toDoubleOrNull() ?: return null
    val unit = match.groupValues[2].lowercase()
    return when (unit) {
        "gb", "gib" -> (value * 1024.0 * 1024.0 * 1024.0).toLong()
        "mb", "mib" -> (value * 1024.0 * 1024.0).toLong()
        else -> null
    }
}

private fun runProbeCommand(vararg command: String): String? = runCatching {
    val process = ProcessBuilder(*command)
        .redirectErrorStream(false)
        .start()
    val finished = process.waitFor(PROBE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
    if (!finished) {
        process.destroyForcibly()
        return@runCatching null
    }
    if (process.exitValue() != 0) return@runCatching null
    process.inputStream.bufferedReader().use { it.readText() }
}.getOrNull()
