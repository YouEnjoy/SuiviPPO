package ppo.engine

import kotlin.math.floor
import kotlin.math.roundToInt

enum class Regle { CHARGE, DOUBLE, REPS, TEMPS, EMOM, MAX, MAINTIEN }

/** Tous les réglages : globaux, ou propres à un exercice via Prescription.options. */
data class Config(
    val rpeMax: Double = 8.0,
    val echecsAvantBaisse: Int = 2,
    val baisse: Double = 0.05,
    val pasArrondiBaisse: Double? = null,   // null = palier de l'exercice
    val reussitesEmom: Int = 2,
    val pasReps: Double = 1.0,
    val maxExigeReussite: Boolean = false,
    val allegeCharge: Double = 0.9,
    val allegeSeries: Double = 0.7,
    val allegeReps: Double = 0.8,
    val allegeArrondi: Double = 0.5,
)

data class Prescription(
    val code: String, val nom: String, val series: Int, val quantite: Double, val unite: String,
    val chargeDepart: Double?, val typeCharge: String, val regle: Regle, val palier: Double,
    val quantiteMax: Double? = null, val options: Config? = null, val consigne: String = "",
)

data class Cible(val series: Int, val quantite: Double, val charge: Double?)

data class Perf(
    val cible: Cible, val series: Int, val quantite: Double, val charge: Double?,
    val rpe: Double?, val allegee: Boolean = false,
)

fun reussie(p: Perf, c: Config): Boolean =
    p.series >= p.cible.series && p.quantite >= p.cible.quantite &&
        (p.charge ?: 0.0) >= (p.cible.charge ?: 0.0) &&
        p.rpe != null && p.rpe > 0 && p.rpe <= c.rpeMax

/** historique : du plus ancien au plus récent, même exercice et même prescription de base. */
fun suivante(p: Prescription, historique: List<Perf>, global: Config = Config()): Cible {
    val c = p.options ?: global
    val h = historique.filterNot { it.allegee }
    val dernier = h.lastOrNull()
        ?: return Cible(p.series, p.quantite, p.chargeDepart.takeIf { p.typeCharge != "PDC" })
    val ok = reussie(dernier, c)
    val faite = dernier.charge?.takeIf { it > 0 } ?: dernier.cible.charge
    val gardee = dernier.cible.charge?.takeIf { it > 0 } ?: dernier.charge
    var q = dernier.cible.quantite
    var kg = gardee
    val max = p.quantiteMax ?: 0.0

    fun monter() {
        if (max > 0 && q >= max) {
            if (faite != null && faite > 0) { q = p.quantite; kg = faite + p.palier }
        } else q += 1
    }

    when (p.regle) {
        Regle.CHARGE -> {
            if (ok) {
                kg = faite?.takeIf { it > 0 }?.plus(p.palier)
            } else {
                val serie = h.takeLast(c.echecsAvantBaisse)
                if (gardee != null && gardee > 0 && serie.size == c.echecsAvantBaisse &&
                    serie.all { !reussie(it, c) && it.cible.charge == dernier.cible.charge }
                ) kg = baisser(gardee, c.baisse, c.pasArrondiBaisse ?: p.palier)
            }
        }
        Regle.DOUBLE -> if (ok) monter()
        Regle.EMOM -> {
            val serie = h.takeLast(c.reussitesEmom)
            val objectif = q
            if (serie.size == c.reussitesEmom &&
                serie.all { reussie(it, c) && it.cible.quantite == objectif }
            ) monter()
        }
        Regle.REPS -> if (ok) q = if (max > 0) maxOf(q, minOf(max, q + c.pasReps)) else q + c.pasReps
        Regle.TEMPS -> if (ok) q += p.palier
        Regle.MAINTIEN -> Unit
        Regle.MAX -> if (ok || !c.maxExigeReussite) q = maxOf(q, dernier.quantite + 1)
    }
    return Cible(p.series, q, kg.takeIf { p.typeCharge != "PDC" })
}

fun arrondir(x: Double, pas: Double): Double = if (pas > 0) floor(x / pas + 0.5) * pas else x

/** Arrondi au palier, en garantissant que la charge baisse réellement. */
private fun baisser(kg: Double, taux: Double, pas: Double): Double {
    val r = arrondir(kg * (1 - taux), pas)
    return if (r < kg) r else maxOf(0.0, kg - pas)
}

fun alleger(x: Cible, c: Config = Config()) = Cible(
    maxOf(1, (x.series * c.allegeSeries).roundToInt()),
    maxOf(1.0, floor(x.quantite * c.allegeReps + 1e-9)),
    x.charge?.let { arrondir(it * c.allegeCharge, c.allegeArrondi) },
)

/** lest = poids de corps pour un exercice lesté, sinon 0. */
fun e1rm(charge: Double, reps: Double, rpe: Double, lest: Double = 0.0): Double? =
    if (reps !in 1.0..10.0 || charge <= 0 || rpe <= 0) null
    else arrondir((lest + charge) * (1 + (reps + 10 - rpe) / 30) - lest, 0.1)

fun volume(series: Int, reps: Double, charge: Double, lest: Double = 0.0) = (lest + charge) * series * reps
