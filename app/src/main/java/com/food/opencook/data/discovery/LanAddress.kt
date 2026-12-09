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

package com.food.opencook.data.discovery

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.Inet4Address
import java.net.InetAddress
import java.net.URI

/**
 * Turns a discovered/manual LAN server URL into its IPv4 address where possible.
 *
 * mDNS advertises a *name* ("transmission"), which resolves only through the home
 * router's DNS. Stored as-is, every round away from the house failed with
 * `UnknownHostException` instead of the plain connect timeout the off-home state
 * expects. IPv4 literals, IPv6 and names that do not resolve are kept verbatim.
 */
object LanAddress {

    private val IPV4 = Regex("""\d{1,3}(\.\d{1,3}){3}""")

    suspend fun resolve(raw: String): String = withContext(Dispatchers.IO) {
        val uri = runCatching { URI(raw) }.getOrNull() ?: return@withContext raw
        val host = uri.host?.takeIf { it.isNotBlank() } ?: return@withContext raw
        if (IPV4.matches(host)) return@withContext raw
        val ip = runCatching { InetAddress.getByName(host) }.getOrNull()
            ?.takeIf { it is Inet4Address } ?: return@withContext raw
        runCatching {
            URI(uri.scheme, uri.userInfo, ip.hostAddress, uri.port, uri.path, uri.query, uri.fragment)
                .toString()
        }.getOrDefault(raw)
    }
}
