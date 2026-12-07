/*
 *  openCook
 *  Copyright (C) 2026 olie.xdev <olie.xdeveloper@googlemail.com>
 *
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 *
 *  This program is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *  along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.food.opencook.data.recipeimport

import com.food.opencook.data.remote.dto.HowToStepDto
import com.food.opencook.data.remote.dto.IngredientDto
import com.food.opencook.data.remote.dto.NutritionDto
import com.food.opencook.data.remote.dto.RecipeDto
import com.food.opencook.util.DurationFormat

/** One parsed title block: name, optional description, numeric servings and their wording. */
private class Heading(
    val name: String,
    val description: String?,
    val servings: Int?,
    val yieldText: String?,
)

/** The blocks a plain-text recipe is made of, in the order the text mentions them. */
private enum class Section { NONE, INGREDIENTS, STEPS, NOTES, NUTRITION, TIME, YIELD, STOP }

private class Chunk(val section: Section, val lines: List<String>, val header: String)

/**
 * Turns a **plain-text recipe** (a note, a messaged recipe, a page copied as text) into a
 * [RecipeDto], which the editor then opens pre-filled for review.
 *
 * The formats differ wildly, so the parser works by *sections* rather than a fixed layout:
 * a title line, an ingredients block ("Ингредиенты", "Состав", "Вам понадобится"), a steps
 * block ("Пошаговый рецепт", "Приготовление", "Как готовить", "Шаги"), optional notes
 * ("Советы", "Что учесть"), a yield ("Выход по рецепту"), nutrition ("Пищевая ценность",
 * "КБЖУ") and a cooking time ("Время приготовления: 4,5 часа"). Within ingredients it reads
 * name-first lines ("творог (5%) - 180 гр", "Мука пшеничная — 40 г"); grouping headers
 * ("Для крема:") are dropped. Within steps it reads numbered steps, "Шаг 1. …" headings
 * followed by a paragraph, numbered section headings followed by bullet steps, and plain
 * bullet lines. A trailing "По желанию: …" becomes a note, not another step.
 *
 * Markdown emphasis around headings ("**Ингредиенты**"), emoji, noise that social-media
 * recipes carry along ("Оставьте любую реакцию", "Подписаться", channel ads, source lists,
 * links) and runs of separator characters are all ignored.
 */
object TextRecipeParser {

    fun parse(raw: String): RecipeDto? {
        val lines = raw.replace("\r\n", "\n").replace('\r', '\n').lines()
        val firstHeader = lines.indexOfFirst { headerKind(it) != Section.NONE }
        val headLines = if (firstHeader >= 0) lines.take(firstHeader) else lines
        val body = if (firstHeader >= 0) lines.drop(firstHeader) else emptyList()

        val heading = parseHeading(headLines) ?: return null
        val chunks = splitSections(body)

        val ingredients = chunks.firstOrNull { it.section == Section.INGREDIENTS }
            ?.let { parseIngredients(it.lines) }.orEmpty()
        val stepLines = chunks.firstOrNull { it.section == Section.STEPS }?.lines.orEmpty()
        val steps = parseSteps(stepLines.filterNot { isOptionalNote(it) })
        val notes = chunks.firstOrNull { it.section == Section.NOTES }
            ?.let { parseNotes(it.lines) }.orEmpty() +
            stepLines.filter { isOptionalNote(it) }.map { stripSymbols(it).trim() }
        val nutrition = chunks.firstOrNull { it.section == Section.NUTRITION }
            ?.let { parseNutrition(it.lines, it.header) }
        val cookTime = chunks.firstOrNull { it.section == Section.TIME }
            ?.let { parseTime(it.lines.joinToString(" ")) }
        val yield = chunks.firstOrNull { it.section == Section.YIELD }
            ?.let { parseYield(it.lines, it.header) }

        // Same validity rule as the other imports: a name plus at least one ingredient or step.
        if (heading.name.isBlank() || (ingredients.isEmpty() && steps.isEmpty())) return null

        return RecipeDto(
            name = heading.name,
            description = heading.description,
            recipeYield = heading.yieldText ?: yield?.second,
            // No yield in the text → 1, so the portions stepper can still scale it (×1.25, …).
            openCookServings = heading.servings ?: yield?.first ?: 1,
            openCookIngredients = ingredients,
            recipeInstructions = steps,
            openCookNotes = notes,
            nutrition = nutrition,
            cookTime = cookTime,
        )
    }

    // --- Heading -----------------------------------------------------------------------------

    private val SERVINGS = Regex(
        """на\s+(\d{1,3})(?:\s*[–-]\s*(\d{1,3}))?\s*(порци\w*|штук\w*|шт\.?|кусоч\w*|человек\w*)""",
        RegexOption.IGNORE_CASE,
    )

    private fun parseHeading(lines: List<String>): Heading? {
        val nonEmpty = lines.map { stripSymbols(it).trim() }.filter { it.isNotEmpty() }
        val first = nonEmpty.firstOrNull() ?: return null
        var title = first.trimEnd(':').trim()
        val description = mutableListOf<String>()

        // "Мадлен — французское печенье…": a short lead before a dash is the name, the rest is
        // the description. A long first part or one ending in punctuation is kept as the title.
        Regex("""\s+[—–]\s+""").find(title)?.let { dash ->
            val left = title.substring(0, dash.range.first).trim()
            val right = title.substring(dash.range.last + 1).trim()
            if (left.isNotEmpty() && left.length <= 60 && left.none { it in ".!?" }) {
                title = left
                if (right.isNotEmpty()) description += right.trimEnd(':')
            }
        }
        nonEmpty.drop(1).forEach { line ->
            if (!isNoise(line) && !isSeparator(line)) description += line
        }

        val search = (title + " " + description.joinToString(" ")).trim()
        val servingsMatch = SERVINGS.find(search)
        val servings = servingsMatch?.groupValues?.get(1)?.toIntOrNull()
        val yieldText = servingsMatch?.value?.trim()
            ?.replace(Regex("^на\\s+", RegexOption.IGNORE_CASE), "")
            ?.replace(Regex("\\s+"), " ")
        return Heading(
            name = title,
            description = description.joinToString(" ").replace(Regex("\\s+"), " ").trim()
                .trimEnd(':').trim().ifBlank { null },
            servings = servings,
            yieldText = yieldText,
        )
    }

    // --- Sections ----------------------------------------------------------------------------

    /** Which section a line starts, if any — matched on the line's own words, not its content. */
    private fun headerKind(line: String): Section {
        val t = stripSymbols(line).trim().trimEnd(':').trim().lowercase()
        if (t.isEmpty()) return Section.NONE
        return when {
            t.startsWith("источник") || t.startsWith("для ответа") || t.startsWith("использованные") ||
                t.startsWith("sources") -> Section.STOP
            t == "выход" || t.startsWith("выход ") || t.startsWith("yield") -> Section.YIELD
            t.startsWith("ингредиент") || t == "состав" || t.startsWith("состав ") ||
                t.startsWith("продукты") || t.startsWith("вам понадобит") ||
                t.startsWith("ingredients") -> Section.INGREDIENTS
            t.startsWith("пошагов") || t.startsWith("пошаговое") || t == "приготовление" ||
                t.startsWith("приготовление ") || t.startsWith("как готовить") ||
                t.startsWith("как приготовить") || t.startsWith("способ приготов") ||
                t.startsWith("инструкц") || t == "шаги" || t.startsWith("шаги ") ||
                t.startsWith("instructions") || t == "steps" || t == "method" -> Section.STEPS
            t.startsWith("совет") || t.startsWith("что учесть") || t.startsWith("примечан") ||
                t.startsWith("заметк") || t == "notes" -> Section.NOTES
            t.startsWith("пищевая ценность") || t.startsWith("калорийн") || t.startsWith("кбжу") ||
                t.startsWith("nutrition") -> Section.NUTRITION
            t == "время" || t.startsWith("время приготов") -> Section.TIME
            else -> Section.NONE
        }
    }

    private fun splitSections(lines: List<String>): List<Chunk> {
        val chunks = mutableListOf<Chunk>()
        var section = Section.NONE
        var header = ""
        var buffer = mutableListOf<String>()

        fun flush() {
            if (buffer.isNotEmpty() || section != Section.NONE) chunks += Chunk(section, buffer, header)
            buffer = mutableListOf()
        }

        for (line in lines) {
            val kind = headerKind(line)
            if (kind != Section.NONE) {
                flush()
                section = kind
                header = line
                // A header may carry its value on the same line ("Время приготовления: 4,5 часа").
                val rest = line.substringAfter(':', "").trim()
                if (rest.isNotEmpty()) buffer += rest
                continue
            }
            buffer += line
        }
        flush()
        return chunks
    }

    // --- Ingredients -------------------------------------------------------------------------

    private val AMOUNT_SEPARATOR = Regex("""\s+[—–-]\s+""")
    private val VAGUE_AMOUNTS = setOf("по вкусу", "по желанию", "на глаз", "сколько нужно")

    private fun looksLikeAmount(text: String): Boolean {
        val t = text.trim()
        return t.isNotEmpty() && (t.first().isDigit() ||
            IngredientLineParser.isKnownUnit(t) ||
            t.lowercase().trimEnd('.') in VAGUE_AMOUNTS)
    }

    private fun parseIngredients(lines: List<String>): List<IngredientDto> {
        val out = mutableListOf<IngredientDto>()
        for (raw in lines) {
            val line = stripSymbols(raw).trim()
            if (line.isEmpty() || isSeparator(line)) continue
            if (isNoise(line)) break
            // "Для начинки:" / "Начинка и украшение:" — grouping headers have no amount.
            if (line.endsWith(':') && line.none(Char::isDigit)) continue
            val bullet = isBullet(raw)
            val looksProse = !bullet && out.isNotEmpty() && (line.length > 80 || line.endsWith('.'))
            if (looksProse) break
            out += parseIngredient(line) ?: continue
        }
        return out
    }

    private fun parseIngredient(line: String): IngredientDto? {
        val separator = AMOUNT_SEPARATOR.findAll(line).lastOrNull { match ->
            looksLikeAmount(line.substring(match.range.last + 1))
        } ?: return IngredientDto(null, null, line.trim())

        val name = line.substring(0, separator.range.first).trim().trimEnd(',', ';', ':', '-').trim()
        if (name.isEmpty()) return null
        val rawAmount = line.substring(separator.range.last + 1).trim()
        // Drop a preparation note after the amount ("100 г, растопить", "1 ч. л. (без горки)"),
        // but keep a decimal comma: "1,5 ч. л" is one number.
        val amount = amountCore(rawAmount)

        IngredientLineParser.splitAmount(amount)?.let { (quantity, rest) ->
            // Keep only the unit itself: "ч. л. без горки" → "ч. л.".
            val unit = rest?.let { IngredientLineParser.leadingKnownUnit(it) ?: it }?.takeIf { it.isNotBlank() }
            return IngredientDto(quantity, unit, name)
        }
        if (IngredientLineParser.isKnownUnit(amount)) {
            return IngredientDto(null, amount, name)
        }
        // "по вкусу" is not an amount: keep it with the name (matching ignores parentheses).
        return IngredientDto(null, null, "$name ($amount)")
    }

    /** The amount alone: a bracketed note and a comma-separated preparation note are dropped,
     *  while a decimal comma ("1,5") stays part of the number. */
    private fun amountCore(raw: String): String {
        val beforeParen = raw.substringBefore('(').trim()
        val comma = beforeParen.indexOf(',')
        if (comma > 0) {
            val after = beforeParen.substring(comma + 1).trimStart()
            if (after.isEmpty() || !after.first().isDigit()) return beforeParen.substring(0, comma).trim()
        }
        return beforeParen
    }

    // --- Steps -------------------------------------------------------------------------------

    private val STEP_HEADING = Regex("""^(?:шаг|step)\s*\d+\s*[.:)]?\s*(.*)$""", RegexOption.IGNORE_CASE)
    private val NUMBERED = Regex("""^\d{1,2}\s*[.)]\s*(.*)$""")

    private fun parseSteps(lines: List<String>): List<HowToStepDto> {
        val steps = mutableListOf<String>()
        var i = 0
        while (i < lines.size) {
            val raw = lines[i]
            val line = stripSymbols(raw).trim()
            if (line.isEmpty() || isSeparator(line) || isNoise(line)) {
                i++
                continue
            }

            val heading = STEP_HEADING.find(line)
            if (heading != null) {
                // "Шаг 3. Формирование коржа" — the step is the paragraph below it, not the
                // heading; the app numbers steps itself.
                var j = i + 1
                val body = StringBuilder()
                while (j < lines.size) {
                    val next = stripSymbols(lines[j]).trim()
                    if (next.isEmpty() || isSeparator(next) || isNoise(next) ||
                        STEP_HEADING.matches(next) || NUMBERED.matches(next)
                    ) break
                    body.append(next).append(' ')
                    j++
                }
                val text = body.toString().trim()
                val title = heading.groupValues[1].trim().trimEnd('.', ':')
                val step = text.ifBlank { title }
                if (step.isNotEmpty()) steps += step
                i = if (text.isEmpty()) i + 1 else j
                continue
            }

            val numbered = NUMBERED.find(line)
            if (numbered != null) {
                val after = numbered.groupValues[1].trim()
                // A numbered heading followed by bullet lines ("1. Замес теста" + "- …") is a
                // section title; its bullets are the steps.
                val bullets = mutableListOf<String>()
                var j = i + 1
                while (j < lines.size) {
                    val nextRaw = lines[j]
                    val next = stripSymbols(nextRaw).trim()
                    if (next.isEmpty()) {
                        if (bullets.isEmpty()) { j++; continue } else break
                    }
                    if (NUMBERED.matches(next) || STEP_HEADING.matches(next) ||
                        isSeparator(next) || isNoise(next)
                    ) break
                    if (!isBullet(nextRaw)) break
                    bullets += next
                    j++
                }
                if (bullets.isNotEmpty()) {
                    steps += bullets
                    i = j
                } else {
                    if (after.isNotEmpty()) steps += after
                    i++
                }
                continue
            }

            steps += line
            i++
        }
        return steps.filter { it.isNotBlank() }.map { HowToStepDto(text = it) }
    }

    // --- Notes / nutrition / time ------------------------------------------------------------

    private fun parseNotes(lines: List<String>): List<String> {
        val notes = mutableListOf<String>()
        for (raw in lines) {
            val line = stripSymbols(raw).trim()
            if (line.isEmpty() || isSeparator(line) || isNoise(line)) continue
            // A prose paragraph after the bullets is trailing chatter, not a tip.
            if (!isBullet(raw) && notes.isNotEmpty() && (line.endsWith('.') || line.endsWith('!'))) break
            notes += line
        }
        return notes
    }

    private fun parseNutrition(lines: List<String>, header: String): NutritionDto? {
        var calories: String? = null
        var protein: String? = null
        var fat: String? = null
        var carbs: String? = null
        var fiber: String? = null
        var sugar: String? = null

        for (raw in lines) {
            val line = stripSymbols(raw).trim()
            if (line.isEmpty() || isSeparator(line) || isNoise(line)) continue
            val value = line.substringAfter(':', "").trim()
            if (value.isEmpty()) continue
            val key = line.substringBefore(':').trim().lowercase()
            when {
                key.startsWith("калори") || key.contains("ккал") -> calories = cleanValue(value)
                key.startsWith("белк") -> protein = cleanValue(value)
                key.startsWith("жир") -> fat = cleanValue(value)
                key.startsWith("углевод") -> carbs = cleanValue(value)
                key.startsWith("клетчат") -> fiber = cleanValue(value)
                key.startsWith("сахар") -> sugar = cleanValue(value)
            }
        }
        if (listOfNotNull(calories, protein, fat, carbs, fiber, sugar).isEmpty()) return null

        val basis = Regex("""\(([^)]*\d[^)]*)\)""").find(header)?.groupValues?.get(1)?.trim()
        return NutritionDto(
            type = "NutritionInformation",
            calories = calories,
            proteinContent = protein,
            fatContent = fat,
            carbohydrateContent = carbs,
            fiberContent = fiber,
            sugarContent = sugar,
            openCookBasis = basis,
        )
    }

    /** "~225–284 ккал" → "225–284"; "6,6–6,9 г" → "6,6–6,9". */
    private fun cleanValue(raw: String): String =
        raw.replace("~", "")
            .replace(Regex("""\s*(ккал|kcal|мг|mg|г|g)\.?\s*$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun parseTime(text: String): String? {
        // The active-work note in brackets is not the recipe's time.
        val cleaned = text.replace(Regex("""\([^)]*\)"""), " ").trim()
        return DurationFormat.toIso(cleaned)
    }

    private val PORTIONS = Regex("""(\d{1,3})(?:\s*[–-]\s*(\d{1,3}))?\s*порци\w*""", RegexOption.IGNORE_CASE)

    /** "Выход по рецепту": "1 кекс …, примерно 8–10 порций." → 8 servings + the wording. */
    private fun parseYield(lines: List<String>, header: String): Pair<Int?, String?>? {
        val text = (lines + header.substringAfter(':', ""))
            .map { stripSymbols(it).trim() }
            .filter { it.isNotEmpty() && !isNoise(it) && !isSeparator(it) }
            .joinToString(" ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .trimEnd('.')
        if (text.isEmpty()) return null
        val servings = PORTIONS.find(text)?.groupValues?.get(1)?.toIntOrNull()
        return servings to text
    }

    /** "По желанию: …" is an optional finishing note, not another step. */
    private fun isOptionalNote(line: String): Boolean {
        val t = stripSymbols(line).trim().lowercase()
        return t.startsWith("по желанию") || t.startsWith("опционально") ||
            t.startsWith("примечание") || t.startsWith("на заметку")
    }

    // --- Line helpers ------------------------------------------------------------------------

    /** Leading symbols/emoji a post or note adds to a line: "▫️ ", "- ", "🍰 ". Numbers stay. */
    private fun stripSymbols(line: String): String = line.trim()
        .replace(Regex("""^[^\p{L}\p{N}]+"""), "")
        // Markdown emphasis around a header or title: "**Ингредиенты**".
        .trimEnd('*', '_', '~', '`', ' ', '\t')

    private fun isBullet(line: String): Boolean {
        val trimmed = line.trimStart()
        return trimmed.isNotEmpty() && trimmed.first() !in '0'..'9' &&
            trimmed.first().let { !it.isLetter() }
    }

    private val SEPARATOR = Regex("""^[\s\-–—_=~•·.·⎯]+$""")

    private fun isSeparator(line: String): Boolean = line.isBlank() || SEPARATOR.matches(line)

    private val NOISE_MARKERS = listOf(
        "подписаться", "подписывайтесь", "наш канал", "телеграм", "телеграмм",
        "реакцию", "для ответа", "использованные источники",
        "использовал", "http://", "https://", "www.", "лайк", "коммент",
    )

    private fun isNoise(line: String): Boolean {
        val t = line.lowercase()
        return NOISE_MARKERS.any { t.contains(it) } || t.matches(Regex("""^[\p{So}\p{Sk}\s]+$"""))
    }
}
