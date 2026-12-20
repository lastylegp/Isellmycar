package de.quantum.autoverkauf.data

/** Erkennt Schadens-/Mängelhinweise in Inseratstexten. Verneinungen ("keine Mängel", "ohne Unfallschaden") zählen nicht. */
object Damage {
    private class Rule(val label: String, val re: Regex, val ignoreNegation: Boolean = false)

    private fun rx(p: String) = Regex(p, RegexOption.IGNORE_CASE)

    private val rules = listOf(
        Rule("Unfallschaden", rx("unfallschaden|unfallfahrzeug|unfallwagen|vorschaden|reparierter unfall|unfall\\s*:\\s*ja")),
        Rule("Motorschaden", rx("motorschaden|motor\\s+(?:ist\\s+)?(?:defekt|kaputt)|kolbenfresser|zylinderkopfdichtung\\s+(?:defekt|kaputt)|steuerkette\\s+(?:defekt|gerissen)")),
        Rule("Getriebeschaden", rx("getriebeschaden|getriebe\\s+(?:ist\\s+)?(?:defekt|kaputt)|kupplung\\s+(?:ist\\s+)?(?:defekt|kaputt)")),
        Rule("Hagelschaden", rx("hagelschaden|hagel")),
        Rule("Nicht fahrbereit", rx("nicht\\s+fahrbereit|nicht\\s+fahrtüchtig|nicht\\s+fahrfähig|springt nicht an"), ignoreNegation = true),
        Rule("Bastler/Export", rx("bastler|für\\s+export|export\\s*/\\s*händler|händler\\s*/\\s*export|an\\s+händler|ersatzteilspender|teileträger")),
        Rule("TÜV abgelaufen", rx("tüv\\s+(?:ist\\s+)?abgelaufen|hu\\s+abgelaufen|ohne\\s+tüv|kein\\s+tüv|tüv\\s+fällig|ohne\\s+hu\\b"), ignoreNegation = true),
        Rule("Defekt/Mängel", rx("\\bdefekt\\b|\\bmängel\\b|\\bbeschädigt\\b|durchgerostet|starker\\s+rost|rostschaden|wasserschaden|elektronikfehler|motorkontrollleuchte"))
    )

    private val negation = rx("(kein|keine|keinen|keiner|ohne|nicht|frei\\s+von|null)\\W{1,3}(\\w+\\W{1,3}){0,2}$")

    fun detect(text: String): Set<String> {
        if (text.isBlank()) return emptySet()
        val out = linkedSetOf<String>()
        for (r in rules) {
            for (m in r.re.findAll(text)) {
                val before = text.substring(maxOf(0, m.range.first - 30), m.range.first)
                if (!r.ignoreNegation && negation.containsMatchIn(before)) continue
                out += r.label; break
            }
        }
        return out
    }
}
