package ppo.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity data class Exo(
    @PrimaryKey val id: String, val seance: String, val ordre: Int, val code: String, val nom: String,
    val series: Int, val quantite: Double, val unite: String, val chargeDepart: Double?,
    val typeCharge: String, val regle: String, val palier: Double, val quantiteMax: Double?, val consigne: String = "",
)
/** Performance avec l'instantané de l'objectif du jour. */
@Entity data class Perfo(
    @PrimaryKey val id: String, val jour: Long, val seance: String, val code: String, val nom: String,
    val base: Long, val cibleSeries: Int, val cibleQte: Double, val cibleCharge: Double?,
    val series: Int, val quantite: Double, val charge: Double?, val rpe: Double?, val allegee: Boolean,
)
@Entity data class Reglage(@PrimaryKey val cle: String, val valeur: Double)
