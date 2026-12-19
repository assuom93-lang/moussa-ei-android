package com.moussaei.gestion.core

/**
 * Temps de route appris des trajets réels (historique Google Maps) : si la même route a déjà été
 * faite plusieurs fois, on prend son temps habituel, bouchons compris, au lieu du calcul théorique.
 */
object TempsReels {

    /** Une seule fois ne suffit pas : ce jour-là était peut-être bloqué. */
    const val FOIS_MIN = 2

    data class Route(val minutes: Int, val fois: Int)

    /** Une entrée par route, dans l'ordre ; null = route pas assez faite (temps théorique). */
    data class Estimation(val minutes: Int, val routes: List<Route?>) {
        val reelles: Int get() = routes.count { it != null }
    }

    private fun cle(d: AppData, a: ArretTrajet): String {
        val adresse = Gestion.cleAdresse(a.adresse)
        val c = Trajets.coordonneesDirectes(a.adresse)
        return when {
            a.type == ARRET_DEPOT || (adresse.isNotBlank() && adresse == Gestion.cleAdresse(d.reglages.depot)) -> "depot"
            a.ref.isNotBlank() && (a.type == ARRET_CHANTIER || a.type == ARRET_FOURNISSEUR) -> a.type + a.ref
            c != null -> "%.3f %.3f".format(java.util.Locale.US, c.lat, c.lon)
            else -> adresse
        }
    }

    /** Aller et retour comptent ensemble : deux fois plus de mesures pour la même route. */
    private fun paire(a: String, b: String): String = if (a < b) "$a|$b" else "$b|$a"

    /** Temps habituel (médiane) de chaque route faite au moins [FOIS_MIN] fois. */
    fun routes(d: AppData): Map<String, Route> {
        val mesures = HashMap<String, MutableList<Int>>()
        for (t in d.trajetsEnregistres) {
            if (!t.deMaps || t.troncons.size != t.arrets.size - 1) continue
            val cles = t.arrets.map { cle(d, it) }
            t.troncons.forEachIndexed { i, s ->
                if (s > 0 && cles[i] != cles[i + 1]) mesures.getOrPut(paire(cles[i], cles[i + 1])) { ArrayList() } += s
            }
        }
        return mesures.filterValues { it.size >= FOIS_MIN }.mapValues { (_, l) ->
            val s = l.sorted()
            val mediane = if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
            Route(maxOf(1, mediane / 60), s.size)
        }
    }

    /** Étapes dans l'ordre : départ (dépôt si « ma position »), arrêts, retour. */
    private fun etapes(d: AppData, arrets: List<ArretTrajet>, depart: String, arrivee: String): List<ArretTrajet> {
        val l = ArrayList<ArretTrajet>()
        val debut = depart.ifBlank { d.reglages.depot }
        if (debut.isNotBlank()) l += ArretTrajet("", ARRET_LIBRE, "", "Départ", debut)
        l += arrets
        if (arrivee.isNotBlank() && arrets.isNotEmpty() && Gestion.cleAdresse(arrets.last().adresse) != Gestion.cleAdresse(arrivee)) {
            l += ArretTrajet("", ARRET_LIBRE, "", "Arrivée", arrivee)
        }
        return l
    }

    /**
     * Temps de route d'un trajet. Une route jamais faite prend le temps calculé de [calcules] (secondes par
     * tronçon, calcul poids lourd) s'il existe, sinon 45 min vers un chantier et 30 min ailleurs.
     */
    fun estimer(d: AppData, arrets: List<ArretTrajet>, depart: String, arrivee: String, calcules: List<Int> = emptyList()): Estimation {
        val etapes = etapes(d, arrets, depart, arrivee)
        if (etapes.size < 2) return Estimation(etapes.sumOf { theorique(it) }, emptyList())
        val connues = routes(d)
        val cles = etapes.map { cle(d, it) }
        val routes = (1 until etapes.size).map { connues[paire(cles[it - 1], cles[it])] }
        val minutes = routes.mapIndexed { i, r ->
            r?.minutes ?: if (calcules.size == routes.size) calcules[i] / 60 else theorique(etapes[i + 1])
        }.sum()
        return Estimation(minutes, routes)
    }

    private fun theorique(a: ArretTrajet): Int = if (a.type == ARRET_CHANTIER) 45 else 30

    /** Trajet en cours de préparation. */
    fun duTrajetEnCours(d: AppData): Estimation = estimer(d, Gestion.trajetAJour(d), d.trajetDepart, Gestion.arrivee(d))
}
