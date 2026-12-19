package com.moussaei.gestion

import com.moussaei.gestion.core.ARRET_CHANTIER
import com.moussaei.gestion.core.ARRET_DEPOT
import com.moussaei.gestion.core.ARRET_LIBRE
import com.moussaei.gestion.core.AppData
import com.moussaei.gestion.core.ArretTrajet
import com.moussaei.gestion.core.Chantier
import com.moussaei.gestion.core.Coord
import com.moussaei.gestion.core.Csv
import com.moussaei.gestion.core.Fournisseur
import com.moussaei.gestion.core.Gestion
import com.moussaei.gestion.core.Reglages
import com.moussaei.gestion.core.SOURCE_MAPS
import com.moussaei.gestion.core.TempsReels
import com.moussaei.gestion.core.Tournee
import com.moussaei.gestion.core.TrajetEnregistre
import com.moussaei.gestion.core.Trajets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class TourneeTest {

    private val depot = "76 Rue Test, 93700 Drancy"
    private val base = Trajets.memoriserGeocode(AppData(reglages = Reglages(depot = depot)), depot, Coord(48.90, 2.40))

    /** Arrêts libres posés sur la carte : nom → position. */
    private fun avec(d: AppData, vararg lieux: Pair<String, Coord>): AppData = lieux.fold(d) { acc, (nom, c) ->
        val adresse = "1 rue $nom, 75001 Paris"
        Trajets.memoriserGeocode(Gestion.ajouterAuTrajet(acc, ARRET_LIBRE, "", nom, adresse).first, adresse, c)
    }

    private fun ranger(d: AppData) = Tournee.ranger(d, d.trajet, "", depot, 7 * 60)
    private fun noms(l: List<ArretTrajet>) = l.map { it.nom }

    /** Le long d'une route vers l'est : A (près), B, C (loin). */
    private val enZigzag = avec(base, "C" to Coord(48.90, 2.70), "A" to Coord(48.90, 2.50), "B" to Coord(48.90, 2.60))

    @Test
    fun ordreLePlusCourt() {
        val r = ranger(enZigzag)!!
        assertTrue(r.gain > 0)
        assertTrue(noms(r.ordre) in listOf(listOf("A", "B", "C"), listOf("C", "B", "A"), listOf("A", "C", "B"), listOf("B", "C", "A")))
        val d = Tournee.ordonner(enZigzag, r.ordre.map { it.id })
        assertEquals(noms(r.ordre), noms(d.trajet))
        assertEquals(0, ranger(d)!!.gain)
    }

    @Test
    fun arretsBloques() {
        val b = enZigzag.trajet.first { it.nom == "B" }.id
        // B bloqué en 3e position : il y reste.
        val d = Tournee.basculerBlocage(enZigzag, b)
        assertEquals("B", noms(ranger(d)!!.ordre)[2])
        assertEquals(d.trajet, Csv.import(Csv.export(d))!!.data.trajet)
        assertTrue(Trajets.enregistrer(d, java.time.LocalDate.of(2026, 12, 18), "07:00").first.trajetsEnregistres[0].arrets.none { it.bloque })
    }

    @Test
    fun fournisseurAvantChantier() {
        var d = base.copy(
            chantiers = listOf(Chantier("_c", "Chantier", adresse = "2 rue Proche, 93000 Bobigny")),
            fournisseurs = listOf(Fournisseur("_f", "Point P Loin", "3 rue Loin, 77000 Melun", "Point P")),
        )
        d = Trajets.memoriserGeocode(d, "2 rue Proche, 93000 Bobigny", Coord(48.90, 2.45))
        d = Trajets.memoriserGeocode(d, "3 rue Loin, 77000 Melun", Coord(48.90, 2.70))
        d = Gestion.ajouterMateriel(d, "Sable 0/2", "_f", "", "_c").first
        d = Gestion.ajouterChantierAuTrajet(d, d.chantiers[0]).first
        d = Gestion.ajouterFournisseurAuTrajet(d, d.fournisseurs[0]).first
        assertEquals("Sable 0/2", Tournee.problemes(d, d.trajet).single().materiel)
        assertEquals(listOf("Point P Loin", "Chantier"), noms(ranger(d)!!.ordre))
        // Chantier bloqué en premier : impossible.
        assertNull(ranger(Tournee.basculerBlocage(d, d.trajet[0].id)))
        // Déjà chargé : plus de contrainte.
        val charge = Gestion.basculerCharge(d, d.materiels[0].id, java.time.LocalDate.of(2026, 12, 18))
        assertTrue(Tournee.problemes(charge, charge.trajet).isEmpty())
    }

    @Test
    fun grandesTournees() {
        val alea = Random(7)
        fun tournee(n: Int) = avec(base, *(1..n).map { "S$it" to Coord(48.7 + alea.nextDouble() * 0.4, 2.1 + alea.nextDouble() * 0.6) }.toTypedArray())
        for (n in listOf(9, 14, 20)) {
            val t0 = System.currentTimeMillis()
            val d = tournee(n)
            val r = ranger(d)!!
            assertEquals(d.trajet.map { it.id }.toSet(), r.ordre.map { it.id }.toSet())
            assertTrue("$n arrêts : ${r.avant} -> ${r.apres}", r.apres < r.avant * 0.8)
            assertTrue("trop lent", System.currentTimeMillis() - t0 < 20_000)
            println("$n arrêts : ${r.avant} -> ${r.apres} min en ${System.currentTimeMillis() - t0} ms")
        }
    }

    @Test
    fun vitesseEtMomentDeLaJournee() {
        fun arret(type: String, nom: String, adresse: String, de: String, a: String) = ArretTrajet("_" + nom + de, type, if (type == ARRET_CHANTIER) nom else "", nom, adresse, de, a)
        // 12 jours : dépôt → A 60 min le matin, A → dépôt 30 min l'après-midi ; A à environ 14,6 km.
        var d = base.copy(chantiers = listOf(Chantier("A", "A", adresse = "1 rue A, 75001 Paris")))
        d = Trajets.memoriserGeocode(d, "1 rue A, 75001 Paris", Coord(48.90, 2.60))
        d = d.copy(
            trajetsEnregistres = (1..12).map { j ->
                TrajetEnregistre(
                    "_t$j", "2026-11-%02d".format(j), arrets = listOf(
                        arret(ARRET_DEPOT, "Dépôt", depot, "06:20", "06:40"), arret(ARRET_CHANTIER, "A", "1 rue A, 75001 Paris", "07:40", "14:00"), arret(ARRET_DEPOT, "Dépôt", depot, "14:30", "15:00"),
                    ), dureeS = 5400, troncons = listOf(3600, 1800), source = SOURCE_MAPS, heureFin = "15:00",
                )
            },
        )
        val m = TempsReels.modele(d)
        val a = m.lieu(ArretTrajet("", ARRET_CHANTIER, "A", "A", "1 rue A, 75001 Paris"))
        val dep = m.lieu(ArretTrajet("", ARRET_DEPOT, "", "", depot))
        assertEquals(TempsReels.Route(60, 12), m.habituel(dep, a, 7 * 60))
        assertEquals(TempsReels.Route(30, 12), m.habituel(dep, a, 15 * 60))
        assertEquals(6 * 60 + 40, m.depart)
        // Route jamais faite : plus loin = plus long.
        val loin = m.lieu(ArretTrajet("", ARRET_LIBRE, "", "", "48.90, 2.90"))
        val pres = m.lieu(ArretTrajet("", ARRET_LIBRE, "", "", "48.90, 2.50"))
        assertTrue(m.estime(dep, loin) > m.estime(dep, pres))
        assertTrue(TempsReels.modele(d) === m) // appris une seule fois
    }
}
