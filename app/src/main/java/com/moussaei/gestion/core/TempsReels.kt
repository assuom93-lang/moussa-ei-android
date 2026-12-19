package com.moussaei.gestion.core

import java.util.Locale

/**
 * Temps de route et d'arrêt appris des trajets réels (historique Google Maps).
 *  - route déjà faite plusieurs fois : son temps habituel, bouchons compris, matin et après-midi séparés ;
 *  - route jamais faite : la distance et la vitesse réelle du camion ;
 *  - adresse sans position : 45 min vers un chantier, 30 min ailleurs.
 */
object TempsReels {

    /** Une seule fois ne suffit pas : ce jour-là était peut-être bloqué. */
    const val FOIS_MIN = 2
    private const val MIDI = 12 * 60
    private const val DEPART_PAR_DEFAUT = 6 * 60 + 45

    /** Temps habituel d'une route et nombre de fois où elle a été mesurée. */
    data class Route(val minutes: Int, val fois: Int)

    /** Un lieu du trajet, reconnu d'un jour à l'autre par [cle]. */
    class Lieu(val cle: String, val type: String, val coord: Coord?)

    private val DEPART_INCONNU = Lieu("", ARRET_LIBRE, null)

    // ---------- Apprentissage ----------

    private class Mesures(val matin: MutableList<Int> = ArrayList(), val apresMidi: MutableList<Int> = ArrayList())

    private fun mediane(l: List<Int>): Int {
        val s = l.sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
    }

    private fun minutes(hhmm: String): Int? = Heures.parseHeure(hhmm)?.let { it.hour * 60 + it.minute }

    /** Aller et retour comptent ensemble : deux fois plus de mesures pour la même route. */
    private fun paire(a: String, b: String): String = if (a < b) "$a|$b" else "$b|$a"

    class Modele internal constructor(private val d: AppData) {
        private val lieux = java.util.concurrent.ConcurrentHashMap<String, Lieu>()
        private val depotCle = Gestion.cleAdresse(d.reglages.depot)
        private val routes = HashMap<String, Mesures>()
        private val sejours = HashMap<String, MutableList<Int>>()
        private val parType = HashMap<String, MutableList<Int>>()

        /** Vitesse réelle : minutes = [base] + [parKm] x kilomètres à vol d'oiseau. */
        private var base = 5.0
        private var parKm = 3.0

        /** Heure habituelle de départ du dépôt le matin, en minutes. */
        val depart: Int

        init {
            val departs = ArrayList<Int>()
            val distances = ArrayList<Pair<Double, Int>>() // km, minutes
            for (t in d.trajetsEnregistres) {
                if (!t.deMaps) continue
                val etapes = t.arrets.map { lieu(it) }
                t.arrets.firstOrNull()?.takeIf { it.type == ARRET_DEPOT }?.let { a -> minutes(a.fin)?.let { departs += it } }
                t.arrets.forEachIndexed { i, a ->
                    val debut = minutes(a.debut)
                    val fin = minutes(a.fin)
                    if (etapes[i].cle != "depot" && debut != null && fin != null && fin >= debut) {
                        sejours.getOrPut(etapes[i].cle) { ArrayList() } += fin - debut
                        parType.getOrPut(a.type) { ArrayList() } += fin - debut
                    }
                }
                if (t.troncons.size != t.arrets.size - 1) continue
                t.troncons.forEachIndexed { i, s ->
                    val a = etapes[i]
                    val b = etapes[i + 1]
                    if (s <= 0 || a.cle == b.cle) return@forEachIndexed
                    val m = routes.getOrPut(paire(a.cle, b.cle)) { Mesures() }
                    (if ((minutes(t.arrets[i].fin) ?: 0) < MIDI) m.matin else m.apresMidi) += s
                    if (a.coord != null && b.coord != null && distances.size < 300) {
                        val km = HistoriqueMaps.distanceM(a.coord, b.coord) / 1000
                        if (km in 0.5..80.0 && s <= 3 * 3600) distances += km to s / 60
                    }
                }
            }
            depart = if (departs.isEmpty()) DEPART_PAR_DEFAUT else mediane(departs)
            calibrer(distances)
        }

        /** Droite de Theil-Sen : la médiane des pentes ignore les jours anormaux (accident, long arrêt non vu). */
        private fun calibrer(l: List<Pair<Double, Int>>) {
            if (l.size < 10) return
            val pentes = ArrayList<Double>()
            for (i in l.indices) for (j in i + 1 until l.size) {
                val dx = l[j].first - l[i].first
                if (dx > 0.5 || dx < -0.5) pentes += (l[j].second - l[i].second) / dx
            }
            if (pentes.isEmpty()) return
            pentes.sort()
            parKm = pentes[pentes.size / 2].coerceIn(1.0, 6.0)
            base = l.map { it.second - parKm * it.first }.sorted()[l.size / 2].coerceIn(0.0, 20.0)
        }

        /** Les mêmes adresses reviennent chaque jour : on ne les analyse qu'une fois. */
        fun lieu(a: ArretTrajet): Lieu = lieux.getOrPut(a.type + "|" + a.ref + "|" + a.adresse) { analyser(a) }

        private fun analyser(a: ArretTrajet): Lieu {
            val adresse = Gestion.cleAdresse(a.adresse)
            val directe = Trajets.coordonneesDirectes(a.adresse)
            val cle = when {
                a.type == ARRET_DEPOT || (adresse.isNotBlank() && adresse == depotCle) -> "depot"
                a.ref.isNotBlank() && (a.type == ARRET_CHANTIER || a.type == ARRET_FOURNISSEUR) -> a.type + a.ref
                directe != null -> "%.3f %.3f".format(Locale.US, directe.lat, directe.lon)
                else -> adresse
            }
            return Lieu(cle, a.type, if (HistoriqueMaps.adressePrecise(a.adresse)) Trajets.coordonnees(d, a.adresse) else null)
        }

        /** Temps habituel, en partant à [heure] (minutes depuis minuit) ; null si la route est trop peu connue. */
        fun habituel(a: Lieu, b: Lieu, heure: Int): Route? {
            val m = routes[paire(a.cle, b.cle)] ?: return null
            val moment = if (heure < MIDI) m.matin else m.apresMidi
            val l = if (moment.size >= FOIS_MIN) moment else m.matin + m.apresMidi
            return if (l.size < FOIS_MIN) null else Route(maxOf(1, mediane(l) / 60), l.size)
        }

        fun estime(a: Lieu, b: Lieu): Int = when {
            a.cle.isNotEmpty() && a.cle == b.cle -> 0
            a.coord != null && b.coord != null -> maxOf(2, Math.round(base + parKm * HistoriqueMaps.distanceM(a.coord, b.coord) / 1000).toInt())
            b.type == ARRET_CHANTIER -> 45
            else -> 30
        }

        /** Temps passé d'habitude sur place. */
        fun surPlace(l: Lieu): Int = when {
            l.cle in sejours -> mediane(sejours.getValue(l.cle))
            (parType[l.type]?.size ?: 0) >= FOIS_MIN -> mediane(parType.getValue(l.type))
            l.type == ARRET_CHANTIER -> 30
            else -> 20
        }
    }

    private class EnCache(val trajets: Any, val geocodes: Any, val depot: String, val modele: Modele)

    @Volatile private var cache: EnCache? = null

    /** Appris une seule fois tant que les trajets, les positions et le dépôt ne changent pas. */
    fun modele(d: AppData): Modele {
        cache?.let { if (it.trajets === d.trajetsEnregistres && it.geocodes === d.geocodes && it.depot == d.reglages.depot) return it.modele }
        return Modele(d).also { cache = EnCache(d.trajetsEnregistres, d.geocodes, d.reglages.depot, it) }
    }

    // ---------- Déroulé d'un trajet ----------

    /** Départ (dépôt si « ma position »), arrêts, retour. Le départ est toujours là, même inconnu. */
    fun etapes(d: AppData, m: Modele, arrets: List<ArretTrajet>, depart: String, arrivee: String): List<Lieu> {
        val debut = depart.ifBlank { d.reglages.depot }
        val l = ArrayList<Lieu>()
        l += if (debut.isBlank()) DEPART_INCONNU else m.lieu(ArretTrajet("", ARRET_LIBRE, "", "Départ", debut))
        arrets.forEach { l += m.lieu(it) }
        if (arrivee.isNotBlank() && arrets.isNotEmpty() && Gestion.cleAdresse(arrets.last().adresse) != Gestion.cleAdresse(arrivee)) {
            l += m.lieu(ArretTrajet("", ARRET_LIBRE, "", "Arrivée", arrivee))
        }
        return l
    }

    /** Route vers une étape : [habituelle] si tu l'as déjà faite, sinon [minutes] est une estimation. */
    data class Troncon(val minutes: Int, val habituelle: Route?, val arrivee: Int, val surPlace: Int)

    /** Un tronçon par arrêt (plus le retour) ; heures en minutes depuis minuit. */
    data class Estimation(val depart: Int, val troncons: List<Troncon>) {
        val minutes: Int get() = troncons.sumOf { it.minutes }
        val reelles: Int get() = troncons.count { it.habituelle != null }
        val fin: Int get() = troncons.lastOrNull()?.let { it.arrivee + it.surPlace } ?: depart
    }

    /** [calcules] : secondes par tronçon du calcul poids lourd, préféré à l'estimation pour les routes jamais faites. */
    fun estimer(d: AppData, arrets: List<ArretTrajet>, depart: String, arrivee: String, calcules: List<Int> = emptyList(), heure: Int? = null): Estimation {
        val m = modele(d)
        val etapes = etapes(d, m, arrets, depart, arrivee)
        val debut = heure ?: m.depart
        var h = debut
        val l = ArrayList<Troncon>()
        for (i in 1 until etapes.size) {
            val r = m.habituel(etapes[i - 1], etapes[i], h)
            val min = r?.minutes ?: if (calcules.size == etapes.size - 1) calcules[i - 1] / 60 else m.estime(etapes[i - 1], etapes[i])
            h += min
            val reste = if (i <= arrets.size) m.surPlace(etapes[i]) else 0 // le retour au dépôt finit la journée
            l += Troncon(min, r, h, reste)
            h += reste
        }
        return Estimation(debut, l)
    }

    /** Trajet en cours de préparation. */
    fun duTrajetEnCours(d: AppData, heure: Int? = null): Estimation = estimer(d, Gestion.trajetAJour(d), d.trajetDepart, Gestion.arrivee(d), heure = heure)

    fun hhmm(minutes: Int): String = "%02d:%02d".format((minutes / 60) % 24, minutes % 60)
}
