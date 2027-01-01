package com.orbitforge.mobile.agent

import android.content.Context
import java.io.File

data class WorkspaceEntry(val path: String, val isDirectory: Boolean, val sizeBytes: Long)

class WorkspaceTools(context: Context) {
    val root: File = File(context.filesDir, "orbitforge-workspace").apply { mkdirs() }
    private val pathPolicy = WorkspacePathPolicy(root)

    fun listFiles(relativePath: String = ""): List<WorkspaceEntry> {
        val directory = resolve(relativePath)
        require(directory.isDirectory) { "Путь не является папкой." }
        return directory.listFiles().orEmpty()
            .filter { file ->
                runCatching {
                    val canonical = file.canonicalFile
                    canonical == root.canonicalFile || canonical.path.startsWith(root.canonicalPath + File.separator)
                }.getOrDefault(false)
            }
            .sortedWith(compareBy<File>({ !it.isDirectory }, { it.name.lowercase() }))
            .take(200)
            .map { file ->
                WorkspaceEntry(
                    path = root.toPath().relativize(file.toPath()).toString().replace(File.separatorChar, '/'),
                    isDirectory = file.isDirectory,
                    sizeBytes = if (file.isFile) file.length() else 0L
                )
            }
    }

    /** Agent-facing listing that omits sensitive paths and canonical aliases to sensitive/outside targets. */
    fun listFilesForAgent(relativePath: String = ""): List<WorkspaceEntry> =
        WorkspaceAgentFileListing.list(root, resolve(relativePath))

    fun readFile(relativePath: String): String = readFile(resolve(relativePath))

    private fun readFile(file: File): String {
        require(file.isFile) { "Файл не найден." }
        return file.inputStream().use { WorkspaceBoundedFileReader.readUtf8(it) }
    }

    /** Bounded file reader for model context; the user editor can still read the full file. */
    fun readFileForAgent(relativePath: String): String {
        val file = resolve(relativePath)
        require(
            !isSensitivePath(relativePath) && !WorkspaceSensitivePathPolicy.isSensitiveTarget(root, file)
        ) { "Чтение секретных файлов через инструменты агента запрещено." }
        val content = readFile(file)
        require(!looksLikeSecretContent(content)) { "Файл похож на содержащий секреты; доступ агента заблокирован." }
        return if (content.length <= 40_000) content
        else content.take(40_000) + "\n\n[Файл сокращён для контекста агента; полная версия доступна в редакторе.]"
    }

    /**
     * Reads complete, bounded file content through the same sensitive-path and secret-content
     * policy as agent context reads. This is used by read-only tools that need the actual tail.
     */
    fun readFileForAgentFull(relativePath: String): String {
        val file = resolve(relativePath)
        require(
            !isSensitivePath(relativePath) && !WorkspaceSensitivePathPolicy.isSensitiveTarget(root, file)
        ) { "Чтение секретных файлов через инструменты агента запрещено." }
        val content = readFile(file)
        require(!looksLikeSecretContent(content)) {
            "Файл похож на содержащий секреты; доступ агента заблокирован."
        }
        return content
    }

    /**
     * Full existing-file content for the agent's write approval diff. Unlike the context reader,
     * this is not truncated: a partial old file would make the approval preview misleading.
     */
    fun readFileForAgentWritePreview(relativePath: String): String = readFileForAgentFull(relativePath)

    fun writeFile(relativePath: String, content: String): String = WorkspaceMutationLock.withLock {
        val file = resolve(relativePath)
        require(
            !isSensitivePath(relativePath) && !WorkspaceSensitivePathPolicy.isSensitiveTarget(root, file)
        ) { "Запись в секретные файлы через агента запрещена." }
        require(!looksLikeSecretContent(content)) { "Содержимое похоже на секрет или токен; запись агентом заблокирована." }
        require(content.toByteArray(Charsets.UTF_8).size <= 10 * 1024) { "Файл больше лимита записи 10 КБ. Разбей его на несколько небольших файлов." }
        file.parentFile?.mkdirs()
        AtomicWorkspaceFileWriter.write(file, content)
        "Записано ${content.toByteArray(Charsets.UTF_8).size} байт в $relativePath"
    }

    /** User-initiated editor save; still workspace-confined, but allows larger files than agent tool writes. */
    fun writeFileFromUser(relativePath: String, content: String): String = WorkspaceMutationLock.withLock {
        val file = resolve(relativePath)
        require(content.toByteArray(Charsets.UTF_8).size <= 512 * 1024) { "Файл больше лимита редактора 512 КБ." }
        file.parentFile?.mkdirs()
        AtomicWorkspaceFileWriter.write(file, content)
        "Сохранено ${content.toByteArray(Charsets.UTF_8).size} байт в $relativePath"
    }


    fun searchText(query: String, relativePath: String = ""): String {
        require(query.isNotBlank()) { "Укажи текст для поиска." }
        require(query.length <= 200) { "Поисковый запрос слишком длинный." }
        val target = resolve(relativePath)
        require(
            !isSensitivePath(relativePath) && !WorkspaceSensitivePathPolicy.isSensitiveTarget(root, target)
        ) { "Поиск по секретным файлам через инструменты агента запрещён." }
        require(target.exists()) { "Путь не найден." }
        val candidates = if (target.isFile) sequenceOf(target) else target.walkTopDown().filter { it.isFile }
        val matches = mutableListOf<String>()
        var inspected = 0
        for (file in candidates) {
            if (inspected >= 200 || matches.size >= 100) break
            val candidateRelativePath = root.toPath().relativize(file.toPath()).toString()
            if (isSensitivePath(candidateRelativePath)) continue
            val canonical = file.canonicalFile
            if (canonical != root.canonicalFile && !canonical.path.startsWith(root.canonicalPath + File.separator)) continue
            if (WorkspaceSensitivePathPolicy.isSensitiveTarget(root, canonical)) continue
            if (canonical.length() > WorkspaceBoundedFileReader.MAX_BYTES) continue
            inspected++
            val fileContent = try {
                canonical.inputStream().use { WorkspaceBoundedFileReader.readUtf8(it) }
            } catch (_: Exception) {
                continue
            }
            if (looksLikeSecretContent(fileContent)) continue
            val lines = fileContent.lineSequence().toList()
            lines.forEachIndexed { index, line ->
                if (matches.size < 100 && line.contains(query, ignoreCase = true)) {
                    val relative = root.toPath().relativize(file.toPath()).toString().replace(File.separatorChar, '/')
                    matches.add("$relative:${index + 1}: ${line.take(240)}")
                }
            }
        }
        return if (matches.isEmpty()) "Совпадений не найдено (проверено файлов: $inspected)." else matches.joinToString("\n")
    }

    private fun looksLikeSecretContent(content: String): Boolean {
        val patterns = listOf(
            Regex("(?i)(api[_-]?key|access[_-]?token|github[_-]?token|client[_-]?secret|password)\\s*[:=]\\s*[\"']?[A-Za-z0-9_./+=-]{20,}"),
            Regex("(?i)(sk-[A-Za-z0-9_-]{12,}|gh[pousr]_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,})"),
            Regex("(?i)Bearer\\s+[A-Za-z0-9._~+/=-]{20,}")
        )
        return patterns.any { it.containsMatchIn(content) }
    }

    private fun isSensitivePath(relativePath: String): Boolean =
        WorkspaceSensitivePathPolicy.isSensitive(relativePath)

    fun rootPath(): String = root.absolutePath

    /** Validates a relative path and returns its canonical in-workspace target. */
    fun validatePath(relativePath: String): File = resolve(relativePath)

    private fun resolve(relativePath: String): File = pathPolicy.resolve(relativePath)
}
