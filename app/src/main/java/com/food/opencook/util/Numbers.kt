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

package com.food.opencook.util

import android.content.Context
import androidx.annotation.StringRes
import com.food.opencook.R
import com.food.opencook.data.recipeimport.IngredientLineParser
import java.util.UUID

/** Helpers for the structured numeric quantities/servings. */
object Numbers {

    /** Parse a quantity from text ("400", "1,5", "1.5 ", "٤٠٠") → 400.0 / 1.5; null if none. */
    fun parseQuantity(text: String?): Double? =
        text?.trim()?.let(TextFold::digits)?.replace(',', '.')?.let { Regex("""-?\d+(\.\d+)?""").find(it)?.value?.toDoubleOrNull() }

    /** Render a quantity without a trailing ".0" (400.0 → "400", 1.5 → "1.5"). */
    fun formatQuantity(value: Double?): String? {
        if (value == null) return null
        return if (value % 1.0 == 0.0) value.toLong().toString() else value.toString()
    }

    /** "400 g Nudeln" / "1 Bund Basilikum" / "Salz" — display join of quantity+unit+name. */
    fun displayIngredient(quantity: Double?, unit: String?, name: String): String =
        listOfNotNull(formatQuantity(quantity), unit?.takeIf { it.isNotBlank() }, name.takeIf { it.isNotBlank() })
            .joinToString(" ")

    /**
     * Display line for an ingredient scaled by [factor], for lists that may still hold the
     * amount inside a free-text name ("Творог, 350 г", "350 г творога") instead of the
     * structured [quantity]/[unit] — older, hand-typed and pasted rows look like that, and a
     * plain [scaleQuantity] on them does nothing. The amount is read out of the name, scaled
     * and written back in the same order; a row without any readable amount stays as it is.
     */
    fun displayIngredientScaled(quantity: Double?, unit: String?, name: String, factor: Double): String {
        if (quantity != null) return displayIngredient(scaleQuantity(quantity, factor), unit, name)
        if (factor == 1.0) return displayIngredient(null, null, name)
        val parsed = IngredientLineParser.parseLine(name)
        val base = parsed.quantity ?: return name
        val amount = listOfNotNull(
            formatQuantity(scaleQuantity(base, factor)),
            parsed.unit?.takeIf { it.isNotBlank() },
        ).joinToString(" ")
        // Trailing form keeps its name first ("Творог, 700 г"); a leading one stays leading.
        val trimmed = name.trim()
        val trailing = trimmed.startsWith(parsed.name, ignoreCase = true) &&
            !trimmed.endsWith(parsed.name, ignoreCase = true)
        return if (trailing) "${parsed.name}, $amount" else "$amount ${parsed.name}"
    }

    /**
     * Factor to scale a recipe made for [servings] up/down to [target] people.
     * 1.0 (no scaling) when servings is unknown/zero — we never guess a baseline.
     */
    fun scaleFor(servings: Int?, target: Int): Double = scaleFor(servings, target.toDouble())

    /** [scaleFor] for a fractional target (the portions stepper moves in quarter steps). */
    fun scaleFor(servings: Int?, target: Double): Double =
        if (servings != null && servings > 0 && target > 0) target / servings else 1.0

    /** Scale a quantity by [factor], rounded to 2 decimals. Null (unquantified, e.g. salt) stays null. */
    fun scaleQuantity(quantity: Double?, factor: Double): Double? =
        quantity?.let { Math.round(it * factor * 100.0) / 100.0 }

    /**
     * Counting units ("2 eggs", "3 шт."): ingredients the cook can step one at a time. The set
     * is the union of the bundled languages, so it works whatever the recipe's language is.
     */
    private val PIECE_UNITS: Set<String> = setOf(
        "шт", "шт.", "штука", "штуки", "штук",
        "piece", "pieces", "pc", "pcs", "unit", "units",
        "stück", "stk", "stk.", "stueck",
        "pièce", "pièces", "unité", "unités",
        "pieza", "piezas", "unidad", "unidades",
        "حبة", "حبات", "قطعة", "قطع",
    ).map { it.trimEnd('.') }.toSet()

    /** True when [unit] counts whole pieces, so the detail screen offers a −/+ stepper. */
    fun isPieceUnit(unit: String?): Boolean {
        val u = unit?.trim()?.lowercase()?.trimEnd('.') ?: return false
        return u in PIECE_UNITS
    }
}

/**
 * Fixed coarse categories the AI assigns; drives meal-plan variety. Stored as
 * language-independent **keys** (e.g. "meat"); the UI shows a localized label.
 * Legacy/AI values in any language are mapped to a key on read via [normalizeKey].
 *
 * Multi-value: a recipe may carry several keys ("soup" + "vegetarian"), stored
 * newline-joined in the one `category` column (the [MealTypes] pattern). A single
 * legacy value is simply a one-element list, so no migration is needed.
 *
 * Besides the built-in keys the **household may define its own** categories ([CustomCategory]);
 * they are stored under a `custom:<uuid>` key, so renames only change the label and the key
 * stays stable in the log. The list itself is a household setting (synced via
 * `HouseholdSettings.recipeCategories`); [setCustom] is fed from that flow at startup.
 */
object RecipeCategories {
    /** Stable keys persisted in the DB + sync log. */
    val KEYS = listOf("pasta", "meat", "fish", "soup", "vegetarian", "salad", "dessert", "other")
    const val DEFAULT = "other"

    /** Prefix of a household-defined key; the rest is a UUID that never changes on rename. */
    const val CUSTOM_PREFIX = "custom:"

    /** A category the household added itself: stable [key], user-visible [label]. */
    data class CustomCategory(val key: String, val label: String)

    /** Household-defined categories, swapped by the settings flow (see OpenCookApplication). */
    @Volatile
    private var custom: List<CustomCategory> = emptyList()

    fun setCustom(categories: List<CustomCategory>) {
        custom = categories
    }

    fun customCategories(): List<CustomCategory> = custom

    /** Every selectable key in display order: the built-ins, then the household's own. */
    fun allKeys(): List<String> = KEYS + custom.map { it.key }

    /** Mint a key for a new household category. */
    fun newCustomKey(): String = CUSTOM_PREFIX + UUID.randomUUID().toString()

    /** True when [key] is one of the fixed built-ins (and therefore not renameable). */
    fun isBuiltIn(key: String): Boolean = key in KEYS

    /** Label of a stored category key: localized built-in, household label, or the raw key. */
    fun keyLabel(context: Context, key: String): String = when {
        key in KEYS -> context.getString(labelRes(key))
        else -> custom.firstOrNull { it.key == key }?.label ?: key
    }

    @StringRes
    fun labelRes(key: String?): Int = when (normalizeKey(key)) {
        "pasta" -> R.string.cat_pasta
        "meat" -> R.string.cat_meat
        "fish" -> R.string.cat_fish
        "soup" -> R.string.cat_soup
        "vegetarian" -> R.string.cat_vegetarian
        "salad" -> R.string.cat_salad
        "dessert" -> R.string.cat_dessert
        else -> R.string.cat_other
    }

    /** German+English fallback aliases, so unit tests and a not-yet-initialized process still
     *  map legacy values. The real list per language lives in `arrays.xml` (`cat_alias_*`) and
     *  is pushed in by `LocalizedLists` as the union over every bundled content language. */
    private val DEFAULT_ALIASES_DE_EN: Map<String, String> = mapOf(
        "nudeln" to "pasta", "noodles" to "pasta",
        "fleisch" to "meat", "geflügel" to "meat",
        "fisch" to "fish",
        "suppe" to "soup", "eintopf" to "soup",
        "vegetarisch" to "vegetarian", "veggie" to "vegetarian", "vegan" to "vegetarian",
        "salat" to "salad",
        "nachtisch" to "dessert", "nachspeise" to "dessert",
        "sonstiges" to "other", "misc" to "other",
    )

    /** Active alias map (word → key). Swapped at runtime by `LocalizedLists`. */
    @Volatile
    private var aliases: Map<String, String> = DEFAULT_ALIASES_DE_EN

    /** Replace the legacy/import alias words for the bundled content languages. */
    fun setAliases(newAliases: Map<String, String>) {
        if (newAliases.isNotEmpty()) aliases = newAliases
    }

    /** Active aliases — exposed so tests can snapshot and restore around [setAliases]. */
    val activeAliases: Map<String, String> get() = aliases

    /** Match a category word (any language) to a stable key, or null when it means nothing to
     *  us. Unlike [normalizeKey] this keeps "I don't know it" apart from a deliberate "other",
     *  which an import needs: a site's `recipeCategory` of "Plat principal"/"Hauptspeise" names
     *  a *meal*, not one of our categories, so it must leave the field empty instead of
     *  silently filing the recipe under [DEFAULT]. */
    fun matchKeyOrNull(raw: String?): String? {
        val t = raw?.trim()?.let(TextFold::forMatch)?.takeIf { it.isNotEmpty() } ?: return null
        return if (t in KEYS) t else aliases[t]
    }

    /** Map a stored/legacy/AI category (any language) to a stable key; unknown → [DEFAULT]. */
    fun normalizeKey(raw: String?): String = matchKeyOrNull(raw) ?: DEFAULT

    /** Deliberately the only diet key: it is a planner signal ("meat yesterday, vegetarian
     *  today"). Finer diets (vegan, gluten-free, …) are tags, so this list doesn't grow. */
    private const val DIET_KEY = "vegetarian"

    /** Stored column → keys in display order (built-ins first, then the household's own).
     *  Unknown words are dropped, except `custom:` keys: a category deleted on another device
     *  must not be silently rewritten away while this one still holds the recipe. */
    fun fromStored(stored: String?): List<String> {
        val parsed = stored?.split("\n").orEmpty().mapNotNull { line ->
            val t = line.trim()
            matchKeyOrNull(t) ?: t.lowercase().takeIf { it.startsWith(CUSTOM_PREFIX) }
        }
        val known = allKeys().filter { it in parsed }
        val orphans = parsed.filter { it.startsWith(CUSTOM_PREFIX) && it !in known }
        return (known + orphans).distinct()
    }

    /** Key list → stored column in display order; empty → null (uncategorized). */
    fun toStored(keys: Collection<String>): String? {
        val known = allKeys().filter { it in keys }
        val orphans = keys.filter { it.startsWith(CUSTOM_PREFIX) && it !in known }
        return (known + orphans).distinct().takeIf { it.isNotEmpty() }?.joinToString("\n")
    }

    /** Normalize any stored/AI/import value (one word or a newline list) to the stored form. */
    fun normalizeStored(raw: String?): String? =
        raw?.split("\n")?.filter { it.isNotBlank() }?.takeIf { it.isNotEmpty() }
            ?.let { lines -> toStored(lines.map { normalizeKey(it) }) }

    /** Toggle [key] in a stored value — what a category chip does. */
    fun toggle(stored: String?, key: String): String {
        val keys = fromStored(stored)
        return toStored(if (key in keys) keys - key else keys + key).orEmpty()
    }

    /** Whether a recipe's [stored] categories include [key]; uncategorized counts as [DEFAULT]. */
    fun matches(stored: String?, key: String): Boolean =
        key in fromStored(stored).ifEmpty { listOf(DEFAULT) }

    /** Keys the meal planner's "same category as yesterday" penalty compares. The diet key
     *  counts only on its own: a vegetarian soup next to a vegetarian pasta is still variety,
     *  but two plain "vegetarian" dishes in a row are a repeat, as before. */
    fun varietyKeys(stored: String?): Set<String> {
        val keys = fromStored(stored).filter { it != DEFAULT }
        return (if (keys.size > 1) keys - DIET_KEY else keys).toSet()
    }

    /** Display label: localized for known/legacy values; a custom free-text value is kept verbatim. */
    fun displayLabel(context: Context, raw: String?): String {
        if (raw.isNullOrBlank()) return context.getString(R.string.cat_other)
        // "Other" is a real answer, not a miss — matchKeyOrNull tells the two apart, so the
        // user's own free text survives instead of collapsing into the "Other" label.
        return raw.split("\n").map { it.trim() }.filter { it.isNotEmpty() }.joinToString(", ") { line ->
            matchKeyOrNull(line)?.let { context.getString(labelRes(it)) } ?: keyLabel(context, line)
        }
    }
}

/**
 * Which meals a recipe suits (breakfast/lunch/snack/dinner) — the *when* axis,
 * deliberately separate from [RecipeCategories] (the *what* axis): a soup fits lunch
 * AND dinner, a Hefezopf is baked AND eaten at breakfast/coffee. Multi-value, stored
 * as language-independent keys in a newline-joined TEXT column (the `tags` pattern).
 *
 * `null`/blank storage means [DEFAULT] ("lunch + dinner") — evaluated at read time,
 * never backfilled: sync's MessageApplier rebuilds entities from log columns, so a
 * local-only backfill would be undone by the next sync apply.
 */
object MealTypes {
    /** Stable keys persisted in DB + sync log + AI prompt; order = order of the day. */
    val KEYS = listOf("breakfast", "lunch", "snack", "dinner")

    /** What an unset value means: the classic hot-meal slots. Uniform for all recipes
     *  (deliberately not category-aware) — baked goods are reclassified by hand. */
    val DEFAULT = listOf("lunch", "dinner")

    @StringRes
    fun labelRes(key: String): Int = when (key) {
        "breakfast" -> R.string.mealtype_breakfast
        "lunch" -> R.string.mealtype_lunch
        "snack" -> R.string.mealtype_snack
        else -> R.string.mealtype_dinner
    }

    /** German+English fallback aliases; the per-language list lives in `arrays.xml`
     *  (`mealtype_alias_*`) and is pushed in by `LocalizedLists`. */
    private val DEFAULT_ALIASES_DE_EN: Map<String, String> = mapOf(
        "frühstück" to "breakfast", "fruehstueck" to "breakfast", "morgens" to "breakfast",
        "mittag" to "lunch", "mittagessen" to "lunch",
        "kaffee" to "snack", "kuchen" to "snack", "zwischenmahlzeit" to "snack",
        "abend" to "dinner", "abendessen" to "dinner", "abendbrot" to "dinner",
    )

    /** Active alias map (word → key). Swapped at runtime by `LocalizedLists`. */
    @Volatile
    private var aliases: Map<String, String> = DEFAULT_ALIASES_DE_EN

    /** Replace the AI/import alias words for the bundled content languages. */
    fun setAliases(newAliases: Map<String, String>) {
        if (newAliases.isNotEmpty()) aliases = newAliases
    }

    /** Active aliases — exposed so tests can snapshot and restore around [setAliases]. */
    val activeAliases: Map<String, String> get() = aliases

    /** Map an AI/import value (any language) to a stable key; unknown → null (drop, don't guess). */
    fun normalizeKey(raw: String?): String? {
        val t = raw?.trim()?.let(TextFold::forMatch) ?: return null
        if (t in KEYS) return t
        return aliases[t]
    }

    /** Stored column → key list in [KEYS] order; null/blank → [DEFAULT]. */
    fun fromStored(stored: String?): List<String> {
        val keys = stored?.split("\n")?.mapNotNull { normalizeKey(it) }?.distinct().orEmpty()
        return keys.ifEmpty { DEFAULT }.let { list -> KEYS.filter { it in list } }
    }

    /** Key list → stored column; empty → null, so the default semantics apply again. */
    fun toStored(keys: List<String>): String? =
        KEYS.filter { it in keys }.takeIf { it.isNotEmpty() }?.joinToString("\n")
}
