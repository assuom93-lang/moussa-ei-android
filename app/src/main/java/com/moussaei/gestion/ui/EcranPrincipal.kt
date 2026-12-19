package com.moussaei.gestion.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moussaei.gestion.core.Gestion
import com.moussaei.gestion.data.Repository

/** Les parties de l'appli, ouvertes depuis les tuiles de l'accueil. */
enum class Ecran(val icone: String, val titre: String, val avecRecherche: Boolean) {
    TRAJET("🗺️", "Trajet", false),
    CHANTIERS("🏗️", "Livraison chantiers", true),
    FOURNISSEURS("📦", "Fournisseurs", true),
    PALETTES("🪵", "Palettes", true),
    CAMION("🚚", "Chargement camion", true),
    HEURES("⏰", "Heures", false),
    HISTORIQUE("📂", "Historique", true),
    LEXIQUE("📖", "Lexique des agences", true),
    MATERIEL("🧱", "Matériel", true),
    BON("📄", "Lire un bon", false),
    MES_TRAJETS("📚", "Mes trajets", false),
    RECUPERATIONS("📍", "Où j'ai récupéré", true),
    REGLAGES("⚙️", "Réglages", false),
    ;

    /** Sections réunies sous une seule tuile de l'accueil, avec un onglet chacune (la première s'ouvre). */
    val onglets: List<Ecran> get() = GROUPES.firstOrNull { this in it } ?: emptyList()

    companion object {
        private val GROUPES by lazy { listOf(listOf(MATERIEL, BON), listOf(PALETTES, LEXIQUE, HISTORIQUE)) }
    }
}

@Composable
fun EcranPrincipal(repo: Repository, ecranDemande: Ecran?, onEcranConsomme: () -> Unit) {
    val data by repo.data.collectAsState()
    var ecran by rememberSaveable { mutableStateOf<Ecran?>(null) } // null = accueil
    var recherche by rememberSaveable { mutableStateOf("") }

    // En changeant d'onglet, chaque section garde où elle en était (un bon déjà lu, par exemple).
    val etats = rememberSaveableStateHolder()

    fun ouvrir(e: Ecran?, q: String = "") {
        val avant = ecran
        if (avant != null && avant != e && (e == null || e !in avant.onglets)) (avant.onglets + avant).forEach { etats.removeState(it.name) }
        ecran = e; recherche = q
    }

    LaunchedEffect(ecranDemande) {
        if (ecranDemande != null) { ouvrir(ecranDemande); onEcranConsomme() }
    }
    BackHandler(enabled = ecran != null) { ouvrir(null) }
    // Bon reçu par « Partager » : on ouvre directement « Lire un bon ».
    LaunchedEffect(BonEntrant.enAttente) { if (BonEntrant.enAttente) ouvrir(Ecran.BON) }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .imePadding(),
    ) {
        // En-tête bleu
        Row(
            Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.primary)
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val e = ecran
            if (e == null) {
                Column(Modifier.weight(1f).padding(start = 8.dp)) {
                    Text("Firodi", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 22.sp)
                    if (data.reglages.entreprise.isNotBlank() && !Gestion.memeEnseigne(data.reglages.entreprise, "Firodi")) {
                        Text(data.reglages.entreprise, color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp)
                    }
                }
                BoutonEntete("⚙️") { ouvrir(Ecran.REGLAGES) }
            } else {
                BoutonEntete("←") { ouvrir(null) }
                Text(e.icone + " " + e.titre, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.weight(1f).padding(start = 6.dp))
                if (e != Ecran.TRAJET) BoutonEntete("🗺️") { ouvrir(Ecran.TRAJET) }
            }
        }

        val e = ecran
        if (e != null && e.onglets.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                e.onglets.forEach { o ->
                    BoutonPetit(o.icone + " " + if (o == Ecran.LEXIQUE) "Agences" else o.titre, if (o == e) Couleurs.Bleu else Couleurs.Gris, Modifier.weight(1f)) { if (o != e) ouvrir(o) }
                }
            }
        }
        if (e != null && e.avecRecherche) {
            OutlinedTextField(
                value = recherche,
                onValueChange = { recherche = it },
                placeholder = { Text("🔍 Rechercher…") },
                singleLine = true,
                trailingIcon = if (recherche.isNotEmpty()) ({
                    Text("✕", modifier = Modifier.clickable { recherche = "" }.padding(8.dp))
                }) else null,
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                    focusedContainerColor = MaterialTheme.colorScheme.surface,
                ),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }

        Column(Modifier.weight(1f).navigationBarsPadding()) {
            etats.SaveableStateProvider(e?.name ?: "ACCUEIL") { when (e) {
                null -> EcranAccueil(data, repo, onOuvrir = { ec, q -> ouvrir(ec, q) })
                Ecran.TRAJET -> EcranTrajet(data, repo)
                Ecran.CHANTIERS -> EcranChantiers(data, repo, recherche)
                Ecran.FOURNISSEURS -> EcranFournisseurs(data, repo, recherche)
                Ecran.PALETTES -> EcranPalettes(data, repo, recherche)
                Ecran.CAMION -> EcranCamion(data, repo, recherche)
                Ecran.HEURES -> EcranHeures(data, repo)
                Ecran.HISTORIQUE -> EcranArchives(data, repo, recherche)
                Ecran.LEXIQUE -> EcranLexique(data, repo, recherche)
                Ecran.MATERIEL -> EcranMateriel(data, repo, recherche)
                Ecran.BON -> EcranBon(data, repo)
                Ecran.MES_TRAJETS -> EcranMesTrajets(data, repo) { ouvrir(Ecran.TRAJET) }
                Ecran.RECUPERATIONS -> EcranOuRecupere(data, repo, recherche)
                Ecran.REGLAGES -> EcranReglages(data, repo)
            } }
        }
    }
}

@Composable
private fun BoutonEntete(texte: String, onClick: () -> Unit) {
    Text(
        texte,
        color = Color.White,
        fontSize = 22.sp,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White.copy(alpha = 0.18f))
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 4.dp),
    )
}
