package fr.webappmanager

data class Site(
    val id: String,
    val name: String,
    val url: String,
    val browserPackage: String,
    /** MODE_APP = appli autonome (WebView intégrée), MODE_BROWSER = ouvre dans le navigateur choisi */
    val mode: String = MODE_APP
) {
    val isAppMode: Boolean get() = mode != MODE_BROWSER

    companion object {
        const val MODE_APP = "app"
        const val MODE_BROWSER = "browser"
    }
}

data class BrowserOption(val label: String, val packageName: String) {
    override fun toString(): String = label
}
