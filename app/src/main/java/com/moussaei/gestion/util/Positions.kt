package com.moussaei.gestion.util

import android.content.Context
import android.location.Address
import android.location.Geocoder
import com.moussaei.gestion.core.Coord
import com.moussaei.gestion.core.HistoriqueMaps
import com.moussaei.gestion.core.Trajets
import com.moussaei.gestion.data.Repository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.Collections
import java.util.Locale

/** Position GPS des adresses, avec le service du téléphone (gratuit, sans clé). Chaque réponse est gardée. */
object Positions {

    /** Adresses sans réponse : pas redemandées avant le prochain démarrage. */
    private val sansReponse: MutableSet<String> = Collections.synchronizedSet(HashSet())

    /**
     * Cherche les positions manquantes et les enregistre d'un coup, même si l'écran est fermé en route.
     * Retourne les adresses introuvables. Lève [IOException] sans connexion.
     */
    suspend fun placer(ctx: Context, repo: Repository, adresses: List<String>, etape: (Int, Int) -> Unit): List<String> = withContext(Dispatchers.IO) {
        val manquantes = adresses.filter { HistoriqueMaps.adressePrecise(it) && Trajets.coordonnees(repo.donnees, it) == null }
            .distinctBy { Trajets.cleGeocode(it) }
        val aFaire = manquantes.filter { Trajets.cleGeocode(it) !in sansReponse }
        val trouvees = LinkedHashMap<String, Coord>()
        val geocoder = Geocoder(ctx, Locale.FRANCE)
        try {
            aFaire.forEachIndexed { i, adresse ->
                ensureActive()
                etape(i + 1, aFaire.size)
                val a = chercher(geocoder, adresse)
                if (a != null) trouvees[adresse] = Coord(a.latitude, a.longitude) else sansReponse += Trajets.cleGeocode(adresse)
            }
        } finally {
            if (trouvees.isNotEmpty()) repo.update { d -> trouvees.entries.fold(d) { acc, (adresse, c) -> Trajets.memoriserGeocode(acc, adresse, c) } }
        }
        manquantes.filter { it !in trouvees }
    }

    /** Île-de-France d'abord, puis toute la France. On refuse une réponse « ville seule ». */
    @Suppress("DEPRECATION") // La version sans blocage n'existe qu'à partir d'Android 13 ; ici on est déjà en arrière-plan.
    private fun chercher(g: Geocoder, adresse: String): Address? {
        val ici = g.getFromLocationName(adresse, 1, 48.1, 1.4, 49.3, 3.6)?.firstOrNull()
        val a = ici ?: g.getFromLocationName(adresse, 1)?.firstOrNull()
        return a?.takeIf { it.hasLatitude() && it.hasLongitude() && it.thoroughfare != null }
    }
}
