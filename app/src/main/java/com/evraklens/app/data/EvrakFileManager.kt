package com.evraklens.app.data

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.evraklens.app.model.CreditorFolder
import com.evraklens.app.model.EvrakDocument
import com.evraklens.app.validation.DocumentSummaryBuilder
import com.evraklens.app.validation.TurkishIdValidator
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class EvrakFileManager(private val context: Context) {

    private val authority: String
        get() = "${context.packageName}.fileprovider"

    val documentsRoot: File
        get() = File(context.filesDir, "evraklar").apply { mkdirs() }

    val shareCacheDir: File
        get() = File(context.cacheDir, "paylasim").apply { mkdirs() }

    val cameraCacheDir: File
        get() = File(context.cacheDir, "kamera").apply { mkdirs() }

    fun creditorDir(folderSlug: String): File {
        val safeSlug = TurkishIdValidator.slugify(folderSlug, maxLen = 48)
        return File(documentsRoot, safeSlug).apply { mkdirs() }
    }

    fun uniqueTargetFile(dir: File, baseName: String, extension: String): File {
        val safeBase = TurkishIdValidator.safeFileComponent(baseName, maxLen = 110).ifEmpty { "evrak" }
        var candidate = File(dir, "$safeBase.$extension")
        var counter = 2
        while (candidate.exists()) {
            candidate = File(dir, "${safeBase}_$counter.$extension")
            counter++
        }
        return candidate
    }

    fun createCameraTempFile(prefix: String = "cek"): Pair<File, Uri> {
        val file = File(cameraCacheDir, "${prefix}_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(context, authority, file)
        return file to uri
    }

    fun getShareUri(file: File): Uri {
        return FileProvider.getUriForFile(context, authority, file)
    }

    fun shareFile(file: File, mimeType: String, chooserTitle: String, extraText: String? = null) {
        val uri = getShareUri(file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            if (!extraText.isNullOrBlank()) {
                putExtra(Intent.EXTRA_TEXT, extraText)
            }
            clipData = ClipData.newUri(context.contentResolver, file.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, chooserTitle))
    }

    fun openFile(file: File, mimeType: String) {
        val uri = getShareUri(file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, file.name))
    }

    fun exportCreditorCsv(folder: CreditorFolder, documents: List<EvrakDocument>): File {
        val target = File(shareCacheDir, "${folder.folderSlug}_evrak_listesi.csv")
        val csv = DocumentSummaryBuilder.buildCsv(documents)
        target.writeText(csv, Charsets.UTF_8)
        return target
    }

    fun exportCreditorZip(folder: CreditorFolder, documents: List<EvrakDocument>): File {
        val zipFile = File(shareCacheDir, "${folder.folderSlug}_paket.zip")
        val usedNames = mutableSetOf<String>()

        ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
            val summaryText = buildString {
                appendLine("Alacaklı: ${folder.name}")
                if (folder.taxOrTcNo.isNotBlank()) appendLine("Kimlik veya Vergi No: ${folder.taxOrTcNo}")
                appendLine("Evrak Sayısı: ${documents.size}")
                appendLine("Toplam Evrak Bedeli: ${TurkishIdValidator.formatTurkishCurrency(folder.totalAmountKurus)}")
                appendLine("Toplam Ödeme: ${TurkishIdValidator.formatTurkishCurrency(folder.totalPaidKurus)}")
                appendLine("Toplam Bakiye: ${TurkishIdValidator.formatTurkishCurrency(folder.totalRemainingKurus)}")
                appendLine()
                documents.forEachIndexed { idx, doc ->
                    appendLine("=== ${idx + 1}. ${doc.title} ===")
                    appendLine(DocumentSummaryBuilder.buildClipboardText(doc))
                    appendLine()
                }
            }
            zos.putNextEntry(ZipEntry("ozet_notlar.txt"))
            zos.write(summaryText.toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            val csvBytes = DocumentSummaryBuilder.buildCsv(documents).toByteArray(Charsets.UTF_8)
            zos.putNextEntry(ZipEntry("evrak_listesi.csv"))
            zos.write(csvBytes)
            zos.closeEntry()

            documents.forEach { doc ->
                val pdfFile = File(doc.pdfPath)
                if (pdfFile.exists()) {
                    var entryName = pdfFile.name
                    var i = 2
                    while (!usedNames.add(entryName)) {
                        val dot = pdfFile.name.lastIndexOf('.')
                        entryName = if (dot > 0) {
                            "${pdfFile.name.substring(0, dot)}_$i${pdfFile.name.substring(dot)}"
                        } else {
                            "${pdfFile.name}_$i"
                        }
                        i++
                    }
                    zos.putNextEntry(ZipEntry(entryName))
                    FileInputStream(pdfFile).use { it.copyTo(zos) }
                    zos.closeEntry()
                }
            }
        }
        return zipFile
    }

    fun deleteFileQuietly(path: String) {
        if (path.isBlank()) return
        runCatching {
            val f = File(path)
            if (f.exists()) f.delete()
        }
    }

    fun deleteCreditorFolderFiles(folderSlug: String) {
        runCatching {
            val dir = File(documentsRoot, TurkishIdValidator.slugify(folderSlug, maxLen = 48))
            if (dir.exists()) dir.deleteRecursively()
        }
    }
}
