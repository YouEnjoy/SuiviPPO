package ppo.data

import org.w3c.dom.Element
import ppo.engine.Prescription
import ppo.engine.Regle
import java.io.InputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

/** Une ligne de feuille : lettre de colonne -> valeur enregistrée. */
typealias Ligne = Map<String, String>

private fun Element.tous(nom: String): List<Element> =
    getElementsByTagName(nom).let { l -> (0 until l.length).map { l.item(it) as Element } }

fun lireXlsx(flux: InputStream): Map<String, List<Ligne>> {
    val fichiers = HashMap<String, ByteArray>()
    ZipInputStream(flux).use { zip ->
        generateSequence { zip.nextEntry }.forEach {
            if (it.name.endsWith(".xml") || it.name.endsWith(".rels")) fichiers[it.name] = zip.readBytes()
        }
    }
    fun balises(chemin: String, nom: String): List<Element> = fichiers[chemin]?.let {
        DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(it.inputStream()).documentElement.tous(nom)
    }.orEmpty()

    val textes = balises("xl/sharedStrings.xml", "si")
        .map { si -> si.tous("t").joinToString("") { it.textContent } }
    val cibles = balises("xl/_rels/workbook.xml.rels", "Relationship")
        .associate { it.getAttribute("Id") to it.getAttribute("Target") }

    return balises("xl/workbook.xml", "sheet").associate { feuille ->
        val t = cibles.getValue(feuille.getAttribute("r:id"))
        val chemin = if (t.startsWith("/")) t.drop(1) else "xl/$t"
        feuille.getAttribute("name") to balises(chemin, "row").map { row ->
            row.tous("c").associate { c ->
                val v = c.tous("v").firstOrNull()?.textContent
                    ?: c.tous("t").joinToString("") { it.textContent }
                c.getAttribute("r").takeWhile { it.isLetter() } to
                    (if (c.getAttribute("t") == "s") textes[v.toInt()] else v)
            }
        }
    }
}

/** Toute feuille ayant les titres « Exercice » et « Règle de surcharge » devient une séance. */
fun importerProgramme(classeur: Map<String, List<Ligne>>): Map<String, List<Prescription>> =
    classeur.mapNotNull { (seance, lignes) ->
        val i = lignes.indexOfFirst { "Exercice" in it.values && "Règle de surcharge" in it.values }
        if (i < 0) return@mapNotNull null
        val colonne = lignes[i].entries.associate { it.value to it.key }
        fun Ligne.lire(titre: String) = colonne[titre]?.let { this[it] }?.trim().orEmpty()

        seance to lignes.drop(i + 1).filter { it.lire("Exercice").isNotEmpty() }.map { l ->
            val nom = l.lire("Exercice")
            fun erreur(champ: String): Nothing =
                throw IllegalArgumentException("$seance, $nom : « $champ » invalide")
            fun nombre(titre: String) = l.lire(titre).toDoubleOrNull()
            Prescription(
                code = l.lire("code").ifEmpty { "$seance:$nom" },
                nom = nom,
                series = nombre("Séries")?.toInt() ?: erreur("Séries"),
                quantite = nombre("Rép. / s / m") ?: erreur("Rép. / s / m"),
                unite = l.lire("Unité"),
                chargeDepart = nombre("Charge de départ (kg)"),
                typeCharge = l.lire("Charge (lest, kg, PDC)").ifEmpty { "kg" },
                regle = Regle.values().firstOrNull { it.name.equals(l.lire("Règle de surcharge"), true) }
                    ?: erreur("Règle de surcharge"),
                palier = nombre("Palier") ?: erreur("Palier"),
                quantiteMax = nombre("Max rép."),
                consigne = l.lire("Consigne"),
            )
        }
    }.toMap()
