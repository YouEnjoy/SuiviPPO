package ppo.engine

import kotlin.test.Test
import kotlin.test.assertEquals

class ProgressionEngineTest {
    private val terre = Prescription("S2_DEADLIFT", "Soulevé de terre", 3, 8.0, "rép.", 80.0, "kg", Regle.CHARGE, 5.0)
    private val depart = Cible(3, 8.0, 80.0)
    private val ok = Perf(depart, 3, 8.0, 80.0, 8.0)
    private val ko = Perf(depart, 3, 6.0, 80.0, 9.0)

    @Test fun reussiteAjouteLePalier() = assertEquals(Cible(3, 8.0, 85.0), suivante(terre, listOf(ok)))

    @Test fun unEchecMaintient() = assertEquals(depart, suivante(terre, listOf(ko)))

    @Test fun deuxEchecsBaissentAuPalier() = assertEquals(Cible(3, 8.0, 75.0), suivante(terre, listOf(ko, ko)))

    @Test fun reglagePropreALExercice() = assertEquals(
        depart, suivante(terre.copy(options = Config(echecsAvantBaisse = 3)), listOf(ko, ko)))

    @Test fun semaineAllegee() = assertEquals(Cible(2, 6.0, 72.0), alleger(depart))
}
