package com.moussaei.gestion.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import com.moussaei.gestion.core.Gestion
import com.moussaei.gestion.core.Recup
import com.moussaei.gestion.core.Recups
import com.moussaei.gestion.data.Repository
import com.moussaei.gestion.util.Actions
import java.time.LocalDate

/** Section « Où j'ai récupéré » : ce qui reste à noter, les dernières réponses, puis tout ce que l'appli a retenu. */
@Composable
fun EcranOuRecupere(data: AppData, repo: Repository, recherche: String) {
    val aujourdhui = LocalDate.now()
    val questions = Recups.aCompleter(data, aujourdhui).filter { g -> Gestion.correspond(recherche, g.enseigne, g.recups.joinToString(" ") { it.nom }) }
    val recentes = Recups.recentes(data, aujourdhui).filter { Gestion.correspond(recherche, it.nom, it.agence, it.adresse) }
    val retenus = Recups.parMateriel(data).filter { (nom, lieux) -> Gestion.correspond(recherche, nom, lieux.joinToString(" ") { it.agence + " " + it.adresse }) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Ligne("Dis où tu as pris chaque matériel : l'appli s'en souviendra pour te conseiller.") }
        if (questions.isEmpty() && recentes.isEmpty() && retenus.isEmpty()) item {
            Vide(if (recherche.isBlank()) "Rien à noter. Les matériels apparaissent ici dès qu'ils sont chargés ou livrés." else "Aucun résultat")
        }
        if (questions.isNotEmpty()) item { SectionTitre("À noter (${questions.sumOf { it.recups.size }})") }
        items(questions, key = { "q:" + it.date + it.enseigne }) { g -> CarteOuRecupere(data, repo, g) }
        if (recentes.isNotEmpty()) item { SectionTitre("Derniers notés") }
        items(recentes, key = { "r:" + it.id }) { r -> LigneRecupere(repo, r) }
        if (retenus.isNotEmpty()) item { SectionTitre("Où trouver chaque matériel (${retenus.size})") }
        items(retenus, key = { "m:" + it.first }) { (nom, lieux) ->
            Carte {
                TitreCarte(nom)
                lieux.take(3).forEach { h ->
                    Text("📍 " + h.agence + " · " + h.fois + " fois", fontWeight = FontWeight.SemiBold)
                    if (h.adresse.isNotBlank()) LienAdresse(h.adresse)
                }
            }
        }
    }
}

/** Une carte par jour et fournisseur. Les articles décochés restent à répondre. */
@Composable
fun CarteOuRecupere(data: AppData, repo: Repository, g: Recups.Groupe) {
    val ctx = LocalContext.current
    var exclus by remember(g.date, g.enseigne) { mutableStateOf(setOf<String>()) }
    var autreAgence by rememberSaveable { mutableStateOf(false) }
    var choixF by rememberSaveable { mutableStateOf(false) }
    val ids = g.recups.map { it.id }.filter { it !in exclus }.toSet()
    val propositions = remember(data, g) { Recups.propositions(data, repo.catalogue, g) }

    val nbLieux = remember(data.fournisseurs, g.enseigne) { Recups.lieux(data, repo.catalogue, g.enseigne).size }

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
            if (nbLieux > 1) BoutonContour("🔍 Une autre agence ${g.enseigne}") { autreAgence = true }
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
