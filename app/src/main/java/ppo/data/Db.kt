package ppo.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao interface PpoDao {
    @Query("SELECT * FROM Exo ORDER BY seance, ordre") fun exos(): Flow<List<Exo>>
    @Query("SELECT * FROM Perfo ORDER BY jour") fun perfos(): Flow<List<Perfo>>
    @Query("SELECT * FROM Reglage") fun reglages(): Flow<List<Reglage>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun ecrireExos(l: List<Exo>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun ecrirePerfos(l: List<Perfo>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun ecrireReglages(l: List<Reglage>)
    @Delete suspend fun supprimer(e: Exo)
    @Delete suspend fun supprimerPerfos(l: List<Perfo>)
    @Transaction suspend fun importer(i: Import) {
        ecrireExos(i.exos); ecrirePerfos(i.perfos); ecrireReglages(i.reglages)
    }
}
@Database(entities = [Exo::class, Perfo::class, Reglage::class], version = 2, exportSchema = false)
abstract class Base : RoomDatabase() { abstract fun dao(): PpoDao }
