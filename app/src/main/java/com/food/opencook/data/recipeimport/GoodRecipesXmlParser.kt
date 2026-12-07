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
import com.food.opencook.data.remote.dto.RecipeDto
import com.food.opencook.util.DurationFormat
import org.w3c.dom.Element
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory
import org.xml.sax.InputSource

/**
 * Reads a **Good Recipes** XML backup (`<recipes><recipe name=… serves=… time=…>`), the format
 * that app exports as `goodrecipes.xml`:
 *
 * ```xml
 * <recipe name="Сырники" serves="4" time="25 мин">
 *   <directions>Протереть творог. Смешать.</directions>
 *   <ingredient name="Творог" quantity="350 г"/>
 *   <tags>tag_dessert,tag_baked</tags>
 * </recipe>
 * ```
 *
 * The file is not strictly valid XML: emoji are written as two decimal surrogate references
 * (`&#55357;&#56613;`), which a conforming parser rejects, so the text is [sanitize]d first.
 * Amounts there live in their own `quantity` attribute together with their unit ("1,5 кг",
 * "3-4 шт.", "по вкусу") instead of being split, which [IngredientLineParser.splitAmount]
 * reads; the unit is kept verbatim, even an unrecognized one or a typo.
 *
 * Images point at `content://media/…` URIs of the *other* app's storage and are dropped —
 * openCook cannot read them (and copying them would need its own permissions) — as are the
 * rating and the free-form `serves`/`time` wording beyond what maps onto servings/duration.
 */
object GoodRecipesXmlParser {

    /** True when [text] looks like the XML this parser understands (not JSON or a zip). */
    fun looksLikeXml(text: String): Boolean =
        text.trimStart('\uFEFF', ' ', '\t', '\r', '\n').startsWith("<")

    fun parse(xml: String): List<RecipeDto> {
        val root = parseDocument(sanitize(xml.removePrefix("\uFEFF")))?.documentElement ?: return emptyList()
        val elements = mutableListOf<Element>()
        fun walk(element: Element) {
            if (element.tagName.equals("recipe", ignoreCase = true)) elements += element
            var child = element.firstChild
            while (child != null) {
                if (child is Element) walk(child)
                child = child.nextSibling
            }
        }
        walk(root)
        return elements.mapNotNull(::toDto)
    }

    private fun toDto(recipe: Element): RecipeDto? {
        val name = recipe.attr("name").trim().takeIf { it.isNotEmpty() } ?: return null
        val ingredients = children(recipe, "ingredient")
            .map { ingredient(it.attr("name"), it.attr("quantity")) }
            .filter { it.name.isNotBlank() }
        val steps = steps(textOf(recipe, "directions"))
        // Same validity rule as the JSON import: a name plus at least one ingredient or step.
        if (ingredients.isEmpty() && steps.isEmpty()) return null

        val (servings, yieldText) = servingsOf(recipe.attr("serves"))
        val tags = tags(textOf(recipe, "tags"))
        return RecipeDto(
            name = name,
            recipeYield = yieldText,
            openCookServings = servings,
            // "Dessert" is the only Good Recipes tag that names one of our category keys;
            // the rest ("baked", "flour", …) stay searchable tags.
            openCookCategory = if (tags.any { it.equals("dessert", ignoreCase = true) }) "dessert" else null,
            openCookIngredients = ingredients,
            recipeInstructions = steps,
            openCookTags = tags,
            cookTime = cookTimeIso(recipe.attr("time")),
        )
    }

    /**
     * `<ingredient name="Творог" quantity="350 г"/>` → 350 / "г" / "Творог". The quantity
     * attribute is "amount + unit" as typed ("1,5 кг", "3-4 шт.", "1/8 ч.л."); a phrase without
     * a number ("по вкусу", "щепотка") stays in the unit slot, so the ingredient name itself
     * remains matchable against the pantry.
     */
    private fun ingredient(name: String, quantity: String): IngredientDto {
        val ingredientName = name.trim()
        // "1, 5 кг" (a common typo) means 1,5 кг.
        val amount = quantity.trim().replace(Regex("""(\d)\s*,\s+(\d)"""), "$1,$2")
        if (amount.isEmpty()) return IngredientDto(null, null, ingredientName)
        val split = IngredientLineParser.splitAmount(amount)
            ?: return IngredientDto(null, amount, ingredientName)
        return IngredientDto(split.first, split.second?.takeIf { it.isNotBlank() }, ingredientName)
    }

    /**
     * Number of servings plus the original wording when it says more than a bare number.
     * A missing or number-less `serves` ("", "кекс") yields **1**: the recipe can then still be
     * scaled (×1.25, ×1.5, … on the detail screen) instead of being stuck at "no baseline".
     */
    private fun servingsOf(raw: String): Pair<Int?, String?> {
        val text = raw.trim()
        if (text.isEmpty()) return 1 to null
        // "4" → 4 servings; anything else keeps its text ("12 шт.", "2 багета") so the detail
        // screen can show it verbatim, while a leading number still anchors the scaling.
        if (text.all { it.isDigit() }) {
            return (text.toIntOrNull()?.takeIf { it > 0 } ?: 1) to null
        }
        val leading = Regex("""^\s*(\d{1,3})(?![\d.,])""").find(text)
            ?.groupValues?.get(1)?.toIntOrNull()
            ?.takeIf { it > 0 }
        return (leading ?: 1) to text
    }

    private val STEP_MARKER = Regex("""^\s*(?:\d{1,2}[.)]\s*|[-–—•*|]\s*)""")

    /** Directions are free text, usually one step per line (sometimes numbered inline). */
    private fun steps(raw: String?): List<HowToStepDto> {
        val text = raw?.replace("\r\n", "\n")?.replace('\r', '\n')?.trim().orEmpty()
        if (text.isEmpty()) return emptyList()
        // "1. Сделать. 2. Сделать." on one line becomes two steps; the numbering itself is
        // dropped because the app numbers steps on its own.
        val split = text.replace(Regex("""[ \t]+(?=\d{1,2}[.)]\s)"""), "\n")
        return split.split('\n')
            .map { it.trim().replace(STEP_MARKER, "").trim() }
            .filter { it.isNotEmpty() }
            .map { HowToStepDto(text = it) }
    }

    /** `tag_dessert,tag_baked` → `dessert`, `baked` — the prefix goes, underscores become spaces. */
    private fun tags(raw: String?): List<String> =
        (raw ?: "").split(',').mapNotNull { value ->
            val trimmed = value.trim().takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val tag = if (trimmed.startsWith("tag_", ignoreCase = true)) trimmed.drop(4) else trimmed
            tag.replace('_', ' ').trim().takeIf { it.isNotEmpty() }
        }.distinct()

    /**
     * Good Recipes' single `time` attribute ("25 мин", "1 ч 5 м", "2,5 ч.") → ISO-8601.
     * A bare "м" is its short form for minutes; decimal hours ("2,5 ч.") are converted here,
     * because the shared parser reads whole unit words only and would see just "5 ч.".
     */
    private fun cookTimeIso(raw: String?): String? {
        val text = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val normalized = text.replace(Regex("""(?<=\d)\s*м\.?(?=\s|$)"""), " мин")
        Regex("""(\d+)[.,](\d+)\s*ч""", RegexOption.IGNORE_CASE).find(normalized)?.let { match ->
            val hours = match.groupValues[1].toInt() + ("0." + match.groupValues[2]).toDouble()
            return "PT${kotlin.math.round(hours * 60).toInt()}M"
        }
        Regex("""(\d+)[.,](\d+)\s*мин""", RegexOption.IGNORE_CASE).find(normalized)?.let { match ->
            val minutes = match.groupValues[1].toInt() + ("0." + match.groupValues[2]).toDouble()
            return "PT${kotlin.math.round(minutes).toInt()}M"
        }
        return DurationFormat.toIso(normalized)
    }

    private fun children(element: Element, tag: String): List<Element> {
        val out = mutableListOf<Element>()
        var child = element.firstChild
        while (child != null) {
            if (child is Element && child.tagName.equals(tag, ignoreCase = true)) out += child
            child = child.nextSibling
        }
        return out
    }

    private fun textOf(element: Element, tag: String): String? =
        children(element, tag).firstOrNull()?.textContent

    private fun Element.attr(name: String): String =
        if (hasAttribute(name)) getAttribute(name) else ""

    /**
     * Parses without network or external entities: a picked file is untrusted input.
     * The parser factory's optional features are set best-effort — Android's parser does not
     * implement all of them, and a missing switch must not fail the import.
     */
    private fun parseDocument(xml: String) = runCatching {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            isExpandEntityReferences = false
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            runCatching { setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
        }
        val builder = factory.newDocumentBuilder().apply {
            setEntityResolver { _, _ -> InputSource(StringReader("")) }
        }
        builder.parse(InputSource(StringReader(xml)))
    }.getOrNull()

    /**
     * Good Recipes stores emoji as *two* decimal references to UTF-16 surrogate halves
     * (`&#55357;&#56613;`), which XML forbids — a surrogate is not a character. Every pair is
     * folded into the real code point; an orphaned surrogate reference becomes U+FFFD. All
     * other references are left alone for the parser to resolve.
     */
    private fun sanitize(xml: String): String {
        val pattern = Regex("""&#([0-9]+);""")
        val out = StringBuilder(xml.length)
        var cursor = 0
        while (cursor < xml.length) {
            val match = pattern.find(xml, cursor) ?: break
            out.append(xml, cursor, match.range.first)
            val value = match.groupValues[1].toIntOrNull()
            if (value != null && value in 0xD800..0xDBFF) {
                val next = pattern.find(xml, match.range.last + 1)
                val low = next?.takeIf { it.range.first == match.range.last + 1 }
                    ?.groupValues?.get(1)?.toIntOrNull()
                if (low != null && low in 0xDC00..0xDFFF) {
                    out.appendCodePoint(0x10000 + ((value - 0xD800) shl 10) + (low - 0xDC00))
                    cursor = next.range.last + 1
                    continue
                }
                out.append('\uFFFD')
            } else if (value != null && value in 0xDC00..0xDFFF) {
                out.append('\uFFFD')
            } else {
                out.append(match.value)
            }
            cursor = match.range.last + 1
        }
        if (cursor < xml.length) out.append(xml, cursor, xml.length)
        return out.toString()
    }
}
