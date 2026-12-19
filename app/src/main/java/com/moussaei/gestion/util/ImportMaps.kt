package com.moussaei.gestion.util

import android.content.Context
import android.location.Geocoder
import android.net.Uri
import com.moussaei.gestion.core.HistoriqueMaps
import com.moussaei.gestion.core.Trajets
import com.moussaei.gestion.data.Repository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Locale

/** Import de l'historique Google Maps : lecture du fichier, placement des adresses, création des trajets réels. */
object ImportMaps {

    class Erreur(message: String) : Exception(message)

    data class Resultat(val bilan: HistoriqueMaps.Bilan, val adressesIntrouvables: List<String>, val heuresRemplies: Int)

    suspend fun importer(ctx: Context, repo: Repository, uri: Uri, depuis: LocalDate, etape: (String) -> Unit): Resultat = withContext(Dispatchers.IO) {
        etape("Lecture du fichier…")
        val brut = try {
            ctx.contentResolver.openInputStream(uri)?.use { LectureTimeline.lire(it, depuis) }
        } catch (e: IOException) { null } catch (e: SecurityException) { null } ?: throw Erreur("Fichier illisible.")
        if (brut.visites.isEmpty()) throw Erreur("Aucun déplacement dans ce fichier sur cette période.")

        val geocoder = Geocoder(ctx, Locale.FRANCE)
        val introuvables = try {
            Positions.placer(ctx, repo, HistoriqueMaps.adressesAPlacer(repo.donnees)) { i, n -> etape("Placement de tes adresses $i/$n…") }
        } catch (e: IOException) {
            throw Erreur("Pas de connexion internet : il en faut une pour placer tes chantiers et fournisseurs.")
        }

        etape("Création des trajets…")
        lateinit var bilan: HistoriqueMaps.Bilan
        var heuresRemplies = 0
        repo.update { d ->
            bilan = HistoriqueMaps.importer(d, brut, depuis)
            HistoriqueMaps.remplirHeures(bilan.data, LocalDateTime.now()).also { x -> heuresRemplies = x.heures.count { (k, h) -> h.estime && d.heures[k]?.estime != true } }
        }

        // Adresse des arrêts non reconnus : du confort, on s'arrête sans bruit si le réseau manque.
        val inconnus = HistoriqueMaps.positionsSansAdresse(repo.donnees).take(MAX_INCONNUS)
        val trouvees = HashMap<String, String>()
        try {
            inconnus.forEachIndexed { i, position ->
                ensureActive()
                etape("Adresse des autres arrêts ${i + 1}/${inconnus.size}…")
                val c = Trajets.coordonneesDirectes(position) ?: return@forEachIndexed
                @Suppress("DEPRECATION")
                val ligne = geocoder.getFromLocation(c.lat, c.lon, 1)?.firstOrNull()?.getAddressLine(0)
                if (!ligne.isNullOrBlank()) trouvees[position] = ligne.removeSuffix(", France")
            }
        } catch (e: IOException) { /* l'arrêt garde sa position GPS */ }
        if (trouvees.isNotEmpty()) repo.update { HistoriqueMaps.nommer(it, trouvees) }
        Resultat(bilan, introuvables, heuresRemplies)
    }

    private const val MAX_INCONNUS = 100
}
