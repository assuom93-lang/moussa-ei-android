package com.moussaei.gestion.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moussaei.gestion.MoussaApp
import com.moussaei.gestion.core.AppData
import com.moussaei.gestion.core.EMPLACEMENT_CABINE
import com.moussaei.gestion.core.EMPLACEMENT_PLATEAU
import com.moussaei.gestion.core.Gestion
import com.moussaei.gestion.core.Materiel
import com.moussaei.gestion.core.Recups
import com.moussaei.gestion.core.STATUT_TERMINE
import com.moussaei.gestion.data.Repository
import com.moussaei.gestion.util.Actions
import java.time.LocalDate

@Composable
fun EcranCamion(data: AppData, repo: Repository, recherche: String) {
    val confirmation = rememberConfirmation()
    var ficheId by rememberSaveable { mutableStateOf<String?>(null) }
    var formulaire by rememberSaveable { mutableStateOf<String?>(null) }
    var affectation by rememberSaveable { mutableStateOf<String?>(null) }
    var fournisseurDe by rememberSaveable { mutableStateOf<String?>(null) }
    var plusieurs by rememberSaveable { mutableStateOf(false) }
    var agencesDe by rememberSaveable { mutableStateOf<String?>(null) }
    val ctx = LocalContext.current

    val liste = Gestion.camionTrie(data).filter { m ->
        Gestion.correspond(
            recherche, m.nom, m.notes, Gestion.fournisseur(data, m.fournisseurId)?.nom, Gestion.nomFournisseur(data, m.fournisseurId),
            Gestion.chantiersDuMateriel(data, m.id).joinToString(" ") { Gestion.nomAffiche(it) },
        )
    }
    val aCharger = data.materiels.count { !it.recupere }
    val charges = data.materiels.size - aCharger
    val livresAuj = data.archives.count { it.dateLivraison == Gestion.dateFr(LocalDate.now()) }

    val groupes = Gestion.parEnseigne(data, liste.filter { !it.recupere })
    val dejaCharges = liste.filter { it.recupere }
    val nbAgences = remember(data.fournisseurs) { Gestion.nbAgences(data, repo.catalogue) }
    val questions = Recups.aCompleter(data, LocalDate.now())
    val recentes = Recups.recentes(data, LocalDate.now())

    @Composable
    fun carte(m: Materiel) = CarteMateriel(
        data, m,
        onClick = { ficheId = m.id },
        onEmplacement = { e -> repo.update { Gestion.basculerEmplacement(it, m.id, e) } },
        onCharge = { repo.update { Gestion.basculerCharge(it, m.id, LocalDate.now()) } },
        onChantier = { affectation = m.id },
        onFournisseur = { fournisseurDe = m.id },
        onLivre = {
            confirmation.demander("Marquer comme livré et archiver ?", "Livré") {
                repo.update { Gestion.livrer(it, m.id, LocalDate.now()) }
            }
        },
        onSupprimer = { confirmation.demander("Supprimer ce matériel ?") { repo.update { Gestion.supprimerMateriel(it, m.id) } } },
    )

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Compteur("À charger", aCharger, Couleurs.RougeClair, Couleurs.RougeFonce, Modifier.weight(1f))
                Compteur("Chargés", charges, Couleurs.VertClair, Couleurs.VertFonce, Modifier.weight(1f))
                Compteur("Livrés auj.", livresAuj, Couleurs.BleuClair, Couleurs.Bleu, Modifier.weight(1f))
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BoutonPlein("➕ Un matériel", modifier = Modifier.weight(1f)) { formulaire = "" }
                BoutonPlein("📋 Plusieurs / scanner", Couleurs.Orange, Modifier.weight(1f)) { plusieurs = true }
            }
        }
        if (liste.isEmpty()) item { Vide(if (recherche.isBlank()) "Aucun matériel dans le camion" else "Aucun résultat") }
        // À charger, rangé par fournisseur.
        groupes.forEach { (enseigne, materiels) ->
            item(key = "g:$enseigne") {
                EnTeteFournisseur(enseigne, materiels.size, nbAgences[Gestion.normaliser(enseigne)] ?: 0, onAgences = { agencesDe = enseigne }) {
                    val ids = materiels.map { it.id }.toSet()
                    confirmation.demander("Marquer " + (if (ids.size > 1) "les ${ids.size} articles" else "cet article") + (if (enseigne.isBlank()) "" else " $enseigne") + " comme chargé" + (if (ids.size > 1) "s" else "") + " ?", "Chargé") {
                        repo.update { Gestion.chargerTout(it, ids, LocalDate.now()) }
                    }
                }
            }
            items(materiels, key = { it.id }) { m -> carte(m) }
        }
        if (dejaCharges.isNotEmpty()) {
            item(key = "charges") { SectionTitre("🚛 Chargés (${dejaCharges.size})") }
            items(dejaCharges, key = { it.id }) { m -> carte(m) }
        }
        // Tout en bas : où chaque matériel a été récupéré.
        if (recherche.isBlank() && (questions.isNotEmpty() || recentes.isNotEmpty())) {
            item(key = "recup") {
                SectionTitre("📍 Où j'ai récupéré")
                Ligne(if (questions.isEmpty()) "Tout est noté." else "Dis où tu as pris chaque matériel : l'appli s'en souviendra pour te conseiller.")
            }
            items(questions, key = { "q:" + it.date + it.enseigne }) { g -> CarteOuRecupere(data, repo, g) }
            items(recentes, key = { "r:" + it.id }) { r -> LigneRecupere(repo, r) }
        }
    }

    ficheId?.let { id ->
        data.materiels.firstOrNull { it.id == id }?.let { m ->
            FicheMateriel(data, repo, m, onModifier = { formulaire = m.id }, onFermer = { ficheId = null })
        }
    }
    formulaire?.let { id -> FormulaireMateriel(data, repo, data.materiels.firstOrNull { it.id == id }) { formulaire = null } }
    affectation?.let { id -> data.materiels.firstOrNull { it.id == id }?.let { m -> AffectationChantiers(data, repo, m) { affectation = null } } }
    fournisseurDe?.let { id ->
        data.materiels.firstOrNull { it.id == id }?.let { m ->
            ChoixFournisseur(data, m.fournisseurId, { f ->
                repo.update { Gestion.modifierMateriel(it, m.id, m.nom, f, m.notes) }
                Actions.toast(ctx, Gestion.nomFournisseur(data, f)?.let { "🏭 $it" } ?: "Fournisseur retiré")
                fournisseurDe = null
            }) { fournisseurDe = null }
        }
    }
    agencesDe?.let { e -> AgencesDialog(data, repo, e) { agencesDe = null } }
    if (plusieurs) AjoutPlusieurs(data, repo) { plusieurs = false }
    ConfirmationHost(confirmation)
}

/** Titre d'un fournisseur avec ses articles à prendre : toutes ses agences, ou tout cocher d'un coup. */
@Composable
private fun EnTeteFournisseur(enseigne: String, nb: Int, nbAgences: Int, onAgences: () -> Unit, onTout: () -> Unit) {
    SectionTitre((if (enseigne.isBlank()) "Sans fournisseur" else "🏬 $enseigne") + " : $nb à charger")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (enseigne.isNotBlank()) {
            BoutonPetit(if (nbAgences > 1) "🏬 Voir les $nbAgences agences" else "📍 Voir l'adresse", Couleurs.Bleu, Modifier.weight(1f)) { onAgences() }
        }
        BoutonPetit("✅ Tout chargé", Couleurs.Vert, Modifier.weight(1f)) { onTout() }
    }
}

@Composable
private fun Compteur(libelle: String, n: Int, fond: Color, couleur: Color, modifier: Modifier) {
    androidx.compose.foundation.layout.Column(
        modifier.clip(RoundedCornerShape(10.dp)).background(fond).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(n.toString(), fontWeight = FontWeight.Bold, fontSize = 20.sp, color = couleur)
        Text(libelle, fontSize = 11.sp, color = couleur)
    }
}

@Composable
fun PastilleCharge(m: Materiel) {
    if (m.recupere) Pastille("🚛 Chargé" + (if (m.dateRecupere.isNotBlank()) " le " + m.dateRecupere else ""), Couleurs.VertClair, Couleurs.VertFonce)
    else Pastille("✕ À charger", Couleurs.RougeClair, Couleurs.RougeFonce)
}

@Composable
private fun CarteMateriel(
    data: AppData,
    m: Materiel,
    onClick: () -> Unit,
    onEmplacement: (String) -> Unit,
    onCharge: () -> Unit,
    onChantier: () -> Unit,
    onFournisseur: () -> Unit,
    onLivre: () -> Unit,
    onSupprimer: () -> Unit,
) {
    val chantiers = Gestion.chantiersDuMateriel(data, m.id)
    Carte(lisere = if (m.recupere) Couleurs.Vert else null, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.foundation.layout.Column(Modifier.weight(1f)) { TitreCarte(m.nom) }
            IconePhoto(com.moussaei.gestion.core.Produits.photoDe(data, m.nom))
        }
        Gestion.nomFournisseur(data, m.fournisseurId)?.let { Ligne("🏭 $it") }
        if (!m.recupere) Recups.habitudes(data, m.nom).firstOrNull()?.let { Ligne("📍 D'habitude : " + it.agence) }
        if (chantiers.isNotEmpty()) Ligne("🏗️ → " + chantiers.joinToString(", ") { Gestion.nomAffiche(it) })
        Note(m.notes)
        Pastilles {
            PastilleCharge(m)
            if (m.emplacement == EMPLACEMENT_CABINE) Pastille("🚗 Cabine", Couleurs.BleuClair, Couleurs.Bleu)
            if (m.emplacement == EMPLACEMENT_PLATEAU) Pastille("🛻 Plateau", Couleurs.OrangeClair, Couleurs.OrangeFonce)
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BoutonEmplacement("🚗 Cabine", m.emplacement == EMPLACEMENT_CABINE, Couleurs.Bleu, Modifier.weight(1f)) { onEmplacement(EMPLACEMENT_CABINE) }
            BoutonEmplacement("🛻 Plateau", m.emplacement == EMPLACEMENT_PLATEAU, Couleurs.OrangeFonce, Modifier.weight(1f)) { onEmplacement(EMPLACEMENT_PLATEAU) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            BoutonPetit(if (m.recupere) "↩ Annuler" else "🚛 Chargé", Couleurs.Vert, Modifier.weight(1f)) { onCharge() }
            // Grue et fournisseur côte à côte, en petit.
            BoutonIcone("🏗️", Couleurs.Indigo, Modifier.weight(0.5f)) { onChantier() }
            BoutonIcone("🏭", if (m.fournisseurId.isBlank()) Couleurs.Gris else Couleurs.OrangeFonce, Modifier.weight(0.5f)) { onFournisseur() }
            BoutonPetit("📦 Livré", Couleurs.Bleu, Modifier.weight(1f)) { onLivre() }
            BoutonPoubelle(onSupprimer)
        }
    }
}

/** Petit bouton carré avec une seule icône. */
@Composable
private fun BoutonIcone(icone: String, couleur: Color, modifier: Modifier, onClick: () -> Unit) {
    androidx.compose.material3.Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = 38.dp),
        shape = RoundedCornerShape(8.dp),
        colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = couleur, contentColor = Color.White),
        contentPadding = PaddingValues(0.dp),
    ) { Text(icone, fontSize = 16.sp, maxLines = 1) }
}

@Composable
private fun BoutonEmplacement(texte: String, actif: Boolean, couleur: Color, modifier: Modifier, onClick: () -> Unit) {
    Text(
        texte,
        textAlign = TextAlign.Center,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        color = if (actif) Color.White else couleur,
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (actif) couleur else Color.Transparent)
            .border(1.dp, couleur, RoundedCornerShape(8.dp))
            .clickable { onClick() }
            .padding(vertical = 8.dp),
    )
}

@Composable
private fun FicheMateriel(data: AppData, repo: Repository, m: Materiel, onModifier: () -> Unit, onFermer: () -> Unit) {
    val ctx = LocalContext.current
    val confirmation = rememberConfirmation()
    val chantiers = Gestion.chantiersDuMateriel(data, m.id)
    FenetrePleine(m.nom, onFermer) {
        Carte {
            Gestion.nomFournisseur(data, m.fournisseurId)?.let { Ligne("🏭 $it") }
            if (chantiers.isNotEmpty()) Ligne("🏗️ → " + chantiers.joinToString(", ") { Gestion.nomAffiche(it) })
            else Ligne("⚠️ Pas de chantier assigné", Couleurs.OrangeFonce)
            Note(m.notes)
            Pastilles { PastilleCharge(m) }
            BoutonPetit("✏️ Modifier", Couleurs.Indigo) { onModifier() }
        }
        BoutonPlein(if (m.recupere) "↩ Annuler le chargement" else "🚛 Marquer comme chargé", Couleurs.Vert) {
            repo.update { Gestion.basculerCharge(it, m.id, LocalDate.now()) }
            onFermer()
        }
        BoutonPlein("📦 Livré → Archiver", Couleurs.Bleu) {
            confirmation.demander("Marquer comme livré et archiver ?", "Livré") {
                repo.update { Gestion.livrer(it, m.id, LocalDate.now()) }
                onFermer()
            }
        }
        BoutonPlein("🗑️ Supprimer", Couleurs.Rouge) {
            confirmation.demander("Supprimer ce matériel ?") {
                repo.update { Gestion.supprimerMateriel(it, m.id) }
                onFermer()
            }
        }
    }
    ConfirmationHost(confirmation)
}

/** Ajout (existant = null) ou modification d'un matériel du camion. */
@Composable
fun FormulaireMateriel(data: AppData, repo: Repository, existant: Materiel?, onFermer: () -> Unit) {
    val ctx = LocalContext.current
    var nom by rememberSaveable { mutableStateOf(existant?.nom ?: "") }
    var fournisseurId by rememberSaveable { mutableStateOf(existant?.fournisseurId ?: "") }
    var chantierId by rememberSaveable { mutableStateOf("") }
    var notes by rememberSaveable { mutableStateOf(existant?.notes ?: "") }
    var choixF by rememberSaveable { mutableStateOf(false) }
    var choixC by rememberSaveable { mutableStateOf(false) }

    FenetrePleine(if (existant == null) "Ajouter matériel" else "Modifier le matériel", onFermer) {
        Champ("Nom du matériel *", nom, { nom = it }, "ex: CHAISE")
        SuggestionsProduits(data, nom) { p ->
            nom = p.nom
            if (fournisseurId.isBlank()) fournisseurId = p.fournisseurId
        }
        if (existant == null) {
            val ch = data.chantiers.firstOrNull { it.id == chantierId }
            ChampChoix("Chantier (optionnel)", ch?.let { Gestion.nomAffiche(it) } ?: "-- Aucun chantier --") { choixC = true }
        }
        ChampChoix("Fournisseur (optionnel)", Gestion.nomFournisseur(data, fournisseurId) ?: "-- Aucun fournisseur --") { choixF = true }
        Champ("Notes (optionnel)", notes, { notes = it }, "ex: fragile, livrer avant 14h…", multiligne = true)
        BoutonPlein("Enregistrer", Couleurs.Vert) {
            if (nom.isBlank()) { Actions.toast(ctx, "Entre le nom du matériel"); return@BoutonPlein }
            if (existant == null) repo.update { Gestion.ajouterMateriel(it, nom, fournisseurId, notes, chantierId).first }
            else repo.update { Gestion.modifierMateriel(it, existant.id, nom.trim(), fournisseurId, notes.trim()) }
            onFermer()
        }
    }
    if (choixF) ChoixFournisseur(data, fournisseurId, { fournisseurId = it; choixF = false }) { choixF = false }
    if (choixC) ChoixChantier(data, { chantierId = it; choixC = false }) { choixC = false }
}

@Composable
fun ChoixFournisseur(data: AppData, onChoix: (String) -> Unit, onFermer: () -> Unit) = ChoixFournisseur(data, "", onChoix, onFermer)

/**
 * Choix du fournisseur par enseigne (Point P, Raboni, PUM…), sans les adresses des agences :
 * les adresses ne servent que dans le trajet. Renvoie une agence de l'enseigne (garde [actuel] si elle en fait partie).
 */
@Composable
fun ChoixFournisseur(data: AppData, actuel: String, onChoix: (String) -> Unit, onFermer: () -> Unit) {
    val nbAgences = remember(data.fournisseurs) { Gestion.nbAgences(data, MoussaApp.instance.repo.catalogue) }
    ChoixDialog(
        "Fournisseur",
        Gestion.enseignes(data).map { e ->
            val n = nbAgences[Gestion.normaliser(e)] ?: 0
            Option(Gestion.representant(data, e, actuel), e, if (n > 1) "toutes les agences ($n)" else "")
        }.filter { it.id.isNotBlank() },
        libelleAucun = "-- Aucun fournisseur --",
        onChoix = onChoix,
        onFermer = onFermer,
    )
}

@Composable
fun ChoixChantier(data: AppData, onChoix: (String) -> Unit, onFermer: () -> Unit) {
    ChoixDialog(
        "Chantier",
        Gestion.chantiersTries(data).filter { it.statut != STATUT_TERMINE }.map { Option(it.id, Gestion.nomAffiche(it), it.adresse) },
        libelleAucun = "-- Aucun chantier --",
        onChoix = onChoix,
        onFermer = onFermer,
    )
}

@Composable
private fun AffectationChantiers(data: AppData, repo: Repository, m: Materiel, onFermer: () -> Unit) {
    FenetrePleine(m.nom + " → Chantier", onFermer) {
        val chantiers = Gestion.chantiersTries(data).filter { it.statut != STATUT_TERMINE || m.id in it.materiels }
        if (chantiers.isEmpty()) Vide("Aucun chantier créé")
        chantiers.forEach { c ->
            val affecte = m.id in c.materiels
            Carte(lisere = if (affecte) Couleurs.Vert else null, onClick = { repo.update { Gestion.basculerAffectation(it, m.id, c.id) } }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
                        TitreCarte(c.nom.trim(), c.surnom.trim())
                        if (c.adresse.isNotBlank()) Ligne("📍 " + c.adresse)
                    }
                    Text(if (affecte) "✅" else "⬜", fontSize = 24.sp)
                }
            }
        }
        BoutonPlein("Terminé") { onFermer() }
    }
}
