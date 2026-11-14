package com.peslogomaker.update

import com.peslogomaker.core.ReleaseInfo
import org.json.JSONArray

/** Convierte la respuesta de GET /repos/{owner}/{repo}/releases de GitHub. */
object ReleaseJson {

    fun parse(json: String): List<ReleaseInfo> {
        val arr = JSONArray(json)
        val out = ArrayList<ReleaseInfo>()
        for (i in 0 until arr.length()) {
            val r = arr.getJSONObject(i)
            if (r.optBoolean("draft")) continue
            var apkName: String? = null
            var apkUrl: String? = null
            var apkSize = 0L
            var md5Url: String? = null
            val assets = r.optJSONArray("assets") ?: JSONArray()
            for (j in 0 until assets.length()) {
                val a = assets.getJSONObject(j)
                val name = a.optString("name")
                val url = a.optString("browser_download_url")
                if (name.endsWith(".apk") && apkUrl == null) {
                    apkName = name
                    apkUrl = url
                    apkSize = a.optLong("size")
                } else if (name == "md5.txt") {
                    md5Url = url
                }
            }
            out.add(
                ReleaseInfo(
                    tag = r.optString("tag_name"),
                    title = r.optString("name"),
                    notes = r.optString("body"),
                    prerelease = r.optBoolean("prerelease"),
                    apkName = apkName,
                    apkUrl = apkUrl,
                    apkSize = apkSize,
                    md5Url = md5Url,
                ),
            )
        }
        return out
    }
}
