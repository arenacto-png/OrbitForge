package com.orbitforge.mobile.agent

internal data class StructuredTextEdit(val find: String, val replace: String)

/** Pure validation and application core for bounded exact-text workspace patches. */
internal object StructuredWorkspacePatch {
    const val MAX_FILES = 8
    const val MAX_EDITS_PER_FILE = 8
    const val MAX_TOTAL_EDITS = 24
    const val MAX_EDIT_TEXT_CHARS = 4_000
    const val MAX_FILE_BYTES = 10 * 1024

    fun apply(original: String, edits: List<StructuredTextEdit>): String {
        require(original.toByteArray(Charsets.UTF_8).size <= MAX_FILE_BYTES) {
            "Исходный файл превышает лимит патча 10 КБ."
        }
        require(edits.size in 1..MAX_EDITS_PER_FILE) {
            "Для файла нужно указать от 1 до $MAX_EDITS_PER_FILE правок."
        }
        var updated = original
        for (edit in edits) {
            require(edit.find.isNotEmpty()) { "Поисковый фрагмент не может быть пустым." }
            require(edit.find.length <= MAX_EDIT_TEXT_CHARS && edit.replace.length <= MAX_EDIT_TEXT_CHARS) {
                "Поисковый и заменяющий фрагменты ограничены 4 000 символами каждый."
            }
            val first = updated.indexOf(edit.find)
            require(first >= 0) { "Поисковый фрагмент не найден; патч отменён." }
            require(updated.indexOf(edit.find, first + 1) < 0) {
                "Поисковый фрагмент встречается более одного раза; патч неоднозначен."
            }
            updated = updated.replaceRange(first, first + edit.find.length, edit.replace)
            require(updated.toByteArray(Charsets.UTF_8).size <= MAX_FILE_BYTES) {
                "Результат превышает лимит патча 10 КБ."
            }
        }
        require(updated != original) { "Патч не содержит изменений." }
        return updated
    }

    /** Restore only if the file still contains either the original or the exact applied result. */
    fun shouldRestoreOriginal(current: String, original: String, applied: String): Boolean {
        require(current == original || current == applied) {
            "Файл изменён после применения патча; автоматическое восстановление небезопасно."
        }
        return current == applied
    }
}
