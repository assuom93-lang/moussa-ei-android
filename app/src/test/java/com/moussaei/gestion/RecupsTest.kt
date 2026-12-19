package com.moussaei.gestion

import com.moussaei.gestion.core.ARRET_CHANTIER
import com.moussaei.gestion.core.ARRET_LIBRE
import com.moussaei.gestion.core.AppData
import com.moussaei.gestion.core.Coord
import com.moussaei.gestion.core.Csv
import com.moussaei.gestion.core.Fournisseur
import com.moussaei.gestion.core.Gestion
import com.moussaei.gestion.core.Produits
import com.moussaei.gestion.core.Recups
import com.moussaei.gestion.core.Reglages
import com.moussaei.gestion.core.Trajets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class RecupsTest {

    private val jour = LocalDate.of(2026, 12, 18)
    private val depot = "76 Rue Test, 93700 Drancy"
    private val catalogue = Gestion.lireCatalogue(
        "enseigne,nom,adresse\nPoint P,Point P Bobigny,\"1 rue Test, 93000 Bobigny\"\nPoint P,Point P Pantin,\"9 rue Autre, 93500 Pantin\"\n" +
            "Point P,Point P Evry,\"5 rue Loin, 91000 Evry\"\nPUM,PUM Vitry,\"14 Rue D, 94400 Vitry\"\n",
    )

    private fun base() = AppData(
        fournisseurs = listOf(
            Fournisseur("_pp", "Point P Aubervilliers", "29 Quai Lefranc, 93300 Aubervilliers", "Point P"),
            Fournisseur("_dp", "Dépôt", depot),
        ),
        reglages = Reglages(depot = depot),
    )

    /** Comme Repository.update. */
    private fun maj(d: AppData) = Recups.synchroniser(Produits.synchroniser(d))

    private fun avec(d: AppData, vararg articles: Pair<String, String>): AppData =
        articles.fold(d) { acc, (nom, f) -> Gestion.ajouterMateriel(acc, nom, f, "", "").first }

    @Test
    fun chargementParFournisseur() {
        val d = avec(base(), "Rubalise" to "", "Sable 0/2" to "_pp", "Chaise" to "_dp", "Ciment x5" to "_pp")
        val g = Gestion.parEnseigne(d, d.materiels)
        assertEquals(listOf("Dépôt", "Point P", ""), g.map { it.first })
        assertEquals(listOf("Sable 0/2", "Ciment x5"), g[1].second.map { it.nom })
        val c = Gestion.chargerTout(d, g[1].second.map { it.id }.toSet(), jour)
        assertEquals(2, c.materiels.count { it.recupere && it.dateRecupere == "18/12/2026" })
        // Les siennes + le lexique.
        assertEquals(4, Gestion.nbAgences(d, catalogue)["point p"])
        assertEquals(listOf("PUM Vitry"), Gestion.lexique(d, catalogue, "PUM").map { it.nom })
        assertEquals(1, Gestion.agencesDe(Gestion.ajouterAuxFournisseurs(d, catalogue.last()), "PUM").size)
    }

    @Test
    fun questionsEtReponses() {
        var d = maj(avec(base(), "Sable 0/2" to "_pp", "Ciment x5" to "_pp", "Chaise" to "_dp"))
        assertTrue(d.recuperations.isEmpty())
        val (sable, ciment, chaise) = d.materiels.map { it.id }
        d = maj(Gestion.chargerTout(d, setOf(sable, ciment, chaise), jour))
        assertEquals(listOf("Dépôt" to 1, "Point P" to 2), Recups.aCompleter(d, jour).map { it.enseigne to it.recups.size })
        // Chargement annulé : plus de question. Livré : la question reste.
        d = maj(Gestion.basculerCharge(d, ciment, jour))
        d = maj(Gestion.livrer(d, sable, jour))
        val g = Recups.aCompleter(d, jour).first { it.enseigne == "Point P" }
        assertEquals(listOf("Sable 0/2"), g.recups.map { it.nom })
        // Livré sans passer par « Chargé » : la question est posée aussi. Supprimé : non.
        assertEquals(2, Recups.aCompleter(maj(Gestion.livrer(d, ciment, jour)), jour).first { it.enseigne == "Point P" }.recups.size)
        assertEquals(listOf("Point P"), Recups.aCompleter(maj(Gestion.supprimerMateriel(d, chaise)), jour).map { it.enseigne })
        // Une seule adresse possible.
        assertEquals(listOf(depot), Recups.propositions(d, catalogue, Recups.aCompleter(d, jour).first { it.enseigne == "Dépôt" }).map { it.adresse })

        d = maj(Recups.choisir(d, g.recups.map { it.id }.toSet(), "Point P Bobigny", "1 rue Test, 93000 Bobigny"))
        assertEquals("Point P Bobigny", Recups.habitudes(d, "sable 0/2 x3").single().agence)
        assertEquals(d.recuperations, Csv.import(Csv.export(d))!!.data.recuperations)
        assertEquals(1, Recups.recentes(d, jour).size)
        assertEquals(listOf("Sable 0/2" to 1), Recups.parMateriel(d).map { it.first to it.second.single().fois })
        assertTrue(Recups.aCompleter(d, jour.plusDays(20)).isEmpty())
        assertEquals(2, Recups.aCompleter(Recups.corriger(d, g.recups[0].id), jour).size)
        val enAttente = d.recuperations.filter { it.aCompleter }.map { it.id }.toSet()
        assertTrue(Recups.aCompleter(maj(Recups.ignorer(d, enAttente)), jour).isEmpty())
    }

    @Test
    fun propositionsDansLOrdre() {
        var d = maj(avec(base(), "Sable 0/2" to "_pp"))
        d = maj(Gestion.livrer(d, d.materiels[0].id, jour.minusDays(1)))
        d = Recups.choisir(d, setOf(d.recuperations[0].id), "Point P Pantin", "9 rue Autre, 93500 Pantin")
        d = avec(d, "Sable 0/2 x2" to "_pp")
        d = maj(Gestion.chargerTout(d, d.materiels.map { it.id }.toSet(), jour))
        // Positions : dépôt à côté d'Aubervilliers.
        d = Trajets.memoriserGeocode(d, depot, Coord(48.92, 2.45))
        d = Trajets.memoriserGeocode(d, "29 Quai Lefranc, 93300 Aubervilliers", Coord(48.91, 2.38))
        d = Trajets.memoriserGeocode(d, "5 rue Loin, 91000 Evry", Coord(48.62, 2.43))
        // Bobigny est dans le trajet du jour.
        d = Gestion.ajouterAuTrajet(d, ARRET_LIBRE, "", "Arrêt", "1 Rue Test 93000 BOBIGNY").first
        val g = Recups.aCompleter(d, jour).single()
        assertEquals(listOf("Point P Bobigny", "Point P Pantin", "Point P Aubervilliers"), Recups.propositions(d, catalogue, g).map { it.agence })
    }

    @Test
    fun sansFournisseur() {
        var d = maj(avec(base(), "Rubalise" to ""))
        d = maj(Gestion.chargerTout(d, d.materiels.map { it.id }.toSet(), jour))
        val g = Recups.aCompleter(d, jour).single()
        assertEquals("", g.enseigne)
        assertTrue(Recups.propositions(d, catalogue, g).isEmpty())
        d = maj(Recups.changerFournisseur(d, g.recups.map { it.id }.toSet(), "_pp"))
        assertEquals("Point P", Recups.aCompleter(d, jour).single().enseigne)
        assertEquals("_pp", d.materiels[0].fournisseurId)
        assertEquals("_pp", Produits.trouver(d, "Rubalise")!!.fournisseurId)
    }

    @Test
    fun distancesDepuis() {
        val d = base()
        assertEquals(depot, Gestion.referenceDistance(d))
        val t = Gestion.ajouterAuTrajet(d, ARRET_CHANTIER, "", "Chantier", "1 rue Exemple, 75001 Paris").first
        assertEquals("1 rue Exemple, 75001 Paris", Gestion.referenceDistance(t))
    }
}
