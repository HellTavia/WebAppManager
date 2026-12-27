package fr.webappmanager

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.widget.*
import java.net.URI
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private lateinit var store: SiteStore
    private lateinit var list: LinearLayout
    private lateinit var status: TextView
    private lateinit var search: EditText
    private val worker = Executors.newFixedThreadPool(2)
    private var browsers: List<BrowserOption> = emptyList()
    private var rendered = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = SiteStore(this)
        browsers = findBrowsers()
        render()
        rendered = true
    }

    override fun onResume() {
        super.onResume()
        if (rendered) {
            browsers = findBrowsers()
            refreshList()
        }
        syncShortcuts(showResult = false)
    }

    override fun onDestroy() {
        worker.shutdownNow()
        super.onDestroy()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    @Suppress("DEPRECATION")
    private fun findBrowsers(): List<BrowserOption> {
        // IMPORTANT : ne PAS utiliser MATCH_DEFAULT_ONLY. Depuis Android 6, quand un
        // navigateur par défaut est défini, ce flag ne renvoie QUE celui-ci (ex. Chrome).
        // MATCH_ALL renvoie tous les navigateurs installés.
        val queries = listOf(
            Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com"))
                .addCategory(Intent.CATEGORY_BROWSABLE),
            Intent(Intent.ACTION_VIEW, Uri.parse("http://example.com"))
                .addCategory(Intent.CATEGORY_BROWSABLE),
            // Navigateurs qui se déclarent explicitement comme tels
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_BROWSER)
        )
        val matches = queries.flatMap { intent ->
            runCatching {
                if (Build.VERSION.SDK_INT >= 33) {
                    packageManager.queryIntentActivities(
                        intent,
                        PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong())
                    )
                } else {
                    packageManager.queryIntentActivities(intent, PackageManager.MATCH_ALL)
                }
            }.getOrDefault(emptyList())
        }
        return matches.mapNotNull { info ->
            val activityInfo = info.activityInfo ?: return@mapNotNull null
            val packageName = activityInfo.packageName
            if (!activityInfo.exported || !activityInfo.enabled || packageName == this.packageName) return@mapNotNull null
            // Nom de l'appli (ex. « Brave », « Cromite ») plutôt que celui de l'activité
            val label = runCatching { activityInfo.applicationInfo.loadLabel(packageManager).toString() }
                .getOrNull()?.takeIf { it.isNotBlank() }
                ?: runCatching { info.loadLabel(packageManager)?.toString() }.getOrNull()?.takeIf { it.isNotBlank() }
                ?: packageName
            BrowserOption(label, packageName)
        }.distinctBy { it.packageName }
            .sortedBy { it.label.lowercase(Locale.ROOT) }
    }

    private fun render() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(22), dp(18), dp(14))
            setBackgroundColor(0xFFF4F6FA.toInt())
        }
        root.addView(TextView(this).apply {
            text = "WebApp Manager"
            textSize = 26f
            setTextColor(0xFF172033.toInt())
            typeface = Typeface.DEFAULT_BOLD
        })
        root.addView(TextView(this).apply {
            text = "Tes sites, tes navigateurs, tes raccourcis."
            textSize = 14f
            setTextColor(0xFF667085.toInt())
            setPadding(0, dp(3), 0, dp(12))
        })

        val topActions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        topActions.addView(Button(this).apply {
            text = "+ Ajouter un site"
            setOnClickListener { showSiteDialog(null) }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        topActions.addView(Button(this).apply {
            text = "Actualiser"
            setOnClickListener {
                browsers = findBrowsers()
                refreshList()
                Toast.makeText(this@MainActivity, "${browsers.size} navigateur(s) détecté(s)", Toast.LENGTH_SHORT).show()
            }
        })
        root.addView(topActions)
        root.addView(Button(this).apply {
            text = "Recréer tous mes raccourcis"
            setOnClickListener { syncShortcuts(showResult = true) }
        }, LinearLayout.LayoutParams(-1, -2))

        search = EditText(this).apply {
            hint = "Rechercher un site…"
            setSingleLine(true)
            setCompoundDrawablesWithIntrinsicBounds(android.R.drawable.ic_menu_search, 0, 0, 0)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = refreshList()
                override fun afterTextChanged(s: Editable?) = Unit
            })
        }
        root.addView(search, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })

        status = TextView(this).apply {
            textSize = 12f
            setTextColor(0xFF667085.toInt())
            setPadding(0, dp(8), 0, dp(8))
        }
        root.addView(status)

        val scroll = ScrollView(this)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(list)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        root.addView(TextView(this).apply {
            text = "Mode « Appli autonome » : le site s'ouvre dans sa propre fenêtre, sans barre d'adresse, avec son icône — comme une PWA, même si le site ne le propose pas. Mode « Navigateur » : le site s'ouvre dans le navigateur choisi."
            textSize = 11f
            setTextColor(0xFF667085.toInt())
            setPadding(0, dp(8), 0, 0)
        })
        setContentView(root)
        refreshList()
    }

    private fun refreshList() {
        if (!::list.isInitialized) return
        list.removeAllViews()
        val allSites = store.all()
        val query = if (::search.isInitialized) search.text.toString().trim().lowercase(Locale.ROOT) else ""
        val sites = allSites.filter {
            query.isBlank() || it.name.lowercase(Locale.ROOT).contains(query) ||
                it.url.lowercase(Locale.ROOT).contains(query)
        }
        status.text = "${sites.size} site(s) affiché(s) / ${allSites.size} · ${browsers.size} navigateur(s) détecté(s)"
        if (allSites.isEmpty()) {
            list.addView(TextView(this).apply {
                text = "Aucun site enregistré.\nAppuie sur « Ajouter un site » pour commencer."
                textSize = 15f
                setTextColor(0xFF667085.toInt())
                gravity = Gravity.CENTER
                setPadding(dp(20), dp(44), dp(20), dp(44))
            })
            return
        }
        if (sites.isEmpty()) {
            list.addView(TextView(this).apply {
                text = "Aucun résultat."
                gravity = Gravity.CENTER
                setPadding(0, dp(30), 0, dp(30))
            })
            return
        }

        sites.forEach { site ->
            val browserLabel = browsers.firstOrNull { it.packageName == site.browserPackage }?.label
                ?: if (site.browserPackage.isBlank()) "À choisir" else "Non disponible"
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(dp(12), dp(12), dp(8), dp(8))
                setBackgroundColor(0xFFFFFFFF.toInt())
                elevation = dp(1).toFloat()
            }
            val icon = ImageView(this).apply {
                tag = site.id
                contentDescription = "Icône de ${site.name}"
                setImageBitmap(makeIcon(site.name))
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
            card.addView(icon, LinearLayout.LayoutParams(dp(52), dp(52)).apply { rightMargin = dp(12) })

            val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            content.addView(TextView(this).apply {
                text = site.name
                textSize = 17f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(0xFF172033.toInt())
            })
            content.addView(TextView(this).apply {
                text = site.url
                textSize = 11f
                setTextColor(0xFF667085.toInt())
                maxLines = 2
            })
            content.addView(TextView(this).apply {
                text = if (site.isAppMode) "Appli autonome · liens externes : $browserLabel" else "Navigateur : $browserLabel"
                textSize = 12f
                setTextColor(if (!site.isAppMode && browserLabel == "Non disponible") 0xFFB54708.toInt() else 0xFF356AE6.toInt())
                setPadding(0, dp(3), 0, dp(4))
            })
            val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            actions.addView(Button(this@MainActivity).apply {
                text = "Ouvrir"
                setOnClickListener { openSite(site) }
            })
            actions.addView(Button(this@MainActivity).apply {
                text = "⋮"
                contentDescription = "Actions pour ${site.name}"
                setOnClickListener { showSiteMenu(site) }
            })
            content.addView(actions)
            card.addView(content, LinearLayout.LayoutParams(0, -2, 1f))
            list.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })

            worker.execute {
                val bitmap = SiteIconFetcher.fetch(this, site.url)
                if (bitmap != null && !isFinishing) runOnUiThread {
                    if (icon.tag == site.id) icon.setImageBitmap(bitmap)
                }
            }
        }
    }

    private fun showSiteDialog(existing: Site?) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
        }
        val name = EditText(this).apply {
            hint = "Nom (ex. LinkedIn)"
            setText(existing?.name.orEmpty())
            setSingleLine(true)
        }
        val url = EditText(this).apply {
            hint = "https://www.exemple.com"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            setText(existing?.url.orEmpty())
            setSingleLine(true)
        }
        val spinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, browsers)
            val index = browsers.indexOfFirst { it.packageName == existing?.browserPackage }
            if (index >= 0) setSelection(index)
        }
        box.addView(TextView(this).apply { text = "Nom"; setTextColor(0xFF344054.toInt()) })
        box.addView(name)
        box.addView(TextView(this).apply { text = "Adresse du site"; setPadding(0, dp(8), 0, 0); setTextColor(0xFF344054.toInt()) })
        box.addView(url)
        val modeGroup = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
        val modeApp = RadioButton(this).apply { id = 1001; text = "Appli autonome (comme une PWA)" }
        val modeBrowser = RadioButton(this).apply { id = 1002; text = "Dans le navigateur choisi" }
        modeGroup.addView(modeApp)
        modeGroup.addView(modeBrowser)
        modeGroup.check(if (existing == null || existing.isAppMode) 1001 else 1002)
        box.addView(TextView(this).apply {
            text = "Mode d'ouverture"
            setPadding(0, dp(12), 0, 0)
            setTextColor(0xFF344054.toInt())
        })
        box.addView(modeGroup)
        box.addView(TextView(this).apply {
            text = "Navigateur (mode navigateur, et liens vers d'autres sites en mode appli)"
            setPadding(0, dp(12), 0, dp(2))
            setTextColor(0xFF344054.toInt())
        })
        box.addView(spinner)

        val dialog = AlertDialog.Builder(this)
            .setTitle(if (existing == null) "Ajouter un site" else "Modifier ${existing.name}")
            .setView(box)
            .setNegativeButton("Annuler", null)
            .setPositiveButton(if (existing == null) "Créer" else "Enregistrer", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val siteName = name.text.toString().trim()
                val siteUrl = normalizeUrl(url.text.toString())
                val browser = spinner.selectedItem as? BrowserOption
                val mode = if (modeGroup.checkedRadioButtonId == 1002) Site.MODE_BROWSER else Site.MODE_APP
                if (siteName.isBlank() || siteUrl == null || (browser == null && mode == Site.MODE_BROWSER)) {
                    Toast.makeText(this, "Vérifie le nom, l'adresse HTTPS et le navigateur.", Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                val duplicate = store.all().any { it.id != existing?.id && it.url.equals(siteUrl, true) }
                if (duplicate) {
                    Toast.makeText(this, "Ce site est déjà enregistré.", Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                val pkg = browser?.packageName.orEmpty()
                if (existing == null) store.add(siteName, siteUrl, pkg, mode)
                else store.update(existing.copy(name = siteName, url = siteUrl, browserPackage = pkg, mode = mode))
                dialog.dismiss()
                refreshList()
                syncShortcuts(showResult = false)
            }
        }
        dialog.show()
    }

    private fun normalizeUrl(raw: String): String? {
        val input = raw.trim()
        if (input.isBlank()) return null
        val value = if (input.startsWith("https://", true) || input.startsWith("http://", true)) input else "https://$input"
        return runCatching {
            val uri = URI(value)
            if (!uri.scheme.equals("https", true) || uri.host.isNullOrBlank() || uri.rawUserInfo != null) null
            else uri.normalize().toASCIIString()
        }.getOrNull()
    }

    private fun browserIntent(site: Site): Intent = Intent(Intent.ACTION_VIEW, Uri.parse(site.url)).apply {
        addCategory(Intent.CATEGORY_BROWSABLE)
        if (site.browserPackage.isNotBlank() &&
            browsers.any { it.packageName == site.browserPackage }) {
            setPackage(site.browserPackage)
        }
    }

    private fun launchIntent(site: Site): Intent =
        if (site.isAppMode) WebAppActivity.launchIntent(this, site) else browserIntent(site)

    private fun openSite(site: Site) {
        if (site.isAppMode) {
            try { startActivity(WebAppActivity.launchIntent(this, site)) } catch (_: Exception) {
                Toast.makeText(this, "Impossible d'ouvrir la fenêtre du site.", Toast.LENGTH_LONG).show()
            }
            return
        }
        try {
            val intent = browserIntent(site)
            if (intent.getPackage() == null) {
                startActivity(Intent.createChooser(intent, "Ouvrir ${site.name} avec"))
            } else {
                startActivity(intent)
            }
        } catch (_: Exception) {
            Toast.makeText(this, "Navigateur indisponible. Choisis-en un autre dans le menu du site.", Toast.LENGTH_LONG).show()
        }
    }

    private fun preparePwa(site: Site) {
        val browserLabel = browsers.firstOrNull { it.packageName == site.browserPackage }?.label ?: "le navigateur choisi"
        AlertDialog.Builder(this)
            .setTitle("Préparer ${site.name}")
            .setMessage("Le site va s'ouvrir dans $browserLabel. Dans son menu, cherche « Installer l'application » ou « Ajouter à l'écran d'accueil ». Seuls certains sites le permettent : sinon, utilise plutôt le mode « Appli autonome » + « Créer le raccourci ».")
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Ouvrir le navigateur") { _, _ -> openSite(site.copy(mode = Site.MODE_BROWSER)) }
            .show()
    }

    private fun showSiteMenu(site: Site) {
        AlertDialog.Builder(this).setTitle(site.name)
            .setItems(arrayOf(
                "Ouvrir",
                "Installer via le navigateur (si le site le permet)",
                "Changer de navigateur",
                "Modifier le site",
                "Créer / actualiser le raccourci",
                "Supprimer",
                if (site.isAppMode) "Passer en mode navigateur" else "Passer en mode appli autonome"
            )) { _, which ->
                when (which) {
                    0 -> openSite(site)
                    1 -> preparePwa(site)
                    2 -> chooseBrowser(site)
                    3 -> showSiteDialog(site)
                    4 -> pinShortcut(site)
                    5 -> AlertDialog.Builder(this)
                        .setMessage("Supprimer ${site.name} de WebApp Manager ? Le raccourci déjà épinglé devra être retiré séparément de l'écran d'accueil.")
                        .setNegativeButton("Annuler", null)
                        .setPositiveButton("Supprimer") { _, _ ->
                            store.delete(site.id)
                            SiteIconFetcher.clearCache(this, site.url)
                            refreshList()
                            removeShortcut(site)
                        }.show()
                    6 -> {
                        val updated = site.copy(mode = if (site.isAppMode) Site.MODE_BROWSER else Site.MODE_APP)
                        store.update(updated)
                        refreshList()
                        syncShortcuts(showResult = false)
                        Toast.makeText(this, "Pense à recréer le raccourci sur l'écran d'accueil.", Toast.LENGTH_LONG).show()
                    }
                }
            }.show()
    }

    private fun chooseBrowser(site: Site) {
        if (browsers.isEmpty()) {
            Toast.makeText(this, "Aucun navigateur compatible détecté.", Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(this).setTitle("Navigateur pour ${site.name}")
            .setAdapter(ArrayAdapter(this, android.R.layout.simple_list_item_1, browsers)) { _, which ->
                store.update(site.copy(browserPackage = browsers[which].packageName))
                refreshList()
                syncShortcuts(showResult = false)
            }.show()
    }

    private fun pinShortcut(site: Site) {
        if (Build.VERSION.SDK_INT < 26) {
            Toast.makeText(this, "Les raccourcis épinglés nécessitent Android 8 minimum.", Toast.LENGTH_LONG).show()
            return
        }
        val manager = getSystemService(ShortcutManager::class.java)
        if (!manager.isRequestPinShortcutSupported) {
            Toast.makeText(this, "Le lanceur Android ne permet pas les raccourcis épinglés.", Toast.LENGTH_LONG).show()
            return
        }
        Toast.makeText(this, "Actualisation de l'icône du site…", Toast.LENGTH_SHORT).show()
        SiteIconFetcher.clearCache(this, site.url)
        worker.execute {
            val bitmap = SiteIconFetcher.fetch(this, site.url) ?: makeIcon(site.name)
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                val shortcut = buildShortcut(site, bitmap)
                val accepted = runCatching { manager.requestPinShortcut(shortcut, null) }.getOrDefault(false)
                Toast.makeText(
                    this,
                    if (accepted) "Demande de raccourci envoyée au lanceur." else "Impossible de créer le raccourci.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun shortcutId(site: Site) = "site_${site.id}"

    private fun buildShortcut(site: Site, bitmap: Bitmap): ShortcutInfo =
        ShortcutInfo.Builder(this, shortcutId(site))
            .setShortLabel(site.name.take(25))
            .setLongLabel(site.name)
            .setIcon(Icon.createWithBitmap(bitmap))
            .setIntent(launchIntent(site))
            .build()

    /**
     * Republie tous les sites comme raccourcis « dynamiques », avec le même identifiant
     * que les raccourcis épinglés (site_<id>).
     *
     * Android interdit à un lanceur de reprendre un raccourci épinglé par un AUTRE lanceur
     * (cas d'un changement de lanceur ou d'une restauration de sauvegarde), mais l'autorise
     * pour un raccourci dynamique. Les icônes grises « Raccourci non disponible » se
     * réparent donc d'elles-mêmes au prochain chargement du lanceur.
     */
    private fun syncShortcuts(showResult: Boolean) {
        if (Build.VERSION.SDK_INT < 26) return
        val manager = getSystemService(ShortcutManager::class.java) ?: return
        val sites = store.all()
        worker.execute {
            val shortcuts = sites.map { site ->
                // Icône en cache si possible ; sinon téléchargée, ou lettre de secours.
                val bitmap = runCatching { SiteIconFetcher.fetch(this, site.url) }.getOrNull()
                    ?: makeIcon(site.name)
                buildShortcut(site, bitmap)
            }
            val max = runCatching { manager.maxShortcutCountPerActivity }.getOrDefault(4)
            val dynamic = shortcuts.take(max)
            val published = runCatching {
                manager.enableShortcuts(shortcuts.map { it.id })
                manager.setDynamicShortcuts(dynamic)
                // Met aussi à jour nom/icône/lien des raccourcis déjà épinglés.
                manager.updateShortcuts(shortcuts)
                true
            }.getOrDefault(false)
            if (!showResult) return@execute
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                val missing = shortcuts.size - dynamic.size
                val message = buildString {
                    if (!published) {
                        append("Android a refusé la mise à jour des raccourcis. Réessaie dans un instant.")
                        return@buildString
                    }
                    append("${dynamic.size} raccourci(s) republié(s).\n\n")
                    append("Les icônes grises vont se réparer au prochain chargement du lanceur. ")
                    append("Pour forcer : Paramètres > Applis > ton lanceur > Forcer l'arrêt, puis appuie sur Accueil.\n\n")
                    append("Si une icône reste grise, supprime-la puis utilise « Créer / actualiser le raccourci » dans le menu du site.")
                    if (missing > 0) {
                        append("\n\nAndroid limite à $max raccourcis réparables automatiquement : ")
                        append("$missing site(s) en fin de liste devront être recréés à la main.")
                    }
                }
                AlertDialog.Builder(this)
                    .setTitle("Recréer mes raccourcis")
                    .setMessage(message)
                    .setPositiveButton("OK", null)
                    .show()
            }
        }
    }

    private fun removeShortcut(site: Site) {
        if (Build.VERSION.SDK_INT < 26) return
        val manager = getSystemService(ShortcutManager::class.java) ?: return
        runCatching {
            manager.removeDynamicShortcuts(listOf(shortcutId(site)))
            manager.disableShortcuts(listOf(shortcutId(site)), "Site supprimé de WebApp Manager")
        }
        syncShortcuts(showResult = false)
    }

    private fun makeIcon(label: String): Bitmap {
        val size = dp(144)
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = 0xFF356AE6.toInt()
        canvas.drawRoundRect(0f, 0f, size.toFloat(), size.toFloat(), size * .23f, size * .23f, paint)
        paint.color = 0xFFFFFFFF.toInt()
        paint.textAlign = Paint.Align.CENTER
        paint.typeface = Typeface.DEFAULT_BOLD
        paint.textSize = size * .48f
        val letter = label.firstOrNull()?.uppercase() ?: "W"
        val y = size / 2f - (paint.ascent() + paint.descent()) / 2f
        canvas.drawText(letter, size / 2f, y, paint)
        return bitmap
    }
}
