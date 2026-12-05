package com.example.whereismyshit.backup

import com.example.whereismyshit.data.ShitRepository
import java.io.File
import org.json.JSONObject
import org.json.JSONArray
import android.content.Context
import android.content.ContentValues
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import com.example.whereismyshit.data.Shit
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/*class BackupManager {
    suspend fun createBackup() {
        // Get everything from Room
        // Create JSON
        // Add pictures
        // Create ZIP
    }

    suspend fun restoreBackup() {
        // Open ZIP
        // Validate it
        // Read JSON
        // Restore pictures
        // Restore Room
    }
}*?

 */

class BackupManager(
    private val repository: ShitRepository
) {

    suspend fun getBackupData(): BackupData {

        val allShits = repository.getAllShits()

        val backupShits = allShits.map { shit ->

            BackupShit(
                id = shit.id,
                name = shit.name,
                isContainer = shit.isContainer,
                parentId = shit.parentId,
                imageFile = shit.imagePath?.let {
                    File(it).name
                }
            )
        }

        return BackupData(
            version = 1,
            shits = backupShits
        )
    }

    fun convertToJson(backupData: BackupData): String {

        val jsonObject = JSONObject()

        jsonObject.put("version", backupData.version)

        val jsonArray = JSONArray()

        backupData.shits.forEach { shit ->

            val item = JSONObject()

            item.put("id", shit.id)
            item.put("name", shit.name)
            item.put("isContainer", shit.isContainer)
            item.put(
                "parentId",
                shit.parentId ?: JSONObject.NULL
            )
            item.put(
                "imageFile",
                shit.imageFile ?: JSONObject.NULL
            )

            jsonArray.put(item)
        }

        jsonObject.put("shits", jsonArray)

        return jsonObject.toString(4)
    }

    suspend fun createBackupJson(): String {

        val backupData = getBackupData()

        return convertToJson(backupData)
    }

    /*suspend fun downloadBackupJson(context: Context): Uri {

        val json = createBackupJson()

        return withContext(Dispatchers.IO) {

            val contentValues = ContentValues().apply {
                put(
                    MediaStore.Downloads.DISPLAY_NAME,
                    "WhereIsMyShit_Backup.json"
                )
                put(
                    MediaStore.Downloads.MIME_TYPE,
                    "application/json"
                )
                put(
                    MediaStore.Downloads.RELATIVE_PATH,
                    Environment.DIRECTORY_DOWNLOADS
                )
                put(MediaStore.Downloads.IS_PENDING, 1)
            }

            val resolver = context.contentResolver

            val uri = resolver.insert(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                contentValues
            ) ?: error("Could not create backup file")

            try {
                resolver.openOutputStream(uri)?.use { outputStream ->
                    outputStream.write(json.toByteArray(Charsets.UTF_8))
                } ?: error("Could not open backup file")

                contentValues.clear()
                contentValues.put(MediaStore.Downloads.IS_PENDING, 0)

                resolver.update(uri, contentValues, null, null)

                uri
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
        }
    }*/

    suspend fun createBackupZip(
        context: Context,
        outputStream: OutputStream
    ) = withContext(Dispatchers.IO) {

        val backupData = getBackupData()
        val json = convertToJson(backupData)

        val imageDirectory = File(
            context.filesDir,
            "shit_images"
        )

        ZipOutputStream(outputStream).use { zip ->

            // Add the JSON file
            zip.putNextEntry(ZipEntry("backup.json"))

            zip.write(json.toByteArray(Charsets.UTF_8))

            zip.closeEntry()

            // Add the actual pictures
            val imageNames = backupData.shits
                .mapNotNull { it.imageFile }
                .distinct()

            imageNames.forEach { imageName ->

                val imageFile = File(
                    imageDirectory,
                    imageName
                )

                if (!imageFile.isFile) {
                    error("Missing image: $imageName")
                }

                zip.putNextEntry(
                    ZipEntry("images/$imageName")
                )

                imageFile.inputStream().use { inputStream ->
                    inputStream.copyTo(zip)
                }

                zip.closeEntry()
            }
        }
    }

    suspend fun downloadBackupZip(
        context: Context
    ): Uri = withContext(Dispatchers.IO) {

        val contentValues = ContentValues().apply {
            put(
                MediaStore.Downloads.DISPLAY_NAME,
                "WhereIsMyShit_Backup.zip"
            )

            put(
                MediaStore.Downloads.MIME_TYPE,
                "application/zip"
            )

            put(
                MediaStore.Downloads.RELATIVE_PATH,
                Environment.DIRECTORY_DOWNLOADS
            )

            put(MediaStore.Downloads.IS_PENDING, 1)
        }

        val resolver = context.contentResolver

        val uri = resolver.insert(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            contentValues
        ) ?: error("Could not create backup file")

        try {

            resolver.openOutputStream(uri)?.use { outputStream ->

                createBackupZip(
                    context,
                    outputStream
                )

            } ?: error("Could not open backup file")

            contentValues.clear()
            contentValues.put(
                MediaStore.Downloads.IS_PENDING,
                0
            )

            resolver.update(uri, contentValues, null, null)

            uri

        } catch (e: Exception) {

            resolver.delete(uri, null, null)

            throw e
        }
    }

    fun convertFromJson(json: String): BackupData {

        val jsonObject = JSONObject(json)

        val version = jsonObject.getInt("version")

        require(version == 1) {
            "Unsupported backup version: $version"
        }

        val jsonArray = jsonObject.getJSONArray("shits")

        val backupShits = mutableListOf<BackupShit>()

        for (i in 0 until jsonArray.length()) {

            val item = jsonArray.getJSONObject(i)

            val backupShit = BackupShit(
                id = item.getInt("id"),

                name = item.getString("name"),

                isContainer = item.getBoolean("isContainer"),

                parentId = if (item.isNull("parentId")) {
                    null
                } else {
                    item.getInt("parentId")
                },

                imageFile = if (item.isNull("imageFile")) {
                    null
                } else {
                    item.getString("imageFile")
                }
            )

            backupShits.add(backupShit)
        }

        return BackupData(
            version = version,
            shits = backupShits
        )
    }

    private fun validateBackup(
        backupData: BackupData,
        restoredImages: Map<String, File>
    ) {
        val items = backupData.shits

        val itemsById = items.associateBy { it.id }

        require(itemsById.size == items.size) {
            "Duplicate IDs found in backup"
        }

        for (item in items) {

            require(item.id > 0) {
                "Invalid item ID: ${item.id}"
            }

            // Verify that the parent exists and is a container
            item.parentId?.let { parentId ->

                require(itemsById[parentId]?.isContainer == true) {
                    "Invalid parent for ${item.name}"
                }
            }

            // Verify that the picture exists
            item.imageFile?.let { imageName ->

                require(restoredImages.containsKey(imageName)) {
                    "Missing picture: $imageName"
                }
            }

            // Check for circular parent relationships
            val visited = mutableSetOf<Int>()

            var currentId: Int? = item.id

            while (currentId != null) {

                require(visited.add(currentId)) {
                    "Circular parent relationship detected"
                }

                currentId = itemsById[currentId]?.parentId
            }
        }
    }

    suspend fun restoreBackup(
        context: Context,
        uri: Uri
    ) = withContext(Dispatchers.IO) {

        val imageDirectory = File(
            context.filesDir,
            "shit_images"
        )

        imageDirectory.mkdirs()

        var json: String? = null

        val restoredImages = mutableMapOf<String, File>()

        var committed = false

        // Maximum total extracted size: 1 GB
        var remainingBytes = 1024L * 1024 * 1024

        try {

            val inputStream = context.contentResolver
                .openInputStream(uri)
                ?: error("Could not open backup")

            ZipInputStream(inputStream).use { zip ->

                while (true) {

                    val entry = zip.nextEntry ?: break

                    when {

                        entry.name == "backup.json" -> {

                            require(json == null) {
                                "Duplicate backup.json"
                            }

                            val buffer = ByteArrayOutputStream()

                            remainingBytes -= copyBackupEntry(
                                zip,
                                buffer,
                                minOf(10L * 1024 * 1024, remainingBytes)
                            )

                            json = buffer.toString("UTF-8")
                        }

                        entry.name == "images/" &&
                                entry.isDirectory -> {

                            require(zip.read() == -1)
                        }

                        entry.name.startsWith("images/") &&
                                !entry.isDirectory -> {

                            val imageName = entry.name
                                .removePrefix("images/")

                            require(
                                imageName.matches(
                                    Regex("[A-Za-z0-9_-]+\\.jpg")
                                )
                            ) {
                                "Invalid image filename"
                            }

                            require(
                                imageName !in restoredImages
                            ) {
                                "Duplicate image: $imageName"
                            }

                            // Create a new file without overwriting
                            // any existing pictures.
                            val imageFile = File.createTempFile(
                                "restored_",
                                ".jpg",
                                imageDirectory
                            )

                            restoredImages[imageName] = imageFile

                            imageFile.outputStream().use { output ->

                                remainingBytes -= copyBackupEntry(
                                    zip,
                                    output,
                                    minOf(
                                        20L * 1024 * 1024,
                                        remainingBytes
                                    )
                                )
                            }

                            require(imageFile.length() > 0) {
                                "Empty image: $imageName"
                            }
                        }

                        else -> {
                            error("Unexpected ZIP entry: ${entry.name}")
                        }
                    }

                    zip.closeEntry()
                }
            }

            // Convert JSON into BackupData
            val backupData = convertFromJson(
                json ?: error("backup.json not found")
            )

            // Validate everything before modifying Room
            validateBackup(
                backupData,
                restoredImages
            )

            // Convert BackupShit objects into Shit objects
            val shits = backupData.shits.map { backupShit ->

                Shit(
                    id = backupShit.id,

                    name = backupShit.name,

                    isContainer = backupShit.isContainer,

                    parentId = backupShit.parentId,

                    imagePath = backupShit.imageFile?.let {
                        restoredImages.getValue(it).absolutePath
                    }
                )
            }

            currentCoroutineContext().ensureActive()

            // Finish the database transaction without interruption.
            withContext(NonCancellable) {

                repository.restoreAllShits(shits)

                committed = true
            }

        } finally {

            // If restoration failed, delete the newly
            // extracted pictures, not the original pictures.
            if (!committed) {

                restoredImages.values.forEach { file ->
                    file.delete()
                }
            }
        }
    }

    private suspend fun copyBackupEntry(
        zip: ZipInputStream,
        output: OutputStream,
        maxBytes: Long
    ): Long {

        val buffer = ByteArray(8192)

        var totalBytes = 0L

        while (true) {

            currentCoroutineContext().ensureActive()

            val bytesRead = zip.read(buffer)

            if (bytesRead == -1) {
                break
            }

            totalBytes += bytesRead

            require(totalBytes <= maxBytes) {
                "Backup exceeds allowed size"
            }

            output.write(buffer, 0, bytesRead)
        }

        return totalBytes
    }
}