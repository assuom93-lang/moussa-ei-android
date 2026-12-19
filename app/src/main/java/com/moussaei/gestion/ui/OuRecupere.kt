package com.moussaei.gestion.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.moussaei.gestion.core.AppData
import com.moussaei.gestion.core.Recup
import com.moussaei.gestion.core.Recups
import com.moussaei.gestion.data.Repository
import com.moussaei.gestion.util.Actions

/** « Où j'ai récupéré » : une carte par jour et fournisseur. Les articles décochés restent à répondre. */
@Composable
fun CarteOuRecupere(data: AppData, repo: Repository, g: Recups.Groupe) {
    val ctx = LocalContext.current
    var exclus by remember(g.date, g.enseigne) { mutableStateOf(setOf<String>()) }
    var autreAgence by rememberSaveable { mutableStateOf(false) }
    var choixF by rememberSaveable { mutableStateOf(false) }
    val ids = g.recups.map { it.id }.filter { it !in exclus }.toSet()
    val propositions = remember(data, g) { Recups.propositions(data, repo.catalogue, g) }

    fun choisir(agence: String, adresse: String) {
        if (ids.isEmpty()) { Actions.toast(ctx, "Coche au moins un matériel"); return }
        repo.update { Recups.choisir(it, ids, agence, adresse) }
        Actions.toast(ctx, "✅ Noté : $agence")
    }

    Carte(lisere = Couleurs.Orange) {
        TitreCarte((if (g.enseigne.isBlank()) "❓ Fournisseur inconnu" else "🏬 " + g.enseigne) + " · " + g.date.take(5))
        g.recups.forEach { r ->
            if (g.recups.size == 1) Text("• " + r.nom, fontWeight = FontWeight.SemiBold)
            else Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = r.id !in exclus, onCheckedChange = { on -> exclus = if (on) exclus - r.id else exclus + r.id })
                Text(r.nom, modifier = Modifier.weight(1f))
            }
        }
        if (g.enseigne.isBlank()) {
            BoutonPetit("🏭 Choisir le fournisseur", Couleurs.OrangeFonce, Modifier.fillMaxWidth()) { choixF = true }
        } else {
            propositions.forEach { p ->
                BoutonPetit("📍 " + p.agence, Couleurs.Vert, Modifier.fillMaxWidth()) { choisir(p.agence, p.adresse) }
                Ligne(listOf(p.raison, p.adresse).filter { it.isNotBlank() }.joinToString(" · "))
            }
            BoutonContour("🔍 Une autre agence ${g.enseigne}") { autreAgence = true }
        }
        BoutonPetit("Ne pas noter", Couleurs.Gris, Modifier.fillMaxWidth()) { repo.update { Recups.ignorer(it, ids) } }
    }

    if (autreAgence) AgencesDialog(data, repo, g.enseigne, onChoisir = { nom, adresse -> choisir(nom, adresse); autreAgence = false }) { autreAgence = false }
    if (choixF) ChoixFournisseur(data, { id ->
        if (id.isNotBlank()) repo.update { Recups.changerFournisseur(it, ids, id) }
        choixF = false
    }) { choixF = false }
}

/** Réponse déjà donnée, avec de quoi la corriger. */
@Composable
fun LigneRecupere(repo: Repository, r: Recup) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) {
            Text("✅ " + r.nom, fontWeight = FontWeight.SemiBold)
            Ligne(r.agence + " · " + r.date.take(5))
        }
        BoutonPetit("Corriger", Couleurs.Gris) { repo.update { Recups.corriger(it, r.id) } }
    }
}
