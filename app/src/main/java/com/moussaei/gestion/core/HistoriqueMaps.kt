package com.moussaei.gestion.core

import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Historique Google Maps (« Vos trajets », fichier Timeline.json) → trajets réels des jours travaillés.
 *
 * Vie privée : on ne garde que du lundi au vendredi, hors congés, entre le premier et le dernier
 * lieu de travail reconnu (dépôt, chantier, fournisseur). Le domicile n'est jamais importé.
 */
object HistoriqueMaps {

    data class Visite(val debut: LocalDateTime, val fin: LocalDateTime, val lieu: Coord, val domicile: Boolean = false)
    data class Deplacement(val debut: LocalDateTime, val fin: LocalDateTime, val distanceM: Int)
    data class Point(val quand: LocalDateTime, val coord: Coord)

    /** Contenu utile du fichier ; [deplacements] = en véhicule seulement. */
    data class Brut(val visites: List<Visite>, val deplacements: List<Deplacement>, val points: List<Point>)

    data class Bilan(
        val data: AppData,
        val ajoutes: Int,
        val misAJour: Int,
        val dejaLa: Int,
        /** Jours de semaine sans trajet entre deux lieux de travail reconnus. */
        val ignores: Int,
    )

    /** Distance maximale entre la position Google Maps et l'adresse de la fiche. */
    private const val RAYON_M = 250.0

    // ---------- Lieux de travail ----------

    private data class Lieu(val type: String, val ref: String, val nom: String, val adresse: String, val coord: Coord)

    private val CODE_POSTAL = Regex("""\b\d{5}\b""")
    private val VOIE = Regex("""\d|\b(rue|avenue|av|boulevard|bd|quai|route|chemin|place|allee|impasse|port|zone|za|zi|zac)\b""")

    /** Une ville seule (« Aubervilliers ») ne suffit pas : elle placerait la fiche au centre-ville. */
    fun adressePrecise(adresse: String): Boolean =
        Trajets.coordonneesDirectes(adresse) != null || VOIE.containsMatchIn(CODE_POSTAL.replace(Gestion.normaliser(adresse), " "))

    private fun adresses(d: AppData): List<String> =
        (listOf(d.reglages.depot) + d.chantiers.map { it.adresse } + d.fournisseurs.map { it.adresse })
            .filter { it.isNotBlank() && adressePrecise(it) }.distinctBy { Trajets.cleGeocode(it) }

    /** Adresses des fiches dont la position n'est pas encore connue. */
    fun adressesAPlacer(d: AppData): List<String> = adresses(d).filter { Trajets.coordonnees(d, it) == null }

    private fun lieux(d: AppData): List<Lieu> {
        val l = ArrayList<Lieu>()
        fun ajouter(type: String, ref: String, nom: String, adresse: String) {
            if (adresse.isBlank() || !adressePrecise(adresse)) return
            Trajets.coordonnees(d, adresse)?.let { l += Lieu(type, ref, nom, adresse.trim(), it) }
        }
        // Le dépôt en premier : à distance égale, il passe avant une fiche fournisseur « Dépôt ».
        ajouter(ARRET_DEPOT, "", "Dépôt", d.reglages.depot)
        d.chantiers.forEach { ajouter(ARRET_CHANTIER, it.id, Gestion.nomAffiche(it), it.adresse) }
        d.fournisseurs.forEach { ajouter(ARRET_FOURNISSEUR, it.id, it.nom.trim(), it.adresse) }
        return l
    }

    fun distanceM(a: Coord, b: Coord): Double {
        val dLat = Math.toRadians(b.lat - a.lat)
        val dLon = Math.toRadians(b.lon - a.lon)
        val h = sin(dLat / 2).pow(2) + cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sin(dLon / 2).pow(2)
        return 2 * 6_371_000.0 * asin(sqrt(h))
    }

    // ---------- Construction des journées ----------

    private data class Etape(val debut: LocalDateTime, val fin: LocalDateTime, val coord: Coord, val lieu: Lieu?)

    private fun hhmm(t: LocalDateTime): String = "%02d:%02d".format(t.hour, t.minute)

    /** Position écrite comme une adresse : la carte et Google Maps savent la lire. */
    fun texteCoord(c: Coord): String = String.format(Locale.US, "%.5f, %.5f", c.lat, c.lon)

    fun importer(d: AppData, brut: Brut, depuis: LocalDate): Bilan {
        val lieux = lieux(d)
        // Une visite à cheval sur deux jours = la nuit, donc le domicile même sans étiquette Google.
        val parJour = brut.visites
            .filter { !it.domicile && it.debut.toLocalDate() == it.fin.toLocalDate() }
            .groupBy { it.debut.toLocalDate() }
            .filterKeys { it >= depuis && it.dayOfWeek != DayOfWeek.SATURDAY && it.dayOfWeek != DayOfWeek.SUNDAY && d.heures[it.toString()]?.cp != true }
        val deplacements = brut.deplacements.sortedBy { it.debut }.groupBy { it.debut.toLocalDate() }
        val points = brut.points.sortedBy { it.quand }.groupBy { it.quand.toLocalDate() }

        val liste = d.trajetsEnregistres.toMutableList()
        var ajoutes = 0
        var misAJour = 0
        var dejaLa = 0
        var ignores = 0
        for (jour in parJour.keys.sorted()) {
            val t = journee(jour, parJour.getValue(jour), deplacements[jour].orEmpty(), points[jour].orEmpty(), lieux)
            if (t == null) { ignores++; continue }
            val i = liste.indexOfFirst { it.deMaps && it.date == t.date }
            when {
                i < 0 -> { liste.add(0, t); ajoutes++ }
                // Export fait en cours de journée : on complète. Sinon on garde les corrections de l'utilisateur.
                t.heureFin > liste[i].heureFin -> { liste[i] = t.copy(id = liste[i].id, nom = liste[i].nom); misAJour++ }
                else -> dejaLa++
            }
        }
        return Bilan(d.copy(trajetsEnregistres = liste), ajoutes, misAJour, dejaLa, ignores)
    }

    private fun journee(jour: LocalDate, visites: List<Visite>, deplacements: List<Deplacement>, points: List<Point>, lieux: List<Lieu>): TrajetEnregistre? {
        val toutes = visites.sortedBy { it.debut }.map { v ->
            val lieu = lieux.minByOrNull { distanceM(it.coord, v.lieu) }?.takeIf { distanceM(it.coord, v.lieu) <= RAYON_M }
            Etape(v.debut, v.fin, v.lieu, lieu)
        }
        val premier = toutes.indexOfFirst { it.lieu != null }
        if (premier < 0) return null
        val etapes = ArrayList<Etape>()
        for (e in toutes.subList(premier, toutes.indexOfLast { it.lieu != null } + 1)) {
            val p = etapes.lastOrNull()
            // Google coupe parfois un même arrêt en deux : on recolle s'il n'a pas roulé entre-temps.
            if (p?.lieu != null && p.lieu == e.lieu && deplacements.none { it.debut >= p.debut && it.debut < e.debut }) {
                etapes[etapes.size - 1] = p.copy(fin = maxOf(p.fin, e.fin))
            } else etapes += e
        }
        if (etapes.size < 2) return null

        val troncons = IntArray(etapes.size - 1)
        var distance = 0
        for (m in deplacements) {
            val i = etapes.indexOfLast { it.debut <= m.debut }
            if (i < 0 || i >= troncons.size) continue
            troncons[i] += Duration.between(m.debut, m.fin).seconds.toInt()
            distance += m.distanceM
        }
        if (troncons.sum() <= 0) return null

        val trace = points.filter { it.quand >= etapes.first().debut && it.quand <= etapes.last().debut }.map { it.coord }
        return TrajetEnregistre(
            id = Gestion.newId(),
            date = jour.toString(),
            heure = hhmm(etapes.first().debut),
            heureFin = hhmm(etapes.last().fin),
            nom = "Trajet réel du " + Heures.titreJour(jour).lowercase(),
            arrets = etapes.map { e ->
                ArretTrajet(
                    id = Gestion.newId(),
                    type = e.lieu?.type ?: ARRET_LIBRE,
                    ref = e.lieu?.ref.orEmpty(),
                    nom = e.lieu?.nom ?: "Autre arrêt",
                    adresse = e.lieu?.adresse ?: texteCoord(e.coord),
                    debut = hhmm(e.debut),
                    fin = hhmm(e.fin),
                )
            },
            distanceM = distance,
            dureeS = troncons.sum(),
            geometrie = encoderPolyline(trace),
            troncons = troncons.toList(),
            source = SOURCE_MAPS,
        )
    }

    // ---------- Heures de travail ----------

    /** Plus court, la journée est sûrement incomplète : on ne remplit pas tout seul. */
    private const val DUREE_MIN_H = 4L
    private const val DUREE_COMPLETE_H = 7L

    /** Début et fin de journée d'après le trajet réel : arrivée au premier lieu, départ du dernier. */
    fun horaires(t: TrajetEnregistre): Pair<String, String>? {
        if (!t.deMaps || t.heure.isBlank() || t.heureFin <= t.heure) return null
        // Matin au dépôt pas vu par Google : on garde l'heure de prise de poste habituelle.
        val debut = if (t.arrets.firstOrNull()?.type == ARRET_DEPOT) t.heure else minOf(t.heure, Heure.DEBUT_PAR_DEFAUT)
        return debut to t.heureFin
    }

    /**
     * Remplit les jours vides (marqués « estimé ») avec les trajets réels. Un jour saisi, validé ou en congé
     * n'est jamais modifié ; un jour estimé suit un nouvel import. Il faut avoir vu le retour au dépôt.
     */
    fun remplirHeures(d: AppData, maintenant: LocalDateTime): AppData {
        val aujourdhui = maintenant.toLocalDate().toString()
        val nouvelles = HashMap<String, Heure>()
        for (t in d.trajetsEnregistres) {
            val (debut, fin) = horaires(t) ?: continue
            if (t.date > aujourdhui || t.arrets.lastOrNull()?.type != ARRET_DEPOT) continue
            val hFin = Heures.parseHeure(fin) ?: continue
            val duree = Duration.between(Heures.parseHeure(debut) ?: continue, hFin)
            if (duree.toHours() < DUREE_MIN_H) continue
            // Le jour même : seulement si la journée est complète et finie depuis un moment (import du vendredi soir).
            if (t.date == aujourdhui && (duree.toHours() < DUREE_COMPLETE_H || maintenant.toLocalTime() < hFin.plusMinutes(30))) continue
            val h = d.heures[t.date]
            if (h != null && h.remplie && !h.estime) continue
            nouvelles[t.date] = (h ?: Heure()).copy(debut = debut, fin = fin, estime = true)
        }
        return if (nouvelles.isEmpty()) d else d.copy(heures = d.heures + nouvelles)
    }

    // ---------- Rappel du vendredi ----------

    /** Prochain vendredi à 17h, strictement après [maintenant]. */
    fun prochainRappel(maintenant: LocalDateTime): LocalDateTime {
        val vendredi = maintenant.toLocalDate().with(TemporalAdjusters.nextOrSame(DayOfWeek.FRIDAY)).atTime(17, 0)
        return if (vendredi > maintenant) vendredi else vendredi.plusWeeks(1)
    }

    /** Vrai si la journée est déjà importée : pas besoin de rappeler. */
    fun aJour(d: AppData, jour: LocalDate): Boolean = d.trajetsEnregistres.any { it.deMaps && it.date >= jour.toString() }

    // ---------- Arrêts non reconnus ----------

    /** Positions des arrêts importés qui n'ont pas encore d'adresse écrite. */
    fun positionsSansAdresse(d: AppData): List<String> =
        d.trajetsEnregistres.filter { it.deMaps }.flatMap { it.arrets }
            .filter { it.type == ARRET_LIBRE && Trajets.coordonneesDirectes(it.adresse) != null }
            .map { it.adresse }.distinct()

    /** Remplace des positions GPS par leur adresse (position → adresse). */
    fun nommer(d: AppData, trouvees: Map<String, String>): AppData {
        if (trouvees.isEmpty()) return d
        val geocodes = trouvees.mapNotNull { (position, adresse) -> Trajets.coordonneesDirectes(position)?.let { Trajets.cleGeocode(adresse) to it } }
        return d.copy(
            trajetsEnregistres = d.trajetsEnregistres.map { t ->
                if (!t.deMaps) t else t.copy(arrets = t.arrets.map { a -> trouvees[a.adresse]?.let { a.copy(adresse = it) } ?: a })
            },
            // Les positions déjà connues gardent la priorité.
            geocodes = geocodes.toMap() + d.geocodes,
        )
    }

    /** Inverse de [Trajets.decoderPolyline]. */
    fun encoderPolyline(points: List<Coord>): String {
        val sb = StringBuilder()
        var lat = 0L
        var lon = 0L
        fun ecrire(delta: Long) {
            var v = if (delta < 0) (delta shl 1).inv() else delta shl 1
            while (v >= 0x20) { sb.append(((0x20 or (v and 0x1f).toInt()) + 63).toChar()); v = v shr 5 }
            sb.append((v.toInt() + 63).toChar())
        }
        for (p in points) {
            val la = Math.round(p.lat * 1e5)
            val lo = Math.round(p.lon * 1e5)
            ecrire(la - lat); ecrire(lo - lon)
            lat = la; lon = lo
        }
        return sb.toString()
    }
}
