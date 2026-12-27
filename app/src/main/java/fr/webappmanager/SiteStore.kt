package fr.webappmanager

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

class SiteStore(context: Context) {
    private val prefs = context.getSharedPreferences("webapp_manager", Context.MODE_PRIVATE)

    fun all(): List<Site> {
        val array = runCatching { JSONArray(prefs.getString("sites", "[]")) }.getOrDefault(JSONArray())
        return buildList {
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                add(Site(
                    o.optString("id"),
                    o.optString("name"),
                    o.optString("url"),
                    o.optString("browser", ""),
                    o.optString("mode", Site.MODE_APP)
                ))
            }
        }
    }

    fun get(id: String): Site? = all().firstOrNull { it.id == id }

    fun add(name: String, url: String, browserPackage: String, mode: String = Site.MODE_APP): Site {
        val site = Site(UUID.randomUUID().toString(), name.trim(), url, browserPackage, mode)
        save(all() + site)
        return site
    }

    fun delete(id: String) = save(all().filterNot { it.id == id })

    fun update(site: Site) = save(all().map { if (it.id == site.id) site else it })

    private fun save(sites: List<Site>) {
        val array = JSONArray()
        sites.forEach { s ->
            array.put(JSONObject()
                .put("id", s.id)
                .put("name", s.name)
                .put("url", s.url)
                .put("browser", s.browserPackage)
                .put("mode", s.mode))
        }
        prefs.edit().putString("sites", array.toString()).apply()
    }
}
