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

import com.food.opencook.data.remote.dto.IngredientDto
import com.food.opencook.util.TextFold

/**
 * Best-effort parser for a free-text ingredient line ("600 g Hackfleisch, halb und halb",
 * "1/2 TL Kümmel", "2 Becher Schmand", "Salz und Pfeffer") into structured
 * quantity / unit / name, so imported recipes can be scaled. Conservative: an amount is only
 * taken when it really is one, and a unit only when the token is a known one — otherwise the
 * whole line stays as the name.
 *
 * Both word orders are read: the amount leads ("600 g Hackfleisch"), as it does in German and
 * English lists, or trails behind a separator ("Творог, 350 г", "Мука — 2 стакана"), which is
 * how Russian, Polish and Ukrainian recipe sites and notes write it.
 */
object IngredientLineParser {

    /** The three parts of a parsed line. [name] is the ingredient, never the amount. */
    data class Parsed(val quantity: Double?, val unit: String?, val name: String)

    private val DEFAULT_UNITS_DE = setOf(
        // metric / volume
        "g", "kg", "mg", "l", "ml", "cl", "dl", "liter", "gramm", "kilogramm",
        // spoons / tips
        "el", "tl", "msp", "esslöffel", "teelöffel", "messerspitze",
        // counts / containers
        "prise", "prisen", "stück", "stk", "bund", "becher", "dose", "dosen", "glas", "gläser",
        "pck", "packung", "päckchen", "beutel", "tube", "flasche", "kugel", "kugeln",
        "zehe", "zehen", "scheibe", "scheiben", "blatt", "blätter", "tasse", "tassen",
        "tropfen", "cm", "kopf", "köpfe", "knolle", "knollen", "stange", "stangen",
        "zweig", "zweige", "handvoll", "schuss", "spritzer", "würfel", "portion", "portionen",
        "ecke", "ecken", "riegel", "topf",
        // common English (schema.org imports)
        "cup", "cups", "tbsp", "tsp", "oz", "lb", "clove", "cloves", "pinch", "can", "slice", "slices",
    )

    /** Active unit vocabulary; swapped at runtime by `LocalizedLists` to the content language.
     *  Defaults to the German+English set so unit tests / a fresh process still parse units. */
    @Volatile
    private var UNITS: Set<String> = DEFAULT_UNITS_DE

    /** Display spellings for the editor's unit autocomplete, in the household's recipe language. */
    @Volatile
    private var SUGGESTIONS: List<String> = DEFAULT_UNITS_DE.toList()

    /** Replace the recognized units (called by `LocalizedLists` on language change).
     *  [suggestions] are the same units as written out ("ч. л.", "чайная ложка") for the
     *  editor's autocomplete; defaults to the parsing set. */
    fun setUnits(units: Set<String>, suggestions: List<String> = units.toList()) {
        if (units.isEmpty()) return
        // Match abbreviations with and without their final dot ("ч. л" == "ч. л.").
        UNITS = units.flatMap { listOf(it, it.trimEnd('.')) }.toSet()
        SUGGESTIONS = suggestions
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase() }
    }

    /** Active units — exposed so tests can snapshot and restore around [setUnits]. */
    val activeUnits: Set<String> get() = UNITS

    /** Active autocomplete spellings — see [setUnits]. */
    val activeUnitSuggestions: List<String> get() = SUGGESTIONS

    /**
     * Units whose spelling begins with [query]: "ч" → "ч. л.", "чайная ложка"; "ст" →
     * "ст. л.", "столовая ложка", "стакан". Case-insensitive; the query itself is not repeated
     * back. Empty for a blank query, so the editor shows no menu until the user types.
     */
    fun suggestUnits(query: String, limit: Int = 6): List<String> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        return SUGGESTIONS
            .filter { it.lowercase().startsWith(q) && it.lowercase() != q }
            .sortedBy { it.length }
            .take(limit)
    }

    private val UNICODE_FRACTIONS = mapOf(
        '½' to 0.5, '¼' to 0.25, '¾' to 0.75, '⅓' to 1.0 / 3, '⅔' to 2.0 / 3,
        '⅛' to 0.125, '⅜' to 0.375, '⅝' to 0.625, '⅞' to 0.875,
    )

    // "1 1/2" (mixed) | "1/2" (fraction) | "1,5"/"1.5"/"600" with optional "2-3" range.
    private val LEADING_QTY = Regex(
        """^(\d+\s+\d+/\d+|\d+/\d+|\d+(?:[.,]\d+)?(?:\s*[-–]\s*\d+(?:[.,]\d+)?)?)\s*""",
    )

    fun parse(raw: String): IngredientDto = parseLine(raw).let {
        IngredientDto(it.quantity, it.unit, it.name)
    }

    fun parseLine(raw: String): Parsed {
        val trimmed = raw.trim()
        // "٤٠٠ غ دقيق" → ASCII digits, so the quantity regex below sees a number.
        val s = TextFold.digits(trimmed)
        if (s.isEmpty()) return Parsed(null, null, trimmed)

        // Leading unicode fraction, e.g. "½ TL Salz".
        UNICODE_FRACTIONS[s.firstOrNull()]?.let { value ->
            val (unit, name) = splitUnit(s.drop(1).trim())
            return Parsed(value, unit, name)
        }

        LEADING_QTY.find(s)?.let { match ->
            val quantity = parseQuantity(match.groupValues[1])
            if (quantity != null) {
                val rest = s.substring(match.range.last + 1).trim()
                val (unit, name) = splitUnit(rest)
                return Parsed(quantity, unit, name.ifBlank { s })
            }
        }
        return trailingAmount(s) ?: Parsed(null, null, trimmed)
    }

    /**
     * Split a leading amount off [raw] and return it together with everything after it as the
     * unit-ish rest ("1,5 кг" → 1.5 + "кг", "3-4 шт." → 3.0 + "шт."). Unlike [parse] the unit is
     * not required to be a known one and no ingredient name is expected after it — the Good
     * Recipes backup keeps the unit in its own attribute and may spell it any way.
     */
    fun splitAmount(raw: String): Pair<Double, String?>? {
        val s = TextFold.digits(raw.trim())
        if (s.isEmpty()) return null
        UNICODE_FRACTIONS[s.firstOrNull()]?.let { return it to s.drop(1).trim().ifBlank { null } }
        val match = LEADING_QTY.find(s) ?: return null
        val quantity = parseQuantity(match.groupValues[1]) ?: return null
        return quantity to s.substring(match.range.last + 1).trim().ifBlank { null }
    }

    /**
     * Read an amount that sits *behind* the ingredient name ("Творог, 350 г"): every separator
     * (`, ; — – -` and whitespace) is tried from the right, and the tail must be nothing but
     * `<quantity> <unit>` (or a bare `<quantity>` after an explicit separator). That keeps
     * "Сыр 50 %" or "Молоко 3,2 %" a plain name — their tails leave impossible leftovers.
     */
    private fun trailingAmount(s: String): Parsed? {
        val separators = buildList {
            Regex("[,;—–-]").findAll(s).forEach { add(it.range.first to true) }
            Regex("\\s+").findAll(s).forEach { add(it.range.first to false) }
        }.sortedByDescending { it.first }

        for ((index, punctuation) in separators) {
            val name = s.substring(0, index)
                .trim()
                .trimEnd(',', ';', '—', '–', '-')
                .trim()
            if (name.isEmpty()) continue
            val tail = s.substring(index + 1).trim()
            if (tail.isEmpty() || !tail.first().isDigit()) continue
            val (quantity, unit) = amountTail(tail) ?: continue
            // A bare number only counts behind an explicit separator ("Яйцо, 2"); after a
            // plain space it is too easy to mistake part of a name for an amount.
            if (unit == null && !punctuation) continue
            return Parsed(quantity, unit, name)
        }
        return null
    }

    /** `<quantity>` + optional known unit, with nothing left over. */
    private fun amountTail(text: String): Pair<Double, String?>? {
        val match = LEADING_QTY.find(text) ?: return null
        val quantity = parseQuantity(match.groupValues[1]) ?: return null
        val rest = text.substring(match.range.last + 1).trim()
        if (rest.isEmpty()) return quantity to null
        val unit = unitOnly(rest) ?: return null
        return quantity to unit
    }

    /**
     * The whole of [text] is one known unit — the shape a trailing amount has ("350 г",
     * "6 столовых ложек"). Unlike [splitUnit] there is no ingredient name left over.
     */
    private fun unitOnly(text: String): String? {
        val parts = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (parts.isEmpty() || parts.size > MAX_UNIT_WORDS) return null
        val candidate = parts.joinToString(" ")
        return candidate.takeIf { unitKey(candidate) in UNITS }
    }

    /** True when the whole of [text] is a known unit ("г", "гр.", "ч. л.", "щепотка"). */
    fun isKnownUnit(text: String): Boolean = unitOnly(text) != null

    /**
     * The longest known unit at the *start* of [text] ("ч. л. без горки" → "ч. л."), or null.
     * Used for the name-first lines of pasted recipes, where the unit is followed by a
     * preparation note.
     */
    fun leadingKnownUnit(text: String): String? {
        val parts = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        for (n in minOf(MAX_UNIT_WORDS, parts.size) downTo 1) {
            val candidate = parts.take(n).joinToString(" ")
            if (unitKey(candidate) in UNITS) return candidate
        }
        return null
    }

    private fun parseQuantity(token: String): Double? {
        val t = token.trim()
        return when {
            t.contains(' ') && t.contains('/') -> { // mixed "1 1/2"
                val (whole, frac) = t.split(Regex("\\s+"), limit = 2)
                whole.toDoubleOrNull()?.let { w -> fraction(frac)?.let { w + it } }
            }
            t.contains('/') -> fraction(t)
            t.contains('-') || t.contains('–') -> // range → take the lower bound
                t.split('-', '–').first().replace(',', '.').toDoubleOrNull()
            else -> t.replace(',', '.').toDoubleOrNull()
        }
    }

    private fun fraction(t: String): Double? {
        val (n, d) = t.split('/').let { if (it.size == 2) it else return null }
        val nn = n.toDoubleOrNull() ?: return null
        val dd = d.toDoubleOrNull()?.takeIf { it != 0.0 } ?: return null
        return nn / dd
    }

    /** Longest unit spelling we try to match, in whitespace-separated words ("c. à soupe"). */
    private const val MAX_UNIT_WORDS = 3

    /**
     * Split "<unit> <name>"; unit only when the leading token(s) form a known one.
     * Longest match first: French measures are usually several words ("c. à soupe",
     * "cuillère à café"), so a single-token test would leave them in the name.
     * A unit is only taken when something is left over to be the ingredient name.
     */
    private fun splitUnit(rest: String): Pair<String?, String> {
        if (rest.isBlank()) return null to rest
        val parts = rest.trim().split(Regex("\\s+"))
        for (n in minOf(MAX_UNIT_WORDS, parts.size - 1) downTo 1) {
            val candidate = parts.take(n).joinToString(" ")
            if (unitKey(candidate) in UNITS) return candidate to parts.drop(n).joinToString(" ")
        }
        return null to rest
    }

    /** How a unit spelling is compared against the vocabulary (case/dots/plural markers off). */
    private fun unitKey(candidate: String): String = TextFold.forMatch(candidate)
        .removeSuffix(".").removeSuffix("/n").removeSuffix("(n)").removeSuffix("(en)").removeSuffix(".")
}
