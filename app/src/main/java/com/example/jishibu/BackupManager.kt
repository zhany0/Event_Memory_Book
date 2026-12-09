package com.example.jishibu

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 本地数据备份：把事件、每日记录、备注和照片打成同一个 zip。
 * 导出与导入使用完全相同的文件格式，导入时按事件名称合并。
 */
object BackupManager {

    const val PREFS_EVENTS = "calendar_events"
    const val KEY_EVENTS = "events"
    const val PHOTO_DIR = "event_photos"

    private const val FORMAT = "jishibu-backup"
    private const val VERSION = 1

    /** 备份中照片的最长边与 JPEG 质量 */
    private const val PHOTO_MAX_SIDE = 1600
    private const val JPEG_QUALITY = 85

    private const val MAX_JSON_BYTES = 8 * 1024 * 1024
    private const val MAX_PHOTOS_PER_RECORD = 4
    private const val COLOR_COUNT = 12

    data class BackupEvent(val id: Long, val text: String, val color: Int)

    data class BackupData(
        val events: List<BackupEvent>,
        val records: Map<String, Map<Long, Int>>,
        val notes: Map<String, Map<Long, String>>,
        val photos: Map<String, Map<Long, List<String>>>
    ) {
        val recordDays: Int get() = records.size
        val photoCount: Int
            get() = photos.values.sumOf { perEvent -> perEvent.values.sumOf { it.size } }
    }

    data class ImportStats(
        val addedEvents: Int,
        val mergedEvents: Int,
        val recordDays: Int,
        val photoCount: Int
    )

    /** 把当前数据打包成 zip，返回缓存目录中的文件 */
    fun createBackup(context: Context): File {
        val prefs = context.getSharedPreferences(PREFS_EVENTS, Context.MODE_PRIVATE)
        val exportDir = File(context.cacheDir, "export")
        if (!exportDir.exists()) exportDir.mkdirs()
        exportDir.listFiles()?.forEach { it.delete() }

        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val zipFile = File(exportDir, "jishibu_backup_$stamp.zip")

        val events = parseEvents(prefs.getString(KEY_EVENTS, null))
        val records = mutableMapOf<String, Map<Long, Int>>()
        val notes = mutableMapOf<String, Map<Long, String>>()
        val photoRefs = mutableMapOf<String, Map<Long, List<String>>>()

        prefs.all.forEach { (key, value) ->
            if (value !is String) return@forEach
            when {
                key.startsWith("record_") ->
                    parseRecordsObject(parseJsonObject(value)).takeIf { it.isNotEmpty() }
                        ?.let { records[key.removePrefix("record_")] = it }

                key.startsWith("note_") ->
                    parseNotesObject(parseJsonObject(value)).takeIf { it.isNotEmpty() }
                        ?.let { notes[key.removePrefix("note_")] = it }

                key.startsWith("photos_") ->
                    parsePhotosObject(parseJsonObject(value)).takeIf { it.isNotEmpty() }
                        ?.let { photoRefs[key.removePrefix("photos_")] = it }
            }
        }

        var photoCount = 0
        val photoJson = JSONObject()
        ZipOutputStream(BufferedOutputStream(zipFile.outputStream())).use { zip ->
            // 照片压缩后写入，数据里只记录 zip 内的相对条目名
            photoRefs.forEach { (dateKey, perEvent) ->
                val eventJson = JSONObject()
                perEvent.forEach { (eventId, paths) ->
                    val entries = JSONArray()
                    paths.forEachIndexed { index, path ->
                        val source = File(path)
                        if (!source.exists()) return@forEachIndexed
                        val entryName = "photos/${dateKey}_${eventId}_$index.jpg"
                        if (addPhotoEntry(zip, entryName, source)) {
                            entries.put(entryName)
                            photoCount++
                        }
                    }
                    if (entries.length() > 0) eventJson.put(eventId.toString(), entries)
                }
                if (eventJson.length() > 0) photoJson.put(dateKey, eventJson)
            }

            val dataJson = JSONObject().apply {
                put("events", eventsToJson(events))
                put("records", recordsToJson(records))
                put("notes", notesToJson(notes))
                put("photos", photoJson)
            }
            val metaJson = JSONObject().apply {
                put("format", FORMAT)
                put("version", VERSION)
                put("exportedAt", SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date()))
                put("appVersion", appVersion(context))
                put("events", events.size)
                put("recordDays", records.size)
                put("noteDays", notes.size)
                put("photoCount", photoCount)
            }
            writeEntry(zip, "meta.json", metaJson.toString())
            writeEntry(zip, "data.json", dataJson.toString())
        }
        return zipFile
    }

    /** 读取备份包；格式不正确时返回 null */
    fun readBackup(file: File): BackupData? {
        return try {
            ZipFile(file).use { zip ->
                val metaEntry = zip.getEntry("meta.json") ?: return null
                val meta = JSONObject(readEntry(zip, metaEntry) ?: return null)
                if (meta.optString("format") != FORMAT) return null
                if (meta.optInt("version", 0) > VERSION) return null
                val dataEntry = zip.getEntry("data.json") ?: return null
                val data = JSONObject(readEntry(zip, dataEntry) ?: return null)
                BackupData(
                    events = parseEvents(data.optJSONArray("events")),
                    records = parseRecords(data.optJSONObject("records")),
                    notes = parseNotes(data.optJSONObject("notes")),
                    photos = parsePhotos(data.optJSONObject("photos"))
                )
            }
        } catch (e: Exception) {
            null
        }
    }

    /** 把备份合并进本地数据：同名事件合并，不同名新增 */
    fun applyBackup(context: Context, zipFile: File, data: BackupData): ImportStats {
        val prefs = context.getSharedPreferences(PREFS_EVENTS, Context.MODE_PRIVATE)
        val editor = prefs.edit()

        val localEvents = parseEvents(prefs.getString(KEY_EVENTS, null)).toMutableList()
        val localByName = localEvents.associateBy { it.text }.toMutableMap()
        val usedIds = localEvents.map { it.id }.toMutableSet()
        val usedColors = localEvents.map { it.color }
            .filter { it in 0 until COLOR_COUNT }
            .toMutableSet()
        var maxId = localEvents.maxOfOrNull { it.id } ?: 0L

        val idMap = mutableMapOf<Long, Long>()
        var addedEvents = 0
        var mergedEvents = 0
        for (backupEvent in data.events) {
            val existing = localByName[backupEvent.text]
            if (existing != null) {
                idMap[backupEvent.id] = existing.id
                mergedEvents++
                continue
            }
            var newId = if (backupEvent.id > 0 && backupEvent.id !in usedIds) {
                backupEvent.id
            } else {
                maxId + 1
            }
            while (newId in usedIds) newId++
            maxId = max(maxId, newId)

            var color = backupEvent.color
            if (color !in 0 until COLOR_COUNT || usedColors.contains(color)) {
                var slot = 0
                while (slot < COLOR_COUNT && usedColors.contains(slot)) slot++
                color = if (slot < COLOR_COUNT) {
                    slot
                } else {
                    color.takeIf { it in 0 until COLOR_COUNT } ?: 0
                }
            }
            val event = BackupEvent(newId, backupEvent.text, color)
            localEvents.add(event)
            localByName[event.text] = event
            usedIds.add(newId)
            usedColors.add(color)
            idMap[backupEvent.id] = newId
            addedEvents++
        }
        if (addedEvents > 0) {
            editor.putString(KEY_EVENTS, eventsToJson(localEvents).toString())
        }

        for ((dateKey, perEvent) in data.records) {
            val key = "record_$dateKey"
            val current = parseJsonObject(prefs.getString(key, null)) ?: JSONObject()
            var changed = false
            for ((backupId, count) in perEvent) {
                val localId = idMap[backupId] ?: continue
                val idKey = localId.toString()
                // 合并日期：同一天同一事件取较大次数（应用内每天每事件最多记一次，等价于保留记录）
                val total = maxOf(current.optInt(idKey, 0), count)
                if (total > 0) {
                    current.put(idKey, total)
                    changed = true
                }
            }
            if (changed) editor.putString(key, current.toString())
        }

        for ((dateKey, perEvent) in data.notes) {
            val key = "note_$dateKey"
            val current = parseJsonObject(prefs.getString(key, null)) ?: JSONObject()
            var changed = false
            for ((backupId, note) in perEvent) {
                val localId = idMap[backupId] ?: continue
                val idKey = localId.toString()
                // 两边都有备注时优先保留本机
                if (current.optString(idKey).isEmpty()) {
                    current.put(idKey, note)
                    changed = true
                }
            }
            if (changed) editor.putString(key, current.toString())
        }

        val photosDir = File(context.filesDir, PHOTO_DIR)
        if (!photosDir.exists()) photosDir.mkdirs()
        var importedPhotos = 0
        ZipFile(zipFile).use { zip ->
            for ((dateKey, perEvent) in data.photos) {
                val key = "photos_$dateKey"
                val current = parseJsonObject(prefs.getString(key, null)) ?: JSONObject()
                var changed = false
                for ((backupId, entryNames) in perEvent) {
                    val localId = idMap[backupId] ?: continue
                    val idKey = localId.toString()
                    val paths = mutableListOf<String>()
                    current.optJSONArray(idKey)?.let { array ->
                        for (i in 0 until array.length()) {
                            array.optString(i).takeIf { it.isNotEmpty() }?.let { paths.add(it) }
                        }
                    }
                    // 本机已有照片时优先保留本机，不再导入备份中的照片
                    if (paths.isNotEmpty()) continue
                    for (entryName in entryNames) {
                        if (paths.size >= MAX_PHOTOS_PER_RECORD) break
                        val entry = zip.getEntry(entryName) ?: continue
                        val target = File(photosDir, photoFileName(entryName))
                        if (!target.exists()) {
                            try {
                                zip.getInputStream(entry).use { input ->
                                    target.outputStream().use { output -> input.copyTo(output) }
                                }
                            } catch (e: Exception) {
                                target.delete()
                                continue
                            }
                        }
                        val path = target.absolutePath
                        if (path !in paths) {
                            paths.add(path)
                            importedPhotos++
                        }
                    }
                    if (paths.isNotEmpty()) {
                        current.put(idKey, JSONArray(paths))
                        changed = true
                    }
                }
                if (changed) editor.putString(key, current.toString())
            }
        }
        editor.apply()
        return ImportStats(addedEvents, mergedEvents, data.records.size, importedPhotos)
    }

    private fun writeEntry(zip: ZipOutputStream, name: String, content: String) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(content.toByteArray(Charsets.UTF_8))
        zip.closeEntry()
    }

    /** 压缩照片并写入 zip；解码失败时原样打包，避免丢照片 */
    private fun addPhotoEntry(zip: ZipOutputStream, entryName: String, source: File): Boolean {
        val bytes = compressPhoto(source)
        return try {
            zip.putNextEntry(ZipEntry(entryName))
            if (bytes != null) {
                zip.write(bytes)
            } else {
                source.inputStream().use { input -> input.copyTo(zip) }
            }
            zip.closeEntry()
            true
        } catch (e: Exception) {
            try {
                zip.closeEntry()
            } catch (ignored: Exception) {
            }
            false
        }
    }

    /** 按最长边压缩并转正方向后编码为 JPEG */
    private fun compressPhoto(source: File): ByteArray? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(source.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            var sample = 1
            while (max(bounds.outWidth, bounds.outHeight) / sample > PHOTO_MAX_SIDE * 2) {
                sample *= 2
            }
            val decoded = BitmapFactory.decodeFile(
                source.absolutePath,
                BitmapFactory.Options().apply { inSampleSize = sample }
            ) ?: return null
            val rotated = rotateByExif(source, decoded)
            val scale = PHOTO_MAX_SIDE.toFloat() / max(rotated.width, rotated.height)
            val target = if (scale < 1f) {
                Bitmap.createScaledBitmap(
                    rotated,
                    (rotated.width * scale).roundToInt().coerceAtLeast(1),
                    (rotated.height * scale).roundToInt().coerceAtLeast(1),
                    true
                )
            } else {
                rotated
            }
            val output = ByteArrayOutputStream()
            target.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, output)
            if (target !== rotated) target.recycle()
            if (rotated !== decoded) rotated.recycle()
            decoded.recycle()
            output.toByteArray()
        } catch (e: Exception) {
            null
        }
    }

    private fun rotateByExif(source: File, bitmap: Bitmap): Bitmap {
        return try {
            val exif = ExifInterface(source.absolutePath)
            val orientation = exif.getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
            val matrix = Matrix()
            when (orientation) {
                ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
                ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
                ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
                ExifInterface.ORIENTATION_TRANSPOSE -> {
                    matrix.postRotate(90f)
                    matrix.postScale(-1f, 1f)
                }

                ExifInterface.ORIENTATION_TRANSVERSE -> {
                    matrix.postRotate(270f)
                    matrix.postScale(-1f, 1f)
                }

                else -> return bitmap
            }
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        } catch (e: Exception) {
            bitmap
        }
    }

    private fun photoFileName(entryName: String): String {
        val base = entryName.substringAfterLast('/')
        val safe = base.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return if (safe.isEmpty()) "photo_${System.currentTimeMillis()}.jpg" else safe
    }

    private fun readEntry(zip: ZipFile, entry: ZipEntry): String? {
        if (entry.size > MAX_JSON_BYTES) return null
        return try {
            zip.getInputStream(entry).use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8 * 1024)
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_JSON_BYTES) return null
                    output.write(buffer, 0, read)
                }
                String(output.toByteArray(), Charsets.UTF_8)
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun appVersion(context: Context): String {
        return try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
        } catch (e: Exception) {
            ""
        }
    }

    private fun parseJsonObject(raw: String?): JSONObject? {
        if (raw.isNullOrEmpty()) return null
        return try {
            JSONObject(raw)
        } catch (e: JSONException) {
            null
        }
    }

    private fun parseEvents(raw: String?): List<BackupEvent> {
        if (raw.isNullOrEmpty()) return emptyList()
        return try {
            parseEvents(JSONArray(raw))
        } catch (e: JSONException) {
            emptyList()
        }
    }

    private fun parseEvents(array: JSONArray?): List<BackupEvent> {
        if (array == null) return emptyList()
        val events = mutableListOf<BackupEvent>()
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val text = item.optString("text")
            if (text.isNotEmpty()) {
                events.add(
                    BackupEvent(
                        item.optLong("id", i.toLong()),
                        text,
                        item.optInt("color", -1)
                    )
                )
            }
        }
        return events
    }

    private fun eventsToJson(events: List<BackupEvent>): JSONArray {
        val array = JSONArray()
        events.forEach { event ->
            array.put(JSONObject().apply {
                put("id", event.id)
                put("text", event.text)
                put("color", event.color)
            })
        }
        return array
    }

    private fun parseRecordsObject(json: JSONObject?): Map<Long, Int> {
        if (json == null) return emptyMap()
        val result = mutableMapOf<Long, Int>()
        json.keys().asSequence().forEach { key ->
            key.toLongOrNull()?.let { id ->
                val count = json.optInt(key, 0)
                if (count > 0) result[id] = count
            }
        }
        return result
    }

    private fun parseNotesObject(json: JSONObject?): Map<Long, String> {
        if (json == null) return emptyMap()
        val result = mutableMapOf<Long, String>()
        json.keys().asSequence().forEach { key ->
            key.toLongOrNull()?.let { id ->
                val note = json.optString(key)
                if (note.isNotEmpty()) result[id] = note
            }
        }
        return result
    }

    private fun parsePhotosObject(json: JSONObject?): Map<Long, List<String>> {
        if (json == null) return emptyMap()
        val result = mutableMapOf<Long, List<String>>()
        json.keys().asSequence().forEach { key ->
            val id = key.toLongOrNull() ?: return@forEach
            val array = json.optJSONArray(key) ?: return@forEach
            val entries = mutableListOf<String>()
            for (i in 0 until array.length()) {
                array.optString(i).takeIf { it.isNotEmpty() }?.let { entries.add(it) }
            }
            if (entries.isNotEmpty()) result[id] = entries
        }
        return result
    }

    private fun parseRecords(json: JSONObject?): Map<String, Map<Long, Int>> {
        if (json == null) return emptyMap()
        val result = mutableMapOf<String, Map<Long, Int>>()
        json.keys().asSequence().forEach { dateKey ->
            val parsed = parseRecordsObject(json.optJSONObject(dateKey))
            if (parsed.isNotEmpty()) result[dateKey] = parsed
        }
        return result
    }

    private fun parseNotes(json: JSONObject?): Map<String, Map<Long, String>> {
        if (json == null) return emptyMap()
        val result = mutableMapOf<String, Map<Long, String>>()
        json.keys().asSequence().forEach { dateKey ->
            val parsed = parseNotesObject(json.optJSONObject(dateKey))
            if (parsed.isNotEmpty()) result[dateKey] = parsed
        }
        return result
    }

    private fun parsePhotos(json: JSONObject?): Map<String, Map<Long, List<String>>> {
        if (json == null) return emptyMap()
        val result = mutableMapOf<String, Map<Long, List<String>>>()
        json.keys().asSequence().forEach { dateKey ->
            val parsed = parsePhotosObject(json.optJSONObject(dateKey))
            if (parsed.isNotEmpty()) result[dateKey] = parsed
        }
        return result
    }

    private fun recordsToJson(records: Map<String, Map<Long, Int>>): JSONObject {
        val result = JSONObject()
        records.forEach { (dateKey, perEvent) ->
            val obj = JSONObject()
            perEvent.forEach { (id, count) -> obj.put(id.toString(), count) }
            result.put(dateKey, obj)
        }
        return result
    }

    private fun notesToJson(notes: Map<String, Map<Long, String>>): JSONObject {
        val result = JSONObject()
        notes.forEach { (dateKey, perEvent) ->
            val obj = JSONObject()
            perEvent.forEach { (id, note) -> obj.put(id.toString(), note) }
            result.put(dateKey, obj)
        }
        return result
    }
}
