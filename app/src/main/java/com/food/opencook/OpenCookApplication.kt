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

package com.food.opencook

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.food.opencook.data.discovery.LanAddress
import com.food.opencook.data.discovery.LocalNetworkAccess
import com.food.opencook.data.localization.LocalizedLists
import com.food.opencook.data.notification.JobNotifier
import com.food.opencook.data.peer.PeerAdvertiser
import com.food.opencook.data.remote.BaseUrlInterceptor
import com.food.opencook.data.settings.SettingsRepository
import com.food.opencook.repository.IngredientLinkRepository
import com.food.opencook.sync.SyncManager
import com.food.opencook.util.LearnedIngredientLinks
import com.food.opencook.util.RecipeCategories
import com.food.opencook.work.WorkScheduler
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.launchIn
import okhttp3.OkHttpClient
import javax.inject.Inject

/** Application entry point; root of the Hilt dependency graph. */
@HiltAndroidApp
class OpenCookApplication : Application(), Configuration.Provider, SingletonImageLoader.Factory {

    @Inject lateinit var workerFactory: HiltWorkerFactory
    @Inject lateinit var settingsRepository: SettingsRepository
    @Inject lateinit var baseUrlInterceptor: BaseUrlInterceptor
    @Inject lateinit var jobNotifier: JobNotifier
    @Inject lateinit var syncManager: SyncManager
    @Inject lateinit var localizedLists: LocalizedLists
    @Inject lateinit var peerAdvertiser: PeerAdvertiser
    @Inject lateinit var localNetworkAccess: LocalNetworkAccess
    @Inject lateinit var ingredientLinkRepository: IngredientLinkRepository
    @Inject lateinit var workScheduler: WorkScheduler

    private val appScope = CoroutineScope(SupervisorJob())

    // On-demand WorkManager initialization with the Hilt worker factory (see the
    // InitializationProvider removal in AndroidManifest.xml).
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    /**
     * Coil's default OkHttp user agent ("okhttp/x.y") is refused by Wikimedia's image CDN with
     * HTTP 403 — that is why the photo-search previews stayed blank while the search itself
     * worked. Every image request now carries a descriptive agent, as Wikimedia asks.
     */
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components {
                add(
                    OkHttpNetworkFetcherFactory(
                        callFactory = {
                            OkHttpClient.Builder()
                                .addInterceptor { chain ->
                                    chain.proceed(
                                        chain.request().newBuilder()
                                            .header("User-Agent", USER_AGENT)
                                            .build(),
                                    )
                                }
                                .build()
                        },
                    ),
                )
            }
            .build()

    override fun onCreate() {
        super.onCreate()
        jobNotifier.ensureChannel()
        // Keep the OkHttp base URL in sync with the user-configured server address.
        settingsRepository.serverUrl
            .onEach { baseUrlInterceptor.setBaseUrl(it) }
            .launchIn(appScope)
        // Store a discovered LAN server by address, not by its mDNS name: the name only
        // resolves through the home router's DNS, so away from home every round failed
        // with UnknownHost instead of the plain "not at home" timeout.
        appScope.launch {
            val stored = settingsRepository.serverUrlOnce()
            if (!stored.isNullOrBlank()) {
                val resolved = runCatching { LanAddress.resolve(stored) }.getOrDefault(stored)
                if (resolved != stored) settingsRepository.setServerUrl(resolved)
            }
        }
        // Language-independent lists (browser boards, site names, duration words) — synchronous,
        // so they are in place before the first screen or share-import can ask for them.
        localizedLists.loadStatic()
        // Load the content-language domain lists (grocery keywords, staples, units) at
        // startup and whenever the household content language changes.
        settingsRepository.contentLanguage
            .onEach { localizedLists.reload() }
            .launchIn(appScope)
        // Household-defined recipe categories feed the in-memory registry that the chips,
        // filters and labels read — including when a peer edit arrives via sync.
        settingsRepository.recipeCategories
            .onEach { RecipeCategories.setCustom(it) }
            .launchIn(appScope)
        // Mirror the household's learned "not the same product" distinctions into the
        // in-memory holder that IngredientMatch consults (same pattern as the domain lists).
        ingredientLinkRepository.observeLinks()
            .onEach { links ->
                LearnedIngredientLinks.setDistinct(
                    links.filter { it.kind == "distinct" }.map { it.nameA to it.nameB },
                )
            }
            .launchIn(appScope)
        // Auto-sync while the app is alive: initial + periodic + after local changes.
        localNetworkAccess.install()
        syncManager.start()
        // Answer peer-to-peer sync (embedded server + mDNS) while foregrounded on Wi-Fi.
        peerAdvertiser.install()
        // Background sync even when the app is closed — see WorkScheduler/SyncWorker.
        workScheduler.scheduleBackgroundSync()
    }

    companion object {
        /** Descriptive agent for image requests; Wikimedia's CDN rejects generic OkHttp ones. */
        const val USER_AGENT = "openCook/0.4 (+https://github.com/SNBogdanov/openCook)"
    }
}
