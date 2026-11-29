package com.branchphotovault.util

import android.content.Context
import java.io.File

class FileStorageManager(private val context: Context) {

    fun createMainFile(account: String, branchCode: String, monthKey: String, photoId: String): File {
        return createPhotoFile(
            rootFolder = AppConfig.FOLDER_PHOTOS,
            account = account,
            branchCode = branchCode,
            monthKey = monthKey,
            fileName = "${photoId}_main.jpg"
        )
    }

    fun createThumbFile(account: String, branchCode: String, monthKey: String, photoId: String): File {
        return createPhotoFile(
            rootFolder = AppConfig.FOLDER_THUMBS,
            account = account,
            branchCode = branchCode,
            monthKey = monthKey,
            fileName = "${photoId}_thumb.jpg"
        )
    }

    fun createCaptureTempFile(account: String, branchCode: String): File {
        val directory = captureDirectory(context.filesDir, account, branchCode)
        check(directory.isDirectory || directory.mkdirs()) { "Cannot create capture directory" }
        return File.createTempFile("capture_", ".jpg", directory)
    }

    private fun captureDirectory(root: File, account: String, branchCode: String) =
        File(root, "${AppConfig.FOLDER_CAPTURE_TEMP}/${sanitize(account)}/${sanitize(branchCode)}")

    fun isCaptureSource(file: File, account: String, branchCode: String): Boolean = runCatching {
        file.isFile && file.name.matches(Regex("capture_[0-9]+\\.jpg")) &&
            !java.nio.file.Files.isSymbolicLink(file.toPath()) &&
            file.canonicalFile.parentFile in listOf(context.filesDir, context.cacheDir)
                .map { captureDirectory(it, account, branchCode).canonicalFile }
    }.getOrDefault(false)

    fun deleteFile(path: String) {
        runCatching {
            val file = File(path)
            val roots = listOf(AppConfig.FOLDER_PHOTOS, AppConfig.FOLDER_THUMBS, "transfers")
                .map { File(context.filesDir, it).canonicalFile.toPath() }
            if (file.isFile && !java.nio.file.Files.isSymbolicLink(file.toPath()) &&
                roots.any { file.canonicalFile.toPath().startsWith(it) }) file.delete()
        }
    }

    private fun createPhotoFile(
        rootFolder: String,
        account: String,
        branchCode: String,
        monthKey: String,
        fileName: String
    ): File {
        val directory = File(
            context.filesDir,
            "$rootFolder/${sanitize(account)}/${sanitize(branchCode)}/${sanitize(monthKey)}"
        )
        directory.mkdirs()
        return File(directory, fileName)
    }

    private fun sanitize(value: String): String {
        return value.trim().replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "unknown" }
    }
}

