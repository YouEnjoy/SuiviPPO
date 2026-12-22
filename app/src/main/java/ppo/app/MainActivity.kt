package ppo.app

import android.app.Application
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.viewModels
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import java.time.format.DateTimeFormatter
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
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

val FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy")
private val V2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) =
        db.execSQL("ALTER TABLE Exo ADD COLUMN consigne TEXT NOT NULL DEFAULT ''")
}

class Vm(app: Application) : AndroidViewModel(app) {
    val dao = Room.databaseBuilder(app, Base::class.java, "ppo.db").addMigrations(V2).build().dao()
    val exos = dao.exos(); val perfos = dao.perfos(); val reglages = dao.reglages()
    var ecran by mutableStateOf("Séance du jour")
    var retour by mutableStateOf("Séance du jour")
    var renfo by mutableStateOf(false)
    var date by mutableStateOf("")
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

    fun annuler(liste: List<Perfo>) = viewModelScope.launch {
        val dernier = liste.maxOfOrNull { it.jour }
        val aEffacer = liste.filter { it.jour == dernier }
        dao.supprimerPerfos(aEffacer)
        message = "${aEffacer.size} performance(s) effacée(s)"
    }

    fun enregistrer(liste: List<Pair<Exo, Cible>>, seances: List<String>) = viewModelScope.launch {
        val jour = try {
            if (date.isBlank()) LocalDate.now().toEpochDay() else LocalDate.parse(date.trim(), FORMAT).toEpochDay()
        } catch (e: Exception) { message = "Date invalide (jj/mm/aaaa)"; return@launch }
        val faits = liste.mapNotNull { (e, c) ->
            fun v(k: String) = saisie["${e.id}:$k"]?.replace(',', '.')?.toDoubleOrNull()
            val rpe = v("rpe")?.takeIf { it in 1.0..10.0 } ?: return@mapNotNull null
            Perfo("$jour:${e.seance}:${e.code}", jour, e.seance, e.code, e.nom, base(e), c.series, c.quantite,
                c.charge, v("s")?.toInt() ?: c.series, v("q") ?: c.quantite, v("kg") ?: c.charge, rpe, allege)
        }
        dao.ecrirePerfos(faits)
        if (faits.isNotEmpty()) {
            saisie.clear(); date = ""
            val i = seances.indexOf(liste.first().first.seance)
            if (i >= 0) seance = seances[(i + 1) % seances.size]
        }
        message = "${faits.size} exercice(s) enregistré(s). Le RPE (1 à 10) est obligatoire."
    }
}

class MainActivity : ComponentActivity() {
    private val vm: Vm by viewModels()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme(lightColorScheme(primary = Color(0xFF1F4E79))) { Surface(Modifier.fillMaxSize(), color = Color.White) { Appli(vm) } } }
    }
}

fun Double.txt() = if (this % 1.0 == 0.0) toLong().toString() else toString()

@Composable
fun Champ(titre: String, v: String, maj: (String) -> Unit, m: Modifier = Modifier.fillMaxWidth(), nombre: Boolean = true) =
    OutlinedTextField(v, maj, m, label = { Text(titre) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = if (nombre) KeyboardType.Decimal else KeyboardType.Text))

val Titre = Color(0xFF1F4E79); val Entete = Color(0xFF17365D); val Trait = Color(0xFFD0D7E2)
val Saisie = Color(0xFFEEF4FB); val Gris = Color(0xFFE3EAED); val Orange = Color(0xFFFCA474)
val Bleu = Color(0xFFA9CBEE); val Jaune = Color(0xFFFFFF00); val Vert = Color(0xFF7ED857)
val Turquoise = Color(0xFF4FD1A5); val Mauve = Color(0xFFDCD3EA); val VertPale = Color(0xFFD9EAD3)
val Rose = Color(0xFFF4CCCC); val Rouge = Color(0xFFC5221F); val Envoi = Color(0xFF38A832); val GrisB = Color(0xFF5F6368)

@Composable
fun Case(l: Int, fond: Color, contenu: @Composable () -> Unit) =
    Box(Modifier.width(l.dp).height(58.dp).background(fond).border(0.5.dp, Trait).padding(2.dp),
        contentAlignment = Alignment.Center) { contenu() }

@Composable
fun Texte(t: String, couleur: Color = Color.Black, gras: Boolean = false) =
    Text(t, color = couleur, fontSize = 12.sp, lineHeight = 14.sp, textAlign = TextAlign.Center,
        fontWeight = if (gras) FontWeight.Bold else FontWeight.Normal)

/** Ligne de tableau : première colonne figée, les autres défilent ensemble. */
@Composable
fun Rang(sc: ScrollState, l: List<Int>, t: List<String>, fonds: List<Color> = emptyList(),
         entete: Boolean = false, clic: (() -> Unit)? = null) {
    @Composable fun cellule(i: Int) = Case(l[i], if (entete) Entete else fonds.getOrElse(i) { Color.White }) {
        Texte(t[i], if (entete) Color.White else Color.Black, entete || i == 0)
    }
    Row(if (clic != null) Modifier.clickable(onClick = clic) else Modifier) {
        cellule(0)
        Row(Modifier.horizontalScroll(sc)) { for (i in 1 until t.size) cellule(i) }
    }
}

@Composable
fun Entree(l: Int, v: String, maj: (String) -> Unit) = Case(l, Saisie) {
    BasicTextField(v, maj, Modifier.fillMaxSize().wrapContentHeight(), singleLine = true,
        textStyle = TextStyle(textAlign = TextAlign.Center, fontSize = 15.sp),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
}

@Composable
fun Bouton(t: String, fond: Color, clic: () -> Unit) =
    Button(clic, Modifier.fillMaxWidth(), shape = RectangleShape,
        colors = ButtonDefaults.buttonColors(containerColor = fond)) { Text(t, fontWeight = FontWeight.Bold) }

fun charge(kg: Double?, type: String) = kg?.let { " à ${if (type == "lest") "+" else ""}${it.txt()} kg" } ?: ""

@Composable
fun Appli(vm: Vm) {
    val exos by vm.exos.collectAsState(emptyList())
    val perfos by vm.perfos.collectAsState(emptyList())
    val reglages by vm.reglages.collectAsState(emptyList())
    val valeurs = reglages.associate { it.cle to it.valeur }
    val cfg = config(valeurs)
    val seances = exos.map { it.seance }.distinct()
    val choisir = rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) vm.importer(uri) }
    fun aller(e: String) { vm.message = ""; vm.ecran = e }
    fun editer(e: Exo) { vm.retour = vm.ecran; vm.edition = e; aller("edition") }
    fun nouveau(s: String) = editer(Exo(UUID.randomUUID().toString(), s, exos.size, UUID.randomUUID().toString(),
        "", 3, 8.0, "rép.", null, "kg", "DOUBLE", 2.5, 12.0))
    BackHandler(vm.ecran != "Séance du jour") { aller(if (vm.ecran == "edition") vm.retour else "Séance du jour") }
    val sc = key(vm.ecran) { rememberScrollState() }

    Column(Modifier.safeDrawingPadding().fillMaxSize()) {
        Box(Modifier.fillMaxWidth().background(Titre).padding(10.dp), contentAlignment = Alignment.Center) {
            Text(if (vm.ecran == "edition") "Exercice" else vm.ecran, color = Color.White,
                fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
        if (vm.message.isNotEmpty()) Text(vm.message, Modifier.padding(6.dp), color = Titre, fontSize = 13.sp)
        Box(Modifier.weight(1f)) {
            when (vm.ecran) {
                "Séance du jour" -> {
                    val choix = seances.filter { it != "Renfo" }
                    val s = if (vm.seance in choix) vm.seance else choix.firstOrNull() ?: ""
                    val liste = exos.filter { it.seance == s || (vm.renfo && it.seance == "Renfo") }
                        .sortedBy { it.seance == "Renfo" }.map { e ->
                            val c = cible(e, perfos, cfg)
                            e to if (vm.allege) alleger(c, cfg) else c
                        }
                    val l = listOf(120, 110, 64, 70, 70, 56, 190)
                    var menu by remember { mutableStateOf(false) }
                    var confirmer by remember(s) { mutableStateOf(false) }
                    LazyColumn {
                        if (exos.isEmpty()) item { Bouton("IMPORTER MON FICHIER EXCEL", Titre) { choisir.launch(arrayOf("*/*")) } }
                        item {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("  Séance  ", fontWeight = FontWeight.Bold)
                                Box {
                                    OutlinedButton({ menu = true }) { Text("$s ▾") }
                                    DropdownMenu(menu, { menu = false }) {
                                        choix.forEach { n -> DropdownMenuItem({ Text(n) }, { vm.seance = n; menu = false }) }
                                    }
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(vm.renfo, { vm.renfo = it }); Text("Ajouter la renfo")
                                Checkbox(vm.allege, { vm.allege = it }); Text("Allégée")
                            }
                            Champ("Date jj/mm/aaaa (option)", vm.date, { vm.date = it }, nombre = false)
                        }
                        item { Rang(sc, l, listOf("Exercice", "Objectif", "Séries faites", "Rép. / s / m faites",
                            "Charge faite (kg)", "RPE (1–10)", "Consigne"), entete = true) }
                        items(liste, key = { it.first.id }) { (e, c) ->
                            Row {
                                Case(l[0], Color.White) { Texte(e.nom, gras = true) }
                                Row(Modifier.horizontalScroll(sc)) {
                                    Case(l[1], Color.White) { Texte("${c.series} × ${c.quantite.txt()}" +
                                        (if (e.unite == "rép.") "" else " ${e.unite}") + charge(c.charge, e.typeCharge)) }
                                    listOf("s", "q", "kg", "rpe").forEachIndexed { i, k ->
                                        Entree(l[i + 2], vm.saisie["${e.id}:$k"] ?: "") { vm.saisie["${e.id}:$k"] = it }
                                    }
                                    Case(l[6], Color.White) { Texte(e.consigne) }
                                }
                            }
                        }
                        item {
                            Spacer(Modifier.height(16.dp))
                            Bouton("ENVOYER", Envoi) { vm.enregistrer(liste, choix) }
                            Bouton("SUPPRIMER SAISIE", GrisB) { vm.saisie.clear() }
                            Bouton(if (confirmer) "CONFIRMER L’ANNULATION" else "ANNULER ENVOI", Rouge) {
                                if (confirmer) vm.annuler(perfos.filter { it.seance == s })
                                confirmer = !confirmer
                            }
                            if (confirmer) Text("Efface la dernière date enregistrée pour $s (hors renfo).")
                        }
                    }
                }
                "edition" -> vm.edition?.let { Editeur(vm, it) }
                "Historique" -> {
                    val l = listOf(120, 90, 80, 56, 70, 70, 50, 70, 64)
                    LazyColumn {
                        item { Rang(sc, l, listOf("Exercice", "Date", "Séance", "Séries", "Réalisé par série",
                            "Charge (kg)", "RPE", "Volume (kg)", "Réussi"), entete = true) }
                        items(perfos.reversed()) { p ->
                            val e = exos.firstOrNull { it.code == p.code }
                            val lest = if (e?.typeCharge == "lest") valeurs["poids"] ?: 75.0 else 0.0
                            val vol = if (e?.unite == "rép." && lest + (p.charge ?: 0.0) > 0)
                                volume(p.series, p.quantite, p.charge ?: 0.0, lest).txt() else ""
                            val ok = reussie(Perf(Cible(p.cibleSeries, p.cibleQte, p.cibleCharge),
                                p.series, p.quantite, p.charge, p.rpe), cfg)
                            Rang(sc, l, listOf(p.nom, LocalDate.ofEpochDay(p.jour).format(FORMAT), p.seance,
                                "${p.series}", p.quantite.txt(), p.charge?.txt() ?: "", p.rpe?.txt() ?: "",
                                vol, if (ok) "Oui" else "Non"))
                        }
                    }
                }
                "Réglages" -> {
                    val textes = remember(valeurs) { mutableStateMapOf<String, String>() }
                    LazyColumn {
                        item { Rang(sc, listOf(250, 90), listOf("Réglage", "Valeur"), entete = true) }
                        items(REGLAGES) { d ->
                            Row {
                                Case(250, Color.White) { Texte(d.titre) }
                                Entree(90, textes[d.cle] ?: (valeurs[d.cle] ?: d.defaut).txt()) { textes[d.cle] = it }
                            }
                        }
                        item {
                            Bouton("ENREGISTRER", Envoi) {
                                val liste = textes.mapNotNull { (k, v) -> v.replace(',', '.').toDoubleOrNull()?.let { Reglage(k, it) } }
                                vm.viewModelScope.launch { vm.dao.ecrireReglages(liste); vm.message = "Réglages enregistrés" }
                            }
                            Bouton("IMPORTER UN FICHIER EXCEL", Titre) { choisir.launch(arrayOf("*/*")) }
                        }
                    }
                }
                else -> {
                    val l = listOf(120, 110, 80, 130, 190, 56, 60, 50, 76, 64, 80, 60, 56)
                    val fonds = listOf(Color.White, Color.White, Color.White, Gris, Gris, Orange, Bleu, Color.White,
                        Jaune, VertPale, Vert, Turquoise, Mauve)
                    LazyColumn {
                        item { Rang(sc, l, listOf("Exercice", "Objectif actuel", "Évolution", "Dernière performance",
                            "Consigne", "Séries", "Rép. / s / m", "Unité", "Charge de départ", "Charge (lest, kg, PDC)",
                            "Règle de surcharge", "Palier", "Max rép."), entete = true) }
                        items(exos.filter { it.seance == vm.ecran }, key = { it.id }) { e ->
                            val c = cible(e, perfos, cfg)
                            val p = perfos.lastOrNull { it.code == e.code && it.base == base(e) }
                            val evo = when {
                                p == null -> "Départ"
                                (c.charge ?: 0.0) > (p.cibleCharge ?: 0.0) -> "▲ charge"
                                (c.charge ?: 0.0) < (p.cibleCharge ?: 0.0) -> "▼ charge"
                                c.quantite > p.cibleQte -> "▲ +${(c.quantite - p.cibleQte).txt()}"
                                else -> "= maintien"
                            }
                            val der = p?.let { "${it.series} × ${it.quantite.txt()}${charge(it.charge, e.typeCharge)}" +
                                (it.rpe?.let { r -> " · RPE ${r.txt()}" } ?: "") } ?: "—"
                            Rang(sc, l, listOf(e.nom, "${c.series} × ${c.quantite.txt()}${charge(c.charge, e.typeCharge)}",
                                evo, der, e.consigne, "${e.series}", e.quantite.txt(), e.unite, e.chargeDepart?.txt() ?: "",
                                e.typeCharge, e.regle.lowercase(), e.palier.txt(), e.quantiteMax?.txt() ?: ""),
                                if (e.typeCharge == "PDC") fonds.toMutableList().also { it[9] = Rose } else fonds,
                                clic = { editer(e) })
                        }
                        item { Bouton("+ AJOUTER UN EXERCICE", Titre) { nouveau(vm.ecran) } }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().background(Gris).horizontalScroll(rememberScrollState())) {
            (listOf("Séance du jour") + seances + listOf("Historique", "Réglages")).forEach { o ->
                val couleur = when (o) { "Réglages" -> Color(0xFFE69138); "Historique" -> GrisB
                    "Séance du jour" -> Color(0xFF00A3A3); else -> Color(0xFF3C78D8) }
                Column(Modifier.clickable { aller(o) }.background(if (vm.ecran == o) Color.White else Gris)
                    .padding(horizontal = 14.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(o, fontSize = 13.sp, fontWeight = if (vm.ecran == o) FontWeight.Bold else FontWeight.Normal)
                    Box(Modifier.width(48.dp).height(3.dp).background(couleur))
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
        "Consigne" to e.consigne, "Palier" to e.palier.txt(), "Maximum" to (e.quantiteMax?.txt() ?: "")) }
    var regle by remember(e.id) { mutableStateOf(e.regle) }
    fun n(k: String) = f[k]?.replace(',', '.')?.toDoubleOrNull()
    LazyColumn {
        items(listOf("Séance", "Nom", "Séries", "Quantité", "Unité", "Charge de départ", "Type (kg, lest, PDC)", "Palier", "Maximum", "Consigne")) { k ->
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
                    regle = regle, consigne = f["Consigne"]!!, palier = p, quantiteMax = n("Maximum"))))
                vm.ecran = vm.retour
            }
        }) { Text("Enregistrer") } }
        item { TextButton({ vm.viewModelScope.launch { vm.dao.supprimer(e); vm.ecran = vm.retour } }) { Text("Supprimer cet exercice") } }
    }
}
