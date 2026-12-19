package com.moussaei.gestion

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Appli de test : dépose des données au format v4.1 (sans réglages) avant le démarrage. */
class AppDeTest : MoussaApp() {
    override fun onCreate() {
        File(filesDir, "donnees.csv").writeText(DONNEES_V41)
        super.onCreate()
    }

    companion object {
        val DONNEES_V41 = listOf(
            "## CHANTIERS",
            "id,nom,surnom,adresse,chef,tel,notes,statut,materiels",
            "_c00000001,Chantier A,Surnom,\"1 Rue Exemple, 75001 Paris\",Chef A,0600000001,\"Note sur\ndeux lignes\",en_cours,_m00000001",
            "_c00000002,Chantier B,,\"2 Rue Exemple, 93200 Saint-Denis\",Chef B,0600000002,,termine,",
            "",
            "## FOURNISSEURS",
            "id,nom,adresse",
            "_f00000001,Points P (P.P) Aubervilliers,\"Face au, 29 Quai Lucien Lefranc, 93300 Aubervilliers\"",
            "_f00000002,Raboni,Courneuve",
            "_f00000003,Loxam stade de France ,Aubervilliers",
            "_f00000004,Dépôt ,\"76 Rue Test, 93700 Drancy\"",
            "_f00000005,Kiloutou Saint-Denis (Stade de France),41 Boulevard Anatole France",
            "",
            "## ARCHIVES",
            "id,nom,fournisseur,chantier,dateLivraison",
            "_a00000001,Chaise,Dépôt,Chantier A,07/05/2026",
            "",
            "## PALETTES",
            "id,nom,fournisseurId,note",
            "_p00000001,SLM,_f00000002,",
            "_p00000002,Palette verte,_f00000001,Angle vert",
            "",
            "## HEURES",
            "date,debut,fin,cp,note",
            "2026-10-30,06:30,16:00,0,",
            "",
            "## MATERIELS",
            "id,nom,fournisseurId,notes,recupere,dateRecupere,emplacement",
            "_m00000001,Rubalise,_f00000004,,0,,",
            "",
            "## TRAJET",
            "id,type,ref,nom,adresse",
            "_t00000001,chantier,_c00000001,Chantier A,\"1 Rue Exemple, 75001 Paris\"",
        ).joinToString("\n")
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = AppDeTest::class, qualifiers = "w400dp-h900dp-xxhdpi")
class DemarrageTest {

    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private fun ouvrirTuile(titre: String) {
        compose.onAllNodesWithText(titre)[0].performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun retour() {
        compose.onNodeWithText("←").performClick()
        compose.waitForIdle()
    }

    @Test
    fun chaqueEcranSOuvreSansPlanter() {
        compose.onNodeWithText("Firodi").assertExists()
        // Migration faite : enseignes devinées, aucune agence ajoutée aux fournisseurs (v4.3).
        val repo = MoussaApp.instance.repo
        val d = repo.donnees
        check(d.reglages.version >= com.moussaei.gestion.core.VERSION_DONNEES) { "migration non faite" }
        check(d.fournisseurs.size == 5) { "fournisseurs : ${d.fournisseurs.size}" }
        check(d.fournisseurs.first { it.id == "_f00000001" }.enseigne == "Point P") { "enseigne non devinée" }
        check(com.moussaei.gestion.core.Gestion.lexique(d, repo.catalogue).size > 100) { "lexique vide" }
        check(d.reglages.depot == "76 Rue Test, 93700 Drancy") { "dépôt : ${d.reglages.depot}" }

        check(d.produits.any { it.nom == "Chaise" } && d.produits.any { it.nom == "Rubalise" }) { "catalogue matériel : ${d.produits.map { it.nom }}" }

        for (t in listOf("Chargement camion", "Trajet", "Livraison chantiers", "Fournisseurs", "Matériel et bons", "Palettes, agences, historique", "Mes trajets", "Où j'ai récupéré", "Heures")) {
            ouvrirTuile(t)
            retour()
        }
        // Réglages
        compose.onNodeWithText("⚙️").performClick(); compose.waitForIdle(); retour()

        // Onglets : agences et historique, puis le bon.
        ouvrirTuile("Palettes, agences, historique")
        compose.onNodeWithText("📖 Agences").performClick(); compose.waitForIdle()
        compose.onAllNodesWithText("Point P", substring = true)[0].assertExists()
        compose.onNodeWithText("📂 Historique").performClick(); compose.waitForIdle()
        compose.onNodeWithText("Chaise").assertExists()
        retour()
        ouvrirTuile("Matériel et bons")
        compose.onNodeWithText("📄 Lire un bon").performClick(); compose.waitForIdle()
        compose.onNodeWithText("📋 Coller un texte (WhatsApp, SMS…)").assertExists()
        retour()

        // Palettes : toucher l'enseigne → ses agences (fournisseurs + lexique)
        ouvrirTuile("Palettes, agences, historique")
        compose.onNodeWithText("🪵 Palette verte").assertExists()
        compose.onNodeWithText("🏬 Point P").performScrollTo().performClick(); compose.waitForIdle()
        compose.onAllNodesWithText("✕")[0].performClick(); compose.waitForIdle()
        retour()

        // Palettes → « J'ai récupéré des palettes »
        ouvrirTuile("Palettes, agences, historique")
        compose.onNodeWithText("↩ J'ai récupéré des palettes à rendre").performScrollTo().performClick(); compose.waitForIdle()
        compose.onAllNodesWithText("✕")[0].performClick(); compose.waitForIdle()
        retour()

        // Bon partagé (texte WhatsApp) → l'écran « Lire un bon » s'ouvre et conseille
        compose.runOnUiThread { com.moussaei.gestion.ui.BonEntrant.texte = "Bon de commande\n- Coude PVC 100 x4\n- Sac ciment x5\n- Chaise" }
        compose.waitForIdle()
        compose.onAllNodesWithText("Où aller")[0].assertExists()
        compose.onAllNodesWithText("Chaise")[0].assertExists()
        // Aller voir le matériel puis revenir : le bon est toujours là.
        compose.onNodeWithText("🧱 Matériel").performClick(); compose.waitForIdle()
        compose.onNodeWithText("📄 Lire un bon").performClick(); compose.waitForIdle()
        compose.onAllNodesWithText("Où aller")[0].assertExists()
        retour()

        // Chargement rangé par fournisseur : tout chargé → à noter dans « Où j'ai récupéré ».
        ouvrirTuile("Chargement camion")
        compose.onAllNodesWithText("🏬 Dépôt : 1 à charger")[0].assertExists()
        compose.onAllNodesWithText("✅ Tout chargé")[0].performClick(); compose.waitForIdle()
        compose.onAllNodesWithText("Chargé")[0].performClick(); compose.waitForIdle()
        check(repo.donnees.materiels.single().recupere) { "tout chargé sans effet" }
        retour()
        // Section « Où j'ai récupéré » de l'accueil.
        compose.onNodeWithText("1 matériel à noter").assertExists()
        ouvrirTuile("Où j'ai récupéré")
        compose.onNodeWithText("📍 Dépôt").performClick(); compose.waitForIdle()
        compose.onNodeWithText("📍 Dépôt · 1 fois").assertExists()
        check(repo.donnees.recuperations.single().adresse == "76 Rue Test, 93700 Drancy") { "récupération : ${repo.donnees.recuperations}" }
        retour()

        // Section « Mes trajets » de l'accueil : l'écran d'import Google Maps s'ouvre.
        ouvrirTuile("Mes trajets")
        compose.onNodeWithText("📍 Importer l'historique Google Maps").performScrollTo().performClick(); compose.waitForIdle()
        compose.onNodeWithText("📥 Choisir Timeline.json").assertExists()
        compose.onNodeWithText("✕").performClick(); compose.waitForIdle()
        retour()

        // « Mes trajets » s'ouvre aussi en fenêtre depuis l'écran Trajet (le premier ✕ est celui de l'arrêt).
        ouvrirTuile("Trajet")
        compose.onAllNodesWithText("📚 Mes trajets", substring = true)[0].performScrollTo().performClick(); compose.waitForIdle()
        compose.onAllNodesWithText("✕")[1].performClick(); compose.waitForIdle()
        check(repo.donnees.trajet.size == 1) { "arrêt supprimé par erreur" }
        retour()

        // Heures : un jour estimé d'après Maps se valide d'un bouton.
        val jour = com.moussaei.gestion.core.Heures.jourOuvre(java.time.LocalDate.now())
        compose.runOnUiThread {
            repo.update { x -> x.copy(heures = mapOf(jour.toString() to com.moussaei.gestion.core.Heure("06:44", "16:22", estime = true))) }
        }
        ouvrirTuile("Heures")
        compose.onNodeWithText("📍 Estimé Maps").assertExists()
        compose.onNodeWithText("✅ C'est bon").performScrollTo().performClick(); compose.waitForIdle()
        check(repo.donnees.heures[jour.toString()]?.estime == false) { "jour non validé" }
        compose.onNodeWithText("✅ Rempli").assertExists()
        retour()

        // Matériel : fiche produit
        ouvrirTuile("Matériel et bons")
        compose.onAllNodesWithText("Rubalise")[0].performScrollTo().performClick(); compose.waitForIdle()
        compose.onAllNodesWithText("✕")[0].performClick(); compose.waitForIdle()
        retour()

        // Trajet : chantier déjà dans le trajet, retour au dépôt
        ouvrirTuile("Trajet")
        compose.onAllNodesWithText("🏁 Retour au dépôt")[0].assertExists()
        compose.onAllNodesWithText("🕐 Départ", substring = true)[0].assertExists()
        // Deux arrêts sans position : rien à gagner, l'appli le dit sans changer l'ordre.
        compose.runOnUiThread { repo.update { com.moussaei.gestion.core.Gestion.ajouterAuTrajet(it, "libre", "", "Autre", "5 rue Libre, 75001 Paris").first } }
        compose.waitForIdle()
        compose.onNodeWithText("🔀 Ranger mes arrêts").performScrollTo().performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("👍 Ton ordre est déjà bon").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("OK").performClick(); compose.waitForIdle()
        check(repo.donnees.trajet.size == 2 && repo.donnees.trajet[1].nom == "Autre") { "trajet : ${repo.donnees.trajet}" }
        retour()

        // Plus de 60 trajets : les plus anciens s'affichent avec le bouton.
        val debut = java.time.LocalDate.of(2026, 1, 1)
        compose.runOnUiThread {
            repo.update { x ->
                x.copy(trajetsEnregistres = (0L until 61L).map { i -> com.moussaei.gestion.core.TrajetEnregistre("_x$i", debut.plusDays(i).toString(), nom = "Trajet n° $i") })
            }
        }
        ouvrirTuile("Mes trajets")
        check(compose.onAllNodesWithText("🗺️ Trajet n° 0").fetchSemanticsNodes().isEmpty())
        compose.onNodeWithText("⬇️ Voir les trajets plus anciens (1)").performScrollTo().performClick(); compose.waitForIdle()
        compose.onNodeWithText("🗺️ Trajet n° 0").assertExists()
        retour()
    }
}
