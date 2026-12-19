package com.moussaei.gestion.util

import android.util.JsonReader
import android.util.JsonToken
import com.moussaei.gestion.core.Coord
import com.moussaei.gestion.core.HistoriqueMaps
import java.io.EOFException
import java.io.InputStream
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId

/**
 * Lit le fichier Timeline.json exporté par Android, au fil de l'eau : il peut dépasser 50 Mo,
 * on ne garde en mémoire que la période demandée.
 */
object LectureTimeline {

    class FichierInvalide : Exception("Ce n'est pas un export « Vos trajets » de Google Maps. Choisis le fichier Timeline.json.")

    /** Déplacements qui ne sont pas de la route en camion. */
    private val HORS_ROUTE = setOf("WALKING", "ON_FOOT", "RUNNING", "CYCLING", "STILL", "IN_SUBWAY", "IN_TRAIN", "IN_TRAM", "FLYING")
    private val DOMICILE = setOf("HOME", "INFERRED_HOME")
    private val NOMBRE = Regex("""-?\d+(?:\.\d+)?""")

    fun lire(flux: InputStream, depuis: LocalDate, zone: ZoneId = ZoneId.systemDefault()): HistoriqueMaps.Brut {
        val visites = ArrayList<HistoriqueMaps.Visite>()
        val deplacements = ArrayList<HistoriqueMaps.Deplacement>()
        val points = ArrayList<HistoriqueMaps.Point>()
        var trouve = false
        try {
            val r = JsonReader(flux.bufferedReader(Charsets.UTF_8))
            if (r.peek() != JsonToken.BEGIN_OBJECT) throw FichierInvalide()
            r.objet { nom ->
                if (nom == "semanticSegments") {
                    trouve = true
                    r.tableau { segment(r, depuis, zone, visites, deplacements, points) }
                } else r.skipValue()
            }
        } catch (e: IllegalStateException) {
            throw FichierInvalide()
        } catch (e: android.util.MalformedJsonException) {
            throw FichierInvalide()
        } catch (e: EOFException) {
            throw FichierInvalide()
        }
        if (!trouve) throw FichierInvalide()
        return HistoriqueMaps.Brut(visites, deplacements, points)
    }

    private fun segment(
        r: JsonReader, depuis: LocalDate, zone: ZoneId,
        visites: MutableList<HistoriqueMaps.Visite>,
        deplacements: MutableList<HistoriqueMaps.Deplacement>,
        points: MutableList<HistoriqueMaps.Point>,
    ) {
        var debut: LocalDateTime? = null
        var fin: LocalDateTime? = null
        var visite = false
        var niveau = 0
        var lieu: Coord? = null
        var semantique = ""
        var activite = false
        var type = ""
        var distance = 0.0
        val trace = ArrayList<HistoriqueMaps.Point>()
        r.objet { nom ->
            when (nom) {
                "startTime" -> debut = date(r.texte(), zone)
                "endTime" -> fin = date(r.texte(), zone)
                "visit" -> {
                    visite = true
                    r.objet { n ->
                        when (n) {
                            "hierarchyLevel" -> niveau = r.texte().toDoubleOrNull()?.toInt() ?: 0
                            "topCandidate" -> r.objet { c ->
                                when (c) {
                                    "semanticType" -> semantique = r.texte()
                                    "placeLocation" -> lieu = r.position()
                                    else -> r.skipValue()
                                }
                            }
                            else -> r.skipValue()
                        }
                    }
                }
                "activity" -> {
                    activite = true
                    r.objet { n ->
                        when (n) {
                            "distanceMeters" -> distance = r.texte().toDoubleOrNull() ?: 0.0
                            "topCandidate" -> r.objet { c -> if (c == "type") type = r.texte() else r.skipValue() }
                            else -> r.skipValue()
                        }
                    }
                }
                "timelinePath" -> r.tableau {
                    var ou: Coord? = null
                    var quand: LocalDateTime? = null
                    r.objet { n ->
                        when (n) {
                            "point" -> ou = r.position()
                            "time" -> quand = date(r.texte(), zone)
                            else -> r.skipValue()
                        }
                    }
                    val o = ou
                    val q = quand
                    if (o != null && q != null && q.toLocalDate() >= depuis) trace += HistoriqueMaps.Point(q, o)
                }
                else -> r.skipValue()
            }
        }
        points += trace
        val a = debut ?: return
        val b = fin ?: return
        if (a.toLocalDate() < depuis || b < a) return
        val l = lieu
        // Niveau 0 = le lieu lui-même ; les niveaux suivants sont des lieux à l'intérieur (doublons).
        if (visite && niveau == 0 && l != null) visites += HistoriqueMaps.Visite(a, b, l, semantique.uppercase() in DOMICILE)
        if (activite && type.uppercase() !in HORS_ROUTE) deplacements += HistoriqueMaps.Deplacement(a, b, distance.toInt())
    }

    private fun date(s: String, zone: ZoneId): LocalDateTime? =
        try { OffsetDateTime.parse(s).atZoneSameInstant(zone).toLocalDateTime() } catch (e: Exception) { null }

    // ---------- Petits outils JSON (une valeur absente ou d'un autre type est ignorée) ----------

    private inline fun JsonReader.objet(champ: (String) -> Unit) {
        if (peek() != JsonToken.BEGIN_OBJECT) { skipValue(); return }
        beginObject()
        while (hasNext()) champ(nextName())
        endObject()
    }

    private inline fun JsonReader.tableau(element: () -> Unit) {
        if (peek() != JsonToken.BEGIN_ARRAY) { skipValue(); return }
        beginArray()
        while (hasNext()) element()
        endArray()
    }

    private fun JsonReader.texte(): String = when (peek()) {
        JsonToken.STRING, JsonToken.NUMBER -> nextString()
        else -> { skipValue(); "" }
    }

    /** {"latLng": "48.85°, 2.35°"} ou directement "48.85°, 2.35°". */
    private fun JsonReader.position(): Coord? {
        var s = ""
        if (peek() == JsonToken.BEGIN_OBJECT) objet { n -> if (n == "latLng") s = texte() else skipValue() } else s = texte()
        val n = NOMBRE.findAll(s).map { it.value.toDouble() }.toList()
        return if (n.size == 2) Coord(n[0], n[1]) else null
    }
}
