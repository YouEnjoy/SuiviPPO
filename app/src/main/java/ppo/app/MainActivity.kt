package ppo.app

import android.app.Application
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.viewModels
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import kotlinx.coroutines.*
import ppo.data.*
import ppo.engine.*
import java.time.LocalDate
import java.util.UUID

class Vm(app: Application) : AndroidViewModel(app) {
    val dao = Room.databaseBuilder(app, Base::class.java, "ppo.db").build().dao()
    val exos = dao.exos(); val perfos = dao.perfos(); val reglages = dao.reglages()
    var ecran by mutableStateOf("accueil")
    var seance by mutableStateOf("")
    var edition by mutableStateOf<Exo?>(null)
    var message by mutableStateOf("")
    var allege by mutableStateOf(false)
    val saisie = mutableStateMapOf<String, String>()

    fun importer(uri: Uri) = viewModelScope.launch {
        message = try {
            val i = withContext(Dispatchers.IO) {
                getApplication<Application>().contentResolver.openInputStream(uri)!!.use { lireClasseur(it) }
            }
            dao.importer(i)
            "${i.exos.size} exercices et ${i.perfos.size} performances importés"
        } catch (e: Exception) { "Import impossible : ${e.message}" }
    }

    fun enregistrer(liste: List<Pair<Exo, Cible>>) = viewModelScope.launch {
        val jour = LocalDate.now().toEpochDay()
        val faits = liste.mapNotNull { (e, c) ->
            fun v(k: String) = saisie["${e.id}:$k"]?.replace(',', '.')?.toDoubleOrNull()
            val rpe = v("rpe")?.takeIf { it in 1.0..10.0 } ?: return@mapNotNull null
            Perfo("$jour:${e.seance}:${e.code}", jour, e.seance, e.code, e.nom, base(e), c.series, c.quantite,
                c.charge, v("s")?.toInt() ?: c.series, v("q") ?: c.quantite, v("kg") ?: c.charge, rpe, allege)
        }
        dao.ecrirePerfos(faits)
        if (faits.isNotEmpty()) saisie.clear()
        message = "${faits.size} exercice(s) enregistré(s). Le RPE (1 à 10) est obligatoire."
    }
}

class MainActivity : ComponentActivity() {
    private val vm: Vm by viewModels()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { Surface(Modifier.fillMaxSize()) { Appli(vm) } } }
    }
}

fun Double.txt() = if (this % 1.0 == 0.0) toLong().toString() else toString()

@Composable
fun Champ(titre: String, v: String, maj: (String) -> Unit, m: Modifier = Modifier.fillMaxWidth(), nombre: Boolean = true) =
    OutlinedTextField(v, maj, m, label = { Text(titre) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = if (nombre) KeyboardType.Decimal else KeyboardType.Text))

@Composable
fun Appli(vm: Vm) {
    val exos by vm.exos.collectAsState(emptyList())
    val perfos by vm.perfos.collectAsState(emptyList())
    val reglages by vm.reglages.collectAsState(emptyList())
    val valeurs = reglages.associate { it.cle to it.valeur }
    val choisir = rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) vm.importer(uri) }
    fun aller(e: String) { vm.message = ""; vm.ecran = e }
    BackHandler(vm.ecran != "accueil") { aller("accueil") }

    Column(Modifier.safeDrawingPadding().padding(16.dp)) {
        if (vm.ecran != "accueil") TextButton({ aller("accueil") }) { Text("← Accueil") }
        if (vm.message.isNotEmpty()) Text(vm.message)
        when (vm.ecran) {
            "accueil" -> LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item { Text("Suivi-PPO", style = MaterialTheme.typography.headlineMedium) }
                items(exos.map { it.seance }.distinct()) { s ->
                    Button({ vm.seance = s; vm.saisie.clear(); aller("seance") }, Modifier.fillMaxWidth()) { Text(s) }
                }
                item { OutlinedButton({ choisir.launch(arrayOf("*/*")) }) { Text("Importer un fichier Excel") } }
                item { OutlinedButton({
                    vm.edition = Exo(UUID.randomUUID().toString(), "Séance 1", exos.size, UUID.randomUUID().toString(),
                        "", 3, 8.0, "rép.", null, "kg", "DOUBLE", 2.5, 12.0)
                    aller("edition")
                }) { Text("Créer un exercice ou une séance") } }
                item { OutlinedButton({ aller("historique") }) { Text("Historique") } }
                item { OutlinedButton({ aller("reglages") }) { Text("Réglages") } }
            }
            "seance" -> {
                val liste = exos.filter { it.seance == vm.seance }.map { e ->
                    val c = cible(e, perfos, config(valeurs))
                    e to if (vm.allege) alleger(c, config(valeurs)) else c
                }
                LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    item { Row { Switch(vm.allege, { vm.allege = it }); Text("  Semaine allégée") } }
                    items(liste, key = { it.first.id }) { (e, c) ->
                        Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) {
                            Text(e.nom, style = MaterialTheme.typography.titleMedium)
                            Text("Objectif : ${c.series} × ${c.quantite.txt()} ${e.unite}" +
                                (c.charge?.let { " · ${it.txt()} kg" } ?: ""))
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                listOf("s" to "Séries", "q" to "Fait", "kg" to "Kg", "rpe" to "RPE").forEach { (k, t) ->
                                    Champ(t, vm.saisie["${e.id}:$k"] ?: "", { vm.saisie["${e.id}:$k"] = it }, Modifier.weight(1f))
                                }
                            }
                            TextButton({ vm.edition = e; aller("edition") }) { Text("Modifier") }
                        } }
                    }
                    item { Button({ vm.enregistrer(liste) }, Modifier.fillMaxWidth()) { Text("Enregistrer la séance") } }
                }
            }
            "edition" -> vm.edition?.let { Editeur(vm, it) }
            "historique" -> LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(perfos.reversed()) { p ->
                    Text("${LocalDate.ofEpochDay(p.jour)} · ${p.seance} · ${p.nom}\n${p.series} × ${p.quantite.txt()}" +
                        (p.charge?.let { " · ${it.txt()} kg" } ?: "") + (p.rpe?.let { " · RPE ${it.txt()}" } ?: ""))
                }
            }
            "reglages" -> LazyColumn {
                items(REGLAGES) { d ->
                    var v by remember(valeurs[d.cle]) { mutableStateOf((valeurs[d.cle] ?: d.defaut).txt()) }
                    Champ(d.titre, v, { v = it })
                    TextButton({ v.replace(',', '.').toDoubleOrNull()?.let { n ->
                        vm.viewModelScope.launch { vm.dao.ecrireReglages(listOf(Reglage(d.cle, n))) }
                    } }) { Text("Enregistrer") }
                }
            }
        }
    }
}

@Composable
fun Editeur(vm: Vm, e: Exo) {
    val f = remember(e.id) { mutableStateMapOf(
        "Séance" to e.seance, "Nom" to e.nom, "Séries" to e.series.toString(), "Quantité" to e.quantite.txt(),
        "Unité" to e.unite, "Charge de départ" to (e.chargeDepart?.txt() ?: ""), "Type (kg, lest, PDC)" to e.typeCharge,
        "Palier" to e.palier.txt(), "Maximum" to (e.quantiteMax?.txt() ?: "")) }
    var regle by remember(e.id) { mutableStateOf(e.regle) }
    fun n(k: String) = f[k]?.replace(',', '.')?.toDoubleOrNull()
    LazyColumn {
        items(listOf("Séance", "Nom", "Séries", "Quantité", "Unité", "Charge de départ", "Type (kg, lest, PDC)", "Palier", "Maximum")) { k ->
            Champ(k, f[k] ?: "", { f[k] = it }, nombre = k in listOf("Séries", "Quantité", "Charge de départ", "Palier", "Maximum"))
        }
        item { Row(Modifier.horizontalScroll(rememberScrollState())) {
            Regle.values().forEach { r -> FilterChip(regle == r.name, { regle = r.name }, { Text(r.name) }) }
        } }
        item { Text("Changer les séries, la quantité ou la charge de départ redémarre la progression.") }
        item { Button({
            val s = n("Séries")?.toInt(); val q = n("Quantité"); val p = n("Palier")
            if (s == null || s < 1 || q == null || p == null || f["Nom"].isNullOrBlank() || f["Séance"].isNullOrBlank()) {
                vm.message = "Séance, nom, séries, quantité et palier sont obligatoires."
            } else vm.viewModelScope.launch {
                vm.dao.ecrireExos(listOf(e.copy(seance = f["Séance"]!!, nom = f["Nom"]!!, series = s, quantite = q,
                    unite = f["Unité"]!!, chargeDepart = n("Charge de départ"), typeCharge = f["Type (kg, lest, PDC)"]!!,
                    regle = regle, palier = p, quantiteMax = n("Maximum"))))
                vm.ecran = "accueil"
            }
        }) { Text("Enregistrer") } }
        item { TextButton({ vm.viewModelScope.launch { vm.dao.supprimer(e); vm.ecran = "accueil" } }) { Text("Supprimer cet exercice") } }
    }
}
