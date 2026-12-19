package com.moussaei.gestion

import com.moussaei.gestion.core.ARRET_CHANTIER
import com.moussaei.gestion.core.ARRET_DEPOT
import com.moussaei.gestion.core.ARRET_FOURNISSEUR
import com.moussaei.gestion.core.ARRET_LIBRE
import com.moussaei.gestion.core.AppData
import com.moussaei.gestion.core.Chantier
import com.moussaei.gestion.core.Coord
import com.moussaei.gestion.core.Csv
import com.moussaei.gestion.core.Fournisseur
import com.moussaei.gestion.core.Gestion
import com.moussaei.gestion.core.Heure
import com.moussaei.gestion.core.Heures
import com.moussaei.gestion.core.HistoriqueMaps
import com.moussaei.gestion.core.Reglages
import com.moussaei.gestion.core.TempsReels
import com.moussaei.gestion.core.Trajets
import com.moussaei.gestion.util.LectureTimeline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

/** Fichier Timeline.json fictif, au format exporté par Android. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class HistoriqueMapsTest {

    private val paris = ZoneId.of("Europe/Paris")
    private val lundi = LocalDate.of(2026, 11, 2)
    private val depuis = LocalDate.of(2026, 10, 1)

    private val depot = "48.9200000°, 2.4500000°"
    private val chantier = "48.8600000°, 2.3500000°"
    private val fournisseur = "48.9100000°, 2.3800000°"
    private val boulangerie = "48.8800000°, 2.4000000°"
    private val maison = "48.8000000°, 2.6000000°"

    private fun visite(jour: String, de: String, a: String, lieu: String, type: String = "UNKNOWN", niveau: Int = 0, jourFin: String = jour) =
        """{"startTime":"${jour}T$de:00.000+01:00","endTime":"${jourFin}T$a:00.000+01:00","startTimeTimezoneUtcOffsetMinutes":60,
           "visit":{"hierarchyLevel":$niveau,"probability":0.8,"topCandidate":{"placeId":"x","semanticType":"$type","probability":0.5,"placeLocation":{"latLng":"$lieu"}}}}"""

    private fun route(jour: String, de: String, a: String, m: Double, type: String = "IN_PASSENGER_VEHICLE") =
        """{"startTime":"${jour}T$de:00.000+01:00","endTime":"${jour}T$a:00.000+01:00",
           "activity":{"start":{"latLng":"$depot"},"end":{"latLng":"$chantier"},"distanceMeters":$m,"probability":0.9,"topCandidate":{"type":"$type","probability":0.7}}}"""

    private fun fichier(vararg segments: String) =
        """{"semanticSegments":[${segments.joinToString(",")}],"rawSignals":[{"position":{"LatLng":"$depot","accuracyMeters":13}}],"userLocationProfile":{"frequentPlaces":[]}}"""

    private fun journee(j: String = "2026-11-02") = arrayOf(
        visite(j, "05:00", "05:50", maison, "HOME"),
        route(j, "05:50", "06:25", 30000.0),
        visite(j, "06:25", "07:00", depot, "INFERRED_WORK"),
        """{"startTime":"${j}T06:00:00.000+01:00","endTime":"${j}T08:00:00.000+01:00","timelinePath":[
            {"point":"$maison","time":"${j}T05:55:00.000+01:00"},{"point":"48.9000000°, 2.4200000°","time":"${j}T07:10:00.000+01:00"},{"point":"$chantier","time":"${j}T07:39:00.000+01:00"}]}""",
        route(j, "07:00", "07:40", 15000.0),
        visite(j, "07:40", "08:20", "48.8605000°, 2.3505000°"), // 65 m de la fiche
        visite(j, "07:45", "08:00", chantier, niveau = 1), // lieu dans le lieu : ignoré
        visite(j, "08:22", "09:00", chantier), // même arrêt coupé en deux
        route(j, "09:00", "09:20", 5000.0, "IN_BUS"),
        visite(j, "09:20", "09:30", boulangerie),
        route(j, "09:30", "09:35", 300.0, "WALKING"),
        route(j, "09:35", "10:00", 6000.0),
        visite(j, "10:00", "10:30", fournisseur),
        route(j, "10:30", "11:00", 7000.0),
        visite(j, "11:00", "15:30", depot),
        route(j, "15:30", "16:10", 30000.0),
        visite(j, "16:10", "17:00", boulangerie), // après le travail : pas importé
        visite(j, "17:30", "05:00", maison, jourFin = LocalDate.parse(j).plusDays(1).toString()),
    )

    private fun donnees(): AppData {
        var d = AppData(
            chantiers = listOf(Chantier("_c1", "Chantier A", adresse = "1 Rue Exemple, 75001 Paris"), Chantier("_c2", "Chantier B", adresse = "Aubervilliers")),
            fournisseurs = listOf(Fournisseur("_f1", "Raboni", "3 rue C, 93120 La Courneuve"), Fournisseur("_f2", "Dépôt ", "76 Rue Test, 93700 Drancy")),
            reglages = Reglages(depot = "76 Rue Test, 93700 Drancy"),
        )
        d = Trajets.memoriserGeocode(d, "76 Rue Test, 93700 Drancy", Coord(48.92, 2.45))
        d = Trajets.memoriserGeocode(d, "1 Rue Exemple, 75001 Paris", Coord(48.86, 2.35))
        d = Trajets.memoriserGeocode(d, "3 rue C, 93120 La Courneuve", Coord(48.91, 2.38))
        return d
    }

    private fun lire(json: String, depuis: LocalDate = this.depuis) = LectureTimeline.lire(json.byteInputStream(), depuis, paris)

    @Test
    fun journeeReelle() {
        val b = HistoriqueMaps.importer(donnees(), lire(fichier(*journee())), depuis)
        assertEquals(1, b.ajoutes)
        val t = b.data.trajetsEnregistres.single()
        assertEquals(listOf(ARRET_DEPOT, ARRET_CHANTIER, ARRET_LIBRE, ARRET_FOURNISSEUR, ARRET_DEPOT), t.arrets.map { it.type })
        assertEquals("06:25", t.heure)
        assertEquals("15:30", t.heureFin)
        assertEquals("07:40" to "09:00", t.arrets[1].debut to t.arrets[1].fin)
        // Ni le trajet maison → dépôt, ni la marche, ni le soir.
        assertEquals(listOf(40, 20, 25, 30), t.troncons.map { it / 60 })
        assertEquals(33_000, t.distanceM)
        assertEquals(2, Trajets.decoderPolyline(t.geometrie).size)
        assertEquals(115, Trajets.conduite(b.data, lundi))
        // Le relevé chrono garde la priorité.
        assertEquals(100, Trajets.conduite(Gestion.enregistrerHeure(b.data, lundi, Heure("06:30", "16:00", conduiteMin = 100)), lundi))
        // La sauvegarde garde tout.
        assertEquals(b.data.trajetsEnregistres, Csv.import(Csv.export(b.data))!!.data.trajetsEnregistres)
    }

    @Test
    fun leTrajetReelRemplaceLEstimation() {
        val d0 = Gestion.ajouterAuTrajet(donnees(), ARRET_LIBRE, "", "", "5 rue Libre").first
        val (d1, id) = Trajets.enregistrer(d0, lundi, "07:00")
        val d2 = Trajets.enregistrerCalcul(d1, id, 10_000, 3600, "", listOf(3600))
        assertEquals(60, Trajets.conduite(d2, lundi))
        assertEquals(115, Trajets.conduite(HistoriqueMaps.importer(d2, lire(fichier(*journee())), depuis).data, lundi)) // pas 175
    }

    @Test
    fun reimportSansDoublon() {
        val complet = journee()
        val b1 = HistoriqueMaps.importer(donnees(), lire(fichier(*complet.copyOf(14).requireNoNulls())), depuis) // export fait à 11 h
        assertEquals("10:30", b1.data.trajetsEnregistres.single().heureFin)
        val b2 = HistoriqueMaps.importer(b1.data, lire(fichier(*complet)), depuis)
        assertEquals(1, b2.misAJour)
        assertEquals("15:30", b2.data.trajetsEnregistres.single().heureFin)
        val b3 = HistoriqueMaps.importer(b2.data, lire(fichier(*complet)), depuis)
        assertEquals(1, b3.dejaLa)
        assertEquals(b2.data, b3.data)
    }

    @Test
    fun joursNonTravailles() {
        val brut = lire(fichier(*journee("2026-10-31"), *journee("2026-11-03"), visite("2026-11-04", "10:00", "11:00", boulangerie), route("2026-11-04", "11:00", "11:30", 900.0), visite("2026-11-04", "11:30", "12:00", maison)))
        val conge = donnees().copy(heures = mapOf("2026-11-03" to Heure("", "", true)))
        val b = HistoriqueMaps.importer(conge, brut, depuis) // samedi, congé, jour privé
        assertEquals(0, b.ajoutes)
        assertEquals(1, b.ignores)
        assertTrue(b.data.trajetsEnregistres.isEmpty())
        // Période plus courte que le fichier.
        assertTrue(lire(fichier(*journee()), LocalDate.of(2026, 12, 1)).let { it.visites.isEmpty() && it.points.isEmpty() && it.deplacements.isEmpty() })
    }

    @Test
    fun heuresRempliesSiVides() {
        val d = HistoriqueMaps.importer(donnees(), lire(fichier(*journee())), depuis).data
        val demain = lundi.plusDays(1)
        val h = HistoriqueMaps.remplirHeures(d, demain.atTime(8, 0))
        assertEquals(Heure("06:25", "15:30", estime = true), h.heures["2026-11-02"])
        assertEquals(Heures.Etat.ESTIME, Heures.etat(h.heures, lundi, demain))
        assertTrue(Heures.recapMois(h.heures, 2026, 11).contains("06:25 → 15:30 = 8h05 (estimé)"))
        assertEquals(h.heures, Csv.import(Csv.export(h))!!.data.heures)
        assertEquals(h, HistoriqueMaps.remplirHeures(h, demain.atTime(8, 0)))
        // Déjà saisi, validé ou en congé : jamais modifié.
        for (x in listOf(Heure("06:30", "16:00"), Heure("06:25", "15:30"), Heure("", "", true))) {
            val s = Gestion.enregistrerHeure(d, lundi, x)
            assertEquals(s, HistoriqueMaps.remplirHeures(s, demain.atTime(8, 0)))
        }
        // Une note ou un relevé chrono sur un jour sans fin est gardé.
        val note = Gestion.enregistrerHeure(d, lundi, Heure("06:30", "", note = "pluie", conduiteMin = 200))
        assertEquals(Heure("06:25", "15:30", note = "pluie", conduiteMin = 200, estime = true), HistoriqueMaps.remplirHeures(note, demain.atTime(8, 0)).heures["2026-11-02"])
        // Aujourd'hui, ou retour au dépôt non vu : rien d'automatique, mais les horaires sont proposés.
        assertTrue(HistoriqueMaps.remplirHeures(d, lundi.atTime(15, 45)).heures.isEmpty())
        assertEquals(1, HistoriqueMaps.remplirHeures(d, lundi.atTime(17, 0)).heures.size) // le soir même, journée complète
        val t = d.trajetsEnregistres.single()
        val sansRetour = Trajets.retirerArret(d, t.id, t.arrets.last().id)
        assertTrue(HistoriqueMaps.remplirHeures(sansRetour, demain.atTime(8, 0)).heures.isEmpty())
        assertEquals("06:25" to "15:30", HistoriqueMaps.horaires(t))
        // Trajets déjà importés avec la version précédente : remplis à la mise à jour.
        val ancien = d.copy(reglages = d.reglages.copy(version = 44))
        assertEquals(1, Gestion.migrer(ancien, emptyList()).heures.size)
    }

    @Test
    fun tempsDeRouteReels() {
        // Trois jours : dépôt → Chantier A en 40 min ; il faut au moins 2 fois.
        val un = HistoriqueMaps.importer(donnees(), lire(fichier(*journee())), depuis).data
        assertEquals(0, TempsReels.duTrajetEnCours(Gestion.ajouterChantierAuTrajet(un, un.chantiers[0]).first).reelles)
        val trois = HistoriqueMaps.importer(un, lire(fichier(*journee("2026-11-03"), *journee("2026-11-04"))), depuis).data
        var d = Gestion.ajouterChantierAuTrajet(trois, trois.chantiers[0]).first
        d = Gestion.ajouterAuTrajet(d, ARRET_LIBRE, "", "", "99 rue Jamais, 75000 Paris").first
        val e = TempsReels.duTrajetEnCours(d)
        // Dépôt → A connu (40), A → inconnu (30 théorique), inconnu → dépôt (30 théorique).
        assertEquals(listOf(TempsReels.Route(40, 3), null, null), e.troncons.map { it.habituelle })
        assertEquals(100, e.minutes)
        assertEquals(1, e.reelles)
        // Départ habituel du dépôt 07:00, 40 min de route, 80 min sur place d'habitude.
        assertEquals("07:00", TempsReels.hhmm(e.depart))
        assertEquals("07:40" to 80, TempsReels.hhmm(e.troncons[0].arrivee) to e.troncons[0].surPlace)
        assertEquals("06:10", TempsReels.hhmm(TempsReels.duTrajetEnCours(d, 5 * 60 + 30).troncons[0].arrivee))
        // Le calcul poids lourd remplace l'estimation fixe pour les routes jamais faites.
        assertEquals(40 + 10 + 20, TempsReels.estimer(d, d.trajet, "", d.reglages.depot, listOf(9999, 600, 1200)).minutes)
        // Même route au retour : Raboni → dépôt sert pour dépôt → Raboni.
        val r = Gestion.ajouterFournisseurAuTrajet(trois, trois.fournisseurs[0]).first
        assertEquals(listOf(30, 30), TempsReels.duTrajetEnCours(r).troncons.map { it.habituelle?.minutes })
        // Sans dépôt ni départ : pas de plantage.
        assertEquals(45, TempsReels.estimer(AppData(), listOf(d.trajet[0]), "", "").minutes)
    }

    @Test
    fun rappelDuVendredi() {
        val vendredi = LocalDate.of(2026, 12, 18)
        assertEquals(vendredi.atTime(17, 0), HistoriqueMaps.prochainRappel(vendredi.atTime(16, 59)))
        assertEquals(vendredi.plusWeeks(1).atTime(17, 0), HistoriqueMaps.prochainRappel(vendredi.atTime(17, 0)))
        assertEquals(vendredi.plusWeeks(1).atTime(17, 0), HistoriqueMaps.prochainRappel(vendredi.plusDays(1).atTime(9, 0)))
        val d = HistoriqueMaps.importer(donnees(), lire(fichier(*journee())), depuis).data
        assertTrue(HistoriqueMaps.aJour(d, lundi))
        assertFalse(HistoriqueMaps.aJour(d, lundi.plusDays(1)))
    }

    @Test
    fun adresses() {
        assertFalse(HistoriqueMaps.adressePrecise("93300 Aubervilliers"))
        assertTrue(HistoriqueMaps.adressePrecise("Quai de Bercy, 75012 Paris"))
        assertTrue(HistoriqueMaps.adressesAPlacer(donnees()).isEmpty())
        val d = HistoriqueMaps.importer(donnees(), lire(fichier(*journee())), depuis).data
        val position = HistoriqueMaps.positionsSansAdresse(d).single()
        val n = HistoriqueMaps.nommer(d, mapOf(position to "8 rue du Pain, 93000 Bobigny"))
        assertEquals("8 rue du Pain, 93000 Bobigny", n.trajetsEnregistres.single().arrets[2].adresse)
        assertEquals(Coord(48.88, 2.4), Trajets.coordonnees(n, "8 rue du Pain, 93000 Bobigny"))
        assertTrue(HistoriqueMaps.positionsSansAdresse(n).isEmpty())
    }

    @Test
    fun refaireEtModifier() {
        val d = HistoriqueMaps.importer(donnees(), lire(fichier(*journee())), depuis).data
        val t = d.trajetsEnregistres.single()
        assertEquals(3, Trajets.refaire(d, t.id).trajet.size) // sans le dépôt
        val m = Trajets.parId(Trajets.retirerArret(d, t.id, t.arrets[2].id), t.id)!!
        assertEquals(4, m.arrets.size)
        assertEquals(t.dureeS, m.dureeS) // temps mesuré conservé
    }

    @Test
    fun fichierInvalide() {
        for (s in listOf("", "## CHANTIERS\nid,nom", "[]", "{}", "{\"locations\":[]}", fichier(*journee()).take(900))) {
            val e = try { lire(s); null } catch (e: LectureTimeline.FichierInvalide) { e }
            assertTrue("accepté : " + s.take(20), e != null)
        }
        assertNull(lire(fichier("{\"visit\":null}", "{\"startTime\":\"abc\",\"activity\":{}}")).visites.firstOrNull())
    }
}
