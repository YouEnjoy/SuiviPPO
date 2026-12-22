package ppo.data

import ppo.engine.*
import java.io.InputStream
import kotlin.math.roundToLong

fun base(e: Exo) = (e.series * 1e9 + e.quantite * 1e5 + (e.chargeDepart ?: 0.0) * 100).roundToLong()

fun cible(e: Exo, perfos: List<Perfo>, c: Config): Cible = suivante(
    Prescription(e.code, e.nom, e.series, e.quantite, e.unite, e.chargeDepart, e.typeCharge,
        Regle.valueOf(e.regle), e.palier, e.quantiteMax),
    perfos.filter { it.code == e.code && it.base == base(e) }.sortedBy { it.jour }.map {
        Perf(Cible(it.cibleSeries, it.cibleQte, it.cibleCharge), it.series, it.quantite, it.charge, it.rpe, it.allegee)
    }, c)

data class Def(val cle: String, val titre: String, val defaut: Double)
val REGLAGES = listOf(
    Def("poids", "Poids de corps (kg)", 75.0),
    Def("rpeMax", "RPE maximal pour progresser", 8.0),
    Def("echecs", "Échecs avant baisse", 2.0),
    Def("baisse", "Taux de baisse", 0.05),
    Def("emom", "Réussites EMOM", 2.0),
    Def("pasReps", "Pas de répétitions", 1.0),
    Def("maxReussite", "Mode max : réussite exigée (0/1)", 0.0),
    Def("aCharge", "Semaine allégée : facteur charge", 0.9),
    Def("aSeries", "Semaine allégée : facteur séries", 0.7),
    Def("aReps", "Semaine allégée : facteur répétitions", 0.8),
)

fun config(m: Map<String, Double>): Config {
    fun v(cle: String) = m[cle] ?: REGLAGES.first { it.cle == cle }.defaut
    return Config(rpeMax = v("rpeMax"), echecsAvantBaisse = v("echecs").toInt().coerceAtLeast(1),
        baisse = v("baisse"), reussitesEmom = v("emom").toInt().coerceAtLeast(1), pasReps = v("pasReps"),
        maxExigeReussite = v("maxReussite") == 1.0, allegeCharge = v("aCharge"),
        allegeSeries = v("aSeries"), allegeReps = v("aReps"))
}

data class Import(val exos: List<Exo>, val perfos: List<Perfo>, val reglages: List<Reglage>)

fun lireClasseur(flux: InputStream): Import {
    val c = lireXlsx(flux)
    val exos = importerProgramme(c).flatMap { (s, liste) ->
        liste.mapIndexed { i, p -> Exo("$s:${p.code}", s, i, p.code, p.nom, p.series, p.quantite, p.unite,
            p.chargeDepart, p.typeCharge, p.regle.name, p.palier, p.quantiteMax, p.consigne) }
    }
    val h = c["Historique"].orEmpty()
    val col = h.firstOrNull { "code" in it.values }?.entries?.associate { it.value to it.key }.orEmpty()
    val perfos = h.mapNotNull { l ->
        fun t(n: String) = col[n]?.let { l[it] }.orEmpty()
        fun n(x: String) = t(x).toDoubleOrNull()
        val jour = n("Date")?.toLong()?.minus(25569) ?: return@mapNotNull null
        val series = n("Séries")?.toInt() ?: return@mapNotNull null
        val qte = n("Réalisé par série") ?: return@mapNotNull null
        Perfo("$jour:${t("Séance")}:${t("code")}", jour, t("Séance"), t("code"), t("Exercice"),
            n("base")?.toLong() ?: 0L, n("cible séries")?.toInt() ?: series, n("cible qté") ?: qte,
            n("cible charge"), series, qte, n("Charge (kg)"), n("RPE"), t("mode") == "Allégé")
    }
    val valeurs = c["Réglages"].orEmpty().associate { it["A"] to it["B"]?.toDoubleOrNull() }
    val reglages = REGLAGES.mapNotNull { d -> valeurs[d.titre]?.let { Reglage(d.cle, it) } }
    return Import(exos, perfos, reglages)
}
