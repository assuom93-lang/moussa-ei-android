package com.moussaei.gestion.core

import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * « Où j'ai récupéré » : pour chaque matériel chargé, l'agence précise où il a été pris.
 * L'appli propose, l'utilisateur confirme ; ses réponses servent aux propositions suivantes.
 */
object Recups {

    /** Une question sans réponse n'est plus posée après ce délai. */
    private const val JOURS_MAX = 14L
    private const val RAYON_M = 250.0
    private val FORMAT = DateTimeFormatter.ofPattern("dd/MM/yyyy")

    private fun date(s: String): LocalDate? = try { LocalDate.parse(s, FORMAT) } catch (e: Exception) { null }

    // ---------- Questions ----------

    fun nouvelle(d: AppData, m: Materiel, date: String): Recup =
        Recup(Gestion.newId(), m.id, m.nom, Gestion.nomFournisseur(d, m.fournisseurId) ?: "", date)

    /**
     * Crée une question pour chaque matériel chargé et la retire si le chargement est annulé.
     * Appelé à chaque modification : couvre tous les écrans où l'on peut charger.
     */
    fun synchroniser(d: AppData): AppData {
        val parId = d.materiels.associateBy { it.id }
        val connus = d.recuperations.map { it.materielId }.toSet()
        val gardees = d.recuperations.mapNotNull { r ->
            val m = parId[r.materielId]
            when {
                m == null -> r // livré : la question reste
                !m.recupere -> null
                r.aCompleter -> r.copy(nom = m.nom, enseigne = Gestion.nomFournisseur(d, m.fournisseurId) ?: r.enseigne)
                else -> r
            }
        }
        val nouvelles = d.materiels.filter { it.recupere && it.dateRecupere.isNotBlank() && it.id !in connus }.map { nouvelle(d, it, it.dateRecupere) }
        val liste = nouvelles + gardees
        return if (liste == d.recuperations) d else d.copy(recuperations = liste)
    }

    data class Groupe(val date: String, val enseigne: String, val recups: List<Recup>)

    /** Questions en attente, regroupées par jour et fournisseur (plus récentes en premier). */
    fun aCompleter(d: AppData, aujourdhui: LocalDate): List<Groupe> =
        d.recuperations.filter { r -> r.aCompleter && date(r.date)?.let { it >= aujourdhui.minusDays(JOURS_MAX) } == true }
            .groupBy { it.date to Gestion.normaliser(it.enseigne) }.values
            .map { l -> Groupe(l.first().date, l.first().enseigne, l) }
            .sortedWith(compareByDescending<Groupe> { date(it.date) }.thenBy { it.enseigne.isBlank() }.thenBy { Gestion.normaliser(it.enseigne) })

    /** Réponses des derniers jours, pour pouvoir corriger une erreur. */
    fun recentes(d: AppData, aujourdhui: LocalDate): List<Recup> =
        d.recuperations.filter { r -> r.agence.isNotBlank() && date(r.date)?.let { it >= aujourdhui.minusDays(2) } == true }.take(10)

    // ---------- Réponses ----------

    private fun remplacer(d: AppData, ids: Set<String>, f: (Recup) -> Recup): AppData =
        d.copy(recuperations = d.recuperations.map { if (it.id in ids) f(it) else it })

    fun choisir(d: AppData, ids: Set<String>, agence: String, adresse: String): AppData =
        remplacer(d, ids) { it.copy(agence = agence.trim(), adresse = adresse.trim()) }

    fun ignorer(d: AppData, ids: Set<String>): AppData = remplacer(d, ids) { it.copy(ignore = true) }

    fun corriger(d: AppData, id: String): AppData = remplacer(d, setOf(id)) { it.copy(agence = "", adresse = "") }

    /** Matériel sans fournisseur : on le renseigne aussi sur le matériel et dans le catalogue. */
    fun changerFournisseur(d: AppData, ids: Set<String>, fournisseurId: String): AppData {
        val enseigne = Gestion.nomFournisseur(d, fournisseurId) ?: return d
        val touches = d.recuperations.filter { it.id in ids }
        val materiels = touches.map { it.materielId }.toSet()
        val x = remplacer(d, ids) { it.copy(enseigne = enseigne) }
            .let { y -> y.copy(materiels = y.materiels.map { if (it.id in materiels) it.copy(fournisseurId = fournisseurId) else it }) }
        return touches.fold(x) { acc, r -> Produits.retenir(acc, r.nom, fournisseurId) }
    }

    // ---------- Propositions ----------

    data class Lieu(val ref: String, val nom: String, val adresse: String)
    data class Proposition(val agence: String, val adresse: String, val raison: String)

    /** Toutes les agences connues d'une enseigne : celles de l'utilisateur puis celles du lexique. */
    fun lieux(d: AppData, catalogue: List<Gestion.AgenceCatalogue>, enseigne: String): List<Lieu> =
        Gestion.agencesDe(d, enseigne).filter { it.adresse.isNotBlank() }.map { Lieu(it.id, it.nom.trim(), it.adresse.trim()) } +
            Gestion.lexique(d, catalogue, enseigne).map { Lieu(Gestion.idAgence(it), it.nom, it.adresse) }

    /** Jusqu'à 3 agences probables : trajet du jour, habitudes, puis la plus proche du dépôt. */
    fun propositions(d: AppData, catalogue: List<Gestion.AgenceCatalogue>, g: Groupe): List<Proposition> {
        if (g.enseigne.isBlank()) return emptyList()
        val lieux = lieux(d, catalogue, g.enseigne)
        if (lieux.size == 1) return listOf(Proposition(lieux[0].nom, lieux[0].adresse, ""))
        val res = ArrayList<Proposition>()

        val iso = date(g.date)?.toString()
        val trajets = d.trajetsEnregistres.filter { it.date == iso }
        val arrets = trajets.filter { it.deMaps }.flatMap { t -> t.arrets.map { it to "vu par Google Maps ce jour-là" } } +
            (trajets.filterNot { it.deMaps }.flatMap { it.arrets } + d.trajet).map { it to "dans ton trajet" }
        for ((a, raison) in arrets) {
            val ca = Trajets.coordonnees(d, a.adresse)
            val lieu = lieux.firstOrNull { (a.ref.isNotBlank() && it.ref == a.ref) || Gestion.cleAdresse(it.adresse) == Gestion.cleAdresse(a.adresse) }
                ?: if (ca == null) null else lieux.mapNotNull { l -> Trajets.coordonnees(d, l.adresse)?.let { l to HistoriqueMaps.distanceM(ca, it) } }
                    .filter { it.second <= RAYON_M }.minByOrNull { it.second }?.first
            if (lieu != null) res += Proposition(lieu.nom, lieu.adresse, raison)
        }

        val passees = d.recuperations.filter { it.agence.isNotBlank() && Gestion.memeEnseigne(it.enseigne, g.enseigne) }
        val cles = g.recups.map { Produits.cle(it.nom) }.toSet()
        compter(passees.filter { Produits.cle(it.nom) in cles }).forEach { res += Proposition(it.agence, it.adresse, "d'habitude pour ce matériel (${it.fois} fois)") }
        compter(passees).forEach { res += Proposition(it.agence, it.adresse, "déjà utilisée ${it.fois} fois") }

        Trajets.coordonnees(d, d.reglages.depot)?.let { depot ->
            lieux.mapNotNull { l -> Trajets.coordonnees(d, l.adresse)?.let { l to HistoriqueMaps.distanceM(depot, it) } }
                .sortedBy { it.second }.take(3)
                .forEach { (l, m) -> res += Proposition(l.nom, l.adresse, "à " + Trajets.km(m.toInt()) + " du dépôt") }
        }
        return res.distinctBy { Gestion.cleAdresse(it.adresse) }.take(3)
    }

    // ---------- Ce que l'appli a appris ----------

    data class Habitude(val agence: String, val adresse: String, val fois: Int, val derniere: String)

    private fun compter(l: List<Recup>): List<Habitude> =
        l.groupBy { Gestion.cleAdresse(it.adresse) + Gestion.normaliser(it.agence) }.values
            .map { g -> g.maxByOrNull { date(it.date) ?: LocalDate.MIN }!!.let { Habitude(it.agence, it.adresse, g.size, it.date) } }
            .sortedWith(compareByDescending<Habitude> { it.fois }.thenByDescending { date(it.derniere) })

    /** Tout ce qui est noté, par produit du catalogue (trié par nom). */
    fun parMateriel(d: AppData): List<Pair<String, List<Habitude>>> =
        d.recuperations.filter { it.agence.isNotBlank() }
            .groupBy { r -> Produits.trouver(d, r.nom)?.nom ?: Produits.nomBase(r.nom) }
            .map { (nom, l) -> nom to compter(l) }
            .sortedWith { a, b -> Gestion.compareNoms(a.first, b.first) }

    /** Agences où un matériel a déjà été récupéré, la plus fréquente en premier. */
    fun habitudes(d: AppData, nom: String): List<Habitude> {
        val k = Produits.trouver(d, nom)?.let { Produits.cles(it) } ?: setOf(Produits.cle(nom))
        return compter(d.recuperations.filter { it.agence.isNotBlank() && Produits.cle(it.nom) in k })
    }
}
