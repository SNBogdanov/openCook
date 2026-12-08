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

package com.food.opencook.data.settings

import java.net.URLEncoder

/**
 * Search engines offered for the in-app "search sites" photo browser. Only the *starting page*
 * differs — the cook is free to browse anywhere — so the list is a plain device-local preference
 * and never synced. A search adds the word "рецепт", which keeps places, films and other
 * namesakes out of the results.
 */
object ImageSearchEngines {

    const val BING = "bing"
    const val DUCKDUCKGO = "duckduckgo"
    const val YANDEX = "yandex"
    const val GOOGLE = "google"

    val KEYS = listOf(BING, DUCKDUCKGO, YANDEX, GOOGLE)

    const val DEFAULT = BING

    fun normalize(key: String?): String = key?.takeIf { it in KEYS } ?: DEFAULT

    /** The engine's image-search URL for "<query> рецепт". */
    fun searchUrl(key: String?, query: String): String {
        val q = URLEncoder.encode("${query.trim()} рецепт", "UTF-8").replace("+", "%20")
        return when (normalize(key)) {
            DUCKDUCKGO -> "https://duckduckgo.com/?q=$q&iax=images&ia=images"
            YANDEX -> "https://yandex.ru/images/search?text=$q"
            GOOGLE -> "https://www.google.com/search?bm=isch&tbm=isch&q=$q"
            else -> "https://www.bing.com/images/search?q=$q"
        }
    }
}
