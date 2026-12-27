package fr.webappmanager

import android.app.Activity
import android.app.ActivityManager
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.Toast
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Fenêtre « appli autonome » : affiche un site sans barre d'adresse, dans sa propre
 * tâche Android (entrée séparée dans les applis récentes, avec nom et icône du site).
 * C'est ce qui permet d'avoir une « PWA » pour n'importe quel site, même ceux que
 * Chrome / Brave / Cromite refusent d'installer (pas de manifeste installable).
 */
class WebAppActivity : Activity() {

    companion object {
        const val EXTRA_SITE_ID = "site_id"
        const val EXTRA_URL = "url"
        const val EXTRA_NAME = "name"
        const val EXTRA_BROWSER = "browser"
        private const val REQ_FILE = 42

        fun launchIntent(activity: android.content.Context, site: Site): Intent =
            Intent(activity, WebAppActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                // Une URI unique par site => une tâche (fenêtre) séparée par site
                data = Uri.parse("webappmanager://site/${site.id}")
                putExtra(EXTRA_SITE_ID, site.id)
                putExtra(EXTRA_URL, site.url)
                putExtra(EXTRA_NAME, site.name)
                putExtra(EXTRA_BROWSER, site.browserPackage)
                addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT)
            }
    }

    private lateinit var root: FrameLayout
    private lateinit var web: WebView
    private lateinit var progress: ProgressBar
    private var fullscreenView: View? = null
    private var fullscreenCallback: WebChromeClient.CustomViewCallback? = null
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private val worker = Executors.newSingleThreadExecutor()

    private var siteUrl = ""
    private var siteName = ""
    private var browserPackage = ""
    private var siteHost = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!loadSite(intent)) { finish(); return }

        root = FrameLayout(this).apply { setBackgroundColor(Color.WHITE) }
        web = WebView(this)
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            visibility = View.GONE
        }
        root.addView(web, FrameLayout.LayoutParams(-1, -1))
        root.addView(progress, FrameLayout.LayoutParams(-1, dp(3)))
        setContentView(root)
        applyInsets()
        setupWebView()
        updateTaskDescription(null)
        loadIconAsync()

        if (savedInstanceState == null || web.restoreState(savedInstanceState) == null) {
            web.loadUrl(siteUrl)
        }
    }

    /** Lit le site depuis la liste enregistrée (ou, à défaut, depuis le raccourci). */
    private fun loadSite(i: Intent): Boolean {
        val id = i.getStringExtra(EXTRA_SITE_ID) ?: i.data?.lastPathSegment
        val stored = id?.let { SiteStore(this).get(it) }
        siteUrl = stored?.url ?: i.getStringExtra(EXTRA_URL).orEmpty()
        siteName = stored?.name ?: i.getStringExtra(EXTRA_NAME).orEmpty().ifBlank { "Web App" }
        browserPackage = stored?.browserPackage ?: i.getStringExtra(EXTRA_BROWSER).orEmpty()
        val uri = runCatching { Uri.parse(siteUrl) }.getOrNull()
        if (uri == null || !"https".equals(uri.scheme, true) || uri.host.isNullOrBlank()) {
            Toast.makeText(this, "Adresse du site invalide.", Toast.LENGTH_LONG).show()
            return false
        }
        siteHost = uri.host!!.lowercase(Locale.ROOT)
        return true
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    /** Android 15+ force l'affichage bord à bord : on décale le contenu sous les barres système et au-dessus du clavier. */
    @Suppress("DEPRECATION")
    private fun applyInsets() {
        root.setOnApplyWindowInsetsListener { v, insets ->
            if (fullscreenView != null) {
                v.setPadding(0, 0, 0, 0)
            } else if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                val ime = insets.getInsets(WindowInsets.Type.ime())
                v.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
            } else {
                v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            }
            insets
        }
        if (Build.VERSION.SDK_INT < 30) {
            @Suppress("DEPRECATION")
            window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
    }

    @Suppress("SetJavaScriptEnabled")
    private fun setupWebView() {
        val cookies = CookieManager.getInstance()
        cookies.setAcceptCookie(true)
        cookies.setAcceptThirdPartyCookies(web, true) // nécessaire pour certaines connexions

        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            loadWithOverviewMode = true
            useWideViewPort = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            mediaPlaybackRequiresUserGesture = true
            setSupportMultipleWindows(false) // les liens target=_blank restent dans la fenêtre
            javaScriptCanOpenWindowsAutomatically = false
            allowFileAccess = false
            allowContentAccess = false
            // Se présenter comme Chrome mobile (sans le marqueur « wv ») : certains sites
            // (dont LinkedIn) servent sinon une version dégradée ou une bannière « ouvrir l'appli ».
            userAgentString = userAgentString
                .replace("; wv)", ")")
                .replace(Regex("Version/\\d+\\.\\d+ "), "")
        }

        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                val scheme = uri.scheme?.lowercase(Locale.ROOT).orEmpty()
                if (scheme == "http" || scheme == "https") {
                    // Un lien vers un AUTRE site, cliqué par l'utilisateur, s'ouvre dans le navigateur choisi.
                    // Les redirections (connexion, etc.) restent dans la fenêtre pour ne pas casser les logins.
                    if (request.isForMainFrame && request.hasGesture() && !isSameSite(uri.host)) {
                        openExternal(uri)
                        return true
                    }
                    return false
                }
                handleSpecialScheme(uri)
                return true
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                progress.visibility = View.VISIBLE
            }

            override fun onPageFinished(view: WebView, url: String?) {
                progress.visibility = View.GONE
                CookieManager.getInstance().flush()
                applyThemeColor()
            }
        }

        web.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                progress.progress = newProgress
                progress.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
            }

            override fun onReceivedTitle(view: WebView, title: String?) = Unit

            override fun onShowFileChooser(
                view: WebView,
                callback: ValueCallback<Array<Uri>>,
                params: FileChooserParams
            ): Boolean {
                fileCallback?.onReceiveValue(null)
                fileCallback = callback
                return try {
                    @Suppress("DEPRECATION")
                    startActivityForResult(params.createIntent(), REQ_FILE)
                    true
                } catch (_: ActivityNotFoundException) {
                    fileCallback = null
                    false
                }
            }

            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                if (fullscreenView != null) { callback.onCustomViewHidden(); return }
                fullscreenView = view
                fullscreenCallback = callback
                root.addView(view, FrameLayout.LayoutParams(-1, -1))
                root.setBackgroundColor(Color.BLACK)
                setVideoFullscreen(true)
            }

            override fun onHideCustomView() {
                fullscreenView?.let { root.removeView(it) }
                fullscreenView = null
                fullscreenCallback?.onCustomViewHidden()
                fullscreenCallback = null
                root.setBackgroundColor(Color.WHITE)
                setVideoFullscreen(false)
            }
        }

        web.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            download(url, userAgent, contentDisposition, mimeType)
        }
    }

    /** Même site = même domaine principal (ex. www.linkedin.com ≈ fr.linkedin.com ≈ static.licdn.com non). */
    private fun isSameSite(host: String?): Boolean {
        val h = host?.lowercase(Locale.ROOT) ?: return true
        val base = baseDomain(siteHost)
        return h == siteHost || h == base || h.endsWith(".$base")
    }

    private fun baseDomain(host: String): String {
        val parts = host.split('.')
        if (parts.size <= 2) return host
        val twoLevelTlds = setOf("co.uk", "org.uk", "ac.uk", "gov.uk", "com.au", "co.jp", "com.br", "co.nz", "gouv.fr", "asso.fr")
        val lastTwo = parts.takeLast(2).joinToString(".")
        return if (lastTwo in twoLevelTlds) parts.takeLast(3).joinToString(".") else lastTwo
    }

    private fun openExternal(uri: Uri) {
        val intent = Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE)
        if (browserPackage.isNotBlank()) intent.setPackage(browserPackage)
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, uri)) }
        }
    }

    /** mailto:, tel:, intent://, market://… */
    private fun handleSpecialScheme(uri: Uri) {
        try {
            if ("intent".equals(uri.scheme, true)) {
                val intent = Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME)
                intent.addCategory(Intent.CATEGORY_BROWSABLE)
                intent.component = null
                intent.selector = null
                try {
                    startActivity(intent)
                } catch (_: ActivityNotFoundException) {
                    val fallback = intent.getStringExtra("browser_fallback_url")
                    if (fallback != null && URLUtil.isHttpsUrl(fallback)) web.loadUrl(fallback)
                }
            } else {
                startActivity(Intent(Intent.ACTION_VIEW, uri))
            }
        } catch (_: Exception) {
            Toast.makeText(this, "Aucune appli pour ouvrir ce lien.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun download(url: String, userAgent: String?, contentDisposition: String?, mimeType: String?) {
        try {
            val fileName = URLUtil.guessFileName(url, contentDisposition, mimeType)
            val request = DownloadManager.Request(Uri.parse(url)).apply {
                setMimeType(mimeType)
                CookieManager.getInstance().getCookie(url)?.let { addRequestHeader("Cookie", it) }
                if (!userAgent.isNullOrBlank()) addRequestHeader("User-Agent", userAgent)
                setTitle(fileName)
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
            }
            getSystemService(DownloadManager::class.java).enqueue(request)
            Toast.makeText(this, "Téléchargement : $fileName", Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {
            openExternal(Uri.parse(url))
        }
    }

    /** Colore la barre d'état avec la couleur « theme-color » du site, comme une vraie PWA. */
    private fun applyThemeColor() {
        web.evaluateJavascript(
            "(function(){var m=document.querySelector('meta[name=\"theme-color\"]');" +
                "if(m&&m.content)return m.content;" +
                "return getComputedStyle(document.body||document.documentElement).backgroundColor;})()"
        ) { raw ->
            val value = raw?.trim('"')?.trim().orEmpty()
            val color = parseCssColor(value) ?: return@evaluateJavascript
            root.setBackgroundColor(color)
            @Suppress("DEPRECATION")
            runCatching { window.statusBarColor = color; window.navigationBarColor = color }
            val light = (Color.red(color) * 299 + Color.green(color) * 587 + Color.blue(color) * 114) / 1000 > 150
            setLightSystemBars(light)
        }
    }

    private fun parseCssColor(v: String): Int? {
        if (v.isBlank()) return null
        runCatching { return Color.parseColor(v) }
        val m = Regex("rgba?\\((\\d+),\\s*(\\d+),\\s*(\\d+)(?:,\\s*([\\d.]+))?\\)").find(v) ?: return null
        val alpha = m.groupValues[4].toFloatOrNull() ?: 1f
        if (alpha < 0.5f) return null
        return Color.rgb(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())
    }

    @Suppress("DEPRECATION")
    private fun setLightSystemBars(light: Boolean) {
        if (Build.VERSION.SDK_INT >= 30) {
            val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.insetsController?.setSystemBarsAppearance(if (light) mask else 0, mask)
        } else {
            var flags = window.decorView.systemUiVisibility
            flags = if (light) flags or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR else flags and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv()
            window.decorView.systemUiVisibility = flags
        }
    }

    @Suppress("DEPRECATION")
    private fun setVideoFullscreen(on: Boolean) {
        if (Build.VERSION.SDK_INT >= 30) {
            val c = window.insetsController ?: return
            if (on) {
                c.hide(WindowInsets.Type.systemBars())
                c.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            } else {
                c.show(WindowInsets.Type.systemBars())
            }
        } else {
            window.decorView.systemUiVisibility = if (on)
                View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            else 0
        }
        root.requestApplyInsets()
    }

    @Suppress("DEPRECATION")
    private fun updateTaskDescription(icon: Bitmap?) {
        setTaskDescription(ActivityManager.TaskDescription(siteName, icon))
    }

    private fun loadIconAsync() {
        worker.execute {
            val bmp = runCatching { SiteIconFetcher.fetch(this, siteUrl) }.getOrNull()
            if (bmp != null) runOnUiThread { if (!isFinishing) updateTaskDescription(bmp) }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == REQ_FILE) {
            fileCallback?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(resultCode, data))
            fileCallback = null
            return
        }
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Relancé depuis le raccourci : on garde la page en cours (comme une appli).
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            fullscreenView != null -> web.webChromeClient?.onHideCustomView()
            web.canGoBack() -> web.goBack()
            else -> {
                @Suppress("DEPRECATION")
                super.onBackPressed()
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web.saveState(outState)
    }

    override fun onPause() {
        super.onPause()
        CookieManager.getInstance().flush()
        web.onPause()
    }

    override fun onResume() {
        super.onResume()
        if (::web.isInitialized) web.onResume()
    }

    override fun onDestroy() {
        worker.shutdownNow()
        if (::web.isInitialized) {
            (web.parent as? ViewGroup)?.removeView(web)
            web.destroy()
        }
        super.onDestroy()
    }
}
