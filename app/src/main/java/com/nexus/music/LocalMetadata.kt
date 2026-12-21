package com.nexus.music

import java.text.Normalizer

/**
 * Offline-only metadata helpers. Suggestions come from the user's local library
 * and this small bundled artist-genre curation; this object never performs I/O.
 */
internal object LocalMetadata {
    internal fun normalizeName(value: String): String =
        // "&" -> "e" so duo names match the curated keys written with "e".
        Normalizer.normalize(value.lowercase().replace("&", " e ").trim(), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("\\s+"), " ")

    private val genericGenreTags = setOf(
        "brazilian music", "brazilian", "brazil", "latin", "latin music",
        "world", "world music", "popular", "music of brazil",
        "musica brasileira", "musica latina", "latina", "brasileira", "brasil",
        "internacional", "musica internacional"
    )

    internal fun isGenericGenre(genre: String): Boolean {
        if (genre.isBlank()) return true
        val normalized = normalizeName(genre)
        return normalized in genericGenreTags ||
            normalized.contains("brazil") || normalized.contains("brasileir") ||
            normalized.contains("latina") || normalized == "latin"
    }

    internal val curatedArtistGenres = mapOf(
        "gusttavo lima" to "Sertanejo",
        "henrique e juliano" to "Sertanejo",
        "marilia mendonca" to "Sertanejo",
        "maiara e maraisa" to "Sertanejo",
        "ze neto e cristiano" to "Sertanejo",
        "jorge e mateus" to "Sertanejo",
        "fernando e sorocaba" to "Sertanejo",
        "cristiano araujo" to "Sertanejo",
        "hugo e guilherme" to "Sertanejo",
        "mari fernandez" to "Sertanejo",
        "naiara azevedo" to "Sertanejo",
        "wesley safadao" to "Forró",
        "xand aviao" to "Forró",
        "avioes do forro" to "Forró",
        "joao gomes" to "Piseiro",
        "tarcisio do acordeon" to "Piseiro",
        "chico buarque" to "MPB",
        "gilberto gil" to "MPB",
        "caetano veloso" to "MPB",
        "milton nascimento" to "MPB",
        "ivan lins" to "MPB",
        "tom jobim" to "Bossa Nova",
        "joao gilberto" to "Bossa Nova",
        "zeca pagodinho" to "Samba",
        "martinho da vila" to "Samba",
        "beth carvalho" to "Samba",
        "alcione" to "Samba",
        "thiaguinho" to "Pagode",
        "ferrugem" to "Pagode",
        "sorriso maroto" to "Pagode",
        "ivete sangalo" to "Axé",
        "bell marques" to "Axé",
        "emicida" to "Rap",
        "djonga" to "Rap",
        "racionais mcs" to "Rap",
        "matue" to "Trap",
        "orochi" to "Trap",
        "veigh" to "Trap",
        "luisa sonza" to "Pop",
        "iza" to "Pop",
        "pablo vittar" to "Pop",
        "titas" to "Rock brasileiro",
        "paralamas do sucesso" to "Rock brasileiro",
        "skank" to "Rock brasileiro",
        "legiao urbana" to "Rock brasileiro",
        "aline barros" to "Gospel",
        "fernanda brum" to "Gospel",
        "alok" to "Eletrônica",
        "vintage culture" to "Eletrônica"
    )
}
