package org.minviewer.app

import java.lang.Character.UnicodeScript

internal object AiOutputLanguage {
    private val latinWord = Regex("[A-Za-z]+")
    private val hangulLetter = Regex("[가-힣]")
    private val latinLetter = Regex("[A-Za-z]")

    fun hasMismatch(request: AiRequest, response: String): Boolean = when {
        request.task == AiTask.SUMMARY ->
            hasUnexpectedScript(request.source.text, response) ||
                hasUnexpectedLatinWord(request.source.text, response)
        request.task == AiTask.TRANSLATE && request.language == "영어" ->
            response.lineSequence().any { line ->
                val hangul = hangulLetter.findAll(line).count()
                hangul >= 12 && hangul > latinLetter.findAll(line).count()
            }
        else -> false
    }

    private fun hasUnexpectedScript(source: String, response: String): Boolean =
        response.codePoints().anyMatch { codePoint ->
            Character.isLetter(codePoint) && when (UnicodeScript.of(codePoint)) {
                UnicodeScript.HANGUL, UnicodeScript.LATIN, UnicodeScript.COMMON, UnicodeScript.INHERITED -> false
                else -> source.indexOf(String(Character.toChars(codePoint))) < 0
            }
        }

    private fun hasUnexpectedLatinWord(source: String, response: String): Boolean {
        val sourceWords = latinWord.findAll(source).map { it.value.lowercase() }.toSet()
        return latinWord.findAll(response).any { match ->
            val word = match.value.lowercase()
            word.length >= 3 && word !in sourceWords
        }
    }
}
