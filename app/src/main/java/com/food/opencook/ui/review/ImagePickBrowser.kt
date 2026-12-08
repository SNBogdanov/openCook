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

package com.food.opencook.ui.review

import android.content.Context
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ImageSearch
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.food.opencook.R
import com.food.opencook.data.settings.ImageSearchEngines
import com.food.opencook.ui.discover.PageHtml
import com.food.opencook.ui.theme.Spacing

/**
 * The "search sites" way of picking a recipe photo — the same idea as the recipe import's
 * in-app browser, but for pictures: a web search for "<dish> рецепт" opens inside the app,
 * the cook browses to a recipe page and taps **Import this image**. Every large picture on
 * that page (plus its `og:image`) is then offered as a grid of candidates; the chosen one is
 * downloaded with the page as `Referer` and its cookies, so hotlink protection does not turn
 * a visible photo into a 403.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImagePickBrowserDialog(
    query: String,
    engine: String = ImageSearchEngines.DEFAULT,
    onDismiss: () -> Unit,
    onPick: (pageUrl: String, imageUrl: String) -> Unit,
) {
    val context = LocalContext.current
    val available = remember { runCatching { WebView.getCurrentWebViewPackage() != null }.getOrDefault(false) }
    val searchUrl = remember(query, engine) { ImageSearchEngines.searchUrl(engine, query) }
    var status by remember { mutableStateOf<String?>(null) }
    var pageUrl by remember { mutableStateOf("") }
    var candidates by remember { mutableStateOf<List<String>?>(null) }
    val noImage = stringResource(R.string.image_web_no_image)
    val webView = remember { if (available) createBrowser(context, searchUrl) else null }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                TopAppBar(
                    title = {
                        Text(
                            stringResource(R.string.image_web_title),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.discover_close))
                        }
                    },
                    actions = {
                        IconButton(onClick = { webView?.reload() }) {
                            Icon(Icons.Outlined.Refresh, contentDescription = stringResource(R.string.status_retry))
                        }
                    },
                )
                if (webView == null) {
                    Text(
                        stringResource(R.string.discover_no_webview_body),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(Spacing.lg),
                    )
                } else {
                    AndroidView(factory = { webView }, modifier = Modifier.weight(1f))
                    Column(Modifier.padding(Spacing.md)) {
                        Text(
                            stringResource(R.string.image_web_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        status?.let {
                            Spacer(Modifier.height(Spacing.xs))
                            Text(
                                it,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        Spacer(Modifier.height(Spacing.sm))
                        Button(
                            onClick = {
                                pageUrl = webView.url.orEmpty()
                                webView.evaluateJavascript(COLLECT_IMAGES_JS) { raw ->
                                    val list = PageHtml.unwrapJsString(raw)
                                        .orEmpty()
                                        .lines()
                                        .map { it.trim() }
                                        .filter { it.startsWith("http") }
                                    if (list.isEmpty()) {
                                        status = noImage
                                    } else {
                                        status = null
                                        candidates = list
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Outlined.ImageSearch, contentDescription = null)
                            Spacer(Modifier.width(Spacing.xs))
                            Text(stringResource(R.string.image_web_import))
                        }
                    }
                }
            }
        }
    }

    // The page's pictures, so the cook picks the one that actually shows the dish.
    val offered = candidates
    if (!offered.isNullOrEmpty()) {
        AlertDialog(
            onDismissRequest = { candidates = null },
            title = { Text(stringResource(R.string.image_web_choose)) },
            text = {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    modifier = Modifier.heightIn(max = 460.dp),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    items(offered, key = { it }) { url ->
                        Column(
                            Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    candidates = null
                                    onPick(pageUrl, url)
                                },
                        ) {
                            AsyncImage(
                                model = url,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(120.dp),
                            )
                            Text(
                                fileName(url),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(Spacing.xs),
                            )
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { candidates = null }) {
                    Text(stringResource(R.string.processing_cancel))
                }
            },
        )
    }

    BackHandler { if (webView?.canGoBack() == true) webView.goBack() else onDismiss() }

    DisposableEffect(Unit) {
        onDispose {
            CookieManager.getInstance().flush()
            webView?.let { view ->
                view.stopLoading()
                view.clearHistory()
                view.clearFormData()
                (view.parent as? ViewGroup)?.removeView(view)
                view.destroy()
            }
        }
    }
}

private fun fileName(url: String): String =
    url.substringBefore('?').substringAfterLast('/').ifBlank { url }.take(48)

/** A browser configured like the one the recipe import uses (see `WebImportScreen`). */
private fun createBrowser(context: Context, startUrl: String): WebView = WebView(context).apply {
    layoutParams = ViewGroup.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.MATCH_PARENT,
    )
    settings.javaScriptEnabled = true
    settings.domStorageEnabled = true
    settings.saveFormData = false
    settings.allowFileAccess = false
    settings.allowContentAccess = false
    settings.mediaPlaybackRequiresUserGesture = true
    settings.useWideViewPort = true
    settings.loadWithOverviewMode = true
    settings.setSupportZoom(true)
    settings.builtInZoomControls = true
    settings.displayZoomControls = false
    // Present as a mobile browser, not an embedded WebView ("; wv" and "Version/4.0").
    settings.userAgentString = settings.userAgentString
        .replace("; wv", "")
        .replace(Regex("""Version/\d+(\.\d+)*\s*"""), "")
    webChromeClient = WebChromeClient()
    CookieManager.getInstance().setAcceptCookie(true)
    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
    webViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val scheme = request.url.scheme?.lowercase()
            return scheme != "http" && scheme != "https"
        }
    }
    loadUrl(startUrl)
}

/**
 * Every usable picture on the page: `og:image`/`image_src` first, then DOM images by area,
 * then CSS `background-image`s (how Google's image viewer paints the big photo), then every
 * already-loaded image resource by transferred size — so the main preview is not missed just
 * because it is not an `<img>`.
 *
 * Search pages mix real results with their own chrome (a logo in `og:image`, sprite sheets,
 * tracking pixels). Collecting those produced a grid of Google logos, so anything that looks
 * like UI/branding is dropped and the page's own pictures are offered first.
 */
private const val COLLECT_IMAGES_JS = """
(function () {
  function abs(u) { try { return new URL(u, document.baseURI).href; } catch (e) { return null; } }

  // Logos, favicons, sprite sheets, tracking pixels: never a photo of the dish.
  var CHROME = /(^|[\/_.-])(logo|logos|favicon|sprite|sprites|searchbox|branding|generate_204|pixel|1x1|blank|transparent|spacer|icons?)([\/_.-]|${'$'})|logo_color|googlelogo|gsa_android/i;

  // Only pictures: fonts, styles and icons slip in through the resource timeline.
  var NOT_IMAGE = /\.(svg|ico|css|js|mjs|json|xml|txt|html?|woff2?|ttf|otf|eot|mp4|webm|m3u8)(\?|#|${'$'})/i;

  var seen = {}, out = [];
  function add(u) {
    var a = u ? abs(u) : null;
    if (!a || a.indexOf('http') !== 0 || seen[a]) return;
    if (CHROME.test(a) || NOT_IMAGE.test(a)) return;
    seen[a] = 1;
    out.push(a);
  }

  // Image viewers (Bing "detailV2", Google "imgres") put the picture the user is looking at
  // into the page URL — often the only place it exists, because it is painted as a background.
  try {
    var params = new URLSearchParams(location.search);
    var keys = ['mediaurl', 'imgurl', 'imageurl', 'cdnurl'];
    for (var k = 0; k < keys.length; k++) {
      var v = params.get(keys[k]);
      if (v) add(v);
    }
  } catch (e) {}

  var metas = document.querySelectorAll('meta[property="og:image"], meta[name="og:image"], meta[name="twitter:image"], meta[itemprop="image"], link[rel="image_src"]');
  for (var m = 0; m < metas.length; m++) add(metas[m].content || metas[m].href);

  // The page's own visible pictures, biggest first. Lazy attributes are read before the size
  // check: a lazy-loaded image is still a 1x1 placeholder until it scrolls into view.
  var imgs = [];
  for (var i = 0; i < document.images.length; i++) {
    var im = document.images[i];
    var md = im.getAttribute('data-src') || im.getAttribute('data-original') || im.getAttribute('data-lazy-src');
    if (md) {
      var mdParts = md.split(',');
      add(mdParts[mdParts.length - 1].trim().split(' ')[0]);
    }
    var srcset = im.getAttribute('srcset');
    if (srcset) {
      var parts = srcset.split(',');
      add(parts[parts.length - 1].trim().split(' ')[0]);
    }
    var w = im.naturalWidth || im.width || 0;
    var h = im.naturalHeight || im.height || 0;
    if (w < 200 || h < 150) continue;
    var src = im.currentSrc || im.src;
    if (!src || src.indexOf('data:') === 0 || src.indexOf('blob:') === 0) continue;
    imgs.push({ u: src, s: w * h });
  }
  imgs.sort(function (a, b) { return b.s - a.s; });
  for (var x = 0; x < imgs.length; x++) add(imgs[x].u);

  // Then the biggest already-loaded image resource: a viewer often paints the main photo as a
  // CSS background, so it is absent from the <img> list but present here. Tiny files are the
  // page's icons and sprites.
  try {
    var perf = performance.getEntriesByType('resource').filter(function (e) {
      var size = e.encodedBodySize || e.transferSize || 0;
      if (size && size < 8000) return false;
      if (e.initiatorType === 'img' || e.initiatorType === 'css') return true;
      return /\.(jpe?g|png|webp|avif)(\?|${'$'})/i.test(e.name || '');
    }).sort(function (a, b) {
      return ((b.encodedBodySize || b.transferSize || 0) - (a.encodedBodySize || a.transferSize || 0));
    });
    for (var p = 0; p < perf.length && out.length < 20; p++) add(perf[p].name);
  } catch (e) {}

  var bgEls = document.querySelectorAll('[style*="background"]');
  for (var b = 0; b < bgEls.length; b++) {
    var style = bgEls[b].getAttribute('style') || '';
    var urls = style.match(/url\(["']?([^"')]+)["']?\)/g) || [];
    for (var u = 0; u < urls.length; u++) {
      add(urls[u].replace(/^url\(["']?/, '').replace(/["']?\)${'$'}/, ''));
    }
  }

  return out.slice(0, 24).join('\n');
})()
"""
