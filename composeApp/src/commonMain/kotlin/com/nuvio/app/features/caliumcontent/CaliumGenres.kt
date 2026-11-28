package com.nuvio.app.features.caliumcontent

/**
 * Anizium genre ids used by the Calium catalog. The ids are content-contract
 * data (they are query values), not UI state.
 */
object CaliumGenres {
    const val ACTION_ID = "62263"
    const val ISEKAI_ID = "23813"

    data class Genre(
        val id: String,
        val name: String,
    )

    val all: List<Genre> = listOf(
        Genre("54464", "Aile ve Çocuk"),
        Genre(ACTION_ID, "Aksiyon"),
        Genre("40034", "Askeri"),
        Genre("90158", "Bilim Kurgu"),
        Genre("82742", "Büyü ve Kılıç"),
        Genre("11860", "Doğaüstü"),
        Genre("57282", "Dram"),
        Genre("88689", "Dövüş Sanatları"),
        Genre("17263", "Ecchi"),
        Genre("43261", "Fantastik"),
        Genre("14837", "Gençlik Hikayesi"),
        Genre("57593", "Gerilim"),
        Genre("78746", "Gizem"),
        Genre("73510", "Harem"),
        Genre("33458", "Hayatta Kalma"),
        Genre(ISEKAI_ID, "Isekai"),
        Genre("34953", "Iyashikei"),
        Genre("79741", "İngilizce Dublaj"),
        Genre("40838", "Kara Mizah"),
        Genre("92619", "Karanlık Fantastik"),
        Genre("59624", "Romantizm"),
        Genre("47450", "Komedi"),
        Genre("7628", "Korku"),
        Genre("5263", "Macera"),
        Genre("21846", "Meka"),
        Genre("43306", "Mitoloji"),
        Genre("73505", "Okul"),
        Genre("50737", "Parodi"),
        Genre("29049", "Psikolojik"),
        Genre("38932", "Reenkarnasyon"),
        Genre("63917", "Samuray"),
        Genre("75150", "Sanat"),
        Genre("87910", "Seinen"),
        Genre("94032", "Shounen"),
        Genre("25731", "Spor"),
        Genre("8159", "Tarih"),
        Genre("263101", "Tatlı Kızlar"),
        Genre("66407", "Türkçe Dublaj"),
        Genre("79793", "Vahşet"),
        Genre("38454", "Vampir"),
        Genre("47202", "Yaşamdan Kesitler"),
        Genre("15055", "Çoklu Alt Yazı"),
        Genre("84484", "Ödüllü Animeler"),
        Genre("21923", "Şehir Macerası"),
    )

    val names: List<String> = all.map(Genre::name)

    fun idForName(name: String?): String? =
        name?.trim()?.takeIf { it.isNotEmpty() }?.let { value ->
            all.firstOrNull { it.name == value }?.id
        }
}
