package com.example.data.repository

import android.content.Context
import com.example.data.model.JarvisMemoryData
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

data class MemoryStorageMeta(
    val fileName: String,
    val filePath: String,
    val sizeBytes: Long,
    val exists: Boolean,
    val lastUpdated: Long
)

class JarvisMemoryRepository(private val context: Context) {

    private val mutex = Mutex()

    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val adapter = moshi.adapter(JarvisMemoryData::class.java).indent("  ")

    private val memoryFile: File
        get() = File(context.filesDir, FILE_NAME)

    suspend fun loadMemory(): JarvisMemoryData = withContext(Dispatchers.IO) {
        mutex.withLock {
            val file = memoryFile
            if (!file.exists()) {
                val initial = JarvisMemoryData()
                writeAtomic(file, adapter.toJson(initial))
                return@withLock initial
            }
            val raw = runCatching { file.readText() }.getOrNull()
            if (raw.isNullOrBlank()) {
                val initial = JarvisMemoryData()
                writeAtomic(file, adapter.toJson(initial))
                return@withLock initial
            }
            val parsed = runCatching { adapter.fromJson(raw) }.getOrNull()
            if (parsed != null) {
                parsed
            } else {
                val fallback = JarvisMemoryData()
                writeAtomic(file, adapter.toJson(fallback))
                fallback
            }
        }
    }

    suspend fun saveMemory(data: JarvisMemoryData): JarvisMemoryData = withContext(Dispatchers.IO) {
        mutex.withLock {
            val stamped = data.copy(lastUpdated = System.currentTimeMillis())
            writeAtomic(memoryFile, adapter.toJson(stamped))
            stamped
        }
    }

    suspend fun editMemory(
        transform: (JarvisMemoryData) -> JarvisMemoryData
    ): JarvisMemoryData = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = if (memoryFile.exists()) {
                runCatching { adapter.fromJson(memoryFile.readText()) }.getOrNull() ?: JarvisMemoryData()
            } else {
                JarvisMemoryData()
            }
            val updated = transform(current).copy(lastUpdated = System.currentTimeMillis())
            writeAtomic(memoryFile, adapter.toJson(updated))
            updated
        }
    }

    suspend fun deleteMemory(): JarvisMemoryData = withContext(Dispatchers.IO) {
        mutex.withLock {
            val fresh = JarvisMemoryData(lastUpdated = System.currentTimeMillis())
            writeAtomic(memoryFile, adapter.toJson(fresh))
            fresh
        }
    }

    suspend fun getRawJson(): String = withContext(Dispatchers.IO) {
        mutex.withLock {
            val file = memoryFile
            val raw = if (file.exists()) runCatching { file.readText() }.getOrNull() else null
            if (raw.isNullOrBlank()) {
                val initial = JarvisMemoryData()
                val json = adapter.toJson(initial)
                writeAtomic(file, json)
                json
            } else {
                raw
            }
        }
    }

    suspend fun importMemoryJson(rawJson: String): Result<JarvisMemoryData> = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                val parsed = adapter.fromJson(rawJson)
                    ?: throw IllegalArgumentException("Invalid jarvis_data.json payload.")
                val stamped = parsed.copy(lastUpdated = System.currentTimeMillis())
                writeAtomic(memoryFile, adapter.toJson(stamped))
                stamped
            }
        }
    }

    suspend fun getStorageMeta(): MemoryStorageMeta = withContext(Dispatchers.IO) {
        mutex.withLock {
            val file = memoryFile
            MemoryStorageMeta(
                fileName = FILE_NAME,
                filePath = file.absolutePath,
                sizeBytes = if (file.exists()) file.length() else 0L,
                exists = file.exists(),
                lastUpdated = if (file.exists()) file.lastModified() else 0L
            )
        }
    }

    private fun writeAtomic(target: File, content: String) {
        val parent = target.parentFile
        if (parent != null && !parent.exists()) {
            parent.mkdirs()
        }
        val temp = File(parent, "${target.name}.tmp")
        temp.writeText(content)
        if (!temp.renameTo(target)) {
            target.writeText(content)
            temp.delete()
        }
    }

    companion object {
        const val FILE_NAME = "jarvis_data.json"
    }
}
