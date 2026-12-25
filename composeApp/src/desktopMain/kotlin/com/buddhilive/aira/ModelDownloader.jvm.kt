package com.buddhilive.aira

import com.buddhilive.aira.model.DownloadProgressSnapshot
import com.buddhilive.aira.model.LocalModelState
import com.buddhilive.aira.model.MEDGEMMA_MODEL_DIR_NAME
import com.buddhilive.aira.model.ModelDownloadError
import com.buddhilive.aira.model.ModelDownloadErrorKind
import com.buddhilive.aira.model.ModelDownloadResult
import com.buddhilive.aira.model.ModelFileMetadata
import com.buddhilive.aira.model.TokenValidationResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Duration

private const val MAX_REDIRECTS = 8
private const val DISK_BUFFER_BYTES = 50L * 1024L * 1024L
private const val DOWNLOAD_BUFFER_SIZE = 64 * 1024
private const val PROGRESS_EMIT_INTERVAL_MS = 120L

private val hfHttpClient: HttpClient by lazy {
    HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(20))
        .followRedirects(HttpClient.Redirect.NEVER)
        .build()
}

private val hfJson = Json { ignoreUnknownKeys = true }

private fun litertModelsDirFile(): File {
    val home = System.getProperty("user.home") ?: "."
    return File(File(File(home, ".litert-lm"), "models"), MEDGEMMA_MODEL_DIR_NAME)
}

actual fun getLitertLmModelsDir(): String = litertModelsDirFile().absolutePath

actual fun getInstalledModelPath(filename: String): String =
    File(litertModelsDirFile(), filename).absolutePath

actual fun inspectLocalModel(): LocalModelState {
    val dir = litertModelsDirFile()
    if (!dir.exists() || !dir.isDirectory) {
        return LocalModelState(modelsDir = dir.absolutePath)
    }
    val files = dir.listFiles().orEmpty()
    val installed = files
        .filter { it.isFile && it.name.endsWith(".litertlm", ignoreCase = true) && it.length() > 0L }
        .maxByOrNull { it.lastModified() }
    val partial = files
        .filter { it.isFile && it.name.endsWith(".litertlm.part", ignoreCase = true) && it.length() > 0L }
        .maxByOrNull { it.lastModified() }

    return LocalModelState(
        installedFile = installed?.name,
        installedSizeBytes = installed?.length() ?: 0L,
        partialFile = partial?.name,
        partialSizeBytes = partial?.length() ?: 0L,
        modelsDir = dir.absolutePath,
    )
}

actual fun deletePartialModelFiles() {
    val dir = litertModelsDirFile()
    if (!dir.exists() || !dir.isDirectory) return
    dir.listFiles().orEmpty()
        .filter { it.isFile && it.name.endsWith(".litertlm.part", ignoreCase = true) }
        .forEach { runCatching { it.delete() } }
}

actual fun deleteInstalledModel(filename: String): Boolean {
    val dir = litertModelsDirFile()
    val file = File(dir, filename)
    return if (file.exists() && file.isFile) {
        runCatching { file.delete() }.getOrDefault(false)
    } else {
        true
    }
}

private fun isHuggingFaceHost(uri: URI): Boolean {
    val host = uri.host?.lowercase() ?: return false
    return host == "huggingface.co"
}

private fun <T> sendWithManualRedirects(
    initialUrl: String,
    method: String,
    token: String,
    rangeHeader: String? = null,
    bodyHandler: HttpResponse.BodyHandler<T>,
): HttpResponse<T> {
    var currentUri = URI.create(initialUrl)
    repeat(MAX_REDIRECTS) {
        val builder = HttpRequest.newBuilder()
            .uri(currentUri)
            .timeout(Duration.ofSeconds(30))
            .header("User-Agent", "AIRA-Desktop/1.0")

        if (token.isNotBlank() && isHuggingFaceHost(currentUri)) {
            builder.header("Authorization", "Bearer $token")
        }
        if (rangeHeader != null) {
            builder.header("Range", rangeHeader)
        }

        when (method) {
            "HEAD" -> builder.method("HEAD", HttpRequest.BodyPublishers.noBody())
            else -> builder.GET()
        }

        val response = hfHttpClient.send(builder.build(), bodyHandler)
        val status = response.statusCode()
        if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
            val location = response.headers().firstValue("location").orElse(null)
                ?: return response
            val body = response.body()
            if (body is java.io.InputStream) {
                runCatching { body.close() }
            }
            currentUri = currentUri.resolve(location)
        } else {
            return response
        }
    }
    throw IOException("Too many redirects while contacting Hugging Face.")
}

private fun parseContentRangeTotal(contentRange: String?): Long? {
    if (contentRange.isNullOrBlank()) return null
    val slashIdx = contentRange.lastIndexOf('/')
    if (slashIdx == -1 || slashIdx == contentRange.lastIndex) return null
    val totalPart = contentRange.substring(slashIdx + 1).trim()
    return if (totalPart == "*") null else totalPart.toLongOrNull()
}

actual suspend fun validateHfTokenAndRepo(token: String, repo: String): TokenValidationResult =
    withContext(Dispatchers.IO) {
        val cleaned = token.trim()
        if (cleaned.isEmpty()) {
            return@withContext TokenValidationResult.InvalidToken("Please enter a Hugging Face access token.")
        }

        try {
            // 1. Verify token identity via /api/whoami-v2
            val whoamiRes = sendWithManualRedirects(
                initialUrl = "https://huggingface.co/api/whoami-v2",
                method = "GET",
                token = cleaned,
                bodyHandler = HttpResponse.BodyHandlers.ofString(Charsets.UTF_8),
            )
            when (whoamiRes.statusCode()) {
                401 -> return@withContext TokenValidationResult.InvalidToken(
                    "Invalid or expired HF_TOKEN. Check your token at huggingface.co/settings/tokens.",
                )
                !in 200..299 -> return@withContext TokenValidationResult.NetworkError(
                    message = "Hugging Face returned HTTP ${whoamiRes.statusCode()} while verifying token.",
                    httpStatus = whoamiRes.statusCode(),
                )
            }
            val username = runCatching {
                hfJson.parseToJsonElement(whoamiRes.body()).jsonObject["name"]?.jsonPrimitive?.contentOrNull
            }.getOrNull().orEmpty().ifBlank { "authenticated user" }

            // 2. Discover .litertlm filename and check repo metadata
            val modelApiRes = sendWithManualRedirects(
                initialUrl = "https://huggingface.co/api/models/$repo",
                method = "GET",
                token = cleaned,
                bodyHandler = HttpResponse.BodyHandlers.ofString(Charsets.UTF_8),
            )
            when (modelApiRes.statusCode()) {
                401 -> return@withContext TokenValidationResult.InvalidToken(
                    "Invalid or expired HF_TOKEN.",
                )
                403 -> return@withContext TokenValidationResult.GatedAccessDenied(
                    username = username,
                    message = "Access denied for $repo. Accept the model agreement on Hugging Face first.",
                )
                404 -> return@withContext TokenValidationResult.NetworkError(
                    message = "Repository $repo was not found on Hugging Face.",
                    httpStatus = 404,
                )
                !in 200..299 -> return@withContext TokenValidationResult.NetworkError(
                    message = "Hugging Face returned HTTP ${modelApiRes.statusCode()} while reading model info.",
                    httpStatus = modelApiRes.statusCode(),
                )
            }

            val siblings = runCatching {
                hfJson.parseToJsonElement(modelApiRes.body()).jsonObject["siblings"]?.jsonArray
            }.getOrNull().orEmpty()

            var discoveredName: String? = null
            var discoveredSize: Long = 0L
            for (el in siblings) {
                val obj = el.jsonObject
                val rfilename = obj["rfilename"]?.jsonPrimitive?.contentOrNull ?: continue
                if (rfilename.endsWith(".litertlm", ignoreCase = true)) {
                    discoveredName = rfilename
                    discoveredSize = obj["size"]?.jsonPrimitive?.longOrNull ?: 0L
                    break
                }
            }

            if (discoveredName == null) {
                return@withContext TokenValidationResult.NetworkError(
                    message = "No .litertlm file found in $repo.",
                )
            }

            // 3. Probe the actual file endpoint with Range: bytes=0-0 to verify gated agreement and exact total size
            val resolveUrl = "https://huggingface.co/$repo/resolve/main/$discoveredName"
            val probeRes = sendWithManualRedirects(
                initialUrl = resolveUrl,
                method = "GET",
                token = cleaned,
                rangeHeader = "bytes=0-0",
                bodyHandler = HttpResponse.BodyHandlers.discarding(),
            )
            when (probeRes.statusCode()) {
                401 -> return@withContext TokenValidationResult.InvalidToken(
                    "Invalid or expired HF_TOKEN.",
                )
                403 -> return@withContext TokenValidationResult.GatedAccessDenied(
                    username = username,
                    message = "Your account ($username) hasn't accepted the agreement for $repo yet.",
                )
                404 -> return@withContext TokenValidationResult.NetworkError(
                    message = "Model file $discoveredName was not found in $repo.",
                    httpStatus = 404,
                )
                !in 200..299 -> return@withContext TokenValidationResult.NetworkError(
                    message = "Unable to verify model access (HTTP ${probeRes.statusCode()}).",
                    httpStatus = probeRes.statusCode(),
                )
            }

            val probeTotal = parseContentRangeTotal(
                probeRes.headers().firstValue("content-range").orElse(null),
            ) ?: probeRes.headers().firstValueAsLong("content-length").let {
                if (it.isPresent && probeRes.statusCode() == 200) it.asLong else null
            }

            val finalSize = probeTotal ?: discoveredSize
            TokenValidationResult.Valid(
                username = username,
                model = ModelFileMetadata(
                    filename = discoveredName,
                    sizeBytes = finalSize,
                ),
            )
        } catch (e: IOException) {
            TokenValidationResult.NetworkError(
                message = "Network error while contacting Hugging Face: ${e.message ?: "connection failed"}",
            )
        } catch (e: Exception) {
            TokenValidationResult.NetworkError(
                message = e.message ?: "Unexpected error verifying Hugging Face token.",
            )
        }
    }

actual suspend fun downloadModelFile(
    token: String,
    repo: String,
    filename: String,
    expectedSizeBytes: Long,
    onProgress: (DownloadProgressSnapshot) -> Unit,
): ModelDownloadResult = withContext(Dispatchers.IO) {
    val dir = litertModelsDirFile()
    if (!dir.exists() && !dir.mkdirs()) {
        return@withContext ModelDownloadResult.Failure(
            ModelDownloadError(
                kind = ModelDownloadErrorKind.DISK_SPACE,
                message = "Could not create model directory: ${dir.absolutePath}",
            ),
        )
    }

    val targetFile = File(dir, filename)
    val partFile = File(dir, "$filename.part")

    var existingBytes = if (partFile.exists()) partFile.length() else 0L
    if (expectedSizeBytes > 0L && existingBytes > expectedSizeBytes) {
        runCatching { partFile.delete() }
        existingBytes = 0L
    }

    val usableSpace = runCatching { dir.usableSpace }.getOrDefault(0L)
    val remainingNeeded = (expectedSizeBytes - existingBytes).coerceAtLeast(0L)
    if (expectedSizeBytes > 0L && usableSpace > 0L && usableSpace < remainingNeeded + DISK_BUFFER_BYTES) {
        return@withContext ModelDownloadResult.Failure(
            ModelDownloadError(
                kind = ModelDownloadErrorKind.DISK_SPACE,
                message = "Insufficient disk space in ${dir.absolutePath}. Free up space and retry.",
            ),
        )
    }

    val resolveUrl = "https://huggingface.co/$repo/resolve/main/$filename"

    suspend fun attemptDownload(resumeFrom: Long, retried416: Boolean): ModelDownloadResult {
        val rangeHeader = if (resumeFrom > 0L) "bytes=$resumeFrom-" else null
        val response = try {
            sendWithManualRedirects(
                initialUrl = resolveUrl,
                method = "GET",
                token = token.trim(),
                rangeHeader = rangeHeader,
                bodyHandler = HttpResponse.BodyHandlers.ofInputStream(),
            )
        } catch (e: IOException) {
            return ModelDownloadResult.Failure(
                ModelDownloadError(
                    kind = ModelDownloadErrorKind.NETWORK,
                    message = "Connection failed: ${e.message ?: "unable to reach Hugging Face"}",
                ),
            )
        }

        val status = response.statusCode()
        if (status == 416 && resumeFrom > 0L && !retried416) {
            runCatching { response.body().close() }
            runCatching { partFile.delete() }
            return attemptDownload(resumeFrom = 0L, retried416 = true)
        }

        when (status) {
            401 -> {
                runCatching { response.body().close() }
                return ModelDownloadResult.Failure(
                    ModelDownloadError(
                        kind = ModelDownloadErrorKind.INVALID_TOKEN,
                        message = "Invalid or expired HF_TOKEN. Please update your token and retry.",
                        httpStatus = 401,
                    ),
                )
            }
            403 -> {
                runCatching { response.body().close() }
                return ModelDownloadResult.Failure(
                    ModelDownloadError(
                        kind = ModelDownloadErrorKind.GATED_ACCESS_DENIED,
                        message = "Model agreement not accepted on Hugging Face. Accept the license agreement and retry.",
                        httpStatus = 403,
                    ),
                )
            }
            200, 206 -> Unit
            else -> {
                runCatching { response.body().close() }
                return ModelDownloadResult.Failure(
                    ModelDownloadError(
                        kind = ModelDownloadErrorKind.NETWORK,
                        message = "Hugging Face returned HTTP $status while downloading the model.",
                        httpStatus = status,
                    ),
                )
            }
        }

        val append = status == 206 && resumeFrom > 0L
        val startBytes = if (append) resumeFrom else 0L
        val contentLength = response.headers().firstValueAsLong("content-length").let {
            if (it.isPresent) it.asLong else -1L
        }
        val totalBytes = parseContentRangeTotal(
            response.headers().firstValue("content-range").orElse(null),
        ) ?: if (contentLength > 0L) {
            startBytes + contentLength
        } else {
            expectedSizeBytes
        }

        var downloaded = startBytes
        var lastEmitTimeMs = System.currentTimeMillis()
        var lastSampleTimeMs = lastEmitTimeMs
        var lastSampleBytes = downloaded
        var smoothedSpeed = 0.0

        onProgress(
            DownloadProgressSnapshot(
                bytesDownloaded = downloaded,
                totalBytes = totalBytes,
                bytesPerSecond = 0.0,
                etaSeconds = null,
            ),
        )

        val ctx = currentCoroutineContext()
        try {
            response.body().use { input ->
                FileOutputStream(partFile, append).use { output ->
                    val buffer = ByteArray(DOWNLOAD_BUFFER_SIZE)
                    while (true) {
                        ctx.ensureActive()
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloaded += read

                        val now = System.currentTimeMillis()
                        if (now - lastEmitTimeMs >= PROGRESS_EMIT_INTERVAL_MS) {
                            val dtSec = (now - lastSampleTimeMs).coerceAtLeast(1L) / 1000.0
                            val instantSpeed = (downloaded - lastSampleBytes) / dtSec
                            smoothedSpeed = if (smoothedSpeed <= 0.0) {
                                instantSpeed
                            } else {
                                smoothedSpeed * 0.75 + instantSpeed * 0.25
                            }
                            val eta = if (totalBytes > 0L && smoothedSpeed > 1.0) {
                                ((totalBytes - downloaded).coerceAtLeast(0L) / smoothedSpeed).toLong()
                            } else {
                                null
                            }
                            onProgress(
                                DownloadProgressSnapshot(
                                    bytesDownloaded = downloaded,
                                    totalBytes = totalBytes,
                                    bytesPerSecond = smoothedSpeed,
                                    etaSeconds = eta,
                                ),
                            )
                            lastEmitTimeMs = now
                            lastSampleTimeMs = now
                            lastSampleBytes = downloaded
                        }
                    }
                    output.fd.sync()
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: IOException) {
            return ModelDownloadResult.Failure(
                ModelDownloadError(
                    kind = ModelDownloadErrorKind.NETWORK,
                    message = "Download interrupted: ${e.message ?: "network error"}. Progress is saved and can be resumed.",
                ),
            )
        } catch (e: Exception) {
            return ModelDownloadResult.Failure(
                ModelDownloadError(
                    kind = ModelDownloadErrorKind.UNKNOWN,
                    message = e.message ?: "Unexpected error during download.",
                ),
            )
        }

        if (totalBytes > 0L && downloaded != totalBytes) {
            return ModelDownloadResult.Failure(
                ModelDownloadError(
                    kind = ModelDownloadErrorKind.VERIFICATION_FAILED,
                    message = "Downloaded file size mismatch ($downloaded of $totalBytes bytes). Click Retry to resume.",
                ),
            )
        }

        onProgress(
            DownloadProgressSnapshot(
                bytesDownloaded = downloaded,
                totalBytes = totalBytes.coerceAtLeast(downloaded),
                bytesPerSecond = smoothedSpeed,
                etaSeconds = 0L,
            ),
        )

        return try {
            try {
                Files.move(
                    partFile.toPath(),
                    targetFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            } catch (_: Exception) {
                Files.move(
                    partFile.toPath(),
                    targetFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                )
            }
            ModelDownloadResult.Success(
                filename = filename,
                sizeBytes = targetFile.length(),
            )
        } catch (e: IOException) {
            ModelDownloadResult.Failure(
                ModelDownloadError(
                    kind = ModelDownloadErrorKind.DISK_SPACE,
                    message = "Failed to finalize model file: ${e.message ?: "disk write error"}",
                ),
            )
        }
    }

    attemptDownload(resumeFrom = existingBytes, retried416 = false)
}
