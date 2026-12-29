package com.buddhilive.aira.data

import com.buddhilive.aira.model.MAX_RECORD_FILE_BYTES
import com.buddhilive.aira.model.RecordScanPickResult
import com.buddhilive.aira.model.RecordSourceFile
import com.buddhilive.aira.model.SUPPORTED_RECORD_SCAN_EXTENSIONS
import com.buddhilive.aira.model.formatBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.pdfbox.Loader
import org.apache.pdfbox.rendering.ImageType
import org.apache.pdfbox.rendering.PDFRenderer
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.io.FilenameFilter
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import javax.imageio.ImageIO

object PatientFileStorage {
    private fun patientsRootDir(): File {
        val home = System.getProperty("user.home") ?: "."
        return File(File(home, ".aira"), "patients")
    }

    private fun patientDir(patientId: String): File = File(patientsRootDir(), patientId)

    private fun recordDir(patientId: String, recordId: String): File =
        File(File(patientDir(patientId), "records"), recordId)

    private fun mimeForExtension(ext: String): String = when (ext) {
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "webp" -> "image/webp"
        "pdf" -> "application/pdf"
        else -> "application/octet-stream"
    }

    fun pickRecordScanFiles(): RecordScanPickResult {
        val dialog = FileDialog(null as Frame?, "Select Medical Scans (Images or PDFs)", FileDialog.LOAD).apply {
            isMultipleMode = true
            filenameFilter = FilenameFilter { _, name ->
                val ext = name.substringAfterLast('.', "").lowercase()
                ext in SUPPORTED_RECORD_SCAN_EXTENSIONS
            }
            isVisible = true
        }
        val files = dialog.files ?: return RecordScanPickResult()
        val accepted = mutableListOf<String>()
        val rejected = mutableListOf<String>()

        for (file in files) {
            if (!file.exists() || !file.isFile || file.name.isBlank()) continue
            val ext = file.extension.lowercase()
            if (ext !in SUPPORTED_RECORD_SCAN_EXTENSIONS) {
                rejected += "${file.name}: unsupported format. Allowed: PNG, JPEG, WebP, PDF."
                continue
            }
            val size = file.length()
            if (size > MAX_RECORD_FILE_BYTES) {
                rejected += "${file.name}: exceeds ${formatBytes(MAX_RECORD_FILE_BYTES)} limit (${formatBytes(size)})."
                continue
            }
            accepted += file.absolutePath
        }
        return RecordScanPickResult(acceptedPaths = accepted, rejectedMessages = rejected)
    }

    suspend fun importRecordScanFiles(
        patientId: String,
        recordId: String,
        sourcePaths: List<String>,
    ): List<RecordSourceFile> = withContext(Dispatchers.IO) {
        if (sourcePaths.isEmpty()) return@withContext emptyList()
        val targetDir = recordDir(patientId, recordId).apply { if (!exists()) mkdirs() }
        val pagesDir = File(targetDir, "pages").apply { if (!exists()) mkdirs() }

        sourcePaths.mapNotNull { rawPath ->
            val src = File(rawPath)
            if (!src.exists() || !src.isFile) return@mapNotNull null
            val ext = src.extension.lowercase()
            val fileId = UUID.randomUUID().toString()
            val safeName = src.name.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val dest = File(targetDir, "${fileId}_$safeName")

            runCatching {
                Files.copy(src.toPath(), dest.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }.onFailure { return@mapNotNull null }

            val renderedPages = if (ext == "pdf") {
                renderPdfToPngs(dest, pagesDir, fileId)
            } else {
                listOf(dest.absolutePath)
            }

            RecordSourceFile(
                id = fileId,
                fileName = src.name,
                mimeType = mimeForExtension(ext),
                originalPath = dest.absolutePath,
                sizeBytes = dest.length(),
                renderedPagePaths = renderedPages,
            )
        }
    }

    private fun renderPdfToPngs(pdfFile: File, pagesDir: File, fileId: String): List<String> {
        val outputPaths = mutableListOf<String>()
        runCatching {
            Loader.loadPDF(pdfFile).use { document ->
                val renderer = PDFRenderer(document)
                val pageCount = document.numberOfPages.coerceAtMost(24)
                for (i in 0 until pageCount) {
                    val image = renderer.renderImageWithDPI(i, 150f, ImageType.RGB)
                    val outFile = File(pagesDir, "${fileId}_page_${i + 1}.png")
                    ImageIO.write(image, "png", outFile)
                    outputPaths += outFile.absolutePath
                }
            }
        }
        return outputPaths
    }

    fun deleteRecordFiles(patientId: String, recordId: String) {
        val dir = recordDir(patientId, recordId)
        if (dir.exists()) {
            runCatching { dir.deleteRecursively() }
        }
    }

    fun deletePatientFiles(patientId: String) {
        val dir = patientDir(patientId)
        if (dir.exists()) {
            runCatching { dir.deleteRecursively() }
        }
    }
}
