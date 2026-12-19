package com.moussaei.gestion.core

/**
 * « Ranger mes arrêts » : l'ordre qui fait le moins de route, en respectant
 *  - les arrêts bloqués, qui gardent leur place ;
 *  - le matériel : passer chez le fournisseur avant le chantier qui l'attend.
 */
object Tournee {

    /** Jusque-là on essaie tous les ordres ; au-delà, on améliore pas à pas. */
    private const val MAX_EXACT = 9

    /** Un gain plus petit ne vaut pas la peine de changer l'ordre. */
    const val GAIN_MIN = 3

    /** [materiel] est à prendre à l'arrêt [prendre] et attendu à l'arrêt [livrer] (positions dans la liste). */
    data class Contrainte(val prendre: Int, val livrer: Int, val materiel: String)

    data class Resultat(val ordre: List<ArretTrajet>, val avant: Int, val apres: Int) {
        val gain: Int get() = avant - apres
    }

    private fun enseigneDe(d: AppData, a: ArretTrajet): String = when (a.type) {
        ARRET_FOURNISSEUR -> Gestion.nomFournisseur(d, a.ref) ?: Gestion.devinerEnseigne(a.nom)
        ARRET_LIBRE -> Gestion.devinerEnseigne(a.nom) // agence du lexique
        else -> ""
    }

    /** D'après le matériel pas encore chargé. */
    fun contraintes(d: AppData, arrets: List<ArretTrajet>): List<Contrainte> {
        val enseignes = arrets.map { enseigneDe(d, it) }
        return d.materiels.filter { !it.recupere }.flatMap { m ->
            val e = Gestion.nomFournisseur(d, m.fournisseurId) ?: return@flatMap emptyList()
            val ou = enseignes.indices.filter { enseignes[it].isNotBlank() && Gestion.memeEnseigne(enseignes[it], e) }
            // Deux agences de la même enseigne : impossible de savoir laquelle, on n'impose rien.
            val prendre = ou.singleOrNull() ?: return@flatMap emptyList()
            val chantiers = Gestion.chantiersDuMateriel(d, m.id).map { it.id }.toSet()
            arrets.indices.filter { arrets[it].type == ARRET_CHANTIER && arrets[it].ref in chantiers }.map { Contrainte(prendre, it, m.nom) }
        }
    }

    /** Matériels qui seraient livrés avant d'être pris avec l'ordre actuel. */
    fun problemes(d: AppData, arrets: List<ArretTrajet>): List<Contrainte> = contraintes(d, arrets).filter { it.prendre > it.livrer }

    /** null = aucun ordre possible (les arrêts bloqués contredisent le matériel). */
    fun ranger(d: AppData, arrets: List<ArretTrajet>, depart: String, arrivee: String, heure: Int): Resultat? {
        val n = arrets.size
        if (n == 0) return null
        val m = TempsReels.modele(d)
        val etapes = TempsReels.etapes(d, m, arrets, depart, "")
        val retour = if (arrivee.isBlank()) null else m.lieu(ArretTrajet("", ARRET_LIBRE, "", "Arrivée", arrivee))
        // Temps de i vers j ; 0 = départ, 1..n = arrêts, n + 1 = retour. Un tableau pour le matin, un pour l'après-midi.
        val temps = Array(2) { p ->
            Array(n + 1) { i ->
                IntArray(n + 2) { j ->
                    val b = if (j <= n) etapes[j] else retour
                    if (b == null || j == 0) 0 else m.habituel(etapes[i], b, if (p == 0) 0 else 18 * 60)?.minutes ?: m.estime(etapes[i], b)
                }
            }
        }
        val sejour = IntArray(n + 1) { if (it == 0) 0 else m.surPlace(etapes[it]) }
        val avant = Array(n) { ArrayList<Int>() } // avant[j] = arrêts à faire avant j
        contraintes(d, arrets).forEach { if (it.prendre !in avant[it.livrer]) avant[it.livrer] += it.prendre }

        fun route(de: Int, vers: Int, h: Int) = temps[if (h < 12 * 60) 0 else 1][de][vers]

        fun possible(o: IntArray): Boolean {
            val rang = IntArray(n)
            o.forEachIndexed { r, i -> rang[i] = r }
            return (0 until n).all { i -> (!arrets[i].bloque || rang[i] == i) && avant[i].all { rang[it] < rang[i] } }
        }

        fun cout(o: IntArray): Int {
            var h = heure
            var total = 0
            var p = 0
            for (i in o) {
                val t = route(p, i + 1, h)
                total += t; h += t + sejour[i + 1]; p = i + 1
            }
            return total + route(p, n + 1, h)
        }

        val actuel = IntArray(n) { it }
        var meilleur: IntArray? = if (possible(actuel)) actuel else null
        var score = if (meilleur != null) cout(actuel) else Int.MAX_VALUE

        // Recherche en profondeur, l'arrêt le plus proche d'abord ; s'arrête au premier ordre valable si [premier].
        val o = IntArray(n)
        val pris = BooleanArray(n)
        var essais = 0
        fun chercher(r: Int, p: Int, h: Int, total: Int, premier: Boolean): Boolean {
            if (total >= score || essais > 3_000_000) return false
            if (r == n) {
                essais++
                val t = total + route(p, n + 1, h)
                if (t < score) { score = t; meilleur = o.copyOf(); return premier }
                return false
            }
            val candidats = if (arrets[r].bloque) listOf(r) else (0 until n).filter { !arrets[it].bloque }
            for (i in candidats.filter { !pris[it] && avant[it].all { x -> pris[x] } }.sortedBy { route(p, it + 1, h) }) {
                essais++
                val t = route(p, i + 1, h)
                o[r] = i; pris[i] = true
                val fini = chercher(r + 1, i + 1, h + t + sejour[i + 1], total + t, premier)
                pris[i] = false
                if (fini) return true
            }
            return false
        }

        if (n <= MAX_EXACT) chercher(0, 0, heure, 0, false)
        else {
            val departs = listOfNotNull(meilleur).toMutableList()
            val scoreActuel = score
            score = Int.MAX_VALUE
            if (chercher(0, 0, heure, 0, true)) departs += meilleur!!
            score = scoreActuel
            if (departs.isEmpty()) return null
            meilleur = departs.map { ameliorer(it, ::possible, ::cout) }.minByOrNull { cout(it) }
        }
        val fin = meilleur ?: return null
        return Resultat(fin.map { arrets[it] }, cout(actuel), cout(fin))
    }

    /** Déplace un arrêt ou retourne un morceau du trajet tant que ça fait gagner du temps. */
    private fun ameliorer(depart: IntArray, possible: (IntArray) -> Boolean, cout: (IntArray) -> Int): IntArray {
        var x = depart
        var c = cout(x)
        while (true) {
            var mieux: IntArray? = null
            fun essayer(y: IntArray) { if (possible(y)) { val v = cout(y); if (v < c) { c = v; mieux = y } } }
            for (i in x.indices) for (j in x.indices) {
                if (i == j) continue
                val l = x.toMutableList()
                l.add(j, l.removeAt(i))
                essayer(l.toIntArray())
                if (i < j) {
                    essayer(x.copyOf().also { it.reverse(i, j + 1) })
                    essayer(x.copyOf().also { y -> val t = y[i]; y[i] = y[j]; y[j] = t })
                }
            }
            x = mieux ?: return x
        }
    }

    // ---------- Trajet en cours ----------

    fun ordonner(d: AppData, ids: List<String>): AppData {
        val rang = ids.withIndex().associate { it.value to it.index }
        return d.copy(trajet = d.trajet.sortedBy { rang[it.id] ?: Int.MAX_VALUE })
    }

    fun basculerBlocage(d: AppData, id: String): AppData = d.copy(trajet = d.trajet.map { if (it.id == id) it.copy(bloque = !it.bloque) else it })
}
