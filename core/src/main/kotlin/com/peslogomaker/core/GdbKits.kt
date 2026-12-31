package com.peslogomaker.core

/**
 * Lee `GDB/uni` de Kitserver 6 PC (map.txt + carpetas ga, gb, pa, pb) hacia `kits.p6pak`, con las mismas
 * reglas que `tools/kits_pc_pack.py` del port.
 */
object GdbKits {
    private val FOLDERS = listOf("ga", "gb", "pa", "pb")

    class Report(val teams: Int, val kits: Int, val configs: Int, val warnings: List<String>)

    /** `map.txt`: `<id de equipo>,"carpeta"`. */
    fun parseMap(text: String): Map<Int, String> {
        val out = sortedMapOf<Int, String>()
        val rx = Regex("^(\\d+)\\s*,\\s*\"?([^\"]+)\"?")
        for (line in text.lines()) {
            val m = rx.find(line.substringBefore('#').trim()) ?: continue
            val id = m.groupValues[1].toIntOrNull() ?: continue
            require(id !in out) { "equipo $id duplicado en map.txt" }
            out[id] = m.groupValues[2].trim().replace('\\', '/').trimEnd('/')
        }
        return out
    }

    private fun normalize(path: String): String? {
        val out = ArrayList<String>()
        for (p in path.split('/')) {
            when (p) {
                "", "." -> Unit
                ".." -> if (out.isEmpty()) return null else out.removeAt(out.lastIndex)
                else -> out.add(p)
            }
        }
        return out.joinToString("/").ifEmpty { null }
    }

    /**
     * @param onlyTeam limita la importación a un equipo.
     * @param configOnly solo los `config.txt`, sin tocar imágenes.
     * @param convert pasa a PNG legible una imagen que el juego no lee (BMP, entrelazada); null si no puede.
     */
    fun import(
        pak: KitsP6Pak,
        source: GdbSource,
        onlyTeam: Int? = null,
        configOnly: Boolean = false,
        convert: (ByteArray) -> ByteArray? = { null },
    ): Report {
        val root = source.findRoot("uni")
        val map = parseMap(String(source.read("${root}map.txt"), Charsets.ISO_8859_1))
        require(onlyTeam == null || onlyTeam in map) { "el equipo elegido no está en map.txt" }
        val warnings = ArrayList<String>()
        var teams = 0
        var kits = 0
        var configs = 0
        for ((team, folder) in map) {
            if (onlyTeam != null && team != onlyTeam) continue
            if (team !in 0..276) {
                warnings.add("equipo $team: no existe en el juego")
                continue
            }
            var used = false
            for ((slot, name) in FOLDERS.withIndex()) {
                val base = "$folder/$name"
                val at = "$team $name"
                val cfgPath = "$root$base/config.txt"
                val cfg = if (source.exists(cfgPath)) {
                    KitConfig(String(source.read(cfgPath), Charsets.ISO_8859_1))
                } else {
                    null
                }
                if (configOnly) {
                    if (cfg != null && !cfg.isEmpty) {
                        pak.setConfig(team, slot, cfg)
                        configs++
                        used = true
                    }
                    continue
                }

                fun load(rel: String): ByteArray? {
                    var data = source.read("$root$rel")
                    if (KitsP6Pak.gameReadableSize(data) == null) {
                        data = convert(data) ?: run {
                            warnings.add("$at: $rel no es un PNG legible")
                            return null
                        }
                    }
                    return data
                }

                fun first(vararg names: String): ByteArray? {
                    for (n in names) {
                        for (ext in listOf(".png", ".bmp")) {
                            if (source.exists("$root$base/$n$ext")) return load("$base/$n$ext")
                        }
                    }
                    return null
                }

                fun put(what: String, block: () -> Unit) {
                    try {
                        block()
                    } catch (e: IllegalArgumentException) {
                        warnings.add("$at: $what: ${e.message}")
                    }
                }

                val shirtFolder = cfg?.get("shirt.folder")?.replace('\\', '/')?.trim('/').orEmpty()
                val kitBase = if (shirtFolder.isEmpty()) "" else "$shirtFolder/"
                val kit = first("${kitBase}shirt", "${kitBase}all") ?: continue
                if (KitsP6Pak.gameReadableSize(kit)?.let { KitsP6Pak.kitSizeOk(it.first, it.second) } != true) {
                    warnings.add("$at: tamaño de kit no admitido")
                    continue
                }
                pak.removeKit(team, slot)
                pak.setKit(team, slot, kit)
                kits++
                used = true
                if (slot < 2) {
                    first("shirt-gloves", "all-gloves", "gloves")?.let { g -> put("guantes") { pak.setGloves(team, slot, g) } }
                }
                if (cfg == null) continue
                pak.setConfig(team, slot, cfg)
                configs++

                first("font", "name", "letters")?.let { put("letras") { pak.setAsset(team, slot, KitsP6Pak.FONT, it) } }

                fun ref(role: Int, label: String, value: String?, maskFallback: Boolean = false) {
                    val v = value?.replace('\\', '/')?.trimStart('/') ?: return
                    var path = normalize("$base/$v")?.takeIf { source.exists("$root$it") }
                    if (path == null && maskFallback) path = normalize("masks/$v")?.takeIf { source.exists("$root$it") }
                    if (path == null) {
                        warnings.add("$at: falta $label ($v)")
                        return
                    }
                    load(path)?.let { png -> put(label) { pak.setAsset(team, slot, role, png) } }
                }

                val numbers = cfg["numbers"]
                if (numbers != null) {
                    ref(KitsP6Pak.NUMBERS, "números", numbers)
                } else {
                    first("numbers")?.let { put("números") { pak.setAsset(team, slot, KitsP6Pak.NUMBERS, it) } }
                }
                ref(KitsP6Pak.SHIRT_PAL, "paleta de camiseta", cfg["shirt.num-pal"])
                ref(KitsP6Pak.SHORTS_PAL, "paleta de pantalón", cfg["shorts.num-pal.$name"] ?: cfg["shorts.num-pal"])
                ref(KitsP6Pak.MASK, "máscara", cfg["mask"], maskFallback = true)
                ref(KitsP6Pak.OVERLAY, "overlay", cfg["overlay"])
            }
            if (used) teams++
        }
        return Report(teams, kits, configs, warnings)
    }
}
