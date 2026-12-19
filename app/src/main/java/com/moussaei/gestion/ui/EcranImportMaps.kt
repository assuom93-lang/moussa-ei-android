package com.moussaei.gestion.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import com.moussaei.gestion.core.AppData
import com.moussaei.gestion.data.Repository
import com.moussaei.gestion.util.Actions
import com.moussaei.gestion.util.ImportMaps
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.LocalDate

private val PERIODES = listOf(7 to "7 derniers jours", 30 to "30 derniers jours", 90 to "3 derniers mois", 365 to "12 derniers mois")

private fun jours(n: Int, texte: String): String = "$n jour" + (if (n > 1) "s " else " ") + texte

/** Import du fichier « Vos trajets » de Google Maps. */
@Composable
fun ImportHistoriqueMaps(data: AppData, repo: Repository, onFermer: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var periode by rememberSaveable { mutableStateOf(30) }
    var choixPeriode by rememberSaveable { mutableStateOf(false) }
    var enCours by remember { mutableStateOf("") }
    var erreur by remember { mutableStateOf("") }
    var resultat by remember { mutableStateOf<ImportMaps.Resultat?>(null) }

    val fichier = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && enCours.isBlank()) {
            enCours = "Lecture du fichier…"; erreur = ""; resultat = null
            scope.launch {
                try {
                    resultat = ImportMaps.importer(ctx, repo, uri, LocalDate.now().minusDays(periode.toLong())) { enCours = it }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    erreur = e.message ?: "Import impossible"
                } finally {
                    enCours = ""
                }
            }
        }
    }

    FenetrePleine("📍 Historique Google Maps", onFermer) {
        Ligne("Ajoute tes trajets réels : arrêts avec leurs heures, kilomètres et temps de route de chaque jour travaillé.")
        if (data.reglages.depot.isBlank()) Note("Indique d'abord l'adresse du dépôt dans ⚙️ Réglages : c'est elle qui marque le début et la fin de ta journée.")

        Carte {
            Text("1. Crée le fichier sur ton téléphone", fontWeight = FontWeight.Bold)
            Ligne("Localisation > Services de localisation > Vos trajets > Exporter les données. Enregistre le fichier Timeline.json dans Téléchargements.")
            BoutonPetit("⚙️ Ouvrir les réglages de localisation", Couleurs.Gris) { Actions.reglagesLocalisation(ctx) }
        }
        Carte {
            Text("2. Importe-le ici", fontWeight = FontWeight.Bold)
            ChampChoix("Période", PERIODES.first { it.first == periode }.second) { choixPeriode = true }
            if (enCours.isNotBlank()) Ligne("⏳ $enCours")
            else BoutonPlein("📥 Choisir Timeline.json", Couleurs.Vert) { fichier.launch(arrayOf("*/*")) }
            if (erreur.isNotBlank()) Ligne("❌ $erreur", Couleurs.RougeFonce)
        }

        resultat?.let { r ->
            val b = r.bilan
            Carte(lisere = if (b.ajoutes + b.misAJour > 0) Couleurs.Vert else Couleurs.Orange) {
                Text(if (b.ajoutes + b.misAJour > 0) "✅ Import terminé" else "Rien de nouveau", fontWeight = FontWeight.Bold)
                if (b.ajoutes > 0) Ligne(jours(b.ajoutes, if (b.ajoutes > 1) "ajoutés" else "ajouté"))
                if (b.misAJour > 0) Ligne(jours(b.misAJour, if (b.misAJour > 1) "complétés" else "complété"))
                if (r.heuresRemplies > 0) Ligne("⏰ " + jours(r.heuresRemplies, if (r.heuresRemplies > 1) "remplis" else "rempli") + " dans Heures, à vérifier")
                if (b.dejaLa > 0) Ligne(jours(b.dejaLa, "déjà dans l'appli"))
                if (b.ignores > 0) Ligne(jours(b.ignores, "sans trajet entre deux lieux de travail reconnus : non " + if (b.ignores > 1) "importés" else "importé"))
                if (r.adressesIntrouvables.isNotEmpty()) {
                    Ligne("Adresses de tes fiches non trouvées, à corriger pour les reconnaître :", Couleurs.OrangeFonce)
                    r.adressesIntrouvables.forEach { Ligne("• $it") }
                }
                BoutonPetit("📚 Voir mes trajets", Couleurs.Bleu) { onFermer() }
            }
        }
        Ligne("Le domicile, les week-ends et les congés ne sont jamais importés. Ton relevé chrono garde toujours la priorité sur le temps de conduite.")
    }

    if (choixPeriode) ChoixDialog(
        "Période à importer", PERIODES.map { Option(it.first.toString(), it.second) },
        onChoix = { periode = it.toInt(); choixPeriode = false }, onFermer = { choixPeriode = false },
    )
}
